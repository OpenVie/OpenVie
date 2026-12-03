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

import { describe, expect, it } from "vitest";
import type { BizAppManifest } from "@/types";
import { manifestToGraph, graphToManifest } from "@/components/bizapp/composer/graph-manifest";
import {
  ensureAssistantView,
  removeBlockFromManifest,
  removeEntityFromManifest,
  renameBlockIdInManifest,
  renameEntityInManifest,
  renameFieldInManifest,
} from "./bizapp-manifest-edit";

function manifest(): BizAppManifest {
  return {
    schema: "bizapp.v1",
    kind: "purchase-approval",
    name: { vi: "Duyệt mua sắm", en: "Purchase approval" },
    version: 1,
    rbac: {},
    entities: [
      {
        name: "requests",
        label: { vi: "Yêu cầu", en: "Requests" },
        fields: [{ name: "title", type: "string" }],
        hooks: { onCreate: ["approval1", "notify1"] },
      },
      {
        name: "vendors",
        label: { vi: "Nhà cung cấp", en: "Vendors" },
        fields: [{ name: "name", type: "string" }],
      },
    ],
    blocks: [
      {
        id: "approval1",
        type: "approval_workitem",
        params: { bpmnTemplate: "processes/bizapp-single-approval.bpmn20.xml" },
      },
      {
        id: "notify1",
        type: "notify",
        params: { to: ["creator"] },
      },
      {
        id: "report1",
        type: "report",
        params: {
          views: [
            { name: "requests_by_status", entity: "requests" },
            { name: "vendors", entity: "vendors" },
          ],
        },
      },
      { id: "assistant1", type: "assistant", params: {} },
    ],
    ui: {
      views: [
        "registry:requests",
        "form:requests",
        "timeline:requests",
        "registry:vendors",
        "report:requests_by_status",
        "report:vendors",
        "assistant:assistant1",
      ],
      layout: {
        requests: { x: 0, y: 0 },
        vendors: { x: 0, y: 1 },
        approval1: { x: 1, y: 0 },
      },
    },
  };
}

describe("bizapp manifest deletion", () => {
  it("removes entity views, report views and layout without touching other entities", () => {
    const next = removeEntityFromManifest(manifest(), "requests");

    expect(next.entities?.map((entity) => entity.name)).toEqual(["vendors"]);
    expect(next.ui?.views).toEqual([
      "registry:vendors",
      "report:vendors",
      "assistant:assistant1",
    ]);
    expect(next.ui?.layout).not.toHaveProperty("requests");
    expect(next.blocks?.find((block) => block.id === "report1")?.params?.views).toEqual([
      { name: "vendors", entity: "vendors" },
    ]);
  });

  it("removes a block, its hook targets, assistant tab and layout", () => {
    const next = removeBlockFromManifest(manifest(), "approval1");

    expect(next.blocks?.map((block) => block.id)).not.toContain("approval1");
    expect(next.entities?.[0].hooks).toEqual({ onCreate: ["notify1"] });
    expect(next.ui?.layout).not.toHaveProperty("approval1");
    expect(next.ui?.views).toContain("assistant:assistant1");
  });

  it("adds an assistant runtime tab once and keeps it idempotent", () => {
    const first = ensureAssistantView(manifest(), "assistant2");
    const second = ensureAssistantView(first, "assistant2");

    expect(first.ui?.views).toContain("assistant:assistant2");
    expect(second.ui?.views.filter((view) => view === "assistant:assistant2"))
      .toHaveLength(1);
  });

  it("clears an assistant knowledge-base link when that block is deleted", () => {
    const linked = manifest();
    linked.blocks?.push({ id: "knowledge1", type: "knowledge_base", params: {} });
    const assistant = linked.blocks?.find((block) => block.id === "assistant1");
    if (assistant) assistant.params = { ...assistant.params, knowledgeBaseBlock: "knowledge1" };

    const next = removeBlockFromManifest(linked, "knowledge1");

    expect(next.blocks?.some((block) => block.id === "knowledge1")).toBe(false);
    expect(next.blocks?.find((block) => block.id === "assistant1")?.params)
      .not.toHaveProperty("knowledgeBaseBlock");
  });

  it("drops the report block when its last view is removed with an entity", () => {
    const reportOnly = manifest();
    reportOnly.blocks = reportOnly.blocks?.filter((block) => block.id !== "report1");
    reportOnly.blocks?.push({
      id: "report1",
      type: "report",
      params: { views: [{ name: "vendors", entity: "vendors" }] },
    });

    const next = removeEntityFromManifest(reportOnly, "vendors");

    expect(next.blocks?.some((block) => block.id === "report1")).toBe(false);
    expect(next.ui?.views).not.toContain("report:vendors");
  });
});

