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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openvie.api.bizapp.dto.BizAppManifest;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@code conversational.actions} is the manifest-level source of truth for the
 * intent router. These tests pin the contract guard (unknown action keys,
 * 20-example and 200-character limits), the DTO mapping, and the schema shape
 * that the leave app's entities rely on.
 */
class BizAppManifestActionsTest {

    private final BizAppManifestValidator validator = new BizAppManifestValidator();
    private final ObjectMapper mapper = new ObjectMapper();

    private Map<String, Object> manifestWithActions(Map<String, List<String>> actions) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema", "bizapp.v1");
        manifest.put("kind", "leave");
        manifest.put("name", Map.of("vi", "Nghỉ phép", "en", "Leave"));
        manifest.put("conversational", new LinkedHashMap<>(Map.of(
                "triggers", List.of("nghỉ phép"),
                "description", "Đơn xin nghỉ phép",
                "actions", actions)));
        manifest.put("entities", List.of(Map.of(
                "name", "leave_request",
                "label", Map.of("vi", "Đơn xin nghỉ", "en", "Leave request"),
                "fields", List.of(Map.of(
                        "name", "employee_name",
                        "type", "string",
                        "required", true,
                        "label", Map.of("vi", "Tên nhân viên", "en", "Employee name"))))));
        return manifest;
    }

    private static Map<String, List<String>> validActions() {
        Map<String, List<String>> actions = new LinkedHashMap<>();
        actions.put("query", List.of("ai đang nghỉ"));
        actions.put("create", List.of("tạo đơn nghỉ cho {employee_name}"));
        return actions;
    }

    @Test
    void acceptsValidActionsAndMissingActions() {
        assertEquals(List.of(), BizAppManifestKeys.unknownKeys(manifestWithActions(validActions())));

        Map<String, Object> withoutActions = manifestWithActions(Map.of());
        Map<String, Object> conversational = new LinkedHashMap<>();
        conversational.put("triggers", List.of("nghỉ phép"));
        conversational.put("description", "Đơn xin nghỉ phép");
        withoutActions.put("conversational", conversational);
        assertEquals(List.of(), BizAppManifestKeys.unknownKeys(withoutActions));
    }

    @Test
    void rejectsAnUnknownActionKey() {
        Map<String, List<String>> actions = new LinkedHashMap<>(validActions());
        actions.put("delete-everything", List.of("xóa hết"));

        List<String> messages = BizAppManifestKeys.unknownKeys(manifestWithActions(actions));

        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.get(0).contains("conversational.actions.delete-everything"), messages.get(0));
    }

    @Test
    void rejectsMoreThanTwentyExamples() {
        List<String> examples = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            examples.add("ví dụ " + i);
        }

        List<String> messages = BizAppManifestKeys.unknownKeys(
                manifestWithActions(Map.of("query", examples)));

        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.get(0).contains("conversational.actions.query"), messages.get(0));
        assertTrue(messages.get(0).contains("21"), messages.get(0));
    }

    @Test
    void rejectsAnOverlongExampleAndABlankExample() {
        String longExample = "a".repeat(201);

        List<String> longMessages = BizAppManifestKeys.unknownKeys(
                manifestWithActions(Map.of("query", List.of(longExample))));
        assertEquals(1, longMessages.size(), longMessages.toString());
        assertTrue(longMessages.get(0).contains("conversational.actions.query[0]"), longMessages.get(0));

        List<String> blankMessages = BizAppManifestKeys.unknownKeys(
                manifestWithActions(Map.of("query", List.of("  "))));
        assertEquals(1, blankMessages.size(), blankMessages.toString());
        assertTrue(blankMessages.get(0).contains("non-blank"), blankMessages.get(0));
    }

    @Test
    void rejectsANonArrayActionValue() {
        Map<String, Object> conversational = new LinkedHashMap<>();
        conversational.put("actions", Map.of("query", "ai đang nghỉ"));
        Map<String, Object> manifest = manifestWithActions(validActions());
        manifest.put("conversational", conversational);

        List<String> messages = BizAppManifestKeys.unknownKeys(manifest);

        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.get(0).contains("array of example strings"), messages.get(0));
    }

    @Test
    void dtoMapsActionsImmutably() {
        BizAppManifest.Conversational conversational = mapper.convertValue(
                Map.of("triggers", List.of("nghỉ phép"),
                        "description", "Đơn xin nghỉ phép",
                        "actions", validActions()),
                BizAppManifest.Conversational.class);

        assertEquals(validActions(), conversational.actions());
        assertEquals(List.of("nghỉ phép"), conversational.triggers());
    }

    @Test
    void entitiesMayDeclareRbac() {
        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("name", "leave_request");
        entity.put("label", Map.of("vi", "Đơn xin nghỉ", "en", "Leave request"));
        entity.put("rbac", Map.of("read", List.of("MEMBER"), "write", List.of("MEMBER")));
        entity.put("fields", List.of(Map.of(
                "name", "employee_name",
                "type", "string",
                "label", Map.of("vi", "Tên nhân viên", "en", "Employee name"))));
        Map<String, Object> manifest = manifestWithActions(validActions());
        manifest.put("entities", List.of(entity));

        assertEquals(List.of(), BizAppManifestKeys.unknownKeys(manifest));
        BizAppManifest.Manifest typed = mapper.convertValue(manifest, BizAppManifest.Manifest.class);
        assertDoesNotThrow(() -> validator.validate(typed));
        assertEquals(Map.of("read", List.of("MEMBER"), "write", List.of("MEMBER")),
                typed.entities().get(0).rbac());
    }

    @Test
    void schemaDeclaresActionsAndEntityRbac() throws Exception {
        // contracts/ sits next to api/ in the repository; skip when only the module is checked out.
        Path schemaPath = Path.of("..", "contracts", "bizapp", "bizapp.v1.schema.json");
        assumeTrue(Files.exists(schemaPath), "contracts schema not present at " + schemaPath);
        JsonNode schema = mapper.readTree(Files.readString(schemaPath));

        JsonNode conversational = schema.path("properties").path("conversational").path("properties");
        for (String action : List.of("query", "detail", "create", "update", "archive", "submit")) {
            assertEquals("#/$defs/actionExamples",
                    conversational.path("actions").path("properties").path(action).path("$ref").asText(),
                    "schema must declare conversational.actions." + action);
        }
        assertEquals(20, schema.path("$defs").path("actionExamples").path("maxItems").asInt());
        assertEquals(200, schema.path("$defs").path("actionExamples")
                .path("items").path("maxLength").asInt());
        assertFalse(schema.path("$defs").path("rbac").isMissingNode(),
                "entity rbac must be a named definition");
        assertEquals("#/$defs/rbac",
                schema.path("$defs").path("entity").path("properties").path("rbac").path("$ref").asText());
    }
}
