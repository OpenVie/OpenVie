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

package com.openvie.api.bizapp.service.knowledge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openvie.api.bizapp.repository.BizAppRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes projection state into {@code bizapp_records.runtime} without saving a
 * detached record snapshot. Projection runs asynchronously after commit, so a
 * whole-entity save can overwrite a newer payload written in the meantime.
 */
@Component
@RequiredArgsConstructor
public class BizAppProjectionStateWriter {

    private final BizAppRecordRepository recordRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public void mark(UUID recordId, String state) {
        Map<String, Object> knowledge = new LinkedHashMap<>();
        knowledge.put("state", state);
        knowledge.put("updatedAt", Instant.now().toString());
        try {
            recordRepository.updateKnowledgeRuntime(recordId, objectMapper.writeValueAsString(knowledge));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize projection state", ex);
        }
    }
}
