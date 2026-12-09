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

package com.openvie.api.bizapp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openvie.api.ai.api.AiInferenceApi;
import com.openvie.api.bizapp.BizAppProperties;
import com.openvie.api.bizapp.model.BizAppDraft;
import com.openvie.api.bizapp.repository.BizAppDraftRepository;
import com.openvie.api.bizapp.repository.BizAppInstallationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Verifies the deterministic backstop around AI-generated BizApp manifests:
 * the small generator model may invent asset references that do not ship with
 * the platform (e.g. a bespoke approval BPMN file), which would deadlock the
 * app at install time. Draft normalization must clamp workflow blocks onto
 * the bundled asset catalog while leaving unrelated blocks untouched.
 */
class BizAppDraftGenerationClampTest {

    private static final String APPROVAL_JSON = """
            {"schema":"bizapp.v1","kind":"leave-management","version":1,
             "name":{"en":"Leave Management","vi":"Quản lý nghỉ phép"},
             "storage":"jsonb",
             "entities":[{"name":"leave_requests","label":{"en":"Leave Requests","vi":"Đơn nghỉ phép"},
               "fields":[{"name":"email","type":"string","required":true,"label":{"en":"Email","vi":"Email"}}],
               "hooks":{"onCreate":["roleApproval"],"onDecide":["notify1"]}}],
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],"write":["ORG_OWNER","WORKSPACE_ADMIN"]},
             "blocks":[
               {"id":"approval1","type":"approval_workitem","params":{
                 "bpmnTemplate":"processes/leave-management-single-approval.bpmn20.xml",
                 "candidateRole":"EXECUTIVE_BOARD"}},
               {"id":"roleApproval","type":"approval_workitem","params":{
                 "bpmnTemplate":"processes/eoffice-document-approval.bpmn20.xml",
                 "candidateRole":"WORKSPACE_ADMIN"}},
               {"id":"notify1","type":"notify","params":{
                 "to":["creator","record.email"],"title":"Approved","subject":"Approved"}}]}
            """;

    private static final String TYPE_HOOK_BARE_UI_JSON = """
            {"schema":"bizapp.v1","kind":"procurement-approval","version":1,
             "name":{"en":"Procurement","vi":"Mua sắm nội bộ"},
             "storage":"jsonb",
             "entities":[{"name":"purchase_requests","label":{"en":"Purchase Requests","vi":"Phiếu mua hàng"},
               "fields":[{"name":"code","type":"string","required":true,"label":{"en":"Code","vi":"Mã phiếu"}}],
               "hooks":{"onCreate":["approval_workitem"]}}],
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                     "write":["MEMBER","WORKSPACE_ADMIN"],
                     "approve":["ORG_OWNER","WORKSPACE_ADMIN"]},
             "blocks":[{"id":"approvalBlockId","type":"approval_workitem","params":{
                 "bpmnTemplate":"processes/bizapp-single-approval.bpmn20.xml",
                 "candidateRole":"WORKSPACE_ADMIN"}}],
             "ui":{"views":["registry","form","timeline"],"layout":{"reports":{"x":0,"y":1}}}}
            """;

    private static final String UNHOOKED_APPROVAL_JSON = """
            {"schema":"bizapp.v1","kind":"procurement-approval","version":1,
             "name":{"en":"Procurement","vi":"Mua sắm nội bộ"},
             "storage":"jsonb",
             "entities":[{"name":"purchase_requests","label":{"en":"Purchase Requests","vi":"Phiếu mua hàng"},
               "fields":[{"name":"code","type":"string","required":true,"label":{"en":"Code","vi":"Mã phiếu"}}]}],
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                     "write":["MEMBER","WORKSPACE_ADMIN"],
                     "approve":["ORG_OWNER","WORKSPACE_ADMIN"]},
             "blocks":[{"id":"approvalBlockId","type":"approval_workitem","params":{
                 "bpmnTemplate":"processes/bizapp-single-approval.bpmn20.xml",
                 "candidateRole":"WORKSPACE_ADMIN"}}]}
            """;

