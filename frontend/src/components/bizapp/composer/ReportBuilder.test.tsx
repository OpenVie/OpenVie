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
import type { ReportMetric, ReportOrder } from "@/lib/bizapp-report";
import { ReportBuilder } from "./ReportBuilder";

const ENTITIES: BizAppEntity[] = [{
  name: "requests",
  label: { en: "Requests" },
  fields: [{ name: "title", type: "string" }],
}];

function renderBuilder(limit = 100, engine?: "postgres" | "lakehouse") {
  const onChange = vi.fn();
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ReportBuilder
        views={[{ name: "requests_overview", entity: "requests", limit, engine }]}
        entities={ENTITIES}
        onChange={onChange}
      />
    </NextIntlClientProvider>,
  );
  return onChange;
}

describe("ReportBuilder limit and engine", () => {
  it("writes the report limit into the first view", () => {
    const onChange = renderBuilder();

    fireEvent.change(screen.getByLabelText("Report limit"), { target: { value: "250" } });

    expect(onChange).toHaveBeenCalledWith([
      expect.objectContaining({ name: "requests_overview", limit: 250 }),
    ]);
  });

  it("clamps the report limit and deletes it when cleared", () => {
    const clamped = renderBuilder();
    fireEvent.change(screen.getByLabelText("Report limit"), { target: { value: "900" } });
    expect(clamped).toHaveBeenCalledWith([
      expect.objectContaining({ limit: 500 }),
    ]);
    clamped.mockClear();
    fireEvent.change(screen.getByLabelText("Report limit"), { target: { value: "" } });
    expect(clamped).toHaveBeenCalledWith([expect.objectContaining({ limit: undefined })]);
  });

  it("writes the report engine", () => {
    const onChange = renderBuilder();

    fireEvent.change(screen.getByLabelText("Report engine"), {
      target: { value: "lakehouse" },
    });

    expect(onChange).toHaveBeenCalledWith([
      expect.objectContaining({ name: "requests_overview", engine: "lakehouse" }),
    ]);
  });
});

const READING_ENTITIES: BizAppEntity[] = [{
  name: "readings",
  label: { en: "Readings" },
  fields: [
    { name: "temperature", type: "number" },
    { name: "humidity", type: "number" },
    { name: "device_code", type: "string" },
  ],
}];

function renderSummary(metrics: ReportMetric[], orderBy: ReportOrder[] = []) {
  const onChange = vi.fn();
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ReportBuilder
        views={[{
          name: "avg_temp_by_device",
          entity: "readings",
          groupBy: ["device_code"],
          metrics,
          orderBy,
        }]}
        entities={READING_ENTITIES}
        onChange={onChange}
      />
    </NextIntlClientProvider>,
  );
  return onChange;
}

describe("ReportBuilder metric alias", () => {
  it("renames the alias and rewrites orderBy references", () => {
    const onChange = renderSummary(
      [{ fn: "avg", field: "temperature", as: "avg_temperature" }],
      [{ by: "avg_temperature", dir: "desc" }],
    );

    const input = screen.getByLabelText("Metric alias 1");
    fireEvent.change(input, { target: { value: "avg_temp" } });
    fireEvent.blur(input);

    expect(onChange).toHaveBeenCalledWith([
      expect.objectContaining({
        metrics: [{ fn: "avg", field: "temperature", as: "avg_temp" }],
        orderBy: [{ by: "avg_temp", dir: "desc" }],
      }),
    ]);
  });

  it("rejects an invalid or duplicate alias", () => {
    const onChange = renderSummary([
      { fn: "avg", field: "temperature", as: "avg_temperature" },
      { fn: "avg", field: "humidity", as: "avg_humidity" },
    ]);

    const input = screen.getByLabelText("Metric alias 1");
    fireEvent.change(input, { target: { value: "Bad Alias" } });
    fireEvent.blur(input);
    expect(onChange).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent(
      "Use lowercase letters, digits and underscores; start with a letter (max 64).",
    );

    fireEvent.change(input, { target: { value: "avg_humidity" } });
    fireEvent.blur(input);
    expect(onChange).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("That name is already used.");
  });
});
