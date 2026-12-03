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

import com.openvie.api.common.exception.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Configuration
@Profile({"dev", "test"})
public class OpenApiConfig {

    private static final String BEARER_AUTH = "bearerAuth";
    private static final String ERROR_SCHEMA = "ErrorResponse";
    private static final String CHAT_ERROR_SCHEMA = "ChatErrorResponse";

    private static final Map<String, String> PARAMETER_DESCRIPTIONS = Map.ofEntries(
            Map.entry("page", "Zero-based page index. Defaults to 0."),
            Map.entry("size", "Page size. The endpoint caps oversized values."),
            Map.entry("limit", "Maximum number of items to return."),
            Map.entry("offset", "Zero-based result offset."),
            Map.entry("after", "Return messages after this sequence number; 0 starts at the oldest message."),
            Map.entry("cursor", "Opaque cursor from the previous page's `X-Next-Cursor` header."),
            Map.entry("q", "Case-insensitive search text."),
            Map.entry("query", "Case-insensitive search text."),
            Map.entry("status", "Filter by status; the accepted values are endpoint-specific."),
            Map.entry("type", "Filter by resource type."),
            Map.entry("sort", "Sort field accepted by the endpoint."),
            Map.entry("direction", "Sort direction: `asc` or `desc`."),
            Map.entry("include_system", "Include system-owned documents (default false)."),
            Map.entry("includeArchived", "Include archived records (default false)."),
            Map.entry("includeFinished", "Include finished workflow processes (default false)."),
            Map.entry("format", "Export format: `csv` or `xlsx`."),
            Map.entry("locale", "Export header locale: `vi` or `en`."),
            Map.entry("uploaded_from", "Inclusive ISO-8601 lower bound on upload time."),
            Map.entry("uploaded_to", "Inclusive ISO-8601 upper bound on upload time."),
            Map.entry("activity_from", "Inclusive ISO-8601 lower bound on last activity."),
            Map.entry("activity_to", "Inclusive ISO-8601 upper bound on last activity."),
            Map.entry("definitionKey", "Flowable process-definition key."),
            Map.entry("latest_version_only", "Only the latest version of each process definition (default true)."),
            Map.entry("unassigned", "Only unassigned tasks (default false)."),
            Map.entry("assignee", "Filter tasks by assignee user id."),
            Map.entry("dataset", "Lakehouse dataset name (default `chat_analytics`)."),
            Map.entry("token", "Invitation token."),
            Map.entry("file", "Document file sent as `multipart/form-data`."),
            Map.entry("knowledgeBaseId", "Target knowledge base id."),
            Map.entry("kind", "BizApp kind declared by the installed manifest."),
            Map.entry("entity", "Entity name declared by the installed manifest."),
            Map.entry("viewName", "Declared report view name."),
            Map.entry("recordId", "BizApp record id."),
            Map.entry("templateRef", "`platform:<kind>` or a company template UUID."),
            Map.entry("templateId", "Company template UUID."),
            Map.entry("credentialId", "Credential-vault entry id."),
            Map.entry("documentId", "Document id."),
            Map.entry("mediaId", "Citation media asset id."),
            Map.entry("sessionId", "Chat session id."),
            Map.entry("taskId", "Workflow task id."),
            Map.entry("processId", "Workflow process id."),
            Map.entry("processInstanceId", "Flowable process-instance id."),
            Map.entry("workspaceId", "Workspace id."),
            Map.entry("userId", "User id."),
            Map.entry("invitationId", "Invitation id."),
            Map.entry("keyId", "API key id."),
            Map.entry("endpointId", "Webhook endpoint id."),
            Map.entry("channelId", "Notification channel id."),
            Map.entry("path.type", "Notification channel type."),
            Map.entry("path.id", "Resource identifier."),
            Map.entry("X-Request-ID", "Optional client correlation id echoed by the server when available."),
            Map.entry("Idempotency-Key", "Optional idempotency key; replaying the same key returns the original turn."),
            Map.entry("X-Refresh-Token", "Refresh token for the header-based server-to-server refresh flow."),
            Map.entry("refresh_token", "HttpOnly refresh-token cookie used by browser clients.")
    );

