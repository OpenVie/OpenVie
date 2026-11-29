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

package com.openvie.api.chat.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openvie.api.ai.api.AiInferenceApi;
import com.openvie.api.bizapp.api.BizAppRuntimeApi;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.ActionCapabilities;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.AppActionOffer;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.EntityDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.FieldDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.InstalledAppSummary;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.MarketplaceTemplateSummary;
import com.openvie.api.chat.model.ChatMessage;
import com.openvie.api.chat.service.BizAppSlotAgent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manifest-driven intent router for conversational BizApps (W1.3, W2.1).
 *
 * <p>Every non-blank chat turn is classified by one structured-output LLM call
 * that sees the installed apps' manifests — including the per-action example
 * utterances under {@code conversational.actions}. No business keyword, verb or
 * question pattern lives in this class: adding an app or rephrasing an example
 * in the composer changes routing without a code change. {@link
 * ManifestActionMatcher} replays the same examples deterministically and is the
 * only fallback when the model returns nothing usable.
 *
 * <p>Technical lexical parsing (UUID, ISO date, email, phone) lives in {@link
 * TechnicalValueParser}; this class only assembles cards and replies.
 */
@Component
@Slf4j(topic = "INTENT-ROUTER")
public class BizAppIntentRouter {

    /**
     * Inline structured-output schema handed to the inference service. Mirrors
     * contracts/bizapp/bizapp_intent.schema.json (extended with the record
     * intents and slot fields the runtime contract supports).
     */
    private static final String INTENT_JSON_SCHEMA = """
            {
              "$schema": "https://json-schema.org/draft/2020-12/schema",
              "$id": "https://openvie.local/contracts/bizapp/bizapp_intent.schema.json",
              "type": "object",
              "required": ["intent", "confidence"],
              "properties": {
                "intent": {
                  "type": "string",
                  "enum": ["NONE", "LIST_APPS", "APP_DETAIL", "APP_DATA", "INSTALL", "UNINSTALL",
                    "SUGGEST", "CREATE_APP", "APP_RECORD_CREATE", "APP_RECORD_UPDATE",
                    "APP_RECORD_ARCHIVE", "APP_RECORD_SUBMIT"]
                },
                "appKind": { "type": "string" },
                "entity": { "type": "string" },
                "fields": { "type": "object" },
                "confidence": { "type": "number", "minimum": 0.0, "maximum": 1.0 },
                "reply": { "type": "string" },
                "reason": { "type": "string" }
              }
            }
            """;

    public enum Intent {
        NONE,
        LIST_APPS,
        APP_DETAIL,
        APP_DATA,
        INSTALL,
        UNINSTALL,
        SUGGEST,
        CREATE_APP,
        APP_RECORD_CREATE,
        APP_RECORD_UPDATE,
        APP_RECORD_ARCHIVE,
        APP_RECORD_SUBMIT
    }

    public record RoutingResult(
            Intent intent,
            String appKind,
            String entity,
            BigDecimal confidence,
            String reply,
            String reason,
            AppActionOffer offer,
            Map<String, Object> actionCard
    ) {
        public RoutingResult(Intent intent, String appKind, BigDecimal confidence, String reply, String reason, AppActionOffer offer, Map<String, Object> actionCard) {
            this(intent, appKind, null, confidence, reply, reason, offer, actionCard);
        }

        public static RoutingResult none() {
            return new RoutingResult(Intent.NONE, null, null, BigDecimal.ZERO, null, "Default RAG route", null, null);
        }
    }

    /** Bounds on what one prompt carries, so the local model keeps its context. */
    private static final int PROMPT_MAX_APPS = 20;
    private static final int PROMPT_MAX_ENTITIES_PER_APP = 10;
    private static final int PROMPT_MAX_ACTION_EXAMPLES = 20;
    private static final int PRIOR_MESSAGE_LIMIT = 6;
    private static final int PRIOR_MESSAGE_MAX_CHARS = 400;

    private static final Pattern RECORD_ID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private final BizAppRuntimeApi bizAppRuntimeApi;
    private final AiInferenceApi aiInferenceApi;
    private final ObjectMapper objectMapper;
    private final BizAppSlotAgent slotAgent;

    @Value("${app.bizapps.ai.intent-model:}")
    private String intentModel = "";

    public BizAppIntentRouter(
            @org.springframework.context.annotation.Lazy BizAppRuntimeApi bizAppRuntimeApi,
            AiInferenceApi aiInferenceApi,
            ObjectMapper objectMapper,
            BizAppSlotAgent slotAgent
    ) {
        this.bizAppRuntimeApi = bizAppRuntimeApi;
        this.aiInferenceApi = aiInferenceApi;
        this.objectMapper = objectMapper;
        this.slotAgent = slotAgent;
    }

    @Value("${app.chat.bizapp-actions.enabled:false}")
    private boolean actionsEnabled = false;

    @Value("${app.chat.bizapp-records.enabled:false}")
    private boolean recordActionsEnabled = false;

    @Value("${app.chat.intent-confidence-threshold:0.75}")
    private double confidenceThreshold = 0.75;

    public void setActionsEnabled(boolean actionsEnabled) {
        this.actionsEnabled = actionsEnabled;
    }

    public void setRecordActionsEnabled(boolean recordActionsEnabled) {
        this.recordActionsEnabled = recordActionsEnabled;
    }

    public void setConfidenceThreshold(double confidenceThreshold) {
        this.confidenceThreshold = confidenceThreshold;
    }

    public RoutingResult route(
            UUID tenantId,
            UUID orgId,
            UUID actorId,
            String role,
            String content,
            String locale,
            UUID sessionId
    ) {
        return route(tenantId, orgId, actorId, role, content, locale, sessionId, List.of());
    }

    public RoutingResult route(
            UUID tenantId,
            UUID orgId,
            UUID actorId,
            String role,
            String content,
            String locale,
            UUID sessionId,
            List<ChatMessage> priorMessages
    ) {
        return route(tenantId, orgId, actorId, role, content, locale, sessionId,
                priorMessages, Map.of());
    }

