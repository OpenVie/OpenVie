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
import { ViewsEditor } from "./ViewsEditor";

function manifest(views: string[], entities = ["leads", "deals"]): BizAppManifest {
  return {
    schema: "bizapp.v1",
    kind: "crm",
    name: { en: "CRM" },
    entities: entities.map((name) => ({ name, label: { en: name }, fields: [] })),
    blocks: [
      {
        id: "report1",
        type: "report",
        params: { views: [{ name: "pipeline", entity: "leads" }] },
      },
      { id: "assistant1", type: "assistant", params: {} },
    ],
    ui: { views },
  };
}

function renderEditor(value: BizAppManifest, onChange = vi.fn()) {
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ViewsEditor manifest={value} onChange={onChange} />
    </NextIntlClientProvider>,
  );
  return onChange;
}

describe("ViewsEditor", () => {
  it("adds a view from the chosen prefix and target", () => {
    const onChange = renderEditor(manifest([]));

    fireEvent.change(screen.getByLabelText("View target (new)"), {
      target: { value: "leads" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Add view" }));

    expect(onChange).toHaveBeenCalledWith(["registry:leads"]);
  });

  it("prevents duplicate views", () => {
    renderEditor(manifest(["registry:leads"]));

    fireEvent.change(screen.getByLabelText("View target (new)"), {
      target: { value: "leads" },
    });

    expect(screen.getByRole("button", { name: "Add view" })).toBeDisabled();
  });

  it("reorders and removes editable rows", () => {
    const onChange = renderEditor(manifest(["registry:leads", "form:leads"]));

    fireEvent.click(screen.getByRole("button", { name: "Move down 1" }));
    expect(onChange).toHaveBeenLastCalledWith(["form:leads", "registry:leads"]);

    fireEvent.click(screen.getByRole("button", { name: "Remove 2" }));
    expect(onChange).toHaveBeenLastCalledWith(["registry:leads"]);
  });

  it("keeps report rows read-only", () => {
    renderEditor(manifest(["report:pipeline"]));

    expect(screen.getByLabelText("View type 1")).toBeDisabled();
    expect(screen.getByLabelText("View target 1")).toBeDisabled();
    expect(screen.getByText("Managed by the report builder")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Remove 1" })).not.toBeInTheDocument();
  });

  it("flags a target that no longer exists", () => {
    renderEditor(manifest(["registry:ghost"]));

    expect(screen.getByText("This view cannot be edited here.")).toBeInTheDocument();
    expect(screen.getByLabelText("View target 1")).toHaveValue("");
  });

  it("generates the default registry and form views", () => {
    const onChange = renderEditor(manifest([]));

    fireEvent.click(screen.getByRole("button", { name: "Add default views" }));

    expect(onChange).toHaveBeenCalledWith([
      "registry:leads",
      "form:leads",
      "registry:deals",
      "form:deals",
    ]);
  });

  it("caps the tab list at twenty views", () => {
    const entities = Array.from({ length: 20 }, (_, index) => `entity_${index}`);
    const views = entities.map((name) => `registry:${name}`);
    renderEditor(manifest(views, [...entities, "extra"]));

    fireEvent.change(screen.getByLabelText("View target (new)"), {
      target: { value: "extra" },
    });

    expect(screen.getByRole("button", { name: "Add view" })).toBeDisabled();
    expect(screen.getByText("Maximum 20 views.")).toBeInTheDocument();
  });
});
