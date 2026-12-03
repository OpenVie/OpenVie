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
import { RbacEditor, effectiveRoles } from "./RbacEditor";

function renderEditor(value: Record<string, string[]> = {}, onChange = vi.fn()) {
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <RbacEditor value={value} onChange={onChange} titleKey="settings.rbac" />
    </NextIntlClientProvider>,
  );
  return onChange;
}

describe("RbacEditor", () => {
  it("shows the effective defaults without writing them", () => {
    const onChange = renderEditor();

    expect(screen.getByRole("checkbox", { name: "Read Member" })).toBeChecked();
    expect(screen.getByRole("checkbox", { name: "Write Member" })).not.toBeChecked();
    expect(screen.getByRole("checkbox", { name: "Submit Organization owner" })).toBeChecked();
    expect(onChange).not.toHaveBeenCalled();
  });

  it("locks the owner on read", () => {
    renderEditor();
    expect(screen.getByRole("checkbox", { name: "Read Organization owner" })).toBeDisabled();
  });

  it("writes an explicit role array in role order on toggle", () => {
    const onChange = renderEditor({ read: ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"] });

    fireEvent.click(screen.getByRole("checkbox", { name: "Write Member" }));

    expect(onChange).toHaveBeenCalledWith({
      ...{ read: ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"] },
      write: ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"],
    });
  });

  it("deletes the key when the default is restored", () => {
    const onChange = renderEditor({ write: ["MEMBER"] });

    const defaults = screen.getAllByRole("button", { name: "Use default" });
    fireEvent.click(defaults[1]);

    expect(onChange).toHaveBeenCalledWith({});
  });

  it("warns when a capability is granted to nobody", () => {
    renderEditor({ write: [] });
    // Submit follows the effective write list, so both rows warn.
    expect(screen.getAllByText("This capability is granted to nobody.")).toHaveLength(2);
  });

  it("falls back to the write roles for submit", () => {
    expect(effectiveRoles({ write: ["MEMBER"] }, "submit")).toEqual(["MEMBER"]);
    expect(effectiveRoles({}, "submit")).toEqual(["ORG_OWNER", "WORKSPACE_ADMIN"]);
    expect(effectiveRoles({}, "read")).toEqual(["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"]);
  });
});
