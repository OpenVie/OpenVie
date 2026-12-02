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

import type { BizAppField } from "@/types";

/** Mirrors `BizAppManifestValidator`: entity/field names are lowercase snakes. */
export const ENTITY_NAME_PATTERN = /^[a-z][a-z0-9_]{0,63}$/;
/** Block ids accept upper-case too (`approvalBlockId` is a valid manifest id). */
export const BLOCK_ID_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,63}$/;

export type RenameConflict = "invalid" | "duplicate" | null;

export function renameConflict(
  nextName: string,
  taken: ReadonlySet<string>,
  pattern: RegExp,
): RenameConflict {
  if (!pattern.test(nextName)) return "invalid";
  if (taken.has(nextName)) return "duplicate";
  return null;
}

/** Short field-name uniqueness helper for the enum option editor. */
export function nextOptionName(options: string[]): string {
  let index = 1;
  while (options.includes(`option${index}`)) index += 1;
  return `option${index}`;
}

export function fieldWithoutOptionLabels(
  field: BizAppField,
  optionLabels: NonNullable<BizAppField["optionLabels"]>,
): BizAppField {
  const next: BizAppField = { ...field, optionLabels };
  if (Object.keys(optionLabels).length === 0) delete next.optionLabels;
  return next;
}
