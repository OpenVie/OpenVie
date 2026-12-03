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

import { expect, test, type Page } from "@playwright/test";

const USER = {
  userId: "00000000-0000-0000-0000-000000000001",
  orgId: "00000000-0000-0000-0000-000000000002",
  activeWorkspaceId: "00000000-0000-0000-0000-000000000003",
  fullName: "Composer Owner",
  email: "owner@example.test",
  orgRole: "ORG_OWNER",
  workspaceRole: "WORKSPACE_ADMIN",
  mustChangePassword: false,
};

const WORKSPACE = {
  id: USER.activeWorkspaceId,
  name: "E2E Workspace",
  slug: "e2e",
  status: "ACTIVE",
  visibility: "PRIVATE",
  isDefault: true,
  memberCount: 1,
  createdAt: "2026-01-01T00:00:00Z",
  archivedAt: null,
  archivedBy: null,
  legalHold: false,
  purgeEligibleAt: null,
};

async function mockComposerApi(page: Page) {
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.pathname.endsWith("/auth/csrf")) {
      await route.fulfill({ json: { token: "e2e-csrf" } });
      return;
    }
    if (url.pathname.endsWith("/auth/refresh")) {
      await route.fulfill({
        json: { accessToken: "e2e-token", tokenType: "Bearer", expiresIn: 3600, user: USER },
      });
      return;
    }
    if (url.pathname.endsWith("/admin/workspaces")) {
      await route.fulfill({ json: [WORKSPACE] });
      return;
    }
    if (url.pathname.endsWith("/bizapps/validate")) {
      await route.fulfill({ json: { ok: true, errors: [], issues: [] } });
      return;
    }
    if (url.pathname.endsWith("/bizapp-credentials")) {
      await route.fulfill({
        json: [{
          id: "cred-1",
          name: "local-mqtt",
          format: "mqtt",
          workspaceId: null,
          createdAt: "2026-01-01T00:00:00Z",
        }],
      });
      return;
    }
    await route.fulfill({ status: 404, json: { message: `unmocked ${request.method()} ${url.pathname}` } });
  });
}

test.beforeEach(async ({ page }) => {
  await mockComposerApi(page);
});

type JsonManifest = {
  rbac?: Record<string, string[]>;
  entities?: Array<{ name: string; fields?: Array<Record<string, unknown>> }>;
  blocks?: Array<{ id: string; type: string; params?: Record<string, unknown> }>;
  ui?: { views?: string[] };
};

/**
 * The composer renders its tabs as a segmented control on desktop and as a
 * dropdown on narrow screens; both projects must reach every tab.
 */
async function openView(page: Page, label: RegExp) {
  if ((page.viewportSize()?.width ?? 0) >= 1024) {
    await page.getByRole("button", { name: label }).click();
    return;
  }
  await page.getByRole("button", {
    name: /visual canvas|list view|conversational|settings|json editor/i,
  }).click();
  await page.getByRole("menuitem", { name: label }).click();
}

async function readManifestJson(page: Page): Promise<JsonManifest> {
  await openView(page, /json editor/i);
  const editor = page.locator("textarea").first();
  await expect(editor).toBeVisible();
  return JSON.parse(await editor.inputValue()) as JsonManifest;
}

test("composer adds, undoes and redoes an entity with the keyboard", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await expect(page.getByRole("button", { name: /add entity/i })).toBeVisible();

  await page.getByRole("button", { name: /add entity/i }).click();
  await expect(page.getByText("Entity Properties")).toBeVisible();

  await page.keyboard.press("Control+z");
  await expect(page.getByText("Select an entity or block to configure properties.")).toBeVisible();
  await expect(page.getByText("entity2", { exact: true })).toHaveCount(0);

  await page.keyboard.press("Control+Shift+z");
  await expect(page.getByText("entity2", { exact: true })).toHaveCount(1);
});

test("composer keeps the inspector open across undo and redo", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await page.getByRole("button", { name: "External API", exact: true }).click();

  await page.getByLabel("Protocol").selectOption("mqtt");
  await page.getByLabel("Topic").fill("openvie/demo/telemetry");
  // Move focus out of the input so Ctrl+Z reaches the composer shortcut.
  await page.getByText("Block Properties").click();

  await page.keyboard.press("Control+z");
  await expect(page.getByText("Block Properties")).toBeVisible();
  await expect(page.getByLabel("Topic")).toHaveValue("");

  await page.keyboard.press("Control+y");
  await expect(page.getByText("Block Properties")).toBeVisible();
  await expect(page.getByLabel("Topic")).toHaveValue("openvie/demo/telemetry");
});

test("composer creates a report view and renders its builder", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await page.getByRole("button", { name: "Report", exact: true }).click();

  await expect(page.getByText("Report title")).toBeVisible();
  await expect(page.getByText("Data source")).toBeVisible();
});

