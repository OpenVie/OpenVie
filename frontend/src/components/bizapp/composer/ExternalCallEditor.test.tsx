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
import type { BizAppBlock, BizAppCredentialView, BizAppEntity } from "@/types";
import { ExternalCallEditor } from "./ExternalCallEditor";

const ENTITIES: BizAppEntity[] = [{
  name: "readings",
  label: { en: "Readings" },
  fields: [
    { name: "device_code", type: "string" },
    { name: "temperature", type: "number" },
    { name: "reported_at", type: "date" },
  ],
}];

const CREDENTIALS: BizAppCredentialView[] = [
  { id: "c1", name: "api-cred", format: "api_key", createdAt: "2026-01-01T00:00:00Z" },
  { id: "c2", name: "local-mqtt", format: "mqtt", createdAt: "2026-01-01T00:00:00Z" },
];

function renderEditor(block: BizAppBlock, onChange = vi.fn(), blocks: BizAppBlock[] = []) {
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ExternalCallEditor
        block={block}
        entities={ENTITIES}
        blocks={blocks}
        credentials={CREDENTIALS}
        onChange={onChange}
      />
    </NextIntlClientProvider>,
  );
  return onChange;
}

describe("ExternalCallEditor", () => {
  it("switches to MQTT and drops the HTTP address keys", () => {
    const onChange = renderEditor({
      id: "mqtt1",
      type: "external_call",
      params: {
        protocol: "http",
        url: "https://api.example.com",
        method: "POST",
        bodyTemplate: "{{record.temperature}}",
        credentialRef: "api-cred",
      },
    });

    fireEvent.change(screen.getByLabelText("Protocol"), { target: { value: "mqtt" } });

    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({
      id: "mqtt1",
      params: { protocol: "mqtt", credentialRef: "api-cred" },
    }));
  });

  it("shows broker fields for MQTT and hides the HTTP ones", () => {
    renderEditor({
      id: "mqtt1",
      type: "external_call",
      params: { protocol: "mqtt", brokerUrl: "tcp://localhost:1883", topic: "demo" },
    });

    expect(screen.getByLabelText("Broker URL")).toBeInTheDocument();
    expect(screen.getByLabelText("Topic")).toBeInTheDocument();
    expect(screen.getByLabelText("QoS")).toBeInTheDocument();
    expect(screen.getByLabelText("Max messages")).toBeInTheDocument();
    expect(screen.queryByLabelText("API URL")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("HTTP method")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Body template")).not.toBeInTheDocument();
  });

  it("exposes sink entity, mapping and dedupe key for record sinks", () => {
    renderEditor({
      id: "mqtt1",
      type: "external_call",
      params: {
        protocol: "mqtt",
        sink: {
          type: "record",
          entity: "readings",
          mapping: { device_code: "/device" },
          dedupeKey: ["device_code"],
        },
      },
    });

    expect(screen.getByLabelText("Target entity")).toHaveValue("readings");
    expect(screen.getByText("Field mapping")).toBeInTheDocument();
    expect(screen.getByText("Deduplication key")).toBeInTheDocument();
    // One remove control per map row: the mapping and the dedupe key.
    expect(screen.getAllByRole("button", { name: "Remove 1" })).toHaveLength(2);
  });

  it("removes params left over from the other protocol", () => {
    const onChange = renderEditor({
      id: "call1",
      type: "external_call",
      params: {
        protocol: "http",
        url: "https://api.example.com",
        brokerUrl: "tcp://localhost:1883",
        topic: "demo",
      },
    });

    fireEvent.click(screen.getByRole("button", { name: "Remove incompatible params" }));

    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({
      params: { protocol: "http", url: "https://api.example.com" },
    }));
  });

  it("treats a missing protocol as HTTP and can materialize it", () => {
    const onChange = renderEditor({ id: "call1", type: "external_call", params: {} });

    expect(screen.getByText(/Protocol missing/)).toBeInTheDocument();
    expect(screen.getByText(/Treated as http/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Set protocol" }));
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({
      params: { protocol: "http" },
    }));
  });

  it("applies raw params JSON and rejects invalid input", () => {
    const onChange = renderEditor({
      id: "call1",
      type: "external_call",
      params: { protocol: "http", url: "https://api.example.com" },
    });

    fireEvent.click(screen.getByRole("button", { name: "Edit raw params JSON" }));
    const editor = screen.getByRole("textbox", { name: "Raw params JSON" });
    fireEvent.change(editor, {
      target: { value: "{\"protocol\":\"mqtt\",\"brokerUrl\":\"tcp://localhost:1883\",\"topic\":\"demo\"}" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));

    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({
      params: { protocol: "mqtt", brokerUrl: "tcp://localhost:1883", topic: "demo" },
    }));

    onChange.mockClear();
    fireEvent.click(screen.getByRole("button", { name: "Edit raw params JSON" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Raw params JSON" }), {
      target: { value: "{not json" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));

    expect(onChange).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("Enter a JSON object.");
  });
});
