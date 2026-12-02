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

import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import en from "../../messages/en.json";
import vi from "../../messages/vi.json";
import {
  BLOCK_PARAM_GROUPS,
  handledTopLevelKeys,
  paramGroupsFor,
  visibleParamFields,
  type ParamField,
} from "./bizapp-param-catalog";

function catalogFields(type: string): ParamField[] {
  return (BLOCK_PARAM_GROUPS[type] ?? []).flatMap((group) => group.fields);
}

function lookup(catalog: unknown, key: string): unknown {
  return key.split(".").reduce<unknown>((cursor, segment) => {
    if (!cursor || typeof cursor !== "object") return undefined;
    return (cursor as Record<string, unknown>)[segment];
  }, catalog);
}

const COMPOSER_EN = (en as { BizApps: { composer: Record<string, unknown> } }).BizApps.composer;
const COMPOSER_VI = (vi as { BizApps: { composer: Record<string, unknown> } }).BizApps.composer;

const BLOCK_TYPES = Object.keys(BLOCK_PARAM_GROUPS);

describe("bizapp param catalog", () => {
  it("has no duplicate path inside a block type", () => {
    for (const type of BLOCK_TYPES) {
      const paths = catalogFields(type).map((field) => field.path);
      expect(new Set(paths).size, `${type} repeats a path`).toBe(paths.length);
    }
  });

  it("only addresses top-level keys declared by the block contract", () => {
    for (const type of BLOCK_TYPES) {
      const schemaPath = resolve(
        dirname(fileURLToPath(import.meta.url)),
        `../../../contracts/bizapp/blocks/${type}.schema.json`,
      );
      const schema = JSON.parse(readFileSync(schemaPath, "utf8")) as {
        properties?: Record<string, unknown>;
      };
      const declared = new Set(Object.keys(schema.properties ?? {}));
      for (const field of catalogFields(type)) {
        const topLevel = field.path.split(".")[0];
        expect(declared.has(topLevel), `${type}.${field.path} is not in the schema`).toBe(true);
      }
    }
  });

  it("resolves every label in English and Vietnamese", () => {
    for (const type of BLOCK_TYPES) {
      const keys = [
        ...(BLOCK_PARAM_GROUPS[type] ?? []).map((group) => group.labelKey),
        ...catalogFields(type).map((field) => field.labelKey),
      ];
      for (const key of keys) {
        expect(typeof lookup(COMPOSER_EN, key), `en ${key}`).toBe("string");
        expect(typeof lookup(COMPOSER_VI, key), `vi ${key}`).toBe("string");
      }
    }
  });

  it("describes both protocols for external calls", () => {
    const fields = visibleParamFields("external_call", { protocol: "mqtt" });
    const paths = fields.map((field) => field.path);

    expect(paths).toEqual(expect.arrayContaining(["brokerUrl", "topic", "qos", "maxMessages"]));
    expect(paths).not.toContain("url");
    expect(paths).not.toContain("bodyTemplate");
    expect(paths).toContain("credentialRef");

    const http = visibleParamFields("external_call", { protocol: "http" })
      .map((field) => field.path);
    expect(http).toEqual(expect.arrayContaining(["url", "method", "bodyTemplate"]));
    expect(http).not.toContain("brokerUrl");
  });

  it("treats a missing protocol as http", () => {
    const paths = visibleParamFields("external_call", {}).map((field) => field.path);
    expect(paths).toContain("url");
    expect(paths).not.toContain("brokerUrl");
    expect(paths).toContain("credentialRef");
  });

  it("marks unsupported knowledge_base params as unhandled", () => {
    const handled = handledTopLevelKeys("knowledge_base");
    expect(handled.has("graphExtraction")).toBe(true);
    expect(handled.has("ocrEnabled")).toBe(false);
  });

  it("keeps dedicated keys out of the catalog groups they replace", () => {
    expect(handledTopLevelKeys("notify").has("to")).toBe(true);
    expect(handledTopLevelKeys("report").has("views")).toBe(true);
    expect(handledTopLevelKeys("webhook_out").has("events")).toBe(true);
    expect(paramGroupsFor("webhook_out")).toEqual([]);
  });
});
