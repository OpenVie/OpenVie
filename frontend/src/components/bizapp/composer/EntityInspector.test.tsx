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
import type { BizAppEntity } from "@/types";
import { EntityInspector } from "./EntityInspector";

function entity(overrides: Partial<BizAppEntity> = {}): BizAppEntity {
  return {
    name: "requests",
    label: { vi: "Yêu cầu", en: "Requests" },
    fields: [{ name: "title", type: "string", required: true }],
    ...overrides,
  };
}

function renderInspector(
  value: BizAppEntity,
  extra: Partial<Parameters<typeof EntityInspector>[0]> = {},
) {
  const onChange = vi.fn();
  const onRenameEntity = vi.fn();
  const onRenameField = vi.fn();
  const view = render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <EntityInspector
        entity={value}
        entities={[value, { name: "vendors", label: { en: "Vendors" }, fields: [] }]}
        onChange={onChange}
        onRenameEntity={onRenameEntity}
        onRenameField={onRenameField}
        {...extra}
      />
    </NextIntlClientProvider>,
  );
  return { onChange, onRenameEntity, onRenameField, ...view };
}

describe("EntityInspector renames", () => {
  it("commits an entity name on blur", () => {
    const { onRenameEntity } = renderInspector(entity());
    const input = screen.getByLabelText("Entity name");

    fireEvent.change(input, { target: { value: "cases" } });
    fireEvent.blur(input);

    expect(onRenameEntity).toHaveBeenCalledWith("requests", "cases");
  });

  it("rejects a duplicate entity name", () => {
    const { onRenameEntity } = renderInspector(entity());
    const input = screen.getByLabelText("Entity name");

    fireEvent.change(input, { target: { value: "vendors" } });
    fireEvent.blur(input);

    expect(onRenameEntity).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("That name is already used.");
    expect(input).toHaveValue("requests");
  });

  it("commits a field rename through the field callback", () => {
    const { onRenameField } = renderInspector(entity());
    const input = screen.getByLabelText("Field name");

    fireEvent.change(input, { target: { value: "subject" } });
    fireEvent.keyDown(input, { key: "Enter" });

    expect(onRenameField).toHaveBeenCalledWith("requests", "title", "subject");
  });
});

describe("EntityInspector field types", () => {
  it("initializes enum options and edits their label", () => {
    const first = renderInspector(entity());
    fireEvent.change(screen.getByLabelText("Field name title type"), {
      target: { value: "enum" },
    });
    expect(first.onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      fields: [expect.objectContaining({ type: "enum", options: ["option1", "option2"] })],
    }));
    first.unmount();

    const withOptions = renderInspector(entity({
      fields: [{ name: "stage", type: "enum", options: ["NEW", "DONE"] }],
    }));
    fireEvent.change(screen.getByLabelText("Label 1"), {
      target: { value: "New" },
    });
    expect(withOptions.onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      fields: [expect.objectContaining({
        options: ["NEW", "DONE"],
        optionLabels: { NEW: { label: "New" } },
      })],
    }));
  });

  it("drops the option label when an enum option is removed", () => {
    const { onChange } = renderInspector(entity({
      fields: [{
        name: "stage",
        type: "enum",
        options: ["NEW", "DONE"],
        optionLabels: { NEW: { label: "New" }, DONE: { label: "Done" } },
      }],
    }));

    fireEvent.click(screen.getByRole("button", { name: "Remove option 1" }));

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      fields: [expect.objectContaining({
        options: ["DONE"],
        optionLabels: { DONE: { label: "Done" } },
      })],
    }));
  });

  it("points a ref field at another entity", () => {
    const { onChange } = renderInspector(entity());
    fireEvent.change(screen.getByLabelText("Field name title type"), {
      target: { value: "ref" },
    });

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      fields: [expect.objectContaining({ type: "ref", entity: "vendors" })],
    }));
  });

  it("writes and clears string length and format", () => {
    const first = renderInspector(entity());
    fireEvent.change(screen.getByLabelText("Maximum length"), { target: { value: "120" } });
    expect(first.onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      fields: [expect.objectContaining({ maxLen: 120 })],
    }));
    first.unmount();

    const withFormat = renderInspector(entity({
      fields: [{ name: "email", type: "string", maxLen: 120, format: "email" }],
    }));
    fireEvent.change(screen.getByLabelText("Format"), { target: { value: "" } });
    expect(withFormat.onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      fields: [expect.objectContaining({ name: "email", type: "string" })],
    }));
  });
});

describe("EntityInspector knowledge and RBAC", () => {
  it("enables projection and selects its title field", () => {
    const toggled = renderInspector(entity());
    fireEvent.click(screen.getByRole("checkbox", {
      name: "Project records into the knowledge base",
    }));

    expect(toggled.onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      knowledge: { project: true },
    }));
    toggled.unmount();

    const projected = renderInspector(entity({ knowledge: { project: true } }));
    fireEvent.change(screen.getByLabelText("Title field"), { target: { value: "title" } });
    expect(projected.onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      knowledge: { project: true, titleField: "title" },
    }));
  });

  it("warns when read access does not cover every workspace role", () => {
    renderInspector(
      entity({ knowledge: { project: true } }),
      { rbac: { read: ["MEMBER"] } },
    );

    expect(screen.getByText(/requires read access/i)).toBeInTheDocument();
  });

  it("writes entity RBAC from the collapsible section", () => {
    const { onChange } = renderInspector(entity());
    fireEvent.click(screen.getByRole("checkbox", { name: "Write Member" }));

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      rbac: { write: ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"] },
    }));
  });
});
