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
import com.openvie.api.bizapp.api.BizAppRuntimeApi.MarketplaceTemplateSummary;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Dry-run validation and record action card generation over model-supplied
 * slots: PROPOSED cards carry a payload hash, INVALID cards carry the missing
 * fields and no hash, and an unbound or catalog-only target yields no card.
 */
class RecordActionDryRunTest {

    private BizAppRuntimeApi runtimeApi;
    private AiInferenceApi aiInferenceApi;
    private BizAppIntentRouter router;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        runtimeApi = mock(BizAppRuntimeApi.class);
        aiInferenceApi = mock(AiInferenceApi.class);
        BizAppSlotAgent slotAgent = new BizAppSlotAgent(aiInferenceApi, new ObjectMapper());
        slotAgent.setSlotMode("regex");
        router = new BizAppIntentRouter(runtimeApi, aiInferenceApi, new ObjectMapper(), slotAgent);
        router.setActionsEnabled(true);
        router.setRecordActionsEnabled(true);

        when(runtimeApi.listInstalledSummary(tenantId)).thenReturn(List.of(crm()));
        when(runtimeApi.listMarketplaceSummary(tenantId)).thenReturn(List.of());
    }

    private static InstalledAppSummary crm() {
        EntityDetail leads = new EntityDetail(
                "leads", "Khách hàng tiềm năng",
                List.of(
                        new FieldDetail("name", "string", true, "Tên khách hàng"),
                        new FieldDetail("phone", "string", false, "Số điện thoại"),
                        new FieldDetail("email", "string", false, "Email")
                ));
        return new InstalledAppSummary(
                UUID.randomUUID(), "crm", "CRM Lite", 1, "Quản lý khách hàng",
                List.of("leads"), List.of(), "ACTIVE", List.of(leads), List.of("khách hàng"),
                "CRM Lite",
                Map.of("create", List.of("tạo lead mới")));
    }

    private void intentModelReturns(String json) {
        when(aiInferenceApi.completeJson(any(StructuredJsonRequest.class))).thenAnswer(invocation -> {
            String prompt = invocation.<StructuredJsonRequest>getArgument(0).systemPrompt();
            if (prompt != null && prompt.contains("bộ phân loại ý định")) {
                return new StructuredJsonResponse(json, "vylinh", 80, 20);
            }
            return new StructuredJsonResponse("{}", "vylinh", 10, 5);
        });
    }

    @Test
    void completeSlotsProduceAProposedCardWithPayloadHash() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"crm","entity":"leads",
                 "fields":{"name":"Nguyễn Văn An","phone":"0912345678","email":"an@example.com"},
                 "confidence":0.94,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Thêm khách hàng tên Nguyễn Văn An, số điện thoại 0912345678, email an@example.com vào CRM",
                "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        assertNotNull(result.actionCard());
        Map<String, Object> card = result.actionCard();
        assertEquals("PROPOSED", card.get("status"));
        assertEquals("bizapp.record.create", card.get("kind"));
        assertEquals("crm", card.get("appKind"));
        assertEquals("leads", card.get("entity"));

        @SuppressWarnings("unchecked")
        Map<String, Object> fields = (Map<String, Object>) card.get("fields");
        assertEquals("Nguyễn Văn An", fields.get("name"));
        assertFalse(fields.containsKey("unknown_field"));
        assertTrue(String.valueOf(card.get("payloadHash")).startsWith("sha256:"));
    }

    @Test
    void missingRequiredFieldProducesAnInvalidCardWithoutHash() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"crm","entity":"leads",
                 "fields":{"phone":"0912345678"},"confidence":0.94,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Thêm vào CRM số điện thoại 0912345678", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        Map<String, Object> card = result.actionCard();
        assertEquals("INVALID", card.get("status"));
        assertNull(card.get("payloadHash"), "an invalid card must not carry a payload hash");

        @SuppressWarnings("unchecked")
        List<Map<String, String>> invalid = (List<Map<String, String>>) card.get("invalid");
        assertNotNull(invalid);
        assertFalse(invalid.isEmpty());
        assertEquals("name", invalid.get(0).get("field"));
        assertEquals("REQUIRED", invalid.get(0).get("code"));
        assertEquals("Prompt for remaining required fields", result.reason());
    }

    @Test
    void recordIntentForACatalogOnlyAppReturnsNoneInsteadOfACard() {
        when(runtimeApi.listMarketplaceSummary(tenantId)).thenReturn(List.of(
                new MarketplaceTemplateSummary("booking", "Đặt lịch hẹn", 1, "App đặt lịch",
                        List.of("bookings"), List.of(), "platform:booking")));
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"booking","entity":"bookings",
                 "fields":{},"confidence":0.9,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo lịch hẹn cho tôi", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.NONE, result.intent());
        assertNull(result.actionCard());
        verify(runtimeApi, never()).offerInstall(any(), any(), any(), any());
    }

    @Test
    void createWithoutAnySlotListsTheManifestFields() {
        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"crm","entity":"leads",
                 "fields":{},"confidence":0.9,"reply":"","reason":"create"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo một lead mới giúp tôi", "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, result.intent());
        assertNull(result.actionCard(), "no card without any slot value");
        assertEquals("Awaiting record details", result.reason());
        assertTrue(result.reply().contains("Tên khách hàng"), result.reply());
    }

    @Test
    void invalidEnumIsDroppedAndTheReplyListsTheOptions() {
        EntityDetail appointments = new EntityDetail(
                "bookings", "Lịch hẹn",
                List.of(
                        new FieldDetail("customerName", "string", true, "Tên khách"),
                        new FieldDetail(
                                "service", "enum", true, "Dịch vụ",
                                List.of("consultation", "tour", "meeting-room"),
                                null,
                                Map.of("consultation", "Tư vấn", "tour", "Tham quan"),
                                Map.of("consultation", List.of("tư vấn", "tu van"))),
                        new FieldDetail("bookingDate", "string", false, "Thời gian")
                ));
        when(runtimeApi.listInstalledSummary(tenantId)).thenReturn(List.of(
                new InstalledAppSummary(UUID.randomUUID(), "booking", "Booking", 1, "Đặt lịch hẹn",
                        List.of("bookings"), List.of(), "ACTIVE", List.of(appointments))));

        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"booking","entity":"bookings",
                 "fields":{"customerName":"Nguyễn Văn A","service":"xây dựng"},
                 "confidence":0.9,"reply":"","reason":"create"}
                """);
        var invalid = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo lịch hẹn cho khách Nguyễn Văn A, dịch vụ xây dựng", "vi-VN", sessionId);

        assertEquals("INVALID", invalid.actionCard().get("status"));
        @SuppressWarnings("unchecked")
        Map<String, Object> invalidFields = (Map<String, Object>) invalid.actionCard().get("fields");
        assertEquals("Nguyễn Văn A", invalidFields.get("customerName"));
        assertFalse(invalidFields.containsKey("service"), "an unknown enum value is dropped");
        assertTrue(invalid.reply().contains("consultation"), invalid.reply());

        intentModelReturns("""
                {"intent":"APP_RECORD_CREATE","appKind":"booking","entity":"bookings",
                 "fields":{"customerName":"Nguyễn Văn A","service":"tư vấn"},
                 "confidence":0.9,"reply":"","reason":"create"}
                """);
        var valid = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Tạo lịch hẹn cho khách Nguyễn Văn A, dịch vụ tư vấn", "vi-VN", sessionId);

        assertEquals("PROPOSED", valid.actionCard().get("status"));
        @SuppressWarnings("unchecked")
        Map<String, Object> validFields = (Map<String, Object>) valid.actionCard().get("fields");
        assertEquals("consultation", validFields.get("service"),
                "the manifest's option alias maps 'tư vấn' to 'consultation'");
    }

    @Test
    void updateWithoutFieldsAsksWhichFieldToChange() {
        UUID recordId = UUID.fromString("2b5c16f9-858b-4e29-8a57-cab416b94789");
        intentModelReturns("""
                {"intent":"APP_RECORD_UPDATE","appKind":"crm","entity":"leads",
                 "fields":{},"confidence":0.9,"reply":"","reason":"update"}
                """);

        var result = router.route(tenantId, orgId, actorId, "ORG_OWNER",
                "Cập nhật lead " + recordId, "vi-VN", sessionId);

        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_UPDATE, result.intent());
        assertNull(result.actionCard());
        assertTrue(result.reply().contains("trường nào"), result.reply());
    }
}
