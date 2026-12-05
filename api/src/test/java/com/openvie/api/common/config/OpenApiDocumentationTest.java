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

package com.openvie.api.common.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "flowable.async-executor-activate=false",
        "flowable.async-history-executor-activate=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiDocumentationTest {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void generatedDocumentContainsSharedParametersAndResponseMediaTypes() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs/api"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode doc = mapper.readTree(body);

        JsonNode page = findParameter(doc.at("/paths/~1api~1v1~1documents/get/parameters"), "page");
        assertNotNull(page);
        assertTrue(page.path("description").asText().contains("page index"), page.toString());
        assertTrue(doc.at("/paths/~1api~1v1~1documents/get/responses").has("429"));

        JsonNode documentId = findParameter(
                doc.at("/paths/~1api~1v1~1documents~1{documentId}/get/parameters"), "documentId");
        assertNotNull(documentId);
        assertTrue(documentId.path("description").asText().contains("Document id"), documentId.toString());

        assertTrue(doc.at("/paths/~1api~1v1~1documents~1{documentId}~1download/get/responses/200/content")
                .has("application/octet-stream"));
        assertTrue(doc.at("/paths/~1api~1v1~1chat~1sessions~1{sessionId}~1messages/post/responses/200/content")
                .has("text/event-stream"));
        assertTrue(doc.at("/paths/~1api~1v1~1bizapps~1drafts/get/security/0").has("bearerAuth"));
        assertTrue(doc.at("/components/schemas").has("ErrorResponse"));
        assertTrue(doc.at("/components/schemas").has("ChatErrorResponse"));
        assertTrue(indexOfTag(doc.at("/tags"), "BizApps") < indexOfTag(doc.at("/tags"), "Documents"));

        JsonNode createdHeaders = doc.at(
                "/paths/~1api~1v1~1bizapp-data~1{kind}~1{entity}/post/responses/201/headers");
        assertTrue(createdHeaders.has("ETag"), createdHeaders.toString());
        JsonNode replayHeaders = doc.at(
                "/paths/~1api~1v1~1bizapp-data~1{kind}~1{entity}/post/responses/200/headers");
        assertTrue(replayHeaders.has("ETag"), replayHeaders.toString());
        assertTrue(replayHeaders.has("Idempotent-Replay"), replayHeaders.toString());
        JsonNode recordHeaders = doc.at(
                "/paths/~1api~1v1~1bizapp-data~1{kind}~1{entity}~1{recordId}/get/responses/200/headers");
        assertTrue(recordHeaders.has("ETag"), recordHeaders.toString());
        JsonNode patchedHeaders = doc.at(
                "/paths/~1api~1v1~1bizapp-data~1{kind}~1{entity}~1{recordId}/patch/responses/200/headers");
        assertTrue(patchedHeaders.has("ETag"), patchedHeaders.toString());
    }

    private int indexOfTag(JsonNode tags, String name) {
        for (int i = 0; i < tags.size(); i++) {
            if (name.equals(tags.get(i).path("name").asText())) {
                return i;
            }
        }
        return -1;
    }

    private JsonNode findParameter(JsonNode parameters, String name) {
        for (JsonNode parameter : parameters) {
            if (name.equals(parameter.path("name").asText())) {
                return parameter;
            }
        }
        return null;
    }
}
