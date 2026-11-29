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
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code meta.sha256} of every bundled marketplace template.
 *
 * <p>The digest is the SHA-256 of the canonical JSON of the {@code manifest}
 * object: sorted keys, ASCII-escaped strings, compact separators — i.e.
 * {@code json.dumps(manifest, ensure_ascii=True, sort_keys=True,
 * separators=(',', ':'))}. {@link #canonical(JsonNode)} reproduces that byte for
 * byte (including Python's lowercase four-hex-digit escapes and surrogate
 * pairs), so editing a template without recomputing its hash fails here.
 */
class TemplateChecksumTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void everyBundledTemplateHashMatchesItsManifest() throws Exception {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:marketplace/bizapps/*.json");
        assertTrue(resources.length >= 3, "bundled templates must ship (found " + resources.length + ")");

        for (Resource resource : resources) {
            String json = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            JsonNode envelope = mapper.readTree(json);
            String declared = envelope.path("meta").path("sha256").asText("");
            assertTrue(!declared.isBlank(), "meta.sha256 missing in " + resource.getFilename());

            String canonical = canonical(envelope.path("manifest"));
            assertEquals(declared, sha256(canonical),
                    "stale meta.sha256 in " + resource.getFilename()
                            + "; recompute it after editing the manifest");
        }
    }

    @Test
    void canonicalFormReproducesTheDocumentedPythonForm() {
        // Guards the canonicalizer itself, independent of the shipped templates.
        var node = mapper.createObjectNode();
        node.put("b", 2);
        node.put("a", "nghỉ phép");
        assertEquals("{\"a\":\"ngh\\u1ec9 ph\\u00e9p\",\"b\":2}", canonical(node));
    }

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /**
     * Python-compatible canonical JSON: keys sorted, compact separators, every
     * character outside printable ASCII written as a backslash-u escape.
     */
    static String canonical(JsonNode node) {
        if (node == null || node.isMissingNode()) {
            return "null";
        }
        if (node.isObject()) {
            TreeSet<String> keys = new TreeSet<>();
            node.fieldNames().forEachRemaining(keys::add);
            List<String> parts = new ArrayList<>(keys.size());
            for (String key : keys) {
                parts.add(escape(key) + ":" + canonical(node.get(key)));
            }
            return "{" + String.join(",", parts) + "}";
        }
        if (node.isArray()) {
            List<String> parts = new ArrayList<>(node.size());
            for (JsonNode element : node) {
                parts.add(canonical(element));
            }
            return "[" + String.join(",", parts) + "]";
        }
        if (node.isTextual()) {
            return escape(node.textValue());
        }
        return node.toString();
    }

    private static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (ch < 0x20 || ch > 0x7e) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
