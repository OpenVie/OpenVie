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
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../../messages/en.json";
import type { BizAppManifest } from "@/types";
import { ConversationalTab } from "./ConversationalTab";

function baseManifest(overrides: Partial<BizAppManifest["conversational"]> = {}): BizAppManifest {
  return {
    schema: "bizapp.v1",
    kind: "leave",
    name: { vi: "Nghỉ phép", en: "Leave" },
    entities: [{ name: "leave_request", fields: [{ name: "employee_name", type: "string" }] }],
    conversational: {
      triggers: ["nghỉ phép"],
      description: "Đơn xin nghỉ phép của nhân viên",
      actions: { query: ["ai đang nghỉ"] },
      ...overrides,
    },
  };
}

/** The composer re-renders from the edited manifest, so the harness must too. */
function Harness({
  initial,
  onChange,
}: {
  initial: BizAppManifest;
  onChange: (manifest: BizAppManifest) => void;
}) {
  const [manifest, setManifest] = useState(initial);
  return (
    <ConversationalTab
      manifest={manifest}
      onChange={(next) => {
        setManifest(next);
        onChange(next);
      }}
    />
  );
}

function renderTab(manifest: BizAppManifest, onChange = vi.fn()) {
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <Harness initial={manifest} onChange={onChange} />
    </NextIntlClientProvider>,
  );
  return onChange;
}

describe("ConversationalTab", () => {
  it("adds a trigger and preserves the other conversational fields", () => {
    const onChange = renderTab(baseManifest());

    fireEvent.change(screen.getByLabelText("Trigger phrases"), {
      target: { value: "  nghỉ ốm  " },
    });
    fireEvent.click(screen.getByRole("button", { name: "Add Trigger phrases" }));

    expect(onChange).toHaveBeenCalledTimes(1);
    const payload = onChange.mock.calls[0][0] as BizAppManifest;
    expect(payload.conversational?.triggers).toEqual(["nghỉ phép", "nghỉ ốm"]);
    expect(payload.conversational?.description).toBe("Đơn xin nghỉ phép của nhân viên");
    expect(payload.conversational?.actions).toEqual({ query: ["ai đang nghỉ"] });
  });

  it("ignores blank and duplicate examples", () => {
    const onChange = renderTab(baseManifest());

    fireEvent.click(screen.getByRole("button", { name: "Add Trigger phrases" }));
    fireEvent.change(screen.getByLabelText("Trigger phrases"), {
      target: { value: "nghỉ phép" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Add Trigger phrases" }));

    expect(onChange).not.toHaveBeenCalled();
  });

  it("adds and then removes an action example", () => {
    const onChange = renderTab(baseManifest());

    fireEvent.change(
      screen.getByLabelText("Query (questions and data lookups)"),
      { target: { value: "ai nghỉ tuần này" } },
    );
    fireEvent.click(
      screen.getByRole("button", { name: "Add Query (questions and data lookups)" }),
    );

    const added = onChange.mock.calls[0][0] as BizAppManifest;
    expect(added.conversational?.actions).toEqual({
      query: ["ai đang nghỉ", "ai nghỉ tuần này"],
    });

    fireEvent.click(
      screen.getByRole("button", { name: "Remove ai nghỉ tuần này" }),
    );

    const removed = onChange.mock.calls[1][0] as BizAppManifest;
    expect(removed.conversational?.actions).toEqual({ query: ["ai đang nghỉ"] });
  });

  it("drops the action key when the last example is removed", () => {
    const onChange = renderTab(baseManifest({ actions: { create: ["tạo đơn nghỉ cho {employee_name}"] } }));

    fireEvent.click(
      screen.getByRole("button", { name: "Remove tạo đơn nghỉ cho {employee_name}" }),
    );

    const payload = onChange.mock.calls[0][0] as BizAppManifest;
    expect(payload.conversational?.actions).toEqual({});
  });

  it("caps each list at twenty examples", () => {
    const examples = Array.from({ length: 20 }, (_, index) => `ví dụ ${index}`);
    const onChange = renderTab(baseManifest({ actions: { query: examples } }));

    expect(screen.getByText("Maximum 20 examples per list.")).toBeTruthy();
    const addButton = screen.getByRole("button", {
      name: "Add Query (questions and data lookups)",
    }) as HTMLButtonElement;
    expect(addButton.disabled).toBe(true);

    fireEvent.change(
      screen.getByLabelText("Query (questions and data lookups)"),
      { target: { value: "ví dụ 21" } },
    );
    fireEvent.click(addButton);

    expect(onChange).not.toHaveBeenCalled();
  });
});
