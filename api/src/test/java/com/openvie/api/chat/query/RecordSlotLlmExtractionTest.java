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
import com.openvie.api.bizapp.api.BizAppRuntimeApi.EntityDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.FieldDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.InstalledAppSummary;
import com.openvie.api.chat.service.BizAppSlotAgent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import static org.mockito.Mockito.when;

/**
 * Slot resolution after the language rules were removed: the intent model's own
 * {@code fields} win, then the manifest-driven slot agent, then the technical
 * lexical parser (ISO date, email, phone). Invented free text never reaches the
 * card because the slot agent grounds it in what the user actually typed.
 */
class RecordSlotLlmExtractionTest {

    private static final String CLASSIFIER_MARKER = "bộ phân loại ý định";
    private static final String SLOT_MARKER = "bộ trích xuất thông tin";

    private BizAppRuntimeApi runtimeApi;
    private AiInferenceApi aiInferenceApi;
    private BizAppSlotAgent slotAgent;
    private BizAppIntentRouter router;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        runtimeApi = mock(BizAppRuntimeApi.class);
        aiInferenceApi = mock(AiInferenceApi.class);
        slotAgent = new BizAppSlotAgent(aiInferenceApi, new ObjectMapper());
        slotAgent.setSlotMode("llm");
        router = new BizAppIntentRouter(runtimeApi, aiInferenceApi, new ObjectMapper(), slotAgent);
        router.setActionsEnabled(true);
        router.setRecordActionsEnabled(true);

        EntityDetail bookings = new EntityDetail(
                "bookings", "Lịch hẹn",
                List.of(
                        new FieldDetail("customerName", "string", true, "Tên khách"),
                        new FieldDetail("customerEmail", "string", true, "Email khách", List.of(), "email"),
                        new FieldDetail("service", "enum", true, "Dịch vụ",
                                List.of("consultation", "tour", "meeting-room")),
                        new FieldDetail("bookingDate", "date", true, "Thời gian hẹn")
                )
        );
        InstalledAppSummary booking = new InstalledAppSummary(
                UUID.randomUUID(), "booking", "Booking", 1, "App đặt lịch",
                List.of("bookings"), List.of(), "ACTIVE", List.of(bookings),
                List.of("lập lịch", "đặt lịch", "lịch hẹn", "booking"),
                "Booking",
                Map.of("query", List.of("lịch hẹn hôm nay"),
                        "create", List.of("đặt lịch hẹn cho {customer_name}"))
        );

        when(runtimeApi.listInstalledSummary(tenantId)).thenReturn(List.of(booking));
        when(runtimeApi.listMarketplaceSummary(tenantId)).thenReturn(List.of());
    }

    /** The classifier and the slot agent each get their own canned answer. */
    private void answers(String intentJson, String slotJson) {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class))).thenAnswer(invocation -> {
            String prompt = invocation.<StructuredJsonRequest>getArgument(0).systemPrompt();
            if (prompt != null && prompt.contains(CLASSIFIER_MARKER)) {
                return new StructuredJsonResponse(intentJson, "vylinh", 80, 20);
            }
            if (prompt != null && prompt.contains(SLOT_MARKER)) {
                return new StructuredJsonResponse(slotJson, "vylinh", 80, 20);
            }
            throw new AssertionError("unexpected model prompt: " + prompt);
        });
    }

    private static String createIntent(String fieldsJson) {
        return "{\"intent\":\"APP_RECORD_CREATE\",\"appKind\":\"booking\",\"entity\":\"bookings\","
                + "\"fields\":" + fieldsJson + ",\"confidence\":0.92,\"reply\":\"\",\"reason\":\"create\"}";
    }

    @Test
    void modelFieldsBecomeTheCardSlots() {
        answers(createIntent("{\"customerName\":\"Nguyễn Văn A\",\"bookingDate\":\"2026-11-05T21:22\"}"),
                "{\"fields\":{}}");

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Nguyễn Văn A, lúc 21h22 ngày 2026-11-05", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        assertNotNull(result.actionCard());
        assertEquals("INVALID", result.actionCard().get("status"),
                "email and service are still required");

        @SuppressWarnings("unchecked")
        Map<String, Object> fields = (Map<String, Object>) result.actionCard().get("fields");
        assertEquals("Nguyễn Văn A", fields.get("customerName"));
        assertEquals("2026-11-05T21:22", fields.get("bookingDate"));
        assertTrue(result.reply().contains("Email khách"), result.reply());
        assertTrue(result.reply().contains("Dịch vụ"), result.reply());
    }

    @Test
    void slotAgentFillsTheSlotsTheModelOmitted() {
        answers(createIntent("{}"),
                "{\"fields\":{\"customerName\":\"Nguyễn Văn A\",\"customerEmail\":\"an@example.com\","
                        + "\"service\":\"meeting-room\",\"bookingDate\":\"2026-11-05T21:22\"}}");

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Nguyễn Văn A, an@example.com, phòng họp, 2026-11-05 21h22", "vi-VN", sessionId);

        assertEquals("PROPOSED", result.actionCard().get("status"));
        assertNotNull(result.actionCard().get("payloadHash"));

        @SuppressWarnings("unchecked")
        Map<String, Object> fields = (Map<String, Object>) result.actionCard().get("fields");
        assertEquals("meeting-room", fields.get("service"));
        assertEquals("an@example.com", fields.get("customerEmail"));
        assertEquals("2026-11-05T21:22", fields.get("bookingDate"));
    }

    @Test
    void inventedFreeTextNeverReachesTheCard() {
        answers(createIntent("{}"),
                "{\"fields\":{\"customerName\":\"Nguyễn Văn A\",\"customerEmail\":\"a@example.com\"}}");

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Đặt lịch với Nguyễn Văn B", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        assertNull(result.actionCard(), "every slot was invented, so the router must ask instead of propose");
        assertEquals("Awaiting record details", result.reason());
        assertFalse(result.reply().contains("Nguyễn Văn A"), "an invented name must never reach the reply");
        assertFalse(result.reply().contains("a@example.com"), "an invented email must never reach the reply");
        assertTrue(result.reply().contains("Tên khách"), result.reply());
    }

    @Test
    void technicalParserFillsIsoDateAndEmailWithoutAnySlotCall() {
        slotAgent.setSlotMode("regex");
        answers(createIntent("{}"), "{\"fields\":{}}");

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Đặt lịch hẹn ngày 2026-12-02, email an@example.com", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        @SuppressWarnings("unchecked")
        Map<String, Object> fields = (Map<String, Object>) result.actionCard().get("fields");
        assertEquals("2026-12-02", fields.get("bookingDate"));
        assertEquals("an@example.com", fields.get("customerEmail"));
        assertFalse(fields.containsKey("customerName"), "names are never parsed lexically");
        assertEquals("INVALID", result.actionCard().get("status"));
    }

    @Test
    void modelDownReturnsNoneInsteadOfAGuessedCard() {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class)))
                .thenThrow(new IllegalStateException("model down"));

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Đặt lịch cho Nguyễn Văn A", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
        assertNull(result.actionCard());
    }
}
