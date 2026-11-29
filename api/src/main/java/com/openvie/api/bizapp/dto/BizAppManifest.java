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

package com.openvie.api.bizapp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * The BizApp manifest ("bizapp.v1"), the declarative contract that defines a
 * Tier-3 business app: entities, executable blocks bound to existing platform
 * services, org RBAC, and the render order of runtime views.
 *
 * <p>Rich shapes (block params, report SQL) stay as raw maps: the manifest is
 * data, and {@code BizAppManifestValidator} — schema-wise the same trick
 * Flowise plays with {@code INodeParams[]} — is the only authority that makes
 * a manifest runnable.
 */
public final class BizAppManifest {

    public static final String SCHEMA = "bizapp.v1";

    private BizAppManifest() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Localized(String vi, String en) {
        @com.fasterxml.jackson.annotation.JsonCreator
        public static Localized of(Object val) {
            if (val instanceof String s) {
                return new Localized(s, s);
            }
            if (val instanceof Map<?, ?> m) {
                String vi = m.get("vi") != null ? String.valueOf(m.get("vi")) : (m.get("en") != null ? String.valueOf(m.get("en")) : "");
                String en = m.get("en") != null ? String.valueOf(m.get("en")) : vi;
                return new Localized(vi, en);
            }
            return new Localized("", "");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OptionDetail(
            String label,
            List<String> aliases
    ) {
        public OptionDetail {
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Field(
            String name,
            String type,
            String entity,
            Boolean required,
            Integer maxLen,
            String format,
            List<String> options,
            Boolean pii,
            Localized label,
            Map<String, OptionDetail> optionLabels) {
        public Field(String name, String type, Boolean required, Integer maxLen, String format, List<String> options) {
            this(name, type, null, required, maxLen, format, options, null, null, Map.of());
        }
        public Field(String name, String type, String entity, Boolean required, Integer maxLen, String format, List<String> options, Boolean pii, Localized label) {
            this(name, type, entity, required, maxLen, format, options, pii, label, Map.of());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KnowledgeConfig(
            Boolean project,
            String titleField,
            List<String> fields) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entity(
            String name,
            Localized label,
            List<Field> fields,
            KnowledgeConfig knowledge,
            Map<String, List<String>> rbac,
            Map<String, List<String>> hooks) {
        public Entity(String name, Localized label, List<Field> fields, KnowledgeConfig knowledge,
                Map<String, List<String>> hooks) {
            this(name, label, fields, knowledge, null, hooks);
        }

        public Entity(String name, Localized label, List<Field> fields, Map<String, List<String>> hooks) {
            this(name, label, fields, null, null, hooks);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Block(String id, String type, Map<String, Object> params) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ui(List<String> views, Map<String, Object> layout) {
        public Ui(List<String> views) {
            this(views, null);
        }
    }

    /**
     * Conversational metadata: the trigger phrases that name the app, a human
     * description, and per-action example utterances ({@code query}, {@code
     * detail}, {@code create}, {@code update}, {@code archive}, {@code submit}).
     * The action examples are the manifest-level source of truth the intent
     * model and the deterministic fallback matcher read; no action wording
     * lives in code. Examples may carry {@code {placeholder}} tokens.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Conversational(
            List<String> triggers,
            String description,
            Map<String, List<String>> actions
    ) {
        public Conversational {
            triggers = triggers == null ? List.of() : List.copyOf(triggers);
            actions = actions == null ? Map.of() : actions.entrySet().stream()
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(
                            Map.Entry::getKey,
                            entry -> entry.getValue() == null ? List.of() : List.copyOf(entry.getValue())));
        }

        public Conversational(List<String> triggers, String description) {
            this(triggers, description, Map.of());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Manifest(
            String schema,
            String kind,
            Localized name,
            Integer version,
            String icon,
            String storage,
            Map<String, List<String>> rbac,
            List<Entity> entities,
            List<Block> blocks,
            Ui ui,
            Conversational conversational) {
        public Manifest(String schema, String kind, Localized name, Integer version, String icon,
                Map<String, List<String>> rbac, List<Entity> entities, List<Block> blocks, Ui ui) {
            this(schema, kind, name, version, icon, null, rbac, entities, blocks, ui, null);
        }
        public Manifest(String schema, String kind, Localized name, Integer version, String icon, String storage,
                Map<String, List<String>> rbac, List<Entity> entities, List<Block> blocks, Ui ui) {
            this(schema, kind, name, version, icon, storage, rbac, entities, blocks, ui, null);
        }
        public String entityField(String entityName, String fieldName) {
            if (entities == null) {
                return null;
            }
            return entities.stream()
                    .filter(entity -> entityName.equals(entity.name()))
                    .flatMap(entity -> entity.fields() == null
                            ? java.util.stream.Stream.empty()
                            : entity.fields().stream())
                    .filter(field -> fieldName.equals(field.name()))
                    .map(Field::type)
                    .findFirst()
                    .orElse(null);
        }

        public java.util.Optional<Block> block(String blockId) {
            if (blocks == null) {
                return java.util.Optional.empty();
            }
            return blocks.stream().filter(block -> blockId.equals(block.id())).findFirst();
        }
    }
}