    /**
     * Classifies one turn. There is exactly one model call per non-blank turn;
     * everything else here is card assembly over the manifest the model chose.
     */
    public RoutingResult route(
            UUID tenantId,
            UUID orgId,
            UUID actorId,
            String role,
            String content,
            String locale,
            UUID sessionId,
            List<ChatMessage> priorMessages,
            Map<String, Object> sessionState
    ) {
        if (content == null || content.isBlank()) {
            return RoutingResult.none();
        }
        // RAG-neutrality: zero work and zero latency when app actions are off.
        if (!actionsEnabled && !recordActionsEnabled) {
            return RoutingResult.none();
        }

        List<InstalledAppSummary> installed = bizAppRuntimeApi.listInstalledSummary(tenantId);
        List<MarketplaceTemplateSummary> catalog = bizAppRuntimeApi.listMarketplaceSummary(tenantId);
        Map<String, ActionCapabilities> capabilities = bizAppRuntimeApi.listActionCapabilities(tenantId, role);
        // Apps the caller cannot read stay out of prompts and cards; the raw
        // list is still used for existence checks (install/uninstall).
        List<InstalledAppSummary> visibleInstalled = visibleInstalled(installed, capabilities);
        PendingRecordDetails pending = pendingRecordDetails(sessionState);
        List<ChatMessage> recent = recentMessages(priorMessages);

        JsonNode root = classify(content, visibleInstalled, catalog, role, locale, pending, recent, capabilities);
        ManifestActionMatcher.Match match = ManifestActionMatcher.match(content, visibleInstalled, null);

        Intent intent = intentOf(root);
        BigDecimal confidence = confidenceOf(root);
        if (root == null || confidence.doubleValue() < confidenceThreshold) {
            return fallbackToManifestMatch(match, confidence);
        }

        String appKind = resolveAppKind(root.path("appKind").asText(null), installed, catalog);
        if (appKind == null && match != null) {
            appKind = match.appKind();
        }
        if (appKind == null && pending != null) {
            appKind = knownKind(installed, catalog, pending.appKind());
        }

        String reply = root.path("reply").asText("");
        String reason = root.path("reason").asText("");

        if (intent == Intent.NONE) {
            // The model says "not an app turn" while one of the app's own query
            // examples matches the message. The manifest is the source of truth:
            // a matched query example is a data question, and answering it from
            // the app's projected records beats a generic document answer. The
            // 0.8 containment threshold keeps policy/procedure questions out.
            if (match != null && match.intent() == Intent.APP_DATA) {
                return new RoutingResult(Intent.APP_DATA, match.appKind(), null, confidence, null,
                        "Manifest query example overrode a NONE classification", null, null);
            }
            return RoutingResult.none();
        }

        if (intent == Intent.CREATE_APP) {
            if (!actionsEnabled) {
                return RoutingResult.none();
            }
            return new RoutingResult(intent, null, null, confidence, reply, reason, null,
                    buildDraftActionCard(content, sessionId));
        }

        if (intent == Intent.LIST_APPS || intent == Intent.SUGGEST) {
            Map<String, Object> card = intent == Intent.SUGGEST ? buildSuggestCard() : null;
            return new RoutingResult(intent, appKind, null, confidence, reply, reason, null, card);
        }

        if (intent == Intent.INSTALL || intent == Intent.UNINSTALL) {
            return routeAppLifecycle(intent, appKind, tenantId, orgId, actorId, installed, catalog,
                    locale, confidence, reply, reason, sessionId);
        }

        if (intent == Intent.APP_DATA || intent == Intent.APP_DETAIL) {
            if (appKind == null) {
                return RoutingResult.none();
            }
            InstalledAppSummary app = findInstalled(visibleInstalled, appKind);
            if (app == null) {
                return new RoutingResult(intent, appKind, null, confidence, reply, reason, null, null);
            }
            String entity = entityName(findEntity(root.path("entity").asText(null), app.entityDetails()), app);
            // A turn that matches one of the app's own `query` examples is a data
            // question even when the model said APP_DETAIL: the model cannot tell
            // "why did X take leave" from "what does this app have" when the app
            // declares no query examples, and the manifest is the tie-breaker.
            if (intent == Intent.APP_DETAIL && ManifestActionMatcher.hasQueryMatch(content, app, 0.8)) {
                return new RoutingResult(Intent.APP_DATA, app.kind(), entity, confidence, reply,
                        "Query example overrode a detail intent", null, null);
            }
            return new RoutingResult(intent, app.kind(), entity, confidence, reply, reason, null, null);
        }

        return routeRecordAction(intent, appKind, content, visibleInstalled, capabilities, role,
                priorMessages, locale, sessionId, root, confidence, reply, reason);
    }

    /**
     * The record tail: resolve the entity and the slot values from the model's
     * JSON (falling back to the manifest-driven extractors), then build the
     * action card and return the routing result.
     */
    private RoutingResult routeRecordAction(
            Intent intent,
            String appKind,
            String content,
            List<InstalledAppSummary> visibleInstalled,
            Map<String, ActionCapabilities> capabilities,
            String role,
            List<ChatMessage> priorMessages,
            String locale,
            UUID sessionId,
            JsonNode root,
            BigDecimal confidence,
            String reply,
            String reason
    ) {
        if (appKind == null) {
            return RoutingResult.none();
        }
        if (!recordActionsEnabled) {
            return RoutingResult.none();
        }
        InstalledAppSummary app = findInstalled(visibleInstalled, appKind);
        if (app == null) {
            return RoutingResult.none();
        }

        // A question about records — aggregate, "who", "why", a turn ending in
        // "?" — reads the projected documents. A record card would demand a
        // record id the user never mentioned.
        if (ManifestActionMatcher.isQuestion(content) || ManifestActionMatcher.hasQueryMatch(content, app, 0.8)) {
            return new RoutingResult(Intent.APP_DATA, app.kind(), null, confidence, reply,
                    "Question matched a query example, not a record action", null, null);
        }

        if (!capabilityAllows(capabilities, app.kind(), intent)) {
            return capabilityDenied(intent, app.kind(), role, locale);
        }

        if (app.entityDetails().isEmpty()) {
            return RoutingResult.none();
        }
        EntityDetail targetEntity = findEntity(root.path("entity").asText(null), app.entityDetails());
        if (targetEntity == null) {
            targetEntity = entityMentioned(content, app.entityDetails());
        }
        if (targetEntity == null && app.entityDetails().size() == 1) {
            targetEntity = app.entityDetails().get(0);
        }
        if (targetEntity == null) {
            return RoutingResult.none();
        }

        Map<String, Object> fields = fieldsFromModel(root.path("fields"), targetEntity);
        if (fields.isEmpty()) {
            fields = resolveRecordFields(priorMessages, content, targetEntity, app.name(), locale);
        }

        if (fields.isEmpty() && intent == Intent.APP_RECORD_CREATE) {
            String appName = localizedAppName(app, locale);
            String prompt = isVietnamese(locale)
                    ? "Tôi có thể giúp bạn tạo một mục mới trong " + appName
                            + ". Vui lòng cho tôi biết thông tin chi tiết để tôi chuẩn bị nhé!\n\n"
                            + buildFieldInfoReply(app, targetEntity, locale)
                    : "I can help you create a new entry in " + appName
                            + ". Please provide the details so I can prepare it!\n\n"
                            + buildFieldInfoReply(app, targetEntity, locale);
            return new RoutingResult(intent, app.kind(), targetEntity.name(), confidence, prompt,
                    "Awaiting record details", null, null);
        }

        List<Map<String, String>> invalidList = intent == Intent.APP_RECORD_CREATE
                ? validateRequiredFields(fields, targetEntity.fields())
                : List.of();
        String status = invalidList.isEmpty() ? "PROPOSED" : "INVALID";
        String payloadHash = invalidList.isEmpty() ? computePayloadHash(fields) : null;

        UUID recordId = null;
        if (intent != Intent.APP_RECORD_CREATE) {
            recordId = resolveRecordId(content, priorMessages, app.kind(), targetEntity.name());
            if (recordId == null) {
                return missingRecordResult(intent, app.kind(), targetEntity.name(), locale);
            }
            if (intent == Intent.APP_RECORD_UPDATE && fields.isEmpty()) {
                return askWhatToChangeResult(intent, app.kind(), targetEntity.name(), locale);
            }
        }

        if (!invalidList.isEmpty()) {
            reply = buildMissingFieldsPrompt(invalidList, fields, targetEntity, locale, app.name());
            reason = "Prompt for remaining required fields";
        }

        String cardKind = switch (intent) {
            case APP_RECORD_UPDATE -> "bizapp.record.update";
            case APP_RECORD_ARCHIVE -> "bizapp.record.archive";
            case APP_RECORD_SUBMIT -> "bizapp.record.submit";
            default -> "bizapp.record.create";
        };

        Map<String, Object> actionCard = buildRecordActionCard(
                cardKind,
                app.kind(),
                app.name(),
                targetEntity.name(),
                targetEntity.label() != null ? targetEntity.label() : targetEntity.name(),
                recordId,
                fields,
                buildFieldLabels(targetEntity.fields()),
                status,
                invalidList,
                sessionId,
                payloadHash,
                role
        );
        return new RoutingResult(intent, app.kind(), targetEntity.name(), confidence, reply, reason, null, actionCard);
    }