function editable(): BizAppManifest {
  return {
    schema: "bizapp.v1",
    kind: "telemetry",
    name: { en: "Telemetry" },
    conversational: {
      actions: { query: ["show {temperature} for {device_code}"] },
    },
    entities: [
      {
        name: "readings",
        label: { en: "Readings" },
        fields: [
          { name: "device_code", type: "string" },
          { name: "temperature", type: "number" },
          { name: "site", type: "ref", entity: "sites" },
        ],
        knowledge: { project: true, titleField: "device_code", fields: ["device_code", "temperature"] },
        hooks: { onCreate: ["mqtt1", "notify1"], onUpdate: ["webhook_out:custom"] },
      },
      {
        name: "sites",
        label: { en: "Sites" },
        fields: [
          { name: "name", type: "string" },
          { name: "reading", type: "ref", entity: "readings" },
        ],
      },
    ],
    blocks: [
      {
        id: "mqtt1",
        type: "external_call",
        params: {
          protocol: "mqtt",
          brokerUrl: "tcp://localhost:1883",
          topic: "telemetry",
          bodyTemplate: "{{record.temperature}}",
          sink: {
            type: "record",
            entity: "readings",
            mapping: { temperature: "/temp", device_code: "/device" },
            dedupeKey: ["device_code"],
          },
          schedule: {
            every: "PT1M",
            entity: "readings",
            select: { device_code: "room-01" },
          },
        },
      },
      {
        id: "notify1",
        type: "notify",
        params: {
          to: ["creator", "record.device_code"],
          title: "Hot {{record.temperature}}",
          subject: "{{temperature}} at {{device_code}}",
        },
      },
      {
        id: "report1",
        type: "report",
        params: {
          views: [{
            name: "by_site",
            entity: "readings",
            fields: ["temperature"],
            groupBy: ["device_code"],
            metrics: [{ fn: "avg", field: "temperature", as: "avg_temp" }],
            filters: [{ field: "device_code", op: "eq", value: "room-01" }],
            orderBy: [{ by: "temperature", dir: "desc" }],
          }],
        },
      },
      { id: "assistant1", type: "assistant", params: { knowledgeBaseBlock: "kb1" } },
      { id: "kb1", type: "knowledge_base", params: { graphExtraction: true } },
    ],
    ui: {
      views: [
        "registry:readings",
        "form:readings",
        "timeline:readings",
        "report:by_site",
        "assistant:assistant1",
      ],
      layout: { readings: { x: 0, y: 0 }, mqtt1: { x: 1, y: 0 } },
    },
  };
}

describe("bizapp entity renames", () => {
  it("rewrites ref fields, layout, tabs, connectors and report views", () => {
    const next = renameEntityInManifest(editable(), "readings", "measurements");

    expect(next.entities?.map((entity) => entity.name)).toEqual(["measurements", "sites"]);
    expect(next.entities?.[1].fields?.[1]).toEqual({
      name: "reading",
      type: "ref",
      entity: "measurements",
    });
    expect(next.entities?.[0].fields?.[2].entity).toBe("sites");
    expect(next.entities?.[0].hooks).toEqual({
      onCreate: ["mqtt1", "notify1"],
      onUpdate: ["webhook_out:custom"],
    });
    expect(next.ui?.views?.slice(0, 3)).toEqual([
      "registry:measurements",
      "form:measurements",
      "timeline:measurements",
    ]);
    expect(next.ui?.layout).toHaveProperty("measurements");
    expect(next.ui?.layout).not.toHaveProperty("readings");

    const connector = next.blocks?.find((block) => block.id === "mqtt1");
    expect(connector?.params?.sink).toEqual(expect.objectContaining({ entity: "measurements" }));
    expect(connector?.params?.schedule).toEqual(expect.objectContaining({ entity: "measurements" }));
    expect(next.blocks?.find((block) => block.id === "report1")?.params?.views)
      .toEqual([expect.objectContaining({ entity: "measurements" })]);
  });

  it("refuses blank, unchanged and colliding names", () => {
    const manifest = editable();
    expect(renameEntityInManifest(manifest, "readings", "readings")).toBe(manifest);
    expect(renameEntityInManifest(manifest, "readings", "  ")).toBe(manifest);
    expect(renameEntityInManifest(manifest, "readings", "sites")).toBe(manifest);
    expect(renameEntityInManifest(manifest, "ghost", "other")).toBe(manifest);
  });
});

