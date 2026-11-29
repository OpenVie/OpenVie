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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openvie.api.ai.api.AiInferenceApi;
import com.openvie.api.ai.api.AiInferenceApi.StructuredJsonRequest;
import com.openvie.api.ai.api.AiInferenceApi.StructuredJsonResponse;
import com.openvie.api.bizapp.api.BizAppRuntimeApi;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.AppActionOffer;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.EntityDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.FieldDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.InstalledAppSummary;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.MarketplaceTemplateSummary;
import com.openvie.api.chat.model.ChatMessage;
import com.openvie.api.chat.service.BizAppSlotAgent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Routing is model-first: one structured-output call per turn, with the
 * manifest's {@code conversational.actions} examples in the prompt and
 * {@link ManifestActionMatcher} as the only deterministic fallback.
 */
class BizAppIntentRouterTest {

    private static final String RECORD_ID = "2b5c16f9-858b-4e29-8a57-cab416b94789";

    private BizAppRuntimeApi bizAppRuntimeApi;
    private AiInferenceApi aiInferenceApi;
    private BizAppIntentRouter router;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        bizAppRuntimeApi = mock(BizAppRuntimeApi.class);
        aiInferenceApi = mock(AiInferenceApi.class);

        BizAppSlotAgent slotAgent = new BizAppSlotAgent(aiInferenceApi, new ObjectMapper());
        slotAgent.setSlotMode("regex");
        router = new BizAppIntentRouter(bizAppRuntimeApi, aiInferenceApi, new ObjectMapper(), slotAgent);
        router.setActionsEnabled(true);
        router.setRecordActionsEnabled(true);