    private static final String CREATION_NOTIFY_JSON = """
            {"schema":"bizapp.v1","kind":"creation-notify","version":1,
             "name":{"en":"Creation Notify","vi":"Thông báo tạo"},
             "storage":"jsonb",
             "entities":[{"name":"requests","label":{"en":"Requests","vi":"Yêu cầu"},
               "fields":[{"name":"email","type":"string"}],
               "hooks":{"onCreate":["approvalBlockId"],"onDecide":["notifyBlockId"]}}],
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                     "write":["ORG_OWNER","WORKSPACE_ADMIN"],
                     "approve":["WORKSPACE_ADMIN"]},
             "blocks":[{"id":"approvalBlockId","type":"approval_workitem","params":{
                 "bpmnTemplate":"processes/bizapp-single-approval.bpmn20.xml",
                 "candidateRole":"WORKSPACE_ADMIN"}},
               {"id":"notifyBlockId","type":"notify","params":{
                 "to":["creator","record.email"],"title":"New request","subject":"New request"}}]}
            """;

    private static final String INVALID_NOTIFY_JSON = """
            {"schema":"bizapp.v1","kind":"procurement-approval","version":1,
             "name":{"en":"Procurement","vi":"Mua sắm nội bộ"},
             "storage":"jsonb","unexpectedKey":true,
             "entities":[{"name":"requests","label":{"en":"Requests","vi":"Yêu cầu"},
               "fields":[{"name":"title","type":"string"}]}],
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                     "write":["WORKSPACE_ADMIN","MEMBER"]},
             "blocks":[{"id":"notify1","type":"notify","params":{"to":["requestor"]}}]}
            """;

    private static final String UNTRIGGERED_IOT_JSON = """
            {"schema":"bizapp.v1","kind":"iot-monitor","version":1,
             "name":{"en":"IoT Monitor","vi":"Giám sát IoT"},
             "storage":"jsonb",
             "entities":[{"name":"device","label":{"en":"Device","vi":"Thiết bị"},
               "fields":[
                 {"name":"name","type":"string"},
                 {"name":"enabled","type":"boolean"},
                 {"name":"temperature","type":"number"},
                 {"name":"last_checked_at","type":"date"},
                 {"name":"manager_email","type":"string","format":"email"}]}],
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                     "write":["WORKSPACE_ADMIN","MEMBER"]},
             "blocks":[
               {"id":"iotCall","type":"external_call","params":{
                 "url":"https://iot.example.com/status","method":"POST",
                 "credentialRef":"iot-key",
                 "responseMap":{"temperature":"/temperature"},
                 "sink":{"type":"field","mapping":{
                   "temperature":"/temperature","last_checked_at":"/checkedAt"}}}},
               {"id":"notifyManager","type":"notify","params":{
                 "to":["creator","manager_email","ops@example.com"],"title":"Thiết bị mới","subject":"Thiết bị mới"}}]}
            """;

    private static final String DANGLING_REF_JSON = """
            {"schema":"bizapp.v1","kind":"student-attendance","version":1,"storage":"jsonb",
             "name":{"en":"Student Attendance","vi":"Điểm danh sinh viên"},
             "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                     "write":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"]},
             "entities":[
               {"name":"attendance","label":{"en":"Attendance","vi":"Điểm danh"},
                "fields":[
                  {"name":"student","type":"ref","label":{"en":"Student","vi":"Sinh viên"}},
                  {"name":"mentor","type":"ref","label":{"en":"Mentor","vi":"Cố vấn"}},
                  {"name":"date","type":"date","label":{"en":"Date","vi":"Ngày"}}],
                "hooks":{"onCreate":["notifyOnCreate"]}},
               {"name":"student","label":{"en":"Student","vi":"Sinh viên"},
                "fields":[
                  {"name":"name","type":"string","label":{"en":"Name","vi":"Tên"}},
                  {"name":"email","type":"string","format":"email","label":{"en":"Email","vi":"Email"}},
                  {"name":"class","type":"string","label":{"en":"Class","vi":"Lớp"}}]}],
             "blocks":[{"id":"notifyOnCreate","type":"notify","params":{
               "to":["creator","record.email"],"title":"Điểm danh mới","subject":"Điểm danh mới"}}]}
            """;

