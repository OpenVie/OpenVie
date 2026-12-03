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

import type { BizAppValidationIssue } from "@/types";

type InspectorNode =
  | { type: "entity"; name: string }
  | { type: "block"; id: string };

/**
 * Issues carry manifest paths (`blocks.mqtt1.params.sink`). Matching the exact
 * node prefix keeps a child issue on the node it belongs to instead of leaking
 * to every open inspector.
 */
export function issuesForNode(
  issues: BizAppValidationIssue[] | undefined,
  node: InspectorNode,
): BizAppValidationIssue[] {
  const prefix = node.type === "entity"
    ? `entities.${node.name}`
    : `blocks.${node.id}`;
  return (issues ?? []).filter(
    (issue) => issue.path === prefix || issue.path.startsWith(`${prefix}.`),
  );
}

/** Parameter paths (`sink.entity`) mapped to their last reported message. */
export function issueMessagesByParamPath(
  issues: BizAppValidationIssue[] | undefined,
  blockId: string,
): Record<string, string> {
  const prefix = `blocks.${blockId}.params.`;
  const messages: Record<string, string> = {};
  for (const issue of issues ?? []) {
    if (!issue.path.startsWith(prefix)) continue;
    const path = issue.path.slice(prefix.length);
    if (path.length === 0) continue;
    messages[path] = issue.message;
  }
  return messages;
}