    private static final Map<String, Object> PARAMETER_EXAMPLES = Map.ofEntries(
            Map.entry("page", 0),
            Map.entry("size", 20),
            Map.entry("limit", 50),
            Map.entry("offset", 0),
            Map.entry("after", 0),
            Map.entry("direction", "asc"),
            Map.entry("include_system", false),
            Map.entry("includeArchived", false),
            Map.entry("includeFinished", false),
            Map.entry("format", "csv"),
            Map.entry("locale", "en"),
            Map.entry("latest_version_only", true),
            Map.entry("unassigned", false),
            Map.entry("dataset", "chat_analytics")
    );

    @Bean
    public GroupedOpenApi publicApi(@Value("${openapi.service.api-docs}") String apiDocs) {
        return GroupedOpenApi.builder()
                .group(apiDocs)
                .packagesToScan("com.openvie.api")
                .addOpenApiCustomizer(documentationCustomizer())
                .build();
    }

    @Bean
    public OpenAPI openAPI(
            @Value("${openapi.service.title}") String title,
            @Value("${openapi.service.version}") String version,
            @Value("${openapi.service.server}") String serverUrl
    ) {
        return new OpenAPI()
                .servers(List.of(new Server().url(serverUrl)))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        BEARER_AUTH,
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT or API key (`ovk_...`)")
                                                .description("Send the internal JWT or an organization API key "
                                                        + "(`ovk_...`) as `Authorization: Bearer <token>`.")
                                )
                )
                // No global security requirement: each controller declares
                // @SecurityRequirement(name = "bearerAuth") itself, so public
                // auth/setup endpoints show up unlocked in Swagger UI.
                .info(new Info().title(title)
                        .description("OpenVie API — multi-workspace document intelligence. "
                                + "Authenticate with a Bearer JWT from `/api/v1/auth/login` (or `sso/exchange`, `refresh`, "
                                + "`workspaces/switch`), or with an organization API key (`Authorization: Bearer ovk_...`). "
                                + "The active workspace (tenant), user, and role are resolved from the token on every "
                                + "request — no tenant header is used. Endpoints marked with a padlock require this "
                                + "scheme; public auth and setup endpoints are unlocked. Most failures answer with the "
                                + "standard error body (timestamp, status, path, error, message); chat resources answer "
                                + "with `{\"error\": {\"code\", \"message\", \"request_id\"}}`.")
                        .version(version)
                        .license(new License().name("Apache-2.0").url("https://www.apache.org/licenses/LICENSE-2.0"))
                );
    }

    /**
     * Fills the documentation gaps that are uniform across controllers:
     * parameter descriptions/examples, common auth/error responses, the error
     * component schemas, and JSON content for raw Lakehouse responses.
     *
     * <p>Endpoint-specific success responses and domain rules stay on the
     * controllers; this customizer only adds what every operation needs.
     */
    @Bean
    public OpenApiCustomizer documentationCustomizer() {
        return openApi -> {
            ensureErrorSchemas(openApi);
            reorderTags(openApi);
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, pathItem) ->
                    pathItem.readOperationsMap().forEach((method, operation) -> {
                        addParameterDescriptions(operation);
                        addCommonResponses(path, operation);
                        addLakehouseContent(path, operation);
                    }));
        };
    }

    /** BizApp sections are the product's primary data surface; keep them ahead of Documents. */
    private void reorderTags(OpenAPI openApi) {
        if (openApi.getTags() == null || openApi.getTags().isEmpty()) {
            return;
        }
        List<Tag> bizApps = new ArrayList<>();
        List<Tag> rest = new ArrayList<>();
        for (Tag tag : openApi.getTags()) {
            String name = tag.getName();
            if (name != null && name.startsWith("BizApp")) {
                bizApps.add(tag);
            } else {
                rest.add(tag);
            }
        }
        bizApps.sort(Comparator.comparingInt(tag -> "BizApps".equals(tag.getName()) ? 0 : 1));
        List<Tag> ordered = new ArrayList<>(bizApps.size() + rest.size());
        ordered.addAll(bizApps);
        ordered.addAll(rest);
        openApi.setTags(ordered);
    }

    private void ensureErrorSchemas(OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        Components components = openApi.getComponents();
        if (components.getSchemas() == null) {
            components.setSchemas(new LinkedHashMap<>());
        }
        components.getSchemas().putIfAbsent(ERROR_SCHEMA, readSchema(ErrorResponse.class, ERROR_SCHEMA));
        components.getSchemas().putIfAbsent(CHAT_ERROR_SCHEMA, chatErrorSchema());
    }

    private Schema<?> readSchema(Class<?> type, String name) {
        Map<String, Schema> schemas = ModelConverters.getInstance().read(type);
        Schema<?> schema = schemas.get(name);
        return schema != null ? schema : new ObjectSchema();
    }

    private Schema<?> chatErrorSchema() {
        ObjectSchema details = new ObjectSchema();
        details.setDescription("Stable chat error details.");
        details.addProperty("code", new StringSchema().description("Stable error code."));
        details.addProperty("message", new StringSchema().description("Human-readable error message."));
        details.addProperty("request_id", new StringSchema().description("Request correlation id, when available."));
        ObjectSchema envelope = new ObjectSchema();
        envelope.setDescription("Chat error envelope.");
        envelope.addProperty("error", details);
        return envelope;
    }

    private void addParameterDescriptions(Operation operation) {
        if (operation.getParameters() == null) {
            return;
        }
        for (Parameter parameter : operation.getParameters()) {
            if (parameter.getDescription() == null || parameter.getDescription().isBlank()) {
                String description = PARAMETER_DESCRIPTIONS.get(
                        parameter.getIn() + "." + parameter.getName());
                if (description == null) {
                    description = PARAMETER_DESCRIPTIONS.get(parameter.getName());
                }
                if (description == null) {
                    description = "path".equals(parameter.getIn())
                            ? "Path identifier."
                            : "Query parameter.";
                }
                parameter.setDescription(description);
            }
            Object example = PARAMETER_EXAMPLES.get(parameter.getName());
            if (example != null && parameter.getExample() == null) {
                parameter.setExample(example);
            }
        }
    }

    private void addCommonResponses(String path, Operation operation) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }
        boolean chat = path.startsWith("/api/v1/chat");
        String errorSchema = chat ? CHAT_ERROR_SCHEMA : ERROR_SCHEMA;
        boolean secured = operation.getSecurity() != null && !operation.getSecurity().isEmpty();

        if (secured) {
            responses.putIfAbsent("401", errorResponse("Missing or invalid bearer credentials.", errorSchema));
            responses.putIfAbsent("403", errorResponse("Caller lacks the required role or workspace membership.", errorSchema));
        }
        if (operation.getRequestBody() != null
                || (operation.getParameters() != null && !operation.getParameters().isEmpty())) {
            responses.putIfAbsent("400", errorResponse("Request validation failed.", errorSchema));
        }
        responses.putIfAbsent("429", errorResponse("Rate limit exceeded.", errorSchema));
        responses.putIfAbsent("500", errorResponse("Internal server error.", errorSchema));
    }

    private ApiResponse errorResponse(String description, String schemaName) {
        Schema<?> schema = new Schema<>();
        schema.set$ref("#/components/schemas/" + schemaName);
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json", new MediaType().schema(schema)));
    }

    private void addLakehouseContent(String path, Operation operation) {
        if (!path.startsWith("/api/v1/analytics/lakehouse")) {
            return;
        }
        if (operation.getResponses() != null) {
            ApiResponse ok = operation.getResponses().get("200");
            if (ok != null && ok.getContent() == null) {
                ok.setContent(new Content().addMediaType(
                        "application/json",
                        new MediaType().schema(new ObjectSchema().description("Lakehouse JSON result."))));
            }
            if (path.endsWith("/health")) {
                operation.getResponses().putIfAbsent("503",
                        errorResponse("Lakehouse engine is unavailable.", ERROR_SCHEMA));
            }
        }
    }
}