    private BizAppDraftRepository draftRepository;
    private AiInferenceApi aiInferenceApi;
    private BizAppProperties properties;
    private BizAppRuntime runtime;
    private BizAppDraftService service;

    @BeforeEach
    void setUp() {
        draftRepository = mock(BizAppDraftRepository.class);
        aiInferenceApi = mock(AiInferenceApi.class);
        properties = mock(BizAppProperties.class);
        runtime = mock(BizAppRuntime.class);

        when(properties.aiDraftingEnabled()).thenReturn(true);
        when(draftRepository.save(any(BizAppDraft.class))).thenAnswer(inv -> inv.getArgument(0));

        service = new BizAppDraftService(
                draftRepository,
                mock(BizAppInstallationRepository.class),
                new BizAppManifestValidator(),
                new BizAppManifestParser(new ObjectMapper()),
                aiInferenceApi,
                properties,
                runtime,
                new ObjectMapper()
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void duplicateApprovalBlocksCollapseToOneAndHooksAreRepointed() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(APPROVAL_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Quản lý nghỉ phép", List.of());

        List<Map<String, Object>> blocks = (List<Map<String, Object>>) resp.manifest().get("blocks");
        assertEquals(2, blocks.size(), "only one approval_workitem block may survive normalization");
        assertEquals("approval1", blocks.get(0).get("id"), "the first approval block is the one kept");

        Map<String, Object> approvalParams = blockParams(blocks.get(0));
        assertEquals("processes/bizapp-single-approval.bpmn20.xml", approvalParams.get("bpmnTemplate"),
                "the invented BPMN path must be rewritten to the bundled single-approval template");
        assertEquals("WORKSPACE_ADMIN", approvalParams.get("candidateRole"),
                "candidate roles outside APPROVABLE_ROLES must clamp to WORKSPACE_ADMIN");

        assertEquals("notify1", blocks.get(1).get("id"));
        Map<String, Object> notify = blockParams(blocks.get(1));
        assertEquals(List.of("creator", "record.email"), notify.get("to"), "unrelated blocks stay untouched");
        assertEquals("Approved", notify.get("title"));

        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        Map<String, Object> hooks = (Map<String, Object>) entities.get(0).get("hooks");
        assertEquals(List.of("approval1"), hooks.get("onCreate"),
                "a hook targeting a dropped approval block must point at the kept one");
        assertEquals(List.of("notify1"), hooks.get("onDecide"));
    }

    @Test
    void repairLoopIsNotNeededWhenOnlyAssetPathsAreInvented() {
        // The clamp runs before validation, so a manifest whose ONLY defect is
        // an invented asset path validates on the first attempt (no extra LLM
        // repair round-trips).
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(APPROVAL_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Quản lý nghỉ phép", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(),
                "clamped manifest must pass the stateless validator on the first generation attempt");
        assertEquals(1, aiInvocations(), "repair loop must not re-invoke the model");
    }

    @Test
    @SuppressWarnings("unchecked")
    void typeNamedHooksAndBareUiViewsAreRepairedBeforeValidation() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(TYPE_HOOK_BARE_UI_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Mua sắm nội bộ có duyệt", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        Map<String, Object> hooks = (Map<String, Object>) entities.get(0).get("hooks");
        assertEquals(List.of("approvalBlockId"), hooks.get("onCreate"),
                "a hook targeting the block type must resolve to the unique block id");
        Map<String, Object> ui = (Map<String, Object>) resp.manifest().get("ui");
        assertEquals(List.of("registry:purchase_requests", "form:purchase_requests",
                "timeline:purchase_requests"), ui.get("views"),
                "bare view prefixes must attach to the declared entity");
        assertEquals(1, aiInvocations());
    }

    @Test
    @SuppressWarnings("unchecked")
    void unhookedApprovalBlockIsAttachedToTheFirstEntity() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(UNHOOKED_APPROVAL_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "hệ thống mua sắm, sếp duyệt trước khi mua", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        Map<String, Object> hooks = (Map<String, Object>) entities.get(0).get("hooks");
        assertEquals(List.of("approvalBlockId"), hooks.get("onCreate"),
                "an unhooked approval block must be wired so member records are submitted");
    }

    @Test
    void draftModelAndFallbackAreConfigurableAndAudited() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "draftModel", "strong-draft");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "draftFallbackModel", "fallback-draft");
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenAnswer(invocation -> {
            AiInferenceApi.StructuredJsonRequest request = invocation.getArgument(0);
            String payload = "strong-draft".equals(request.modelId()) ? INVALID_NOTIFY_JSON : APPROVAL_JSON;
            return new AiInferenceApi.StructuredJsonResponse(payload, request.modelId(), 64, 16);
        });

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "mua sắm cần duyệt", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        assertEquals("fallback-draft", resp.meta().get("model"));
        assertEquals(Boolean.TRUE, resp.meta().get("fallbackUsed"));
        ArgumentCaptor<AiInferenceApi.StructuredJsonRequest> captor =
                ArgumentCaptor.forClass(AiInferenceApi.StructuredJsonRequest.class);
        verify(aiInferenceApi, times(4)).completeJson(captor.capture());
        assertEquals(
                List.of("strong-draft", "strong-draft", "strong-draft", "fallback-draft"),
                captor.getAllValues().stream().map(AiInferenceApi.StructuredJsonRequest::modelId).toList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void pollingPromptAddsScheduleAndUnhookedNotifyIsWired() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(UNTRIGGERED_IOT_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "theo dõi thiết bị, cứ 5 phút kiểm tra một lần", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) resp.manifest().get("blocks");
        Map<String, Object> call = blocks.stream()
                .filter(block -> "iotCall".equals(block.get("id"))).findFirst().orElseThrow();
        Map<String, Object> schedule = (Map<String, Object>) ((Map<String, Object>) call.get("params"))
                .get("schedule");
        assertEquals("PT5M", schedule.get("every"));
        assertEquals("device", schedule.get("entity"));
        assertEquals(Map.of("enabled", true), schedule.get("select"));

        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        Map<String, Object> hooks = (Map<String, Object>) entities.get(0).get("hooks");
        assertEquals(List.of("notifyManager"), hooks.get("onCreate"),
                "an unhooked notify block must be attached so the email is sent");
        assertFalse(List.of("iotCall").equals(hooks.get("onCreate")),
                "a scheduled call must not also run on create");
        Map<String, Object> notify = blocks.stream()
                .filter(block -> "notifyManager".equals(block.get("id"))).findFirst().orElseThrow();
        assertEquals(List.of("creator", "record.manager_email", "ops@example.com"),
                ((Map<String, Object>) notify.get("params")).get("to"),
                "a bare declared string field must become a record reference");
    }

