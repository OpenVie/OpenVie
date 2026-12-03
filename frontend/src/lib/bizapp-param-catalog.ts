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

import { firstParamSegment, getParamValue, inferExternalCallProtocol } from "@/lib/bizapp-params";

/**
 * The single UI description of every block param. The backend validator stays
 * authoritative for cross-field rules (sink targets, egress, schedules); this
 * catalog only decides how a param is presented, so a new param is added once
 * here instead of in a hand-written form section.
 */

export type ParamKind =
  | "text"
  | "textarea"
  | "number"
  | "boolean"
  | "select"
  | "duration"
  | "stringList"
  | "hostList"
  | "pointerMap"
  | "fieldMap"
  | "selectMap"
  | "credential"
  | "entitySelect"
  | "fieldSelect"
  | "blockSelect"
  | "json";

export interface ParamField {
  path: string;
  kind: ParamKind;
  labelKey: string;
  required?: boolean;
  enum?: readonly string[];
  min?: number;
  max?: number;
  default?: unknown;
  maxItems?: number;
  visibleWhen?: (params: Record<string, unknown>) => boolean;
  /** Entity name used by fieldMap/selectMap to resolve their field options. */
  entityPath?: string;
  formats?: readonly string[] | ((params: Record<string, unknown>) => readonly string[]);
}

export interface ParamGroup {
  id: string;
  labelKey: string;
  /** A whole section can disappear with the selected protocol (`auth`). */
  visibleWhen?: (params: Record<string, unknown>) => boolean;
  fields: ParamField[];
}

const isProtocol = (protocol: "http" | "mqtt") => (params: Record<string, unknown>) =>
  inferExternalCallProtocol(params) === protocol;

const authTypeIs = (type: string) => (params: Record<string, unknown>) =>
  (getParamValue(params, "auth.type") ?? "header") === type;

const sinkTypeIs = (type: string) => (params: Record<string, unknown>) =>
  (getParamValue(params, "sink.type") ?? "field") === type;

const EXTERNAL_CALL_GROUPS: ParamGroup[] = [
  {
    id: "connection",
    labelKey: "params.groups.connection",
    fields: [
      {
        path: "protocol",
        kind: "select",
        labelKey: "params.protocol",
        enum: ["http", "mqtt"],
        default: "http",
        required: true,
      },
      { path: "url", kind: "text", labelKey: "params.url", visibleWhen: isProtocol("http") },
      {
        path: "method",
        kind: "select",
        labelKey: "params.method",
        enum: ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE"],
        default: "POST",
        visibleWhen: isProtocol("http"),
      },
      {
        path: "brokerUrl",
        kind: "text",
        labelKey: "params.brokerUrl",
        visibleWhen: isProtocol("mqtt"),
      },
      { path: "topic", kind: "text", labelKey: "params.topic", visibleWhen: isProtocol("mqtt") },
      {
        path: "qos",
        kind: "number",
        labelKey: "params.qos",
        min: 0,
        max: 1,
        default: 1,
        visibleWhen: isProtocol("mqtt"),
      },
      {
        path: "maxMessages",
        kind: "number",
        labelKey: "params.maxMessages",
        min: 1,
        max: 100,
        default: 1,
        visibleWhen: isProtocol("mqtt"),
      },
    ],
  },
  {
    id: "auth",
    labelKey: "params.groups.auth",
    visibleWhen: isProtocol("http"),
    fields: [
      {
        path: "auth.type",
        kind: "select",
        labelKey: "params.auth.type",
        enum: ["header", "hmac", "oauth2"],
        default: "header",
      },
      {
        path: "auth.header",
        kind: "text",
        labelKey: "params.auth.header",
        visibleWhen: authTypeIs("hmac"),
      },
      {
        path: "auth.timestampHeader",
        kind: "text",
        labelKey: "params.auth.timestampHeader",
        visibleWhen: authTypeIs("hmac"),
      },
      {
        path: "auth.secretRef",
        kind: "credential",
        labelKey: "params.auth.secretRef",
        formats: ["hmac"],
        visibleWhen: authTypeIs("hmac"),
      },
      {
        path: "auth.tokenUrl",
        kind: "text",
        labelKey: "params.auth.tokenUrl",
        visibleWhen: authTypeIs("oauth2"),
      },
      {
        path: "auth.scope",
        kind: "text",
        labelKey: "params.auth.scope",
        visibleWhen: authTypeIs("oauth2"),
      },
      {
        path: "auth.credentialRef",
        kind: "credential",
        labelKey: "params.auth.credentialRef",
        formats: ["oauth2"],
        visibleWhen: authTypeIs("oauth2"),
      },
    ],
  },
  {
    id: "request",
    labelKey: "params.groups.request",
    fields: [
      {
        path: "credentialRef",
        kind: "credential",
        labelKey: "params.credentialRef",
        // MQTT credentials address the broker; HTTP header auth uses a normal
        // API credential. hmac/oauth2 have their own dedicated reference.
        visibleWhen: (params) =>
          inferExternalCallProtocol(params) === "mqtt" || authTypeIs("header")(params),
        formats: (params) =>
          inferExternalCallProtocol(params) === "mqtt"
            ? ["mqtt"]
            : ["api_key", "bearer", "basic"],
      },
      {
        path: "bodyTemplate",
        kind: "textarea",
        labelKey: "params.bodyTemplate",
        visibleWhen: isProtocol("http"),
      },
      { path: "responseMap", kind: "pointerMap", labelKey: "params.responseMap", maxItems: 8 },
    ],
  },
  {
    id: "sink",
    labelKey: "params.groups.sink",
    fields: [
      {
        path: "sink.type",
        kind: "select",
        labelKey: "params.sink.type",
        enum: ["field", "record"],
        default: "field",
      },
      {
        path: "sink.entity",
        kind: "entitySelect",
        labelKey: "params.sink.entity",
        visibleWhen: sinkTypeIs("record"),
      },
      { path: "sink.mapping", kind: "fieldMap", labelKey: "params.sink.mapping" },
      {
        path: "sink.dedupeKey",
        kind: "stringList",
        labelKey: "params.sink.dedupeKey",
        maxItems: 5,
        visibleWhen: sinkTypeIs("record"),
      },
    ],
  },
  {
    id: "schedule",
    labelKey: "params.groups.schedule",
    fields: [
      { path: "schedule.every", kind: "duration", labelKey: "params.schedule.every" },
      { path: "schedule.entity", kind: "entitySelect", labelKey: "params.schedule.entity" },
      {
        path: "schedule.select",
        kind: "selectMap",
        labelKey: "params.schedule.select",
        entityPath: "schedule.entity",
        maxItems: 5,
      },
      {
        path: "schedule.limit",
        kind: "number",
        labelKey: "params.schedule.limit",
        min: 1,
        max: 500,
        default: 50,
      },
    ],
  },
  {
    id: "advanced",
    labelKey: "params.groups.advanced",
    fields: [
      {
        path: "timeout.connectMs",
        kind: "number",
        labelKey: "params.timeout.connectMs",
        min: 100,
        max: 60000,
        default: 10000,
      },
      {
        path: "timeout.readMs",
        kind: "number",
        labelKey: "params.timeout.readMs",
        min: 100,
        max: 60000,
        default: 15000,
      },
      {
        path: "retry.maxAttempts",
        kind: "number",
        labelKey: "params.retry.maxAttempts",
        min: 1,
        max: 10,
        default: 3,
      },
      {
        path: "retry.backoff",
        kind: "duration",
        labelKey: "params.retry.backoff",
        default: "PT10S",
      },
      { path: "egress.allowedHosts", kind: "hostList", labelKey: "params.egress.allowedHosts" },
    ],
  },
];