    private RoutingResult routeAppLifecycle(
            Intent intent,
            String appKind,
            UUID tenantId,
            UUID orgId,
            UUID actorId,
            List<InstalledAppSummary> installed,
            List<MarketplaceTemplateSummary> catalog,
            String locale,
            BigDecimal confidence,
            String reply,
            String reason,
            UUID sessionId
    ) {
        if (appKind == null) {
            return RoutingResult.none();
        }
        if (intent == Intent.INSTALL) {
            boolean alreadyActive = installed.stream().anyMatch(i -> i.kind().equalsIgnoreCase(appKind));
            if (alreadyActive) {
                return RoutingResult.none();
            }
            AppActionOffer offer = bizAppRuntimeApi.offerInstall(tenantId, orgId, appKind, actorId);
            Map<String, List<String>> actions = catalog.stream()
                    .filter(template -> template.kind().equalsIgnoreCase(appKind))
                    .map(MarketplaceTemplateSummary::actions)
                    .findFirst()
                    .orElse(Map.of());
            return new RoutingResult(intent, appKind, null, confidence, reply, reason, offer,
                    buildActionCard(offer, "PROPOSED", sessionId, actions));
        }
        boolean isActive = installed.stream().anyMatch(i -> i.kind().equalsIgnoreCase(appKind));
        if (!isActive) {
            return RoutingResult.none();
        }
        AppActionOffer offer = bizAppRuntimeApi.offerUninstall(tenantId, appKind, actorId);
        return new RoutingResult(intent, appKind, null, confidence, reply, reason, offer,
                buildActionCard(offer, "PROPOSED", sessionId));
    }

    /**
     * The model returned nothing usable. Only {@code APP_DATA}/{@code
     * APP_DETAIL} can be answered from the manifest examples alone: a record
     * card needs an entity, slots and RBAC the model resolves, and a wrong
     * create/update card is worse than the RAG answer.
     */
    private static RoutingResult fallbackToManifestMatch(
            ManifestActionMatcher.Match match, BigDecimal confidence) {
        if (match == null) {
            return RoutingResult.none();
        }
        if (match.intent() != Intent.APP_DATA && match.intent() != Intent.APP_DETAIL) {
            return RoutingResult.none();
        }
        return new RoutingResult(match.intent(), match.appKind(), null, confidence, null,
                "Manifest action example match: " + match.actionKey(), null, null);
    }

    private JsonNode classify(
            String content,
            List<InstalledAppSummary> visibleInstalled,
            List<MarketplaceTemplateSummary> catalog,
            String role,
            String locale,
            PendingRecordDetails pending,
            List<ChatMessage> recent,
            Map<String, ActionCapabilities> capabilities
    ) {
        String systemPrompt = buildIntentPrompt(visibleInstalled, catalog, role, locale, pending,
                recent, capabilities);
        try {
            var structuredResponse = aiInferenceApi.completeJson(new AiInferenceApi.StructuredJsonRequest(
                    "User statement: " + content,
                    systemPrompt,
                    INTENT_JSON_SCHEMA,
                    intentModel(),
                    0.1f,
                    512
            ));
            String json = structuredResponse == null ? null : structuredResponse.jsonOutput();
            return parseIntentJson(json);
        } catch (Exception ex) {
            log.warn("Intent classification failed: {}", ex.getMessage());
            return null;
        }
    }