test("assistant can select a knowledge base from the inspector", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await page.getByRole("button", { name: "Knowledge base", exact: true }).click();
  await page.getByRole("button", { name: "Assistant", exact: true }).click();

  if ((page.viewportSize()?.width ?? 0) >= 1024) {
    await page.getByRole("button", { name: /list view/i }).click();
  } else {
    await page.getByRole("button", { name: /visual canvas/i }).click();
    await page.getByRole("menuitem", { name: /list view/i }).click();
  }
  await page.getByRole("button", { name: /^Assistant assistant2/ }).click();

  const picker = page.getByLabel("Knowledge base");
  await expect(picker).toBeVisible();
  await picker.selectOption("knowledge_base1");
  await expect(picker).toHaveValue("knowledge_base1");
});

test("composer configures an MQTT connector without the JSON tab", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await page.getByRole("button", { name: "External API", exact: true }).click();

  await page.getByLabel("Protocol").selectOption("mqtt");

  await expect(page.getByLabel("Broker URL")).toBeVisible();
  await expect(page.getByLabel("Topic")).toBeVisible();
  await expect(page.getByLabel("QoS")).toBeVisible();
  await expect(page.getByLabel("Max messages")).toBeVisible();
  await expect(page.getByLabel("API URL")).toHaveCount(0);
  await expect(page.getByLabel("HTTP method")).toHaveCount(0);
  await expect(page.getByLabel("Body template")).toHaveCount(0);

  await page.getByLabel("Broker URL").fill("tcp://localhost:1883");
  await page.getByLabel("Topic").fill("openvie/demo/telemetry");
  await page.getByLabel("Credential").fill("local-mqtt");

  await page.getByLabel("Result type").selectOption("record");
  await page.getByLabel("Target entity").selectOption("records");
  await page.getByRole("button", { name: "Add Field mapping" }).click();
  await page.getByLabel("Field mapping Value 1").fill("/title");
  await page.getByRole("button", { name: "Add Deduplication key" }).click();
  await page.getByLabel("Deduplication key 1").fill("title");

  await page.getByLabel("Poll every").fill("PT1M");
  await page.getByLabel("Entity to poll").selectOption("records");

  const manifest = await readManifestJson(page);
  const params = manifest.blocks?.find((block) => block.type === "external_call")?.params ?? {};

  expect(params.protocol).toBe("mqtt");
  expect(params.brokerUrl).toBe("tcp://localhost:1883");
  expect(params.topic).toBe("openvie/demo/telemetry");
  expect(params.credentialRef).toBe("local-mqtt");
  expect(params).not.toHaveProperty("url");
  expect(params).not.toHaveProperty("method");
  expect(params).not.toHaveProperty("bodyTemplate");
  expect(params.sink).toMatchObject({
    type: "record",
    entity: "records",
    mapping: { title: "/title" },
    dedupeKey: ["title"],
  });
  expect(params.schedule).toMatchObject({ every: "PT1M", entity: "records" });
});

test("settings tab edits RBAC and UI views", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await openView(page, /settings/i);

  await page.getByRole("checkbox", { name: "Write Organization owner" }).click();

  await page.getByLabel("View type (new)").selectOption("timeline");
  await page.getByLabel("View target (new)").selectOption("records");
  await page.getByRole("button", { name: "Add view" }).click();

  // The same prefix/target pair cannot be added twice.
  await page.getByLabel("View target (new)").selectOption("records");
  await expect(page.getByRole("button", { name: "Add view" })).toBeDisabled();

  const manifest = await readManifestJson(page);
  expect(manifest.rbac?.write).toContain("ORG_OWNER");
  expect(manifest.ui?.views?.filter((view) => view === "timeline:records"))
    .toHaveLength(1);
});

test("entity inspector edits advanced field settings", async ({ page }) => {
  await page.goto("/en/admin/apps/compose");
  await page.getByRole("button", { name: /add entity/i }).click();
  await expect(page.getByText("Entity Properties")).toBeVisible();

  await page.getByRole("button", { name: "Add", exact: true }).click();
  await page.getByLabel("Field name field3 type").selectOption("enum");

  await page.getByLabel("Options 1").fill("NEW");
  await page.getByLabel("Label 1").fill("New");
  await page.getByLabel("Aliases 1").fill("new, fresh");

  const withEnum = await readManifestJson(page);
  const enumField = withEnum.entities?.[1]?.fields?.[2];
  expect(enumField?.options).toEqual(["NEW", "option2"]);
  expect(enumField?.optionLabels).toEqual({
    NEW: { label: "New", aliases: ["new", "fresh"] },
  });

  await openView(page, /visual canvas/i);
  await page.getByLabel("Field name field3 type").selectOption("ref");

  const withRef = await readManifestJson(page);
  expect(withRef.entities?.[1]?.fields?.[2]?.entity).toBe("records");
});
