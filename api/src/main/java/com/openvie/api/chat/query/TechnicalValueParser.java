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

import com.openvie.api.bizapp.api.BizAppRuntimeApi.EntityDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.FieldDetail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Language-neutral slot parser for values that have one canonical lexical
 * shape: ISO dates/times, emails, phone numbers and UUIDs.
 *
 * <p>Every natural-language rule (names, notes, booleans, "hôm nay", "thứ 2
 * tuần sau", honorific stripping) is gone on purpose: those are meaning, and the
 * slot agent resolves them from the manifest. What remains here is what a
 * deterministic parser can prove, so a record card still gets its ISO date and
 * email even when the model omitted them.
 *
 * <p>Fields are matched by their declared {@code type}/{@code format} only, in
 * manifest order, and a field that already has a value is never overwritten.
 */
public final class TechnicalValueParser {

    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    /** Permissive E.164/local shape; carrier prefixes are not encoded here. */
    private static final Pattern PHONE = Pattern.compile(
            "\\+?\\d[\\d\\s().-]{7,}\\d");

    private static final Pattern ISO_DATE = Pattern.compile(
            "\\b\\d{4}-\\d{2}-\\d{2}(?:T\\d{2}:\\d{2})?\\b");

    private TechnicalValueParser() {
    }

    /**
     * @param entities   the installed app's entity details
     * @param entityName target entity, matched exactly then case-insensitively
     * @return declared fields with parsed technical values; empty when the
     *         entity is unknown or nothing matched
     */
    public static Map<String, Object> extract(String content, List<EntityDetail> entities, String entityName) {
        if (content == null || content.isBlank() || entities == null || entityName == null) {
            return Map.of();
        }
        EntityDetail entity = findEntity(entityName, entities);
        if (entity == null || entity.fields() == null || entity.fields().isEmpty()) {
            return Map.of();
        }

        List<String> dates = matches(ISO_DATE, content);
        String email = firstMatch(EMAIL, content);
        String phone = firstMatch(PHONE, content);
        if (dates.isEmpty() && email == null && phone == null) {
            return Map.of();
        }

        Map<String, Object> extracted = new LinkedHashMap<>();
        int dateIndex = 0;
        for (FieldDetail field : entity.fields()) {
            if (field == null || field.name() == null || extracted.containsKey(field.name())) {
                continue;
            }
            if (isTemporal(field)) {
                if (dateIndex < dates.size()) {
                    extracted.put(field.name(), dates.get(dateIndex++));
                }
            } else if (isFormat(field, "email")) {
                if (email != null) {
                    extracted.put(field.name(), email);
                }
            } else if (isFormat(field, "phone")) {
                if (phone != null) {
                    extracted.put(field.name(), phone);
                }
            }
        }
        return extracted;
    }

    private static EntityDetail findEntity(String entityName, List<EntityDetail> entities) {
        for (EntityDetail entity : entities) {
            if (entity != null && entityName.equals(entity.name())) {
                return entity;
            }
        }
        for (EntityDetail entity : entities) {
            if (entity != null && entity.name() != null && entity.name().equalsIgnoreCase(entityName)) {
                return entity;
            }
        }
        return null;
    }

    private static boolean isTemporal(FieldDetail field) {
        String type = field.type();
        return type != null
                && ("date".equalsIgnoreCase(type) || "datetime".equalsIgnoreCase(type));
    }

    private static boolean isFormat(FieldDetail field, String format) {
        return field.format() != null && format.equalsIgnoreCase(field.format().toLowerCase(Locale.ROOT));
    }

    private static String firstMatch(Pattern pattern, String content) {
        Matcher matcher = pattern.matcher(content);
        return matcher.find() ? matcher.group().trim() : null;
    }

    private static List<String> matches(Pattern pattern, String content) {
        List<String> values = new ArrayList<>();
        Matcher matcher = pattern.matcher(content);
        while (matcher.find()) {
            values.add(matcher.group().trim());
        }
        return values;
    }
}
