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
import type { BizAppCredentialView } from "@/types";
import type { ParamGroup } from "@/lib/bizapp-param-catalog";
import { paramGroupsFor } from "@/lib/bizapp-param-catalog";
import { ParamForm } from "./ParamForm";

function renderForm(
  groups: ParamGroup[],
  params: Record<string, unknown> = {},
  extra: Partial<Parameters<typeof ParamForm>[0]> = {},
) {
  const onChange = vi.fn();
  const view = render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ParamForm
        groups={groups}
        params={params}
        onChange={onChange}
        entities={[]}
        blocks={[]}
        idPrefix="test"
        {...extra}
      />
    </NextIntlClientProvider>,
  );
  return { onChange, ...view };
}

function groupWith(fields: ParamGroup["fields"]): ParamGroup[] {
  return [{ id: "test", labelKey: "params.groups.connection", fields }];
}

describe("ParamForm widgets", () => {
  it("writes text and deletes the key when the input is emptied", () => {
    const { onChange } = renderForm(
      groupWith([{ path: "url", kind: "text", labelKey: "params.url" }]),
      { url: "https://api.example.com" },
    );

    const input = screen.getByLabelText("API URL");
    fireEvent.change(input, { target: { value: "" } });
    expect(onChange).toHaveBeenLastCalledWith({});

    fireEvent.change(input, { target: { value: "https://other.example.com" } });
    expect(onChange).toHaveBeenLastCalledWith({ url: "https://other.example.com" });
  });

  it("writes numbers and deletes the key when cleared", () => {
    const written = renderForm(
      groupWith([{ path: "qos", kind: "number", labelKey: "params.qos", min: 0, max: 1 }]),
    );
    fireEvent.change(screen.getByLabelText("QoS"), { target: { value: "1" } });
    expect(written.onChange).toHaveBeenLastCalledWith({ qos: 1 });
    written.unmount();

    const cleared = renderForm(
      groupWith([{ path: "qos", kind: "number", labelKey: "params.qos", min: 0, max: 1 }]),
      { qos: 1 },
    );
    fireEvent.change(screen.getByLabelText("QoS"), { target: { value: "" } });
    expect(cleared.onChange).toHaveBeenLastCalledWith({});
  });

  it("adds and removes string list rows", () => {
    const { onChange } = renderForm(
      groupWith([{ path: "dedupeKey", kind: "stringList", labelKey: "params.sink.dedupeKey" }]),
      { dedupeKey: ["device_code"] },
    );

    fireEvent.click(screen.getByRole("button", { name: "Add Deduplication key" }));
    expect(onChange).toHaveBeenLastCalledWith({ dedupeKey: ["device_code", ""] });

    fireEvent.click(screen.getByRole("button", { name: "Remove 1" }));
    expect(onChange).toHaveBeenLastCalledWith({});
  });

  it("edits pointer map rows", () => {
    const { onChange } = renderForm(
      groupWith([{ path: "responseMap", kind: "pointerMap", labelKey: "params.responseMap" }]),
      { responseMap: { temperature: "/data/temp" } },
    );

    fireEvent.change(screen.getByRole("textbox", { name: "Response mapping Value 1" }), {
      target: { value: "/data/temperature" },
    });
    expect(onChange).toHaveBeenLastCalledWith({
      responseMap: { temperature: "/data/temperature" },
    });

    fireEvent.click(screen.getByRole("button", { name: "Add Response mapping" }));
    expect(onChange).toHaveBeenLastCalledWith({
      responseMap: { temperature: "/data/temp", key: "" },
    });
  });

  it("renders typed record-selection values and preserves siblings", () => {
    const entities = [{
      name: "devices",
      label: { en: "Devices" },
      fields: [
        { name: "enabled", type: "boolean" as const },
        { name: "name", type: "string" as const },
      ],
    }];
    const { onChange } = renderForm(
      groupWith([{
        path: "schedule.select",
        kind: "selectMap",
        labelKey: "params.schedule.select",
        entityPath: "schedule.entity",
      }]),
      { schedule: { entity: "devices", select: { enabled: true, name: "room" } } },
      { entities },
    );

    const enabled = screen.getByRole("combobox", { name: "Record selection Value 1" });
    expect(enabled).toHaveValue("true");

    fireEvent.change(enabled, { target: { value: "false" } });
    expect(onChange).toHaveBeenLastCalledWith({
      schedule: { entity: "devices", select: { enabled: false, name: "room" } },
    });

    fireEvent.change(screen.getByRole("textbox", { name: "Record selection Value 2" }), {
      target: { value: "lab" },
    });
    // Editing a sibling keeps the untouched boolean typed.
    expect(onChange).toHaveBeenLastCalledWith({
      schedule: { entity: "devices", select: { enabled: true, name: "lab" } },
    });
  });

  it("uses number and enum controls for typed selections", () => {
    const entities = [{
      name: "devices",
      label: { en: "Devices" },
      fields: [
        { name: "floor", type: "number" as const },
        { name: "mode", type: "enum" as const, options: ["AUTO", "MANUAL"] },
      ],
    }];
    const { onChange } = renderForm(
      groupWith([{
        path: "schedule.select",
        kind: "selectMap",
        labelKey: "params.schedule.select",
        entityPath: "schedule.entity",
      }]),
      { schedule: { entity: "devices", select: { floor: 3, mode: "AUTO" } } },
      { entities },
    );

    fireEvent.change(screen.getByRole("spinbutton", { name: "Record selection Value 1" }), {
      target: { value: "5" },
    });
    expect(onChange).toHaveBeenLastCalledWith({
      schedule: { entity: "devices", select: { floor: 5, mode: "AUTO" } },
    });

    fireEvent.change(screen.getByRole("combobox", { name: "Record selection Value 2" }), {
      target: { value: "MANUAL" },
    });
    expect(onChange).toHaveBeenLastCalledWith({
      schedule: { entity: "devices", select: { floor: 3, mode: "MANUAL" } },
    });
  });

  it("hides fields whose condition does not match", () => {
    renderForm(paramGroupsFor("external_call"), { protocol: "mqtt" });

    expect(screen.getByLabelText("Broker URL")).toBeInTheDocument();
    expect(screen.getByLabelText("Topic")).toBeInTheDocument();
    expect(screen.queryByLabelText("API URL")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Body template")).not.toBeInTheDocument();
  });

  it("filters credential suggestions by format and hints on a mismatch", () => {
    const credentials: BizAppCredentialView[] = [
      { id: "c1", name: "api-cred", format: "api_key", createdAt: "2026-01-01T00:00:00Z" },
      { id: "c2", name: "local-mqtt", format: "mqtt", createdAt: "2026-01-01T00:00:00Z" },
    ];
    const { container } = renderForm(
      groupWith([{
        path: "credentialRef",
        kind: "credential",
        labelKey: "params.credentialRef",
        formats: ["mqtt"],
      }]),
      { credentialRef: "api-cred" },
      { credentials },
    );

    const options = [...container.querySelectorAll("datalist option")];
    expect(options.map((option) => option.getAttribute("value"))).toEqual(["local-mqtt"]);
    expect(screen.getByText("This credential's format is not used here.")).toBeInTheDocument();
    expect(screen.getByLabelText("Credential")).toHaveValue("api-cred");
  });

  it("applies JSON on demand and rejects invalid JSON", () => {
    const { onChange } = renderForm(
      groupWith([{ path: "extra", kind: "json", labelKey: "params.title" }]),
    );

    const editor = screen.getByRole("textbox", { name: "Title" });
    fireEvent.change(editor, { target: { value: "{\"a\":1}" } });
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));
    expect(onChange).toHaveBeenLastCalledWith({ extra: { a: 1 } });

    fireEvent.change(editor, { target: { value: "{bad" } });
    onChange.mockClear();
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));
    expect(onChange).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("Enter a JSON object.");
  });

  it("renders a validation message under the field", () => {
    renderForm(
      groupWith([{ path: "url", kind: "text", labelKey: "params.url" }]),
      { url: "" },
      { errors: { url: "external_call (http) requires url" } },
    );

    expect(screen.getByRole("alert")).toHaveTextContent("external_call (http) requires url");
    expect(screen.getByLabelText("API URL")).toHaveAttribute("aria-invalid", "true");
  });
});