        when(bizAppRuntimeApi.listInstalledSummary(tenantId)).thenReturn(List.of(leaveApp()));
        when(bizAppRuntimeApi.listMarketplaceSummary(tenantId)).thenReturn(List.of());
    }

    private static InstalledAppSummary leaveApp() {
        EntityDetail leaveRequest = new EntityDetail(
                "leave_request",
                "Đơn xin nghỉ",
                List.of(
                        new FieldDetail("employee_name", "string", true, "Tên nhân viên"),
                        new FieldDetail("reason", "string", false, "Lý do"),
                        new FieldDetail("start_date", "date", false, "Ngày bắt đầu")
                ));
        return new InstalledAppSummary(
                UUID.randomUUID(),
                "leave",
                "Nghỉ phép",
                1,
                "Đơn xin nghỉ phép của nhân viên",
                List.of("leave_request"),
                List.of(),
                "ACTIVE",
                List.of(leaveRequest),
                List.of("nghỉ phép", "đơn xin nghỉ", "leave"),
                "Nghỉ phép",
                Map.of(
                        "query", List.of("ai đang nghỉ", "lý do nghỉ của {employee_name}",
                                "tại sao {employee_name} xin nghỉ"),
                        "detail", List.of("đơn nghỉ phép có những trường gì"),
                        "create", List.of("tạo đơn nghỉ cho {employee_name}"),
                        "update", List.of("sửa đơn nghỉ của {employee_name}"),
                        "archive", List.of("hủy đơn nghỉ của {employee_name}"),
                        "submit", List.of("gửi duyệt đơn nghỉ của {employee_name}")
                ));
    }

    /** The intent model answers {@code json}; no slot call happens in "regex" mode. */
    private void intentModelReturns(String json) {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class))).thenAnswer(invocation -> {
            StructuredJsonRequest request = invocation.getArgument(0);
            if (request.systemPrompt() != null
                    && request.systemPrompt().contains("bộ phân loại ý định")) {
                return new StructuredJsonResponse(json, "vylinh", 80, 20);
            }
            throw new AssertionError("only the intent classifier may be called, got: "
                    + request.systemPrompt());
        });
    }

    @Test
    void questionAboutLeaveReasonsRoutesToAppData() {
        intentModelReturns("""
                {"intent":"APP_DATA","appKind":"leave","confidence":0.93,
                 "reply":"","reason":"asks why an employee is on leave"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Tại sao Lê Minh Châu lại xin nghỉ?", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DATA, result.intent());
        assertEquals("leave", result.appKind());
        assertNull(result.actionCard(), "a data question must never open a record card");
    }

    @Test
    void createLeaveRequestRoutesToRecordCreate() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"leave","entity":"leave_request",
                 "fields":{"employee_name":"An","reason":"ốm"},"confidence":0.94,
                 "reply":"Chuẩn bị đơn nghỉ","reason":"imperative create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Tạo đơn nghỉ cho An, lý do ốm", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        assertEquals("leave", result.appKind());
        assertEquals("leave_request", result.entity());
        assertNotNull(result.actionCard());
        assertEquals("bizapp.record.create", result.actionCard().get("kind"));
        assertEquals("PROPOSED", result.actionCard().get("status"));
    }

    @Test
    void updateArchiveAndSubmitRouteToTheirIntents() {
        InstalledAppSummary app = leaveApp();
        when(bizAppRuntimeApi.listInstalledSummary(tenantId)).thenReturn(List.of(app));
        // A prior assistant card supplies the record id these intents target.
        ChatMessage card = new ChatMessage();
        card.setRole("assistant");
        card.setContent("Đơn xin nghỉ đã tạo");
        card.setAction(Map.of(
                "kind", "bizapp.record.create",
                "appKind", "leave",
                "entity", "leave_request",
                "recordId", RECORD_ID));
        List<ChatMessage> prior = List.of(card);

        intentModelReturns("""
                {"intent":"APP_RECORD_UPDATE","appKind":"leave","entity":"leave_request",
                 "fields":{"reason":"ốm nặng"},"confidence":0.9,"reply":"","reason":"imperative update"}
                """);
        var updated = router.route(tenantId, orgId, actorId, "MEMBER",
                "Sửa đơn nghỉ của An", "vi-VN", sessionId, prior);
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_UPDATE, updated.intent());
        assertEquals("bizapp.record.update", updated.actionCard().get("kind"));
        assertEquals(RECORD_ID, updated.actionCard().get("recordId"));

        intentModelReturns("""
                {"intent":"APP_RECORD_ARCHIVE","appKind":"leave","entity":"leave_request",
                 "fields":{},"confidence":0.9,"reply":"","reason":"imperative archive"}
                """);
        var archived = router.route(tenantId, orgId, actorId, "MEMBER",
                "Hủy đơn nghỉ của An", "vi-VN", sessionId, prior);
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_ARCHIVE, archived.intent());
        assertEquals("bizapp.record.archive", archived.actionCard().get("kind"));

        intentModelReturns("""
                {"intent":"APP_RECORD_SUBMIT","appKind":"leave","entity":"leave_request",
                 "fields":{},"confidence":0.9,"reply":"","reason":"imperative submit"}
                """);
        var submitted = router.route(tenantId, orgId, actorId, "MEMBER",
                "Gửi duyệt đơn của Châu", "vi-VN", sessionId, prior);
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_SUBMIT, submitted.intent());
        assertEquals("bizapp.record.submit", submitted.actionCard().get("kind"));
    }

    @Test
    void emptyLlmResponseFallsBackToQueryMatcher() {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class))).thenReturn(
                new StructuredJsonResponse("", "vylinh", 5, 0));

        var query = router.route(tenantId, orgId, actorId, "MEMBER",
                "Ai đang nghỉ", "vi-VN", sessionId);
        assertEquals(BizAppIntentRouter.Intent.APP_DATA, query.intent());
        assertEquals("leave", query.appKind());
        assertNull(query.actionCard());

        var create = router.route(tenantId, orgId, actorId, "MEMBER",
                "Tạo đơn nghỉ cho An", "vi-VN", sessionId);
        assertEquals(BizAppIntentRouter.Intent.NONE, create.intent(),
                "record actions need the model: a wrong create card is worse than RAG");
        assertNull(create.actionCard());
    }

    @Test
    void questionMarkOverridesRecordIntent() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"leave","entity":"leave_request",
                 "fields":{"employee_name":"An"},"confidence":0.91,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Tạo đơn nghỉ cho An từ ngày 2026-12-02?", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DATA, result.intent());
        assertNull(result.actionCard());
    }

    @Test
    void queryMatchOverridesRecordIntent() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"leave","entity":"leave_request",
                 "fields":{},"confidence":0.91,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Lý do nghỉ của Châu", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DATA, result.intent());
        assertNull(result.actionCard());
    }

    @Test
    void recordIntentWithoutAppKindReturnsNone() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","fields":{"employee_name":"An"},
                 "confidence":0.9,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Làm hộ tôi một việc", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent(),
                "no create-app card may be offered for an unbound record request");
        assertNull(result.actionCard());
    }

    @Test
    void recordIntentResolvesAppKindFromMatchedExample() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","entity":"leave_request",
                 "fields":{"employee_name":"An"},"confidence":0.9,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Tạo đơn nghỉ cho An", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        assertEquals("leave", result.appKind());
        assertNotNull(result.actionCard());
    }

    @Test
    void promptContainsManifestActionExamples() {
        intentModelReturns("{\"intent\":\"NONE\",\"confidence\":0.9}");

        router.route(tenantId, orgId, actorId, "MEMBER", "Tôi đang nghĩ", "vi-VN", sessionId);

        ArgumentCaptor<StructuredJsonRequest> captor = ArgumentCaptor.forClass(StructuredJsonRequest.class);
        verify(aiInferenceApi).completeJson(captor.capture());
        String prompt = captor.getValue().systemPrompt();
        assertTrue(prompt.contains("ai đang nghỉ"), prompt);
        assertTrue(prompt.contains("tạo đơn nghỉ cho"), prompt);
        assertTrue(prompt.contains("kind=leave"), prompt);
        assertTrue(prompt.contains("Bạn là bộ phân loại ý định cho OpenVie"), prompt);
    }

    @Test
    void promptCarriesNoHardcodedExampleSentences() {
        intentModelReturns("{\"intent\":\"NONE\",\"confidence\":0.9}");

        router.route(tenantId, orgId, actorId, "MEMBER", "Tôi đang nghĩ", "vi-VN", sessionId);

        ArgumentCaptor<StructuredJsonRequest> captor = ArgumentCaptor.forClass(StructuredJsonRequest.class);
        verify(aiInferenceApi).completeJson(captor.capture());
        String prompt = captor.getValue().systemPrompt();
        assertFalse(prompt.contains("Gỡ ứng dụng "), "no manifest-generated uninstall few-shot may remain");
        assertFalse(prompt.contains(" mới\" (installed app"), "no manifest-generated record few-shot may remain");
    }

    @Test
    void promptCarriesRecentTurns() {
        intentModelReturns("{\"intent\":\"NONE\",\"confidence\":0.9}");
        ChatMessage previous = new ChatMessage();
        previous.setRole("user");
        previous.setContent("Tôi muốn xin nghỉ tuần sau");

        router.route(tenantId, orgId, actorId, "MEMBER", "Vâng", "vi-VN", sessionId,
                List.of(previous));

        ArgumentCaptor<StructuredJsonRequest> captor = ArgumentCaptor.forClass(StructuredJsonRequest.class);
        verify(aiInferenceApi).completeJson(captor.capture());
        assertTrue(captor.getValue().systemPrompt().contains("user: Tôi muốn xin nghỉ tuần sau"));
    }

    @Test
    void lowConfidenceWithoutMatchReturnsNone() {
        intentModelReturns("""
                {"intent":"APP_DATA","appKind":"leave","confidence":0.6,"reply":"","reason":"unsure"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Có gì mới không", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
    }

    @Test
    void lowConfidenceWithQueryMatchStillAnswersFromTheApp() {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class))).thenReturn(
                new StructuredJsonResponse(
                        "{\"intent\":\"APP_DATA\",\"appKind\":\"leave\",\"confidence\":0.4}",
                        "vylinh", 20, 10));

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Ai đang nghỉ", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DATA, result.intent());
        assertEquals("leave", result.appKind());
    }

    @Test
    void noneClassificationStillAnswersWhenAQueryExampleMatches() {
        intentModelReturns("""
                {"intent":"NONE","confidence":0.99,"reply":"","reason":"knowledge question"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Tại sao Phạm Quốc Dũng lại xin nghỉ?", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DATA, result.intent(),
                "the app's own query example outranks a NONE classification");
        assertEquals("leave", result.appKind());
        assertNull(result.actionCard());
    }

    @Test
    void unknownIntentStringDowngradesToNone() {
        intentModelReturns("{\"intent\":\"DELETE_EVERYTHING\",\"confidence\":0.99}");

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Xóa tất cả", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
    }

    @Test
    void disabledKillSwitchReturnsNoneWithoutAnyCall() {
        router.setActionsEnabled(false);
        router.setRecordActionsEnabled(false);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo đơn nghỉ cho An", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
        verifyNoInteractions(aiInferenceApi);
        verifyNoInteractions(bizAppRuntimeApi);
    }

    @Test
    void blankTurnReturnsNoneWithoutAnyCall() {
        var result = router.route(tenantId, orgId, actorId, "MEMBER", "   ", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
        verifyNoInteractions(aiInferenceApi);
        verifyNoInteractions(bizAppRuntimeApi);
    }

    @Test
    void installIntentKeepsTheTemplateActionsOnTheCard() {
        MarketplaceTemplateSummary crmTemplate = new MarketplaceTemplateSummary(
                "crm", "CRM Lite", 1, "Quản lý khách hàng", List.of("leads"), List.of(),
                "platform:crm", List.of(),
                List.of("khách hàng"),
                Map.of("query", List.of("khách hàng nào đang chờ xử lý")));
        when(bizAppRuntimeApi.listMarketplaceSummary(tenantId)).thenReturn(List.of(crmTemplate));
        when(bizAppRuntimeApi.offerInstall(tenantId, orgId, "crm", actorId)).thenReturn(
                new AppActionOffer(UUID.randomUUID(), "bizapp.install", "crm", "CRM Lite", 1,
                        "Quản lý khách hàng", "ORG_OWNER", "platform:crm"));
        intentModelReturns("""
                {"intent":"INSTALL","appKind":"crm","confidence":0.95,"reply":"","reason":"install"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Cài CRM giúp tôi", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.INSTALL, result.intent());
        assertEquals("bizapp.install", result.actionCard().get("kind"));
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) result.actionCard().get("payload");
        assertEquals(Map.of("query", List.of("khách hàng nào đang chờ xử lý")), payload.get("actions"));
    }

    @Test
    void createAppIntentCarriesTheDraftCard() {
        intentModelReturns("""
                {"intent":"CREATE_APP","confidence":0.95,"reply":"Tôi sẽ tạo bản thảo","reason":"new app"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo giúp tôi một ứng dụng quản lý mua sắm", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.CREATE_APP, result.intent());
        assertEquals("bizapp.draft", result.actionCard().get("kind"));
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) result.actionCard().get("payload");
        assertEquals("Tạo giúp tôi một ứng dụng quản lý mua sắm", payload.get("hint"));
    }

    @Test
    void createAppIntentIsIgnoredWhenAppActionsAreDisabled() {
        router.setActionsEnabled(false);
        intentModelReturns("""
                {"intent":"CREATE_APP","confidence":0.95,"reply":"","reason":"new app"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo giúp tôi một ứng dụng quản lý mua sắm", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
        assertNull(result.actionCard());
    }

    @Test
    void appDetailIntentReturnsTheResolvedEntity() {
        intentModelReturns("""
                {"intent":"APP_DETAIL","appKind":"leave","entity":"leave_request",
                 "confidence":0.9,"reply":"","reason":"fields question"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Đơn nghỉ phép có những trường gì", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DETAIL, result.intent());
        assertEquals("leave_request", result.entity());
        assertNull(result.actionCard());
    }

    @Test
    void queryExamplePromotesADetailIntentToAppData() {
        intentModelReturns("""
                {"intent":"APP_DETAIL","appKind":"leave","entity":"leave_request",
                 "confidence":0.95,"reply":"","reason":"app summary"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Lý do nghỉ của Châu", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DATA, result.intent(),
                "the app's own query example outranks a detail classification");
        assertEquals("leave", result.appKind());
        assertNull(result.actionCard());
    }

    @Test
    void fieldQuestionStaysAppDetail() {
        intentModelReturns("""
                {"intent":"APP_DETAIL","appKind":"leave","entity":"leave_request",
                 "confidence":0.95,"reply":"","reason":"fields question"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Đơn nghỉ phép có những trường gì", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_DETAIL, result.intent(),
                "no query example matches, so the detail answer stands");
    }

    @Test
    void appDataWithoutAppKindReturnsNone() {
        intentModelReturns("""
                {"intent":"APP_DATA","confidence":0.9,"reply":"","reason":"data"}
                """);

        var result = router.route(tenantId, orgId, actorId, "MEMBER",
                "Số liệu tháng này thế nào", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
    }

    @Test
    void modelFailureFallsBackToTheManifestMatcherOnly() {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class)))
                .thenThrow(new IllegalStateException("model down"));

        var query = router.route(tenantId, orgId, actorId, "MEMBER",
                "Ai đang nghỉ", "vi-VN", sessionId);
        assertEquals(BizAppIntentRouter.Intent.APP_DATA, query.intent());
        assertEquals("leave", query.appKind());

        var unrelated = router.route(tenantId, orgId, actorId, "MEMBER",
                "Chính sách nghỉ phép của công ty", "vi-VN", sessionId);
        assertEquals(BizAppIntentRouter.Intent.NONE, unrelated.intent());
        verify(aiInferenceApi, never()).completeJson(null);
    }
}