    private JsonNode parseIntentJson(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return node != null && node.isObject() ? node : null;
        } catch (Exception ex) {
            log.warn("Intent JSON was not parseable: {}", ex.getMessage());
            return null;
        }
    }

    private static Intent intentOf(JsonNode root) {
        if (root == null) {
            return Intent.NONE;
        }
        String raw = root.path("intent").asText("NONE").trim().toUpperCase(Locale.ROOT);
        try {
            return Intent.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            return Intent.NONE;
        }
    }

    private static BigDecimal confidenceOf(JsonNode root) {
        if (root == null) {
            return BigDecimal.ZERO;
        }
        double value = root.path("confidence").asDouble(0.0);
        return BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, value)))
                .setScale(3, java.math.RoundingMode.HALF_UP);
    }

    private static List<ChatMessage> recentMessages(List<ChatMessage> priorMessages) {
        if (priorMessages == null || priorMessages.isEmpty()) {
            return List.of();
        }
        int from = Math.max(0, priorMessages.size() - PRIOR_MESSAGE_LIMIT);
        return priorMessages.subList(from, priorMessages.size());
    }

    /** Apps the caller's role may read; null capabilities keep the legacy unfiltered view. */
    private static List<InstalledAppSummary> visibleInstalled(
            List<InstalledAppSummary> installed,
            Map<String, ActionCapabilities> capabilities
    ) {
        if (capabilities == null || installed == null) {
            return installed;
        }
        return installed.stream()
                .filter(app -> {
                    ActionCapabilities caps = capabilities.get(app.kind());
                    return caps == null || caps.read();
                })
                .toList();
    }

    private static InstalledAppSummary findInstalled(List<InstalledAppSummary> apps, String kind) {
        if (apps == null || kind == null) {
            return null;
        }
        return apps.stream()
                .filter(app -> app.kind() != null && app.kind().equalsIgnoreCase(kind))
                .findFirst()
                .orElse(null);
    }

    /** Case-insensitive match against the installed + catalog kinds. */
    private static String knownKind(
            List<InstalledAppSummary> installed,
            List<MarketplaceTemplateSummary> catalog,
            String candidate
    ) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        String wanted = candidate.trim();
        if (installed != null) {
            for (InstalledAppSummary app : installed) {
                if (app.kind() != null && app.kind().equalsIgnoreCase(wanted)) {
                    return app.kind();
                }
            }
        }
        if (catalog != null) {
            for (MarketplaceTemplateSummary template : catalog) {
                if (template.kind() != null && template.kind().equalsIgnoreCase(wanted)) {
                    return template.kind();
                }
            }
        }
        return null;
    }

    private static String resolveAppKind(
            String candidate,
            List<InstalledAppSummary> installed,
            List<MarketplaceTemplateSummary> catalog
    ) {
        return knownKind(installed, catalog, candidate);
    }

    private static String entityName(EntityDetail entity, InstalledAppSummary app) {
        if (entity != null) {
            return entity.name();
        }
        return app != null && app.entityDetails().size() == 1 ? app.entityDetails().get(0).name() : null;
    }

    /** True when the caller's role may execute this record intent; unknown apps stay allowed. */
    private static boolean capabilityAllows(
            Map<String, ActionCapabilities> capabilities,
            String appKind,
            Intent intent
    ) {
        if (capabilities == null || appKind == null) {
            return true;
        }
        ActionCapabilities caps = capabilities.get(appKind);
        if (caps == null) {
            return true;
        }
        return switch (intent) {
            case APP_RECORD_CREATE -> caps.create();
            case APP_RECORD_UPDATE -> caps.update();
            case APP_RECORD_ARCHIVE -> caps.archive();
            case APP_RECORD_SUBMIT -> caps.submit();
            default -> true;
        };
    }

    private static RoutingResult capabilityDenied(Intent intent, String appKind, String role, String locale) {
        String reply = isVietnamese(locale)
                ? "Vai trò của bạn không được phép thực hiện hành động này trong ứng dụng này."
                : "Your role is not allowed to perform this action in this app.";
        return new RoutingResult(intent, appKind, null, BigDecimal.ONE, reply,
                "Manifest capability denied for role " + role, null, null);
    }

    private static RoutingResult missingRecordResult(Intent intent, String appKind, String entity, String locale) {
        String reply = isVietnamese(locale)
                ? "Mình cần biết bản ghi cụ thể. Hãy mở ứng dụng và chọn bản ghi, hoặc cho mình biết bản ghi vừa tạo."
                : "I need the specific record. Open the app and choose it, or tell me which record you just created.";
        return new RoutingResult(intent, appKind, entity, BigDecimal.ONE, reply,
                "No record id in this conversation", null, null);
    }

    private static RoutingResult askWhatToChangeResult(Intent intent, String appKind, String entity, String locale) {
        String reply = isVietnamese(locale)
                ? "Bạn muốn cập nhật trường nào của bản ghi này?"
                : "Which field of this record would you like to update?";
        return new RoutingResult(intent, appKind, entity, BigDecimal.ONE, reply,
                "No fields to update were provided", null, null);
    }

    private static boolean isVietnamese(String locale) {
        return locale != null && locale.toLowerCase(Locale.ROOT).startsWith("vi");
    }

    /**
     * Resolves the record a chat action targets: an explicit UUID in the
     * current message wins, otherwise the most recent matching record action
     * card in the conversation (its executed result or its proposal).
     */
    static UUID resolveRecordId(
            String content,
            List<ChatMessage> priorMessages,
            String appKind,
            String entity
    ) {
        if (content != null) {
            Matcher explicit = RECORD_ID_PATTERN.matcher(content);
            if (explicit.find()) {
                UUID parsed = asUuid(explicit.group());
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        if (priorMessages == null || priorMessages.isEmpty()) {
            return null;
        }
        for (int i = priorMessages.size() - 1; i >= 0; i--) {
            ChatMessage message = priorMessages.get(i);
            if (message == null || message.getAction() == null
                    || !"assistant".equalsIgnoreCase(message.getRole())) {
                continue;
            }
            Map<String, Object> action = message.getAction();
            Object kind = action.get("kind");
            if (!(kind instanceof String actionKind) || !actionKind.startsWith("bizapp.record.")) {
                continue;
            }
            if (appKind != null && action.get("appKind") instanceof String cardKind
                    && !appKind.equalsIgnoreCase(cardKind)) {
                continue;
            }
            if (entity != null && action.get("entity") instanceof String cardEntity
                    && !entity.equalsIgnoreCase(cardEntity)) {
                continue;
            }
            UUID fromCard = asUuid(action.get("recordId"));
            if (fromCard == null && action.get("result") instanceof Map<?, ?> result) {
                fromCard = asUuid(result.get("recordId"));
            }
            if (fromCard != null) {
                return fromCard;
            }
        }
        return null;
    }

    private static UUID asUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return UUID.fromString(text.trim());
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * Slot values the model already returned, whitelisted and normalized
     * against the manifest. Unknown keys, blank values and invalid enums are
     * dropped, so the card can never carry a field the app does not declare.
     */
    private Map<String, Object> fieldsFromModel(JsonNode fieldsNode, EntityDetail targetEntity) {
        if (fieldsNode == null || !fieldsNode.isObject()) {
            return Map.of();
        }
        Map<String, Object> raw = new LinkedHashMap<>();
        for (var it = fieldsNode.fields(); it.hasNext(); ) {
            var entry = it.next();
            JsonNode value = entry.getValue();
            if (value == null || value.isNull() || value.isMissingNode()) {
                continue;
            }
            raw.put(entry.getKey(), value.isNumber() ? value.decimalValue()
                    : value.isBoolean() ? value.booleanValue()
                    : value.asText());
        }
        return raw.isEmpty() ? Map.of() : slotAgent.normalize(raw, targetEntity);
    }

    /**
     * Slot resolution for record actions: the manifest-driven slot agent first
     * (it reads the whole conversation), then the technical lexical parser for
     * ISO dates, emails, phones and UUIDs it missed. No natural-language name,
     * date, boolean or notes rules exist here any more.
     */
    private Map<String, Object> resolveRecordFields(
            List<ChatMessage> priorMessages,
            String content,
            EntityDetail targetEntity,
            String appName,
            String locale
    ) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (slotAgent != null && slotAgent.llmEnabled()) {
            Map<String, Object> slots = slotAgent.extractSlots(targetEntity, appName, locale, priorMessages, content);
            if (!slots.isEmpty()) {
                fields.putAll(slots);
            }
        }
        TechnicalValueParser.extract(content, List.of(targetEntity), targetEntity.name())
                .forEach(fields::putIfAbsent);
        return fields;
    }

    public static String removeDiacritics(String text) {
        if (text == null) {
            return "";
        }
        String nfd = Normalizer.normalize(text, Normalizer.Form.NFD);
        String withoutMarks = nfd.replaceAll("\\p{M}", "");
        return withoutMarks.replace('đ', 'd').replace('Đ', 'D');
    }

    private static String localizedAppName(InstalledAppSummary app, String locale) {
        if (app == null) {
            return "";
        }
        if (isVietnamese(locale) && app.nameVi() != null && !app.nameVi().isBlank()) {
            return app.nameVi();
        }
        if (app.name() != null && !app.name().isBlank()) {
            return app.name();
        }
        return app.kind();
    }

    /**
     * Lists the entity's declared fields for a "what should I provide?" follow-up.
     * The reply is built from the live manifest; it never falls through to RAG.
     */
    private static String buildFieldInfoReply(InstalledAppSummary app, EntityDetail entity, String locale) {
        boolean vietnamese = isVietnamese(locale);
        String appName = localizedAppName(app, locale);
        List<FieldDetail> fields = entity == null || entity.fields() == null ? List.of() : entity.fields();
        if (fields.isEmpty()) {
            return vietnamese
                    ? "Ứng dụng " + appName + " chưa khai báo trường dữ liệu nào."
                    : "App " + appName + " declares no data fields yet.";
        }
        List<FieldDetail> required = fields.stream().filter(f -> f != null && f.required()).toList();
        List<FieldDetail> optional = fields.stream().filter(f -> f != null && !f.required()).toList();
        StringBuilder sb = new StringBuilder();
        if (vietnamese) {
            sb.append("Để tạo một mục mới trong ").append(appName).append(", bạn cần cung cấp:\n");
            appendFieldLines(sb, required.isEmpty() ? fields : required);
            if (!required.isEmpty() && !optional.isEmpty()) {
                sb.append("\nTùy chọn:\n");
                appendFieldLines(sb, optional);
            }
            sb.append("\nBạn có thể gửi tất cả trong một tin nhắn.");
        } else {
            sb.append("To create a new entry in ").append(appName).append(", provide:\n");
            appendFieldLines(sb, required.isEmpty() ? fields : required);
            if (!required.isEmpty() && !optional.isEmpty()) {
                sb.append("\nOptional:\n");
                appendFieldLines(sb, optional);
            }
            sb.append("\nYou can send everything in one message.");
        }
        return sb.toString();
    }

    private static void appendFieldLines(StringBuilder sb, List<FieldDetail> fields) {
        for (FieldDetail field : fields) {
            if (field == null) continue;
            String label = field.label() != null && !field.label().isBlank() ? field.label() : field.name();
            sb.append("- ").append(label);
            if (field.options() != null && !field.options().isEmpty()
                    && !(field.options().size() == 1 && "default".equalsIgnoreCase(field.options().get(0)))) {
                sb.append(" (").append(String.join(", ", field.options())).append(")");
            }
            sb.append("\n");
        }
    }

    private static Map<String, Object> buildDraftActionCard(String content, UUID sessionId) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("type", "bizapp_action");
        card.put("actionId", UUID.randomUUID().toString());
        card.put("kind", "bizapp.draft");
        card.put("appName", "Ứng dụng mới");
        card.put("status", "PROPOSED");
        card.put("requiresRole", "ORG_OWNER");
        Map<String, Object> payload = new LinkedHashMap<>();
        if (sessionId != null) {
            payload.put("sessionId", sessionId.toString());
        }
        payload.put("hint", content);
        card.put("payload", payload);
        return card;
    }

    private static Map<String, Object> buildSuggestCard() {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("type", "bizapp_action");
        card.put("actionId", UUID.randomUUID().toString());
        card.put("kind", "bizapp.suggest");
        card.put("status", "PROPOSED");
        card.put("requiresRole", "MEMBER");
        return card;
    }

    private record PendingRecordDetails(String appKind, String entity) {}

    private static PendingRecordDetails pendingRecordDetails(Map<String, Object> sessionState) {
        if (sessionState == null || !(sessionState.get("bizappPending") instanceof Map<?, ?> pending)) {
            return null;
        }
        Object kind = pending.get("appKind");
        if (kind == null || String.valueOf(kind).isBlank()) {
            return null;
        }
        Object entity = pending.get("entity");
        return new PendingRecordDetails(
                String.valueOf(kind),
                entity == null || String.valueOf(entity).isBlank() ? null : String.valueOf(entity)
        );
    }

    private static EntityDetail findEntity(String nameOrLabel, List<EntityDetail> entities) {
        if (nameOrLabel == null || nameOrLabel.isBlank() || entities == null) {
            return null;
        }
        String normalized = removeDiacritics(nameOrLabel.trim().toLowerCase(Locale.ROOT));
        for (EntityDetail entity : entities) {
            if (entity == null) continue;
            if (entity.name() != null
                    && removeDiacritics(entity.name().trim().toLowerCase(Locale.ROOT)).equals(normalized)) {
                return entity;
            }
            if (entity.label() != null
                    && removeDiacritics(entity.label().trim().toLowerCase(Locale.ROOT)).equals(normalized)) {
                return entity;
            }
        }
        return null;
    }

    /**
     * The entity the turn names, matched against its manifest name and label.
     * Ambiguous turns stay unresolved on purpose: picking the first entity of a
     * multi-entity app would build a card against the wrong contract.
     */
    private static EntityDetail entityMentioned(String content, List<EntityDetail> entities) {
        if (content == null || content.isBlank() || entities == null) {
            return null;
        }
        String lower = content.toLowerCase(Locale.ROOT);
        String folded = removeDiacritics(lower);
        for (EntityDetail entity : entities) {
            if (entity == null) continue;
            if (entity.name() != null
                    && containsPhrase(lower, folded, entity.name())) {
                return entity;
            }
            if (entity.label() != null && !entity.label().isBlank()
                    && containsPhrase(lower, folded, entity.label())) {
                return entity;
            }
        }
        return null;
    }

    private static boolean containsPhrase(String lower, String folded, String phrase) {
        String candidate = phrase.trim().toLowerCase(Locale.ROOT);
        if (candidate.isEmpty()) {
            return false;
        }
        return lower.contains(candidate)
                || folded.contains(removeDiacritics(candidate));
    }

    public static EntityDetail resolveEntity(String text, List<EntityDetail> entities) {
        if (entities == null || entities.isEmpty()) return null;
        if (entities.size() == 1) return entities.get(0);
        if (text == null || text.isBlank()) return entities.get(0);
        String lower = text.toLowerCase(Locale.ROOT);
        String norm = removeDiacritics(lower);
        for (EntityDetail e : entities) {
            if (lower.contains(e.name().toLowerCase(Locale.ROOT))) return e;
            if (e.label() != null) {
                if (lower.contains(e.label().toLowerCase(Locale.ROOT))) return e;
                if (norm.contains(removeDiacritics(e.label().toLowerCase(Locale.ROOT)))) return e;
            }
        }
        return entities.get(0);
    }

    private String intentModel() {
        return intentModel == null || intentModel.isBlank() ? null : intentModel.trim();
    }

    // ------------------------------------------------------------------
    // Prompt: the manifest is the only source of app and action wording.
    // ------------------------------------------------------------------
    String buildIntentPrompt(
            List<InstalledAppSummary> installed,
            List<MarketplaceTemplateSummary> catalog,
            String role,
            String locale,
            PendingRecordDetails pending,
            List<ChatMessage> recent,
            Map<String, ActionCapabilities> capabilities
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("Bạn là bộ phân loại ý định cho OpenVie. Chỉ trả JSON theo schema.\n\n");

        sb.append("Ứng dụng đã cài đặt (chọn appKind đúng nguyên văn):\n");
        if (installed == null || installed.isEmpty()) {
            sb.append("- (none)\n");
        } else {
            int count = 0;
            for (InstalledAppSummary app : installed) {
                if (app == null || app.kind() == null || app.kind().isBlank()) continue;
                if (count++ >= PROMPT_MAX_APPS) break;
                appendInstalledApp(sb, app);
            }
        }

        sb.append("\nDanh mục ứng dụng có thể cài (chưa cài trong không gian làm việc này):\n");
        if (catalog == null || catalog.isEmpty()) {
            sb.append("- (none)\n");
        } else {
            int count = 0;
            for (MarketplaceTemplateSummary template : catalog) {
                if (template == null || template.kind() == null || template.kind().isBlank()) continue;
                if (count++ >= PROMPT_MAX_APPS) break;
                appendCatalogApp(sb, template);
            }
        }

        sb.append("\nVai trò người dùng: ").append(role != null ? role : "MEMBER").append("\n");
        sb.append("Locale: ").append(locale != null ? locale : "vi").append("\n");
        sb.append("Hôm nay là: ").append(java.time.LocalDate.now()).append("\n");
        appendAllowedActions(sb, installed, role, capabilities);

        if (pending != null) {
            sb.append("\nNgữ cảnh đang chờ nhập liệu: appKind=").append(pending.appKind());
            if (pending.entity() != null) {
                sb.append(", entity=").append(pending.entity());
            }
            sb.append("\n");
        }

        if (recent != null && !recent.isEmpty()) {
            sb.append("\nTin nhắn gần đây:\n");
            for (ChatMessage message : recent) {
                if (message == null || message.getContent() == null || message.getContent().isBlank()) {
                    continue;
                }
                String text = message.getContent().strip();
                if (text.length() > PRIOR_MESSAGE_MAX_CHARS) {
                    text = text.substring(0, PRIOR_MESSAGE_MAX_CHARS);
                }
                sb.append(message.getRole() != null ? message.getRole() : "user").append(": ")
                        .append(text).append("\n");
            }
        }

        sb.append("""

                Quy tắc:
                - APP_DATA cho câu hỏi, bộ lọc, đếm, tổng hợp, lý do, "ai", "có những ai", và mọi tin nhắn kết thúc bằng "?" hoặc "？". Không trả về hành động bản ghi cho một câu hỏi.
                - APP_RECORD_CREATE/UPDATE/ARCHIVE/SUBMIT chỉ khi người dùng ra lệnh tạo, sửa, hủy hoặc gửi duyệt bằng lời mệnh lệnh.
                - APP_DETAIL chỉ khi người dùng hỏi ứng dụng có những trường hoặc tính năng gì; không dùng APP_DETAIL cho câu hỏi về bản ghi, con người, lý do, thời gian hay số lượng.
                - NONE cho câu hỏi quy trình/hướng dẫn, hỏi đáp tài liệu/chính sách, chào hỏi xã giao, và mọi yêu cầu không khớp ứng dụng hay ví dụ hành động nào.
                - Dùng chính các chuỗi ví dụ trong actions: chọn ứng dụng có examples/triggers khớp nhất với câu người dùng. Không bịa ứng dụng, appKind hay hành động.
                - Nếu người dùng muốn xây một ứng dụng mới, trả về CREATE_APP. Nếu muốn cài một ứng dụng trong danh mục, trả về INSTALL kèm kind của ứng dụng đó.
                - appKind phải là một kind ở trên; entity phải là một entity của ứng dụng đó.
                - fields chỉ chứa giá trị người dùng đã nói rõ, khóa là tên trường trong manifest; ngày giờ trả về ISO yyyy-MM-dd hoặc yyyy-MM-ddTHH:mm.

                Output JSON schema:
                """);
        sb.append(INTENT_JSON_SCHEMA);
        return sb.toString();
    }

    private void appendInstalledApp(StringBuilder sb, InstalledAppSummary app) {
        sb.append("- kind=").append(app.kind());
        sb.append(" | names=").append(app.name() != null && !app.name().isBlank() ? app.name() : app.kind());
        if (app.nameVi() != null && !app.nameVi().isBlank() && !app.nameVi().equalsIgnoreCase(app.name())) {
            sb.append(" / ").append(app.nameVi());
        }
        sb.append(" | description=").append(app.description() != null ? app.description() : "");
        sb.append(" | triggers=").append(app.triggers());
        sb.append(" | entities=").append(entityNames(app.entityDetails()));
        sb.append(" | actions=").append(actionExamples(app.actions()));
        sb.append("\n");
    }

    private void appendCatalogApp(StringBuilder sb, MarketplaceTemplateSummary template) {
        sb.append("- kind=").append(template.kind());
        sb.append(" | names=").append(template.name() != null && !template.name().isBlank()
                ? template.name() : template.kind());
        sb.append(" | description=").append(template.description() != null ? template.description() : "");
        sb.append(" | triggers=").append(template.triggers());
        List<String> actionKeys = template.actions() == null
                ? List.of()
                : ManifestActionMatcher.ACTION_KEYS.stream().filter(template.actions()::containsKey).toList();
        sb.append(" | actions=").append(actionKeys);
        sb.append("\n");
    }

    private static List<String> entityNames(List<EntityDetail> entities) {
        if (entities == null || entities.isEmpty()) {
            return List.of();
        }
        return entities.stream()
                .filter(entity -> entity != null && entity.name() != null && !entity.name().isBlank())
                .limit(PROMPT_MAX_ENTITIES_PER_APP)
                .map(EntityDetail::name)
                .toList();
    }

    private static Map<String, List<String>> actionExamples(Map<String, List<String>> actions) {
        if (actions == null || actions.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> bounded = new LinkedHashMap<>();
        for (String actionKey : ManifestActionMatcher.ACTION_KEYS) {
            List<String> examples = actions.get(actionKey);
            if (examples == null || examples.isEmpty()) {
                continue;
            }
            bounded.put(actionKey, examples.stream().limit(PROMPT_MAX_ACTION_EXAMPLES).toList());
        }
        return bounded;
    }

    /**
     * Per-app action menu for the caller's role. The model must only propose
     * actions listed here; asking for anything else is a role restriction, not
     * a missing feature.
     */
    private void appendAllowedActions(
            StringBuilder sb,
            List<InstalledAppSummary> installed,
            String role,
            Map<String, ActionCapabilities> capabilities
    ) {
        if (capabilities == null || installed == null || installed.isEmpty()) {
            return;
        }
        sb.append("Role permissions:\n");
        for (InstalledAppSummary app : installed) {
            ActionCapabilities caps = capabilities.get(app.kind());
            List<String> allowed = new ArrayList<>();
            if (caps != null) {
                if (caps.create()) allowed.add("create");
                if (caps.read()) allowed.add("read");
                if (caps.update()) allowed.add("update");
                if (caps.archive()) allowed.add("archive");
                if (caps.submit()) allowed.add("submit");
                if (caps.approve()) allowed.add("approve");
            }
            sb.append("- ").append(app.kind()).append(" — Allowed actions for caller ")
                    .append(role != null ? role : "MEMBER").append(": ")
                    .append(allowed.isEmpty() ? "none" : String.join(", ", allowed)).append("\n");
        }
        sb.append("- Never propose an action that is not listed for that app. If the user asks for one, explain that their role is not allowed to do it in this app.\n");
    }

    public static List<Map<String, String>> validateRequiredFields(
            Map<String, Object> fields,
            List<FieldDetail> declaredFields
    ) {
        List<Map<String, String>> invalid = new ArrayList<>();
        if (declaredFields == null) return invalid;
        for (FieldDetail f : declaredFields) {
            Object val = fields != null ? fields.get(f.name()) : null;
            if (f.required()) {
                if (val == null || String.valueOf(val).isBlank()) {
                    String optHelp = (f.options() != null && !f.options().isEmpty())
                            ? " (chọn: " + String.join(", ", f.options()) + ")"
                            : "";
                    invalid.add(Map.of(
                            "field", f.name(),
                            "code", "REQUIRED",
                            "message", "Trường " + (f.label() != null ? f.label() : f.name()) + optHelp + " là bắt buộc"
                    ));
                    continue;
                }
            }
            // If enum value is present, verify it matches allowed options
            if (val != null && f.options() != null && !f.options().isEmpty()) {
                String strVal = String.valueOf(val).trim();
                boolean matches = f.options().stream().anyMatch(opt -> opt.equalsIgnoreCase(strVal));
                if (!matches) {
                    invalid.add(Map.of(
                            "field", f.name(),
                            "code", "INVALID_ENUM",
                            "message", "Giá trị '" + strVal + "' không có trong danh mục của trường "
                                    + (f.label() != null ? f.label() : f.name()) + ". Vui lòng chọn một trong các mục: "
                                    + String.join(", ", f.options())
                    ));
                }
            }
        }
        return invalid;
    }

    public static String mapEnumOption(String input, FieldDetail field) {
        if (input == null || field == null || field.options() == null || field.options().isEmpty()) return null;
        String candidate = input.trim();
        for (String opt : field.options()) {
            if (opt.equalsIgnoreCase(candidate)) {
                return opt;
            }
        }
        String candidateNorm = removeDiacritics(candidate.toLowerCase(Locale.ROOT));
        for (String opt : field.options()) {
            String optNorm = removeDiacritics(opt.toLowerCase(Locale.ROOT));
            if (optNorm.equals(candidateNorm) || candidateNorm.contains(optNorm) || optNorm.contains(candidateNorm)) {
                return opt;
            }
        }
        // Manifest-driven option aliases (from field's optionLabels)
        if (field.optionAliases() != null && !field.optionAliases().isEmpty()) {
            for (Map.Entry<String, List<String>> entry : field.optionAliases().entrySet()) {
                String optKey = entry.getKey();
                List<String> aliases = entry.getValue();
                if (aliases != null) {
                    for (String alias : aliases) {
                        String aliasNorm = removeDiacritics(alias.toLowerCase(Locale.ROOT));
                        if (aliasNorm.equals(candidateNorm) || candidateNorm.contains(aliasNorm)) {
                            return optKey;
                        }
                    }
                }
            }
        }
        return null;
    }

    public static String mapEnumOption(String input, List<String> options) {
        if (input == null || options == null || options.isEmpty()) return null;
        String candidate = input.trim();
        for (String opt : options) {
            if (opt.equalsIgnoreCase(candidate)) {
                return opt;
            }
        }
        String candidateNorm = removeDiacritics(candidate.toLowerCase(Locale.ROOT));
        for (String opt : options) {
            String optNorm = removeDiacritics(opt.toLowerCase(Locale.ROOT));
            if (optNorm.equals(candidateNorm) || candidateNorm.contains(optNorm) || optNorm.contains(candidateNorm)) {
                return opt;
            }
        }
        return null;
    }

    public static Map<String, String> buildFieldLabels(List<FieldDetail> declaredFields) {
        Map<String, String> labels = new LinkedHashMap<>();
        if (declaredFields != null) {
            for (FieldDetail f : declaredFields) {
                labels.put(f.name(), f.label() != null ? f.label() : f.name());
            }
        }
        return labels;
    }

    public static String computePayloadHash(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) return "sha256:empty";
        try {
            var sorted = new java.util.TreeMap<>(payload);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Object> entry : sorted.entrySet()) {
                sb.append(entry.getKey()).append("=").append(String.valueOf(entry.getValue())).append(";");
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder("sha256:");
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            return "sha256:" + payload.hashCode();
        }
    }

    public static Map<String, Object> buildRecordActionCard(
            String kind,
            String appKind,
            String appName,
            String entity,
            String entityLabel,
            UUID recordId,
            Map<String, Object> fields,
            Map<String, String> fieldLabels,
            String status,
            List<Map<String, String>> invalidList,
            UUID sessionId,
            String payloadHash,
            String requiresRole
    ) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("type", "bizapp_action");
        card.put("actionId", UUID.randomUUID().toString());
        card.put("kind", kind);
        card.put("status", status);
        card.put("appKind", appKind);
        card.put("appName", appName);
        card.put("entity", entity);
        card.put("entityLabel", entityLabel);
        if (recordId != null) {
            card.put("recordId", recordId.toString());
        }
        card.put("fields", fields != null ? fields : Map.of());
        card.put("fieldLabels", fieldLabels != null ? fieldLabels : Map.of());
        if (invalidList != null && !invalidList.isEmpty()) {
            card.put("invalid", invalidList);
        }
        if (payloadHash != null) {
            card.put("payloadHash", payloadHash);
        }
        card.put("requiresRole", requiresRole == null || requiresRole.isBlank() ? "MEMBER" : requiresRole);
        card.put("executedBy", null);
        card.put("executedAt", null);
        card.put("result", null);
        Map<String, Object> payload = new LinkedHashMap<>();
        if (sessionId != null) {
            payload.put("sessionId", sessionId.toString());
        }
        card.put("payload", payload);
        return card;
    }

    private Map<String, Object> buildActionCard(AppActionOffer offer, String status, UUID sessionId) {
        return buildActionCard(offer, status, sessionId, Map.of());
    }

    /**
     * Install/uninstall card. An install card carries the template's action
     * examples so the confirmation surface can show what the app will answer to
     * before the manifest is even installed.
     */
    private Map<String, Object> buildActionCard(
            AppActionOffer offer,
            String status,
            UUID sessionId,
            Map<String, List<String>> actions
    ) {
        if (offer == null) return null;
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("type", "bizapp_action");
        card.put("actionId", offer.actionId().toString());
        card.put("kind", offer.kind());
        card.put("status", status);
        card.put("appKind", offer.appKind());
        card.put("appName", offer.appName());
        card.put("version", offer.version());
        card.put("description", offer.description());
        card.put("requiresRole", offer.requiresRole());
        card.put("executedBy", null);
        card.put("executedAt", null);
        card.put("result", null);
        Map<String, Object> payload = new LinkedHashMap<>();
        if (offer.templateRef() != null) {
            payload.put("templateRef", offer.templateRef());
        }
        if (sessionId != null) {
            payload.put("sessionId", sessionId.toString());
        }
        if (actions != null && !actions.isEmpty()) {
            payload.put("actions", actions);
        }
        card.put("payload", payload);
        return card;
    }

    public static String buildAccumulatedUserText(List<ChatMessage> priorMessages, String currentContent) {
        if (priorMessages == null || priorMessages.isEmpty()) {
            return currentContent != null ? currentContent : "";
        }
        StringBuilder sb = new StringBuilder();
        int size = priorMessages.size();
        int start = Math.max(0, size - PRIOR_MESSAGE_LIMIT);
        for (int i = start; i < size; i++) {
            ChatMessage msg = priorMessages.get(i);
            if (msg != null && "user".equalsIgnoreCase(msg.getRole()) && msg.getContent() != null) {
                sb.append(msg.getContent()).append(" ");
            }
        }
        if (currentContent != null) {
            sb.append(currentContent);
        }
        return sb.toString().trim();
    }

    public static String buildMissingFieldsPrompt(
            List<Map<String, String>> invalidList,
            Map<String, Object> fields,
            EntityDetail targetEntity,
            String locale,
            String appName
    ) {
        boolean isVi = isVietnamese(locale);
        StringBuilder sb = new StringBuilder();
        if (isVi) {
            if (fields != null && !fields.isEmpty()) {
                sb.append("Tôi đã ghi nhận: ");
                List<String> recorded = new ArrayList<>();
                for (Map.Entry<String, Object> entry : fields.entrySet()) {
                    String label = targetEntity != null ? targetEntity.fieldLabel(entry.getKey()) : entry.getKey();
                    recorded.add(label + ": " + entry.getValue());
                }
                sb.append(String.join(", ", recorded)).append(". ");
            }
            sb.append("Để hoàn tất yêu cầu trong ").append(appName != null ? appName : "ứng dụng");
            sb.append(", vui lòng bổ sung các thông tin sau:\n");

            for (Map<String, String> inv : invalidList) {
                String code = inv.get("code");
                String fName = inv.get("field");
                FieldDetail f = targetEntity != null ? targetEntity.findField(fName) : null;
                String label = f != null && f.label() != null && !f.label().isBlank() ? f.label() : fName;

                if ("INVALID_ENUM".equals(code)) {
                    sb.append("- ").append(inv.get("message")).append("\n");
                } else {
                    sb.append("- **").append(label).append("**: ");
                    if (f != null && f.options() != null && !f.options().isEmpty()) {
                        sb.append("chọn một trong các mục: ").append(String.join(", ", f.options()));
                    } else if (f != null && "date".equalsIgnoreCase(f.type())) {
                        sb.append("ví dụ: 2026-12-02 hoặc 2026-12-02T09:00");
                    } else if (f != null && "email".equalsIgnoreCase(f.format())) {
                        sb.append("ví dụ: email@example.com");
                    } else {
                        sb.append("thông tin ").append(label.toLowerCase(Locale.ROOT));
                    }
                    sb.append("\n");
                }
            }
        } else {
            if (fields != null && !fields.isEmpty()) {
                sb.append("I have recorded: ");
                List<String> recorded = new ArrayList<>();
                for (Map.Entry<String, Object> entry : fields.entrySet()) {
                    String label = targetEntity != null ? targetEntity.fieldLabel(entry.getKey()) : entry.getKey();
                    recorded.add(label + ": " + entry.getValue());
                }
                sb.append(String.join(", ", recorded)).append(". ");
            }
            sb.append("To complete the record in ").append(appName != null ? appName : "app");
            sb.append(", please provide the following details:\n");

            for (Map<String, String> inv : invalidList) {
                String code = inv.get("code");
                String fName = inv.get("field");
                FieldDetail f = targetEntity != null ? targetEntity.findField(fName) : null;
                String label = f != null && f.label() != null && !f.label().isBlank() ? f.label() : fName;

                if ("INVALID_ENUM".equals(code)) {
                    sb.append("- ").append(inv.get("message")).append("\n");
                } else {
                    sb.append("- **").append(label).append("**: ");
                    if (f != null && f.options() != null && !f.options().isEmpty()) {
                        sb.append("options: ").append(String.join(", ", f.options()));
                    } else {
                        sb.append("required value");
                    }
                    sb.append("\n");
                }
            }
        }
        return sb.toString().trim();
    }
}
