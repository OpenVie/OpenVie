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

"use client";

import { useTranslations } from "next-intl";
import type { BizAppManifest } from "@/types";
import { syncReportViews } from "@/lib/bizapp-report";
import { RbacEditor } from "./RbacEditor";
import { ViewsEditor } from "./ViewsEditor";

const KIND_PATTERN = /^[a-z][a-z0-9-]{1,31}$/;
const DEFAULT_APPROVER_ROLE = "WORKSPACE_ADMIN";

export interface AppSettingsPanelProps {
  manifest: BizAppManifest;
  onChange: (manifest: BizAppManifest) => void;
}

/** Manifest fields that have no canvas affordance: identity, RBAC and tabs. */
export function AppSettingsPanel({ manifest, onChange }: AppSettingsPanelProps) {
  const t = useTranslations("BizApps.composer");

  const approveRoles = manifest.rbac?.approve;
  const approvalRoleMissing = approveRoles !== undefined
    && (manifest.blocks ?? []).some((block) =>
      block.type === "approval_workitem"
      && !approveRoles.includes(
        typeof block.params?.candidateRole === "string"
          ? block.params.candidateRole
          : DEFAULT_APPROVER_ROLE,
      ));

  const updateRbac = (next: Record<string, string[]>) => {
    onChange({ ...manifest, rbac: Object.keys(next).length > 0 ? next : undefined });
  };

  const updateViews = (views: string[]) => {
    // Report tabs stay derived from report blocks; the settings tab only owns
    // the order and the entity/assistant tabs.
    onChange(syncReportViews({ ...manifest, ui: { ...manifest.ui, views } }));
  };

  return (
    <div className="flex-1 overflow-y-auto bg-background p-4 text-xs">
      <div className="mx-auto max-w-2xl space-y-6">
        <section className="space-y-2 rounded-lg border bg-card p-3">
          <h3 className="font-semibold text-sm">{t("settings.metadata")}</h3>
          <div>
            <label htmlFor="app-kind" className="font-medium text-muted-foreground">
              {t("settings.kind")}
            </label>
            <input
              id="app-kind"
              type="text"
              value={manifest.kind}
              maxLength={32}
              onChange={(event) => onChange({ ...manifest, kind: event.target.value })}
              className="w-full mt-1 border rounded px-2 py-1 bg-background font-mono text-[11px]"
            />
            <p className="mt-1 text-[10px] text-muted-foreground">{t("settings.kindHint")}</p>
            {!KIND_PATTERN.test(manifest.kind) && (
              <p role="alert" className="text-[10px] text-amber-600">{t("settings.kindHint")}</p>
            )}
          </div>
          <div className="flex min-w-0 gap-2">
            <div className="min-w-0 flex-1">
              <label htmlFor="app-version" className="font-medium text-muted-foreground">
                {t("settings.version")}
              </label>
              <input
                id="app-version"
                type="number"
                min={1}
                value={manifest.version ?? ""}
                onChange={(event) => {
                  const raw = event.target.value;
                  if (raw === "") {
                    const next = { ...manifest };
                    delete next.version;
                    onChange(next);
                    return;
                  }
                  const parsed = Number(raw);
                  if (Number.isFinite(parsed)) onChange({ ...manifest, version: parsed });
                }}
                className="w-full mt-1 border rounded px-2 py-1 bg-background"
              />
            </div>
            <div className="min-w-0 flex-1">
              <label htmlFor="app-icon" className="font-medium text-muted-foreground">
                {t("settings.icon")}
              </label>
              <input
                id="app-icon"
                type="text"
                maxLength={64}
                value={manifest.icon ?? ""}
                onChange={(event) => {
                  const next = { ...manifest };
                  if (event.target.value.length > 0) next.icon = event.target.value;
                  else delete next.icon;
                  onChange(next);
                }}
                className="w-full mt-1 border rounded px-2 py-1 bg-background"
              />
            </div>
          </div>
          <div className="grid gap-1 sm:grid-cols-2">
            <p className="text-muted-foreground">
              {t("settings.schema")}: <span className="font-mono text-foreground">{manifest.schema}</span>
            </p>
            <p className="text-muted-foreground">
              {t("settings.storage")}: <span className="font-mono text-foreground">{manifest.storage ?? "jsonb"}</span>
            </p>
          </div>
          <p className="text-[10px] text-muted-foreground">{t("settings.storageHint")}</p>
        </section>

        <section className="space-y-2 rounded-lg border bg-card p-3">
          <h3 className="font-semibold text-sm">{t("settings.rbac")}</h3>
          <RbacEditor
            hideTitle
            titleKey="settings.rbac"
            value={manifest.rbac ?? {}}
            onChange={updateRbac}
          />
          {approvalRoleMissing && (
            <p role="status" className="text-[10px] text-amber-600">
              {t("settings.rbacWarning")}
            </p>
          )}
        </section>

        <section className="space-y-2 rounded-lg border bg-card p-3">
          <ViewsEditor manifest={manifest} onChange={updateViews} />
        </section>
      </div>
    </div>
  );
}
