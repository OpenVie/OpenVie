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
import bundled from "@/lib/bizapp/blocks.v1.json";

/**
 * The frontend build only sees `./frontend`, so the canonical catalog is
 * copied next to the registry. The API reads the canonical file at runtime;
 * this test is the drift guard that keeps both copies identical.
 */
describe("bizapp block registry parity", () => {
  it("matches the canonical contracts copy byte for byte in shape", () => {
    const canonicalPath = resolve(
      dirname(fileURLToPath(import.meta.url)),
      "../../../contracts/bizapp/blocks.v1.json",
    );
    const canonical = JSON.parse(readFileSync(canonicalPath, "utf8"));

    expect(bundled).toEqual(canonical);
  });
});