describe("bizapp field renames", () => {
  it("rewrites mappings, templates, notify params, reports and examples", () => {
    const next = renameFieldInManifest(editable(), "readings", "temperature", "temp_c");
    const readings = next.entities?.find((entity) => entity.name === "readings");

    expect(readings?.fields?.map((field) => field.name)).toEqual([
      "device_code", "temp_c", "site",
    ]);
    expect(readings?.knowledge).toEqual({
      project: true,
      titleField: "device_code",
      fields: ["device_code", "temp_c"],
    });

    const connector = next.blocks?.find((block) => block.id === "mqtt1");
    expect(connector?.params?.sink).toEqual(expect.objectContaining({
      mapping: { temp_c: "/temp", device_code: "/device" },
      dedupeKey: ["device_code"],
    }));
    expect(connector?.params?.schedule).toEqual(expect.objectContaining({
      select: { device_code: "room-01" },
    }));
    expect(connector?.params?.bodyTemplate).toBe("{{record.temp_c}}");

    const notify = next.blocks?.find((block) => block.id === "notify1");
    expect(notify?.params?.title).toBe("Hot {{record.temp_c}}");
    expect(notify?.params?.subject).toBe("{{temp_c}} at {{device_code}}");
    expect(notify?.params?.to).toEqual(["creator", "record.device_code"]);

    const view = next.blocks?.find((block) => block.id === "report1")?.params?.views;
    expect(view).toEqual([{
      name: "by_site",
      entity: "readings",
      fields: ["temp_c"],
      groupBy: ["device_code"],
      metrics: [{ fn: "avg", field: "temp_c", as: "avg_temp" }],
      filters: [{ field: "device_code", op: "eq", value: "room-01" }],
      orderBy: [{ by: "temp_c", dir: "desc" }],
    }]);
    expect(next.conversational?.actions?.query).toEqual([
      "show {temp_c} for {device_code}",
    ]);
  });

  it("refuses a field name that already exists on the entity", () => {
    const manifest = editable();
    expect(renameFieldInManifest(manifest, "readings", "temperature", "device_code"))
      .toBe(manifest);
    expect(renameFieldInManifest(manifest, "readings", "ghost", "other")).toBe(manifest);
  });
});

describe("bizapp block renames", () => {
  it("rewrites hooks, layout, assistant tabs and knowledge links", () => {
    const renamedBlock = renameBlockIdInManifest(editable(), "mqtt1", "mqtt_main");
    expect(renamedBlock.blocks?.map((block) => block.id))
      .toEqual(["mqtt_main", "notify1", "report1", "assistant1", "kb1"]);
    expect(renamedBlock.entities?.[0].hooks).toEqual({
      onCreate: ["mqtt_main", "notify1"],
      // Event targets are not block ids and must survive the rename.
      onUpdate: ["webhook_out:custom"],
    });
    expect(renamedBlock.ui?.layout).toHaveProperty("mqtt_main");
    expect(renamedBlock.ui?.layout).not.toHaveProperty("mqtt1");

    const renamedKnowledge = renameBlockIdInManifest(renamedBlock, "kb1", "kb_main");
    expect(renamedKnowledge.blocks?.find((block) => block.id === "assistant1")?.params)
      .toEqual({ knowledgeBaseBlock: "kb_main" });

    const renamedAssistant = renameBlockIdInManifest(renamedKnowledge, "assistant1", "assistant_main");
    expect(renamedAssistant.ui?.views).toContain("assistant:assistant_main");
  });

  it("refuses duplicate and blank block ids", () => {
    const manifest = editable();
    expect(renameBlockIdInManifest(manifest, "mqtt1", "notify1")).toBe(manifest);
    expect(renameBlockIdInManifest(manifest, "mqtt1", "")).toBe(manifest);
  });
});

describe("bizapp rename round trip", () => {
  it("keeps renamed entities, blocks and hooks through the graph", () => {
    const renamed = renameBlockIdInManifest(
      renameEntityInManifest(editable(), "readings", "measurements"),
      "mqtt1",
      "mqtt_main",
    );
    const graph = manifestToGraph(renamed);
    const roundTripped = graphToManifest(graph.nodes, graph.edges, renamed);

    expect(roundTripped.entities?.map((entity) => entity.name))
      .toEqual(["measurements", "sites"]);
    expect(roundTripped.blocks?.map((block) => block.id))
      .toEqual(["mqtt_main", "notify1", "report1", "assistant1", "kb1"]);
    // The canvas derives hooks from edges, so only executable targets survive
    // a graph round trip; the direct rename test covers event targets.
    expect(roundTripped.entities?.[0].hooks).toEqual({
      onCreate: ["mqtt_main", "notify1"],
    });
    expect(roundTripped.blocks?.find((block) => block.id === "mqtt_main")?.params?.sink)
      .toEqual(expect.objectContaining({ entity: "measurements" }));
  });
});
