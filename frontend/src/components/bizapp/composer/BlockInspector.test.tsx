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
import type { BizAppBlock, BizAppEntity } from "@/types";
import { BlockInspector } from "./BlockInspector";

const ENTITIES: BizAppEntity[] = [
  { name: "requests", label: { en: "Requests" }, fields: [{ name: "title", type: "string" }] },
];

function renderInspector(
  block: BizAppBlock,
  extra: Partial<Parameters<typeof BlockInspector>[0]> = {},
) {
  const onChange = vi.fn();
  const onRenameBlock = vi.fn();
  const view = render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <BlockInspector
        block={block}
        onChange={onChange}
        onRenameBlock={onRenameBlock}
        entities={ENTITIES}
        blocks={[block]}
        {...extra}
      />
    </NextIntlClientProvider>,
  );
  return { onChange, onRenameBlock, ...view };
}

describe("BlockInspector dedicated sections", () => {
  it("edits the approval SLA through the catalog", () => {
    const { onChange } = renderInspector({
      id: "approval1",
      type: "approval_workitem",
      params: { bpmnTemplate: "processes/bizapp-single-approval.bpmn20.xml" },
    });

    fireEvent.change(screen.getByLabelText("Reminder after"), {
      target: { value: "PT12H" },
    });

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: expect.objectContaining({ sla: { reminder: "PT12H" } }),
    }));
  });

  it("adds a custom webhook event and rejects duplicates", () => {
    const { onChange } = renderInspector({
      id: "webhook1",
      type: "webhook_out",
      params: { events: ["record.created"] },
    });

    const input = screen.getByLabelText("Custom event name");
    fireEvent.change(input, { target: { value: "record.approved" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: expect.objectContaining({
        events: ["record.created", "record.approved"],
      }),
    }));

    fireEvent.change(input, { target: { value: "record.created" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(screen.getByRole("alert")).toHaveTextContent("That name is already used.");
  });

  it("toggles graph extraction for knowledge base blocks", () => {
    const { onChange } = renderInspector({
      id: "knowledge1",
      type: "knowledge_base",
      params: {},
    });

    fireEvent.click(screen.getByRole("checkbox", { name: "Extract a knowledge graph" }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: { graphExtraction: true },
    }));
  });

  it("warns about unsupported ocrEnabled with a delete action", () => {
    const { onChange } = renderInspector({
      id: "knowledge1",
      type: "knowledge_base",
      params: { ocrEnabled: true },
    });

    expect(screen.getByText("ocrEnabled is not supported by this build")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Delete parameter" }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ params: {} }));
  });
});

describe("BlockInspector unknown params", () => {
  it("adds and deletes an unknown top-level param", () => {
    const { onChange } = renderInspector({
      id: "knowledge1",
      type: "knowledge_base",
      params: { graphExtraction: true, legacyFlag: "x" },
    });

    fireEvent.change(screen.getByLabelText("legacyFlag"), { target: { value: "y" } });
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: { graphExtraction: true, legacyFlag: "y" },
    }));

    fireEvent.click(screen.getByRole("button", { name: "Delete parameter legacyFlag" }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: { graphExtraction: true },
    }));

    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "custom" } });
    fireEvent.change(screen.getByLabelText("Value"), { target: { value: "v" } });
    fireEvent.click(screen.getByRole("button", { name: "Add parameter" }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: { graphExtraction: true, legacyFlag: "x", custom: "v" },
    }));
  });

  it("applies the full params JSON", () => {
    const { onChange } = renderInspector({
      id: "knowledge1",
      type: "knowledge_base",
      params: { graphExtraction: false },
    });

    fireEvent.click(screen.getByRole("button", { name: "Edit all params as JSON" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Raw params JSON" }), {
      target: { value: "{\"graphExtraction\":true,\"retry\":{\"maxAttempts\":2}}" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));

    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({
      params: { graphExtraction: true, retry: { maxAttempts: 2 } },
    }));
  });

  it("renames the block id through the header field", () => {
    const { onRenameBlock } = renderInspector({
      id: "knowledge1",
      type: "knowledge_base",
      params: {},
    });

    const input = screen.getByLabelText("Block ID");
    fireEvent.change(input, { target: { value: "kb_main" } });
    fireEvent.blur(input);

    expect(onRenameBlock).toHaveBeenCalledWith("knowledge1", "kb_main");
  });
});