    @Test
    @SuppressWarnings("unchecked")
    void employeeWorkflowPromptGrantsMemberWrite() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(APPROVAL_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Nhân viên điền đơn nghỉ phép, quản lý duyệt", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        Map<String, Object> rbac = (Map<String, Object>) resp.manifest().get("rbac");
        assertEquals(List.of("ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"), rbac.get("write"),
                "the prose says employees fill the form, so MEMBER must be able to write");
        assertNull(rbac.get("submit"), "submit falls back to the effective write grant");
    }

    @Test
    @SuppressWarnings("unchecked")
    void adminOnlyPromptDoesNotGrantMemberWrite() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(APPROVAL_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Chỉ quản lý được tạo đơn nghỉ phép, nhân viên chỉ xem", List.of());

        Map<String, Object> rbac = (Map<String, Object>) resp.manifest().get("rbac");
        assertEquals(List.of("ORG_OWNER", "WORKSPACE_ADMIN"), rbac.get("write"),
                "an admin-only/read-only member clause must not widen permissions");
    }

    @Test
    @SuppressWarnings("unchecked")
    void immediateCreateEmailPromptMovesNotifyToOnCreate() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(CREATION_NOTIFY_JSON, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Khi tạo yêu cầu, gửi email ngay cho quản lý.", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        Map<String, Object> hooks = (Map<String, Object>) entities.get(0).get("hooks");
        assertEquals(List.of("approvalBlockId", "notifyBlockId"), hooks.get("onCreate"));
        assertFalse(hooks.containsKey("onDecide"), "creation email must not wait for approval");
    }

