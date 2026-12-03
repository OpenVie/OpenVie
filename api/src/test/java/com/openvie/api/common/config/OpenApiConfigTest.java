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

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiConfigTest {

    private final OpenApiConfig config = new OpenApiConfig();

    @Test
    void fillsSharedParametersSecurityAndErrorSchemas() {
        OpenAPI api = new OpenAPI().paths(new Paths());

        Operation secured = operation("/api/v1/documents", true, "page");
        api.getPaths().addPathItem("/api/v1/documents", new PathItem().get(secured));

        Operation publicOp = operation("/api/v1/auth/login", false, "size");
        api.getPaths().addPathItem("/api/v1/auth/login", new PathItem().post(publicOp));

        Operation chat = operation("/api/v1/chat/sessions", true, "limit");
        api.getPaths().addPathItem("/api/v1/chat/sessions", new PathItem().post(chat));

        Operation lakehouse = operation("/api/v1/analytics/lakehouse/query", true, "dataset");
        api.getPaths().addPathItem("/api/v1/analytics/lakehouse/query", new PathItem().post(lakehouse));

        Operation lakehouseHealth = operation("/api/v1/analytics/lakehouse/health", true, null);
        api.getPaths().addPathItem("/api/v1/analytics/lakehouse/health", new PathItem().get(lakehouseHealth));

        config.documentationCustomizer().customise(api);

        Parameter page = secured.getParameters().get(0);
        assertEquals("Zero-based page index. Defaults to 0.", page.getDescription());
        assertEquals(0, page.getExample());
        assertTrue(secured.getResponses().containsKey("401"));
        assertTrue(secured.getResponses().containsKey("403"));
        assertTrue(secured.getResponses().containsKey("400"));
        assertTrue(secured.getResponses().containsKey("429"));
        assertTrue(secured.getResponses().containsKey("500"));
        assertFalse(publicOp.getResponses().containsKey("401"));
        assertTrue(publicOp.getResponses().containsKey("400"));

        assertEquals("#/components/schemas/ChatErrorResponse",
                chat.getResponses().get("400").getContent().get("application/json").getSchema().get$ref());

        MediaType lakehouseJson = lakehouse.getResponses().get("200").getContent().get("application/json");
        assertNotNull(lakehouseJson);
        assertNotNull(lakehouseHealth.getResponses().get("503"));

        assertNotNull(api.getComponents().getSchemas().get("ErrorResponse"));
        assertNotNull(api.getComponents().getSchemas().get("ChatErrorResponse"));
    }

    private Operation operation(String path, boolean secured, String queryParam) {
        Operation operation = new Operation()
                .responses(new ApiResponses().addApiResponse("200", new ApiResponse().description("OK")));
        if (secured) {
            operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
        }
        if (queryParam != null) {
            operation.addParametersItem(new Parameter().name(queryParam).in("query"));
        }
        return operation;
    }
}