export const BLOCK_PARAM_GROUPS: Record<string, ParamGroup[]> = {
  external_call: EXTERNAL_CALL_GROUPS,
  approval_workitem: [
    {
      id: "sla",
      labelKey: "params.groups.sla",
      fields: [
        { path: "sla.reminder", kind: "duration", labelKey: "params.sla.reminder" },
        { path: "sla.escalation", kind: "duration", labelKey: "params.sla.escalation" },
      ],
    },
  ],
  notify: [
    {
      id: "message",
      labelKey: "params.groups.message",
      fields: [
        { path: "title", kind: "text", labelKey: "params.title", max: 200 },
        { path: "subject", kind: "text", labelKey: "params.subject", max: 200 },
      ],
    },
  ],
  knowledge_base: [
    {
      id: "knowledge",
      labelKey: "params.groups.knowledge",
      fields: [
        { path: "graphExtraction", kind: "boolean", labelKey: "params.graphExtraction" },
      ],
    },
  ],
  assistant: [
    {
      id: "assistant",
      labelKey: "params.groups.assistant",
      fields: [
        { path: "instructions", kind: "textarea", labelKey: "params.instructions", max: 2000 },
        { path: "knowledgeBaseBlock", kind: "blockSelect", labelKey: "params.knowledgeBaseBlock" },
      ],
    },
  ],
  webhook_out: [],
  report: [],
};

/**
 * Keys rendered by a dedicated control instead of the catalog. Every other
 * key falls through to the unknown-params editor so nothing becomes invisible.
 */
export const DEDICATED_KEYS: Record<string, ReadonlySet<string>> = {
  approval_workitem: new Set(["bpmnTemplate", "candidateRole"]),
  notify: new Set(["to"]),
  webhook_out: new Set(["events"]),
  report: new Set(["views"]),
  knowledge_base: new Set(),
  assistant: new Set(),
  external_call: new Set(),
};

export function paramGroupsFor(type: string): ParamGroup[] {
  return BLOCK_PARAM_GROUPS[type] ?? [];
}

export function visibleParamFields(
  type: string,
  params: Record<string, unknown>,
): ParamField[] {
  return paramGroupsFor(type)
    .filter((group) => !group.visibleWhen || group.visibleWhen(params))
    .flatMap((group) => group.fields)
    .filter((field) => !field.visibleWhen || field.visibleWhen(params));
}

export function handledTopLevelKeys(type: string): ReadonlySet<string> {
  const handled = new Set(DEDICATED_KEYS[type] ?? []);
  for (const group of paramGroupsFor(type)) {
    for (const field of group.fields) handled.add(firstParamSegment(field.path));
  }
  return handled;
}
