// Copyright 2026 LinkedNodeDigital
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.openvie.api.chat.controller;

import com.openvie.api.chat.dto.ChatDtos;
import com.openvie.api.ai.api.AiInferenceException;
import com.openvie.api.chat.exception.ChatApiException;
import com.openvie.api.chat.dto.ChatErrorResponse;
import com.openvie.api.chat.query.ChatControlPlaneService;
import com.openvie.api.common.controller.BaseController;
import com.openvie.api.common.exception.custom.ResourceNotFoundException;
import com.openvie.api.common.exception.custom.UnauthorizedException;
import io.grpc.Context;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.openvie.api.chat.service.ChatActionService;
import com.openvie.api.common.exception.custom.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;
import java.time.LocalDate;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Tag(name = "Chat", description = "Playground chat sessions: creation, streamed answers, history, and housekeeping")
@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
public class ChatController extends BaseController {
    private final ChatControlPlaneService chatService;
    @Autowired(required = false)
    private ChatActionService chatActionService;
    private final Map<Thread, Context.CancellableContext> activeStreams = new ConcurrentHashMap<>();
    @Value("${app.ai.grpc.answer-deadline-seconds:100}")
    private long answerDeadlineSeconds = 100;

    @Operation(summary = "Create a chat session",
            description = "Creates an OPEN playground session owned by the caller in the active workspace. "
                    + "`chatbot_id` and `knowledge_base_id` are optional: when omitted, the workspace's default "
                    + "assistant and its knowledge base are used (what `GET /tenants/me/workspace` returns), so "
                    + "an integrator only needs the API key. Pass both ids to pin a specific assistant/KB.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Session created"),
            @ApiResponse(responseCode = "400", description = "Request validation failed, or the workspace or knowledge base is not active"),
            @ApiResponse(responseCode = "403", description = "Caller has no active membership in the workspace"),
            @ApiResponse(responseCode = "404", description = "Tenant workspace was not found, or no active chatbot/knowledge base matches the given ids")
    })
    @PostMapping("/sessions")
    public ChatDtos.SessionResponse create(
            @Valid @RequestBody ChatDtos.CreateSessionRequest body,
            HttpServletRequest request) {
        return chatService.createEmployeeSession(getTenantId(request), getUserId(request), body);
    }

    @Operation(summary = "Send a message and get the answer",
            description = "Runs one answer generation. Two response modes: `Accept: application/json` waits for the "
                    + "final answer and returns it as JSON (server-to-server integration mode, bounded by the model "
                    + "answer deadline); any other Accept (or none) streams `text/event-stream` frames: `content` "
                    + "(draft previews, each replacing the previous), `reset` (the provider restarted the draft), "
                    + "`complete` (the authoritative answer with citations), and `error` (a failure code). Keepalive "
                    + "comments every 5 s; the stream cancels on client disconnect. An optional `Idempotency-Key` "
                    + "header replays the same turn in either mode. `document_ids` in the body narrows retrieval to "
                    + "at most 20 COMPLETED documents of the session's knowledge base; empty or absent means the "
                    + "whole knowledge base.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "JSON answer, or SSE stream whose terminal event is `complete` or `error`",
                    content = {
                            @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = ChatDtos.AssistantMessageResponse.class)),
                            @Content(mediaType = "text/event-stream",
                                    schema = @Schema(type = "string",
                                            description = "SSE frames: content, reset, complete, error, keepalive comments."))
                    }),
            @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR, INVALID_DOCUMENT_SCOPE, or INVALID_REQUEST",
                    content = @Content(schema = @Schema(implementation = ChatErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND — the session id, even when an "
                    + "Idempotency-Key replays a different session",
                    content = @Content(schema = @Schema(implementation = ChatErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "IDEMPOTENCY_KEY_REUSED, MESSAGE_IN_PROGRESS, or KNOWLEDGE_BASE_CHANGED",
                    content = @Content(schema = @Schema(implementation = ChatErrorResponse.class))),
            @ApiResponse(responseCode = "502", description = "MODEL_PROVIDER_ERROR — the inference pipeline failed mid-answer",
                    content = @Content(schema = @Schema(implementation = ChatErrorResponse.class)))
    })
    @PostMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<Object> submit(
            @PathVariable UUID sessionId,
            @Valid @RequestBody ChatDtos.SubmitMessageRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Request-ID", required = false) String requestId,
            HttpServletRequest request) {
        UUID tenantId = getTenantId(request);
        UUID userId = getUserId(request);

        // Integration mode: `Accept: application/json` runs the exact same turn
        // pipeline (fingerprint, idempotent replay, scope validation) but waits
        // for the final answer instead of streaming drafts. SSE stays the
        // default for everything else, including `Accept: */*`. No `produces` on
        // the mapping: it would exclude JSON Accepts at handler-mapping time
        // before this branch ever runs.
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        if (accept != null && accept.contains(MediaType.APPLICATION_JSON_VALUE)
                && !accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE)) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(chatService.submitEmployeeMessage(
                            tenantId, userId, sessionId, body.content(), body.metadata(),
                            body.documentIds(), idempotencyKey, requestId,
                            new ChatControlPlaneService.AnswerStreamListener() { }));
        }

        SseEmitter emitter = new SseEmitter((2 * answerDeadlineSeconds + 10) * 1000);
        Context.CancellableContext context = Context.current().withCancellation();
        AtomicBoolean cancelled = new AtomicBoolean();
        // Servlet disconnects are observed on writes, even while the provider is silent.
        Thread heartbeat = Thread.ofVirtual().name("chat-heartbeat-" + sessionId).unstarted(() -> {
            try {
                while (!context.isCancelled()) {
                    emit(emitter, context, SseEmitter.event().comment("keepalive"));
                    Thread.sleep(5000);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (CancellationException exception) {
                if (!cancelled.get()) emitter.complete();
            }
        });
        Thread worker = Thread.ofVirtual().name("chat-answer-" + sessionId).unstarted(() ->
                context.run(() -> {
                    try {
                        var result = chatService.submitEmployeeMessage(
                                tenantId, userId, sessionId, body.content(), body.metadata(),
                                body.documentIds(),
                                idempotencyKey, requestId, new ChatControlPlaneService.AnswerStreamListener() {
                                    @Override
                                    public void onContent(String content) {
                                        send(emitter, context, "content", Map.of("content", content));
                                    }

                                    @Override
                                    public void onReset() {
                                        send(emitter, context, "reset", Map.of());
                                    }
                                });
                        send(emitter, context, "complete", result);
                        emitter.complete();
                    } catch (CancellationException exception) {
                        if (!cancelled.get()) emitter.complete();
                    } catch (RuntimeException exception) {
                        if (!context.isCancelled()) {
                            String code = "MODEL_PROVIDER_ERROR";
                            String message = "The model provider could not complete the request.";
                            if (exception instanceof ChatApiException failure) {
                                code = failure.getCode();
                                message = failure.getMessage();
                            } else if (exception instanceof AiInferenceException failure) {
                                code = failure.getCode();
                                message = failure.getMessage();
                            } else if (exception instanceof UnauthorizedException) {
                                code = "UNAUTHORIZED";
                                message = exception.getMessage();
                            } else if (exception instanceof AccessDeniedException) {
                                code = "FORBIDDEN";
                                message = exception.getMessage();
                            } else if (exception instanceof ResourceNotFoundException) {
                                code = "NOT_FOUND";
                                message = exception.getMessage();
                            }
                            try {
                                send(emitter, context, "error", Map.of("code", code, "message", message));
                                emitter.complete();
                            } catch (CancellationException ignored) {
                                if (!cancelled.get()) emitter.complete();
                            }
                        } else if (!cancelled.get()) {
                            emitter.complete();
                        }
                    } finally {
                        heartbeat.interrupt();
                        activeStreams.remove(Thread.currentThread());
                        context.cancel(null);
                    }
                }));
        Runnable cancel = () -> {
            if (cancelled.compareAndSet(false, true)) {
                context.cancel(new CancellationException("The answer stream was closed."));
                heartbeat.interrupt();
                if (worker != Thread.currentThread()) {
                    worker.interrupt();
                }
            }
        };
        emitter.onTimeout(() -> {
            cancel.run();
            try {
                emitter.send(SseEmitter.event().name("error").data(Map.of(
                        "code", "MODEL_TIMEOUT", "message", "The model took too long to answer."),
                        MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException ignored) {
                // A disconnected client cannot receive the timeout event.
            } finally {
                emitter.complete();
            }
        });
        emitter.onError(exception -> cancel.run());
        emitter.onCompletion(cancel);
        activeStreams.put(worker, context);
        heartbeat.start();
        worker.start();
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .header("Cache-Control", "no-cache, no-transform")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    private static void send(SseEmitter emitter, Context.CancellableContext context,
                             String event, Object data) {
        emit(emitter, context, SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
    }

    private static void emit(SseEmitter emitter, Context.CancellableContext context,
                             SseEmitter.SseEventBuilder event) {
        if (context.isCancelled() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("The answer stream was cancelled.");
        }
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException exception) {
            context.cancel(exception);
            throw new CancellationException("The answer stream was disconnected.");
        }
    }

    @PreDestroy
    void closeStreams() {
        activeStreams.forEach((worker, context) -> {
            context.cancel(new CancellationException("The application is shutting down."));
            worker.interrupt();
        });
    }

    @Operation(summary = "List the messages of a session",
            description = "Returns up to `limit` messages with sequence numbers greater than `after`.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Message history page, oldest first"),
            @ApiResponse(responseCode = "400", description = "INVALID_FILTER — limit or after outside the allowed range"),
            @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND")
    })
    @GetMapping("/sessions/{sessionId}/messages")
    public List<ChatDtos.MessageResponse> history(
            @PathVariable UUID sessionId,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int after,
            HttpServletRequest request) {
        return chatService.history(getTenantId(request), getUserId(request), sessionId, limit, after);
    }

    @Operation(summary = "Close a chat session",
            description = "Marks the session CLOSED; history remains readable until its retention expires.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Session closed"),
            @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND")
    })
    @DeleteMapping("/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void close(@PathVariable UUID sessionId, HttpServletRequest request) {
        chatService.close(getTenantId(request), getUserId(request), sessionId);
    }

    public List<ChatDtos.PlaygroundSessionResponse> playground(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset,
            HttpServletRequest request) {
        return chatService.playground(getTenantId(request), getUserId(request), limit, offset);
    }

    @Operation(summary = "List playground sessions across history",
            description = "Cursor-paged overview of the caller's sessions with search, status, activity-window, and "
                    + "sort filters; the cursor and result window ignore already hidden sessions. "
                    + "`X-Next-Cursor` is absent on the last page.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Session page; X-Next-Cursor header on everything but the last page"),
            @ApiResponse(responseCode = "400", description = "INVALID_FILTER (cursor, status, sort, direction, or activity window)")
    })
    @GetMapping("/playground/sessions")
    public ResponseEntity<List<ChatDtos.PlaygroundSessionResponse>> playgroundResponse(
            @RequestParam(defaultValue = "30") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String cursor,
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(required = false) String status,
            @RequestParam(value = "activity_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate activityFrom,
            @RequestParam(value = "activity_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate activityTo,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            HttpServletRequest request) {
        var result = chatService.playgroundPage(getTenantId(request), getUserId(request), limit,
                offset, cursor, query, status, activityFrom, activityTo, sort, direction);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (result.nextCursor() != null) response.header("X-Next-Cursor", result.nextCursor());
        return response.body(result.sessions());
    }

    @Operation(summary = "Hide a playground session",
            description = "Removes the session from the playground history list without closing it.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Session hidden"),
            @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND")
    })
    @DeleteMapping("/playground/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@PathVariable UUID sessionId, HttpServletRequest request) {
        chatService.hidePlayground(getTenantId(request), getUserId(request), sessionId);
    }

    @Operation(summary = "Execute a proposed app action card",
            description = "App lifecycle actions are organization-owner only; record actions follow the app manifest RBAC. "
                    + "The server re-resolves the caller's effective workspace role and the frozen app manifest.")
    @PostMapping("/actions/execute")
    public ResponseEntity<ChatDtos.AssistantMessageResponse> executeAction(
            @Valid @RequestBody ChatDtos.ExecuteActionRequest body,
            HttpServletRequest request
    ) {
        if (chatActionService == null) {
            throw new ResourceNotFoundException("Chat action execution is unavailable");
        }
        UUID tenantId = getTenantId(request);
        UUID orgId = getOrgId(request);
        UUID actorId = getUserId(request);
        // Owners act with admin authority inside their workspaces; otherwise the
        // effective workspace role (WORKSPACE_ADMIN/MEMBER) is used for manifest RBAC.
        String role = getManifestRole(request);
        var response = chatActionService.executeAction(tenantId, orgId, actorId, role,
                body.messageId(), body.actionId(), getApiKeyScopes(request));
        return ResponseEntity.ok(response);
    }
}
