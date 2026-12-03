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

import { fireEvent, render, screen } from "@testing-library/react";
import { NextIntlClientProvider } from "next-intl";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../../messages/en.json";
import type { BizAppManifest } from "@/types";
import { AppSettingsPanel } from "./AppSettingsPanel";

function manifest(overrides: Partial<BizAppManifest> = {}): BizAppManifest {
  return {
    schema: "bizapp.v1",
    kind: "crm",
    name: { en: "CRM" },
    version: 1,
    storage: "jsonb",
    entities: [{ name: "leads", label: { en: "Leads" }, fields: [] }],
    blocks: [],
    ui: { views: [] },
    ...overrides,
  };
}

function renderPanel(value: BizAppManifest) {
  const onChange = vi.fn();
  const view = render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <AppSettingsPanel manifest={value} onChange={onChange} />
    </NextIntlClientProvider>,
  );
  return { onChange, ...view };
}

describe("AppSettingsPanel metadata", () => {
  it("edits kind, version and icon", () => {
    const { onChange } = renderPanel(manifest());

    fireEvent.change(screen.getByLabelText("App kind"), {
      target: { value: "crm-suite" },
    });
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ kind: "crm-suite" }));

    fireEvent.change(screen.getByLabelText("Version"), { target: { value: "3" } });
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ version: 3 }));

    fireEvent.change(screen.getByLabelText("Icon"), { target: { value: "briefcase" } });
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ icon: "briefcase" }));
  });

  it("clears version and icon instead of storing empty values", () => {
    const { onChange } = renderPanel(manifest({ version: 2, icon: "briefcase" }));

    fireEvent.change(screen.getByLabelText("Version"), { target: { value: "" } });
    expect(onChange.mock.calls.at(-1)?.[0]).not.toHaveProperty("version");

    fireEvent.change(screen.getByLabelText("Icon"), { target: { value: "" } });
    expect(onChange.mock.calls.at(-1)?.[0]).not.toHaveProperty("icon");
  });

  it("shows storage and schema as read-only facts", () => {
    renderPanel(manifest());

    expect(screen.getByText("jsonb")).toBeInTheDocument();
    expect(screen.getByText("bizapp.v1")).toBeInTheDocument();
    expect(screen.queryByLabelText("Storage")).not.toBeInTheDocument();
  });
});

describe("AppSettingsPanel RBAC and views", () => {
  it("writes an explicit role array", () => {
    const { onChange } = renderPanel(manifest());

    fireEvent.click(screen.getByRole("checkbox", { name: "Write Member" }));

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      rbac: { write: ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"] },
    }));
  });

  it("warns when the approval role is not granted by approve", () => {
    renderPanel(manifest({
      rbac: { approve: ["ORG_OWNER"] },
      blocks: [{
        id: "approval1",
        type: "approval_workitem",
        params: { candidateRole: "WORKSPACE_ADMIN" },
      }],
    }));

    expect(screen.getByText(/not in it/)).toBeInTheDocument();
  });

  it("adds a view and keeps report tabs in sync", () => {
    const { onChange } = renderPanel(manifest({
      blocks: [{
        id: "report1",
        type: "report",
        params: { views: [{ name: "pipeline", entity: "leads" }] },
      }],
    }));

    fireEvent.change(screen.getByLabelText("View target (new)"), {
      target: { value: "leads" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Add view" }));

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      ui: expect.objectContaining({
        views: ["registry:leads", "report:pipeline"],
      }),
    }));
  });
});
