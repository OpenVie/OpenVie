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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.openvie.api.bizapp.dto.BizAppManifest;
import com.openvie.api.bizapp.dto.BizAppManifest.Block;
import com.openvie.api.bizapp.dto.BizAppManifest.Entity;
import com.openvie.api.bizapp.dto.BizAppManifest.Field;
import com.openvie.api.bizapp.dto.BizAppManifest.Localized;
import com.openvie.api.bizapp.dto.BizAppManifest.Manifest;
import com.openvie.api.bizapp.dto.BizAppManifest.Ui;
import com.openvie.api.common.exception.custom.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

class BizAppManifestValidatorTest {

    private final BizAppManifestValidator validator = new BizAppManifestValidator();

    private static final Map<String, List<String>> RBAC = Map.of(
            "read", List.of("WORKSPACE_ADMIN", "MEMBER"),
            "write", List.of("WORKSPACE_ADMIN", "MEMBER"));

    private static Entity leads() {
        return new Entity("leads", new Localized("Khách hàng", "Leads"), List.of(
                new Field("name", "string", true, 200, null, null),
                new Field("email", "string", false, 200, "email", null),
                new Field("stage", "enum", true, null, null,
                        List.of("NEW", "CONTACTED", "WON"))),
                Map.of());
    }

    private static Block notifyBlock() {
        Map<String, Object> params = new HashMap<>();
        params.put("to", List.of("creator"));
        params.put("subject", "New lead");
        return new Block("notifyOwner", "notify", params);
    }

    private static Block reportBlock() {
        Map<String, Object> view = new HashMap<>();
        view.put("name", "pipeline");
        view.put("entity", "leads");
        view.put("groupBy", List.of("stage"));
        view.put("metrics", List.of(Map.of("fn", "count", "as", "leads_count")));
        Map<String, Object> params = new HashMap<>();
        params.put("views", List.of(view));
        return new Block("leadPipeline", "report", params);
    }

    private static Manifest crm(Entity entity, List<Block> blocks, Ui ui) {
        return new Manifest("bizapp.v1", "crm", new Localized("CRM Lite", "CRM Lite"),
                1, "briefcase", RBAC, List.of(entity), blocks, ui);
    }

    @Test
    void acceptsAValidManifest() {
        validator.validate(crm(leads(), List.of(notifyBlock(), reportBlock()),
                new Ui(List.of("registry:leads", "form:leads", "report:pipeline"))));
    }

