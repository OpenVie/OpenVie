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

import type { BizAppManifest } from "@/types";
import { reportViewsOf } from "@/lib/bizapp-report";

export const VIEW_PREFIXES = ["registry", "form", "timeline", "report", "assistant"] as const;
export type ViewPrefix = (typeof VIEW_PREFIXES)[number];

export interface ParsedView {
  raw: string;
  prefix: ViewPrefix;
  target: string;
}

/** `prefix:target`; the target may itself contain no colon, so split once. */
export function parseView(raw: string): ParsedView | null {
  const separator = raw.indexOf(":");
  if (separator <= 0) return null;
  const prefix = raw.slice(0, separator);
  const target = raw.slice(separator + 1);
  if (target.length === 0) return null;
  if (!(VIEW_PREFIXES as readonly string[]).includes(prefix)) return null;
  return { raw, prefix: prefix as ViewPrefix, target };
}

export function buildView(prefix: ViewPrefix, target: string): string {
  return `${prefix}:${target}`;
}

export function viewTargets(manifest: BizAppManifest): {
  entities: string[];
  reports: string[];
  assistants: string[];
} {
  const blocks = manifest.blocks ?? [];
  return {
    entities: (manifest.entities ?? []).map((entity) => entity.name),
    reports: blocks
      .filter((block) => block.type === "report")
      .flatMap((block) => reportViewsOf(block).map((view) => view.name)),
    assistants: blocks
      .filter((block) => block.type === "assistant")
      .map((block) => block.id),
  };
}
