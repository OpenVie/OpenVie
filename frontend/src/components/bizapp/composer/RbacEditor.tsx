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
import { Button } from "@/components/ui/button";

export const RBAC_CAPABILITIES = ["read", "write", "delete", "approve", "submit"] as const;
export type RbacCapability = (typeof RBAC_CAPABILITIES)[number];

export const RBAC_ROLES = ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"] as const;
export type RbacRole = (typeof RBAC_ROLES)[number];

const ELEVATED_ROLES: readonly RbacRole[] = ["ORG_OWNER", "WORKSPACE_ADMIN"];

/**
 * Declared lists win; absent keys fall back to the backend defaults. `submit`
 * follows write because a member who cannot write cannot submit either.
 */
export function effectiveRoles(
  rbac: Record<string, string[]> | undefined,
  capability: RbacCapability,
): readonly string[] {
  const explicit = rbac?.[capability];
  if (explicit) return explicit;
  if (capability === "read") return RBAC_ROLES;
  if (capability === "submit") return rbac?.write ?? ELEVATED_ROLES;
  return ELEVATED_ROLES;
}

const ROLE_LABEL_KEYS: Record<RbacRole, string> = {
  ORG_OWNER: "rbac.orgOwner",
  WORKSPACE_ADMIN: "rbac.workspaceAdmin",
  MEMBER: "rbac.member",
};

export interface RbacEditorProps {
  value: Record<string, string[]>;
  onChange: (value: Record<string, string[]>) => void;
  titleKey: string;
  showEntityHint?: boolean;
  /** Rendered without a heading when the caller already provides one. */
  hideTitle?: boolean;
}

export function RbacEditor({
  value,
  onChange,
  titleKey,
  showEntityHint = false,
  hideTitle = false,
}: RbacEditorProps) {
  const t = useTranslations("BizApps.composer");
  type MessageKey = Parameters<typeof t>[0];

  const update = (capability: RbacCapability, roles: string[]) => {
    onChange({ ...value, [capability]: roles });
  };

  const restoreDefault = (capability: RbacCapability) => {
    const next = { ...value };
    delete next[capability];
    onChange(next);
  };

  return (
    <section className="space-y-2">
      {!hideTitle && (
        <h4 className="font-medium text-muted-foreground">{t(titleKey as MessageKey)}</h4>
      )}
      {showEntityHint && (
        <p className="text-[10px] text-muted-foreground">{t("entityRbac.hint")}</p>
      )}
      {RBAC_CAPABILITIES.map((capability) => {
        const capabilityLabel = t(`rbac.${capability}` as MessageKey);
        const roles = effectiveRoles(value, capability);
        return (
          <div key={capability} className="space-y-1 rounded border bg-muted/10 p-2">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[11px] font-medium">{capabilityLabel}</span>
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => restoreDefault(capability)}
              >
                {t("settings.useDefault")}
              </Button>
            </div>
            <div className="flex flex-wrap gap-x-3 gap-y-1">
              {RBAC_ROLES.map((role) => {
                // Projection is fail-closed on read: the owner can never be
                // locked out of the records it just granted itself.
                const locked = capability === "read" && role === "ORG_OWNER";
                const roleLabel = t(ROLE_LABEL_KEYS[role] as MessageKey);
                return (
                  <label key={role} className="flex items-center gap-1 text-[11px]">
                    <input
                      type="checkbox"
                      aria-label={`${capabilityLabel} ${roleLabel}`}
                      checked={roles.includes(role)}
                      disabled={locked}
                      onChange={(event) => {
                        const nextRoles = RBAC_ROLES.filter((candidate) =>
                          candidate === role ? event.target.checked : roles.includes(candidate));
                        update(capability, nextRoles);
                      }}
                    />
                    <span>{roleLabel}</span>
                  </label>
                );
              })}
            </div>
            {roles.length === 0 && (
              <p className="text-[10px] text-amber-600">{t("rbac.emptyWarning")}</p>
            )}
          </div>
        );
      })}
    </section>
  );
}
