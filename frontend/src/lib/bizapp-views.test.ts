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
import { buildView, parseView, VIEW_PREFIXES, viewTargets } from "./bizapp-views";

function manifest(): BizAppManifest {
  return {
    schema: "bizapp.v1",
    kind: "crm",
    name: { en: "CRM" },
    entities: [
      { name: "leads", label: { en: "Leads" }, fields: [] },
      { name: "deals", label: { en: "Deals" }, fields: [] },
    ],
    blocks: [
      {
        id: "report1",
        type: "report",
        params: { views: [{ name: "pipeline", entity: "leads" }] },
      },
      { id: "assistant1", type: "assistant", params: {} },
    ],
    ui: { views: [] },
  };
}

describe("bizapp view strings", () => {
  it("parses known prefixes and rejects malformed views", () => {
    expect(parseView("registry:leads")).toEqual({
      raw: "registry:leads",
      prefix: "registry",
      target: "leads",
    });
    expect(parseView("assistant:assistant1")).toEqual({
      raw: "assistant:assistant1",
      prefix: "assistant",
      target: "assistant1",
    });
    expect(parseView("unknown:leads")).toBeNull();
    expect(parseView("registry:")).toBeNull();
    expect(parseView("leads")).toBeNull();
  });

  it("builds every prefix back into its raw form", () => {
    for (const prefix of VIEW_PREFIXES) {
      expect(parseView(buildView(prefix, "target"))).toEqual({
        raw: `${prefix}:target`,
        prefix,
        target: "target",
      });
    }
  });

  it("derives entity, report and assistant targets from the manifest", () => {
    expect(viewTargets(manifest())).toEqual({
      entities: ["leads", "deals"],
      reports: ["pipeline"],
      assistants: ["assistant1"],
    });
  });
});