    @Test
    void rejectsWrongSchemaVersion() {
        Manifest bad = new Manifest("bizflow.v9", "crm", new Localized("x", "x"),
                1, null, RBAC, List.of(leads()), List.of(), null);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(bad));
        assertTrue(exception.getMessage().contains("bizapp.v1"));
    }

    @Test
    void rejectsUnknownBlockType() {
        Block unknown = new Block("mystery", "send_payment", Map.of());
        assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(unknown), null)));
    }

    @Test
    void rejectsTraversalBpmnTemplate() {
        Map<String, Object> params = new HashMap<>();
        params.put("bpmnTemplate", "processes/../secrets.bpmn20.xml");
        params.put("candidateRole", "WORKSPACE_ADMIN");
        Block approval = new Block("confirm", "approval_workitem", params);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(approval), null)));
        assertTrue(exception.getMessage().contains("bpmnTemplate"));
    }

    @Test
    void externalCallMustUseCredentialRef() {
        Map<String, Object> params = new HashMap<>();
        params.put("url", "https://crm.example.com/api");
        params.put("password", "inline-secret");
        Block bad = new Block("syncCrm", "external_call", params);
        assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(bad), null)));
    }

    @Test
    void rawSqlInReportViewMustBeRejected() {
        Map<String, Object> view = new HashMap<>();
        view.put("name", "legacy_view");
        view.put("sql", "SELECT * FROM bizapp_records WHERE tenant_id = :tenant");
        Map<String, Object> params = new HashMap<>();
        params.put("views", List.of(view));
        Block report = new Block("legacyReport", "report", params);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(report), null)));
        assertTrue(exception.getMessage().contains("free-form sql"), exception.getMessage());
    }

    @Test
    void reportViewRequiresDeclaredEntityAndValidMetrics() {
        Map<String, Object> badEntityView = new HashMap<>();
        badEntityView.put("name", "bad_view");
        badEntityView.put("entity", "nonexistent_entity");
        Block report1 = new Block("badReport", "report", Map.of("views", List.of(badEntityView)));
        assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(report1), null)));

        Map<String, Object> validView = new HashMap<>();
        validView.put("name", "pipeline_report");
        validView.put("entity", "leads");
        validView.put("groupBy", List.of("stage"));
        validView.put("metrics", List.of(Map.of("fn", "count", "as", "leads_count")));
        Block validReport = new Block("validReport", "report", Map.of("views", List.of(validView)));
        assertDoesNotThrow(() -> validator.validate(crm(leads(), List.of(validReport), null)));
    }

    @Test
    void hooksMustReferenceExistingBlocksOrDeclaredEvents() {
        Map<String, Object> events = new HashMap<>();
        events.put("events", List.of("record.created"));
        Block webhook = new Block("pushEvents", "webhook_out", events);
        Entity hooked = new Entity("leads", leads().label(),
                List.of(new Field("name", "string", true, 100, null, null)),
                Map.of("onCreate", List.of("noSuchBlock")));
        assertThrows(BadRequestException.class, () -> validator.validate(
                crm(hooked, List.of(notifyBlock(), webhook), null)));
    }

    @Test
    void uiViewMustResolveToEntityOrReportView() {
        assertThrows(BadRequestException.class, () -> validator.validate(
                crm(leads(), List.of(notifyBlock(), reportBlock()),
                        new Ui(List.of("registry:ghosts")))));
        assertThrows(BadRequestException.class, () -> validator.validate(
                crm(leads(), List.of(notifyBlock(), reportBlock()),
                        new Ui(List.of("report:ghost-view")))));
    }

    @Test
    void rbacCapabilityKeysAreValidated() {
        Map<String, List<String>> rbac = new HashMap<>();
        rbac.put("moderate", List.of("WORKSPACE_ADMIN"));
        Manifest bad = new Manifest("bizapp.v1", "crm", new Localized("x", "x"),
                1, null, rbac, List.of(leads()), List.of(), null);
        assertThrows(BadRequestException.class, () -> validator.validate(bad));
    }

    @Test
    void duplicateFieldsAreRejected() {
        Entity dup = new Entity("leads", leads().label(), List.of(
                new Field("name", "string", true, 100, null, null),
                new Field("name", "date", false, null, null, null)),
                Map.of());
        assertThrows(BadRequestException.class,
                () -> validator.validate(crm(dup, List.of(), null)));
    }

    @Test
    void manifestFieldLookupHelperWorks() {
        Manifest manifest = crm(leads(), List.of(), null);
        assertEquals("enum", manifest.entityField("leads", "stage"));
        assertEquals(null, manifest.entityField("leads", "ghost"));
        assertFalse(manifest.block("notifyOwner").isPresent());
    }

    @Test
    void submitIsAValidRbacCapability() {
        Map<String, List<String>> rbac = new HashMap<>(RBAC);
        rbac.put("submit", List.of("MEMBER"));
        Manifest manifest = new Manifest("bizapp.v1", "crm", new Localized("CRM Lite", "CRM Lite"),
                1, "briefcase", rbac, List.of(leads()), List.of(), null);
        assertDoesNotThrow(() -> validator.validate(manifest));
    }

    @Test
    void onlyOneApprovalBlockIsSupported() {
        Block first = new Block("approval1", "approval_workitem", Map.of(
                "bpmnTemplate", "processes/bizapp-single-approval.bpmn20.xml",
                "candidateRole", "WORKSPACE_ADMIN"));
        Block second = new Block("approval2", "approval_workitem", Map.of(
                "bpmnTemplate", "processes/bizapp-single-approval.bpmn20.xml",
                "candidateRole", "WORKSPACE_ADMIN"));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(first, second), null)));
        assertTrue(exception.getMessage().contains("only one approval_workitem"), exception.getMessage());
    }

    @Test
    void duplicateBlockIdsAreRejected() {
        Block duplicate = new Block("notifyOwner", "notify", Map.of("to", List.of("creator")));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(notifyBlock(), duplicate), null)));
        assertTrue(exception.getMessage().contains("duplicate block id"), exception.getMessage());
    }

    @Test
    void hookTargetsMustBeExecutableBlockTypes() {
        Entity hooked = new Entity("leads", leads().label(), leads().fields(),
                Map.of("onCreate", List.of("leadPipeline")));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(hooked, List.of(reportBlock(), notifyBlock()), null)));
        assertTrue(exception.getMessage().contains("cannot run as a lifecycle hook"), exception.getMessage());
    }

    @Test
    void approvalBlockCannotRunOnDecide() {
        Block approval = new Block("approval1", "approval_workitem", Map.of(
                "bpmnTemplate", "processes/bizapp-single-approval.bpmn20.xml",
                "candidateRole", "WORKSPACE_ADMIN"));
        Entity hooked = new Entity("leads", leads().label(),
                List.of(new Field("name", "string", true, 100, null, null)),
                Map.of("onDecide", List.of("approval1")));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(hooked, List.of(approval), null)));
        assertTrue(exception.getMessage().contains("cannot run onDecide"), exception.getMessage());
    }

    @Test
    void notifyRecipientsAreValidatedAgainstTheManifest() {
        Block accepted = new Block("notifyOwner", "notify", Map.of(
                "to", List.of("creator", "record.email", "config.notifyEmail", "ops@example.com")));
        assertDoesNotThrow(() -> validator.validate(crm(leads(), List.of(accepted), null)));

        Block rejected = new Block("notifyOwner", "notify", Map.of("to", List.of("somebody")));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(rejected), null)));
        assertTrue(exception.getMessage().contains("unsupported notify recipient"), exception.getMessage());
    }

    @Test
    void approvalCandidateRoleMustBeGrantedByRbacApprove() {
        Map<String, List<String>> rbac = new HashMap<>(RBAC);
        rbac.put("approve", List.of("ORG_OWNER"));
        Block approval = new Block("approval1", "approval_workitem", Map.of(
                "bpmnTemplate", "processes/bizapp-single-approval.bpmn20.xml",
                "candidateRole", "WORKSPACE_ADMIN"));
        Manifest manifest = new Manifest("bizapp.v1", "crm", new Localized("CRM Lite", "CRM Lite"),
                1, "briefcase", rbac, List.of(leads()), List.of(approval), null);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(manifest));
        assertTrue(exception.getMessage().contains("is not granted by rbac.approve"), exception.getMessage());

        Block defaultCandidate = new Block("approval1", "approval_workitem", Map.of(
                "bpmnTemplate", "processes/bizapp-single-approval.bpmn20.xml"));
        Manifest defaulted = new Manifest("bizapp.v1", "crm", new Localized("CRM Lite", "CRM Lite"),
                1, "briefcase", rbac, List.of(leads()), List.of(defaultCandidate), null);
        assertThrows(BadRequestException.class, () -> validator.validate(defaulted),
                "candidateRole defaults to WORKSPACE_ADMIN, which this approve list does not grant");
    }

    @Test
    void typedStorageIsRejectedBecauseNoTypedStoreExists() {
        Manifest typed = new Manifest("bizapp.v1", "crm", new Localized("CRM", "CRM"), 1,
                "briefcase", "typed", RBAC, List.of(leads()), List.of(), null);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(typed));
        assertTrue(exception.getMessage().contains("storage: typed is not available"),
                exception.getMessage());
    }

    @Test
    void entityLabelIsRequired() {
        Entity unlabeled = new Entity("leads", null,
                List.of(new Field("name", "string", true, 100, null, null)), Map.of());
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(unlabeled, List.of(), null)));
        assertTrue(exception.getMessage().contains("requires label.vi and label.en"),
                exception.getMessage());
    }

    @Test
    void containsFilterRequiresAStringField() {
        Map<String, Object> view = new HashMap<>();
        view.put("name", "pipeline");
        view.put("entity", "leads");
        view.put("fields", List.of("name"));
        view.put("filters", List.of(Map.of("field", "stage", "op", "contains", "value", "NEW")));
        Block report = new Block("leadPipeline", "report", Map.of("views", List.of(view)));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(leads(), List.of(report), null)));
        assertTrue(exception.getMessage().contains("contains requires a string field"),
                exception.getMessage());
    }

    private static Entity readings() {
        return new Entity("readings", new Localized("Số đọc", "Readings"), List.of(
                new Field("device_code", "string", true, 64, null, null),
                new Field("temperature", "number", false, null, null, null),
                new Field("humidity", "number", false, null, null, null),
                new Field("reported_at", "date", false, null, null, null)),
                Map.of());
    }

    /**
     * The composer writes MQTT connectors without ever opening the JSON tab;
     * this is the exact shape its form produces.
     */
    @Test
    void acceptsComposerMqttConnectorManifest() {
        Map<String, Object> mapping = new HashMap<>();
        mapping.put("device_code", "/device");
        mapping.put("temperature", "/data/temperature");
        mapping.put("humidity", "/data/humidity");
        mapping.put("reported_at", "/reported_at");

        Map<String, Object> sink = new HashMap<>();
        sink.put("type", "record");
        sink.put("entity", "readings");
        sink.put("mapping", mapping);
        sink.put("dedupeKey", List.of("device_code", "reported_at"));

        Map<String, Object> schedule = new HashMap<>();
        schedule.put("every", "PT1M");
        schedule.put("entity", "readings");
        schedule.put("select", Map.of("device_code", "room-01"));
        schedule.put("limit", 10);

        Map<String, Object> params = new HashMap<>();
        params.put("protocol", "mqtt");
        params.put("brokerUrl", "tcp://localhost:1883");
        params.put("topic", "openvie/demo/telemetry");
        params.put("qos", 1);
        params.put("maxMessages", 1);
        params.put("credentialRef", "local-mqtt");
        params.put("sink", sink);
        params.put("schedule", schedule);
        params.put("egress", Map.of("allowedHosts", List.of("localhost")));

        Block mqtt = new Block("mqttBlockId", "external_call", params);
        Manifest manifest = new Manifest("bizapp.v1", "telemetry",
                new Localized("Đo đạc", "Telemetry"), 1, "activity", RBAC,
                List.of(readings()), List.of(mqtt), null);

        assertDoesNotThrow(() -> validator.validate(manifest));
    }

    @Test
    void rejectsHttpConnectorThatOnlyCarriesMqttAddressing() {
        Map<String, Object> params = new HashMap<>();
        params.put("protocol", "http");
        params.put("brokerUrl", "tcp://localhost:1883");
        params.put("topic", "openvie/demo/telemetry");
        Block wrong = new Block("mqttBlockId", "external_call", params);
        Manifest manifest = new Manifest("bizapp.v1", "telemetry",
                new Localized("Đo đạc", "Telemetry"), 1, "activity", RBAC,
                List.of(readings()), List.of(wrong), null);

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(manifest));
        assertTrue(exception.getMessage().contains("external_call (http) requires url"),
                exception.getMessage());
    }

    @Test
    void notifyRecordFieldMustExistOnTheHookingEntity() {
        Entity hooked = new Entity("leads", leads().label(), leads().fields(),
                Map.of("onCreate", List.of("notifyOwner")));
        Block accepted = new Block("notifyOwner", "notify", Map.of("to", List.of("record.email")));
        assertDoesNotThrow(() -> validator.validate(crm(hooked, List.of(accepted), null)));

        Block missing = new Block("notifyOwner", "notify", Map.of("to", List.of("record.nope")));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> validator.validate(crm(hooked, List.of(missing), null)));
        assertTrue(exception.getMessage().contains("unsupported notify recipient"),
                exception.getMessage());
    }
}