    @Test
    @SuppressWarnings("unchecked")
    void nestedStorageKeysAreRemovedSoTheDraftValidates() {
        String json = """
                {"schema":"bizapp.v1","kind":"procurement-approval","version":1,
                 "name":{"en":"Procurement","vi":"Mua sắm nội bộ"},"storage":"jsonb",
                 "rbac":{"read":["ORG_OWNER","WORKSPACE_ADMIN","MEMBER"],
                         "write":["WORKSPACE_ADMIN"]},
                 "entities":[{"name":"purchase_requests","storage":"jsonb",
                   "label":{"en":"Purchase Requests","vi":"Phiếu mua hàng"},
                   "fields":[{"name":"amount","type":"number","storage":"jsonb"}]}]}
                """;
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(json, "vylinh", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Quản lý mua sắm", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        assertEquals("jsonb", resp.manifest().get("storage"), "the manifest-level storage is kept");
        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        assertFalse(entities.get(0).containsKey("storage"), "entity-level storage is removed");
        List<Map<String, Object>> fields = (List<Map<String, Object>>) entities.get(0).get("fields");
        assertFalse(fields.get(0).containsKey("storage"), "field-level storage is removed");
    }

    @Test
    @SuppressWarnings("unchecked")
    void danglingRefTargetsAndForeignNotifyRecipientsAreRepairedWithoutRepairLoop() {
        when(aiInferenceApi.completeJson(any(AiInferenceApi.StructuredJsonRequest.class))).thenReturn(
                new AiInferenceApi.StructuredJsonResponse(DANGLING_REF_JSON, "qwen3:14b", 64, 16));

        var resp = service.generateDraftFromChat(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Tạo app điểm danh sinh viên", List.of());

        assertEquals(Boolean.TRUE, resp.validation().ok(), resp.validation().errors().toString());
        verify(aiInferenceApi, times(1)).completeJson(any(AiInferenceApi.StructuredJsonRequest.class));

        List<Map<String, Object>> entities = (List<Map<String, Object>>) resp.manifest().get("entities");
        List<Map<String, Object>> attendanceFields = (List<Map<String, Object>>) entities.get(0).get("fields");
        assertEquals("student", attendanceFields.get(0).get("entity"),
                "a ref named after a declared entity must resolve to that entity");
        assertEquals("ref", attendanceFields.get(0).get("type"));
        assertEquals("string", attendanceFields.get(1).get("type"),
                "a ref with no matching entity must be demoted to string");
        assertFalse(attendanceFields.get(1).containsKey("entity"));

        List<Map<String, Object>> blocks = (List<Map<String, Object>>) resp.manifest().get("blocks");
        assertEquals(List.of("creator"), blockParams(blocks.get(0)).get("to"),
                "record.email belongs to student, not the hooking attendance entity");
    }

    private int aiInvocations() {
        ArgumentCaptor<AiInferenceApi.StructuredJsonRequest> captor =
                ArgumentCaptor.forClass(AiInferenceApi.StructuredJsonRequest.class);
        verify(aiInferenceApi, times(1)).completeJson(captor.capture());
        return 1;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> blockParams(Map<String, Object> block) {
        return (Map<String, Object>) block.get("params");
    }
}
