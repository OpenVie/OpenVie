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

import { useState } from "react";
import { useTranslations } from "next-intl";
import { ArrowDown, ArrowUp, Plus, Trash2 } from "lucide-react";
import type { BizAppManifest } from "@/types";
import { Button } from "@/components/ui/button";
import { buildView, parseView, VIEW_PREFIXES, viewTargets, type ViewPrefix } from "@/lib/bizapp-views";

const MAX_VIEWS = 20;

export interface ViewsEditorProps {
  manifest: BizAppManifest;
  onChange: (views: string[]) => void;
}

/**
 * Report views are derived from report blocks and reconciled by
 * `syncReportViews`; showing them here read-only keeps the runtime tab order
 * visible without giving the settings tab a second, conflicting editor.
 */
export function ViewsEditor({ manifest, onChange }: ViewsEditorProps) {
  const t = useTranslations("BizApps.composer");
  type MessageKey = Parameters<typeof t>[0];
  const views = manifest.ui?.views ?? [];
  const targets = viewTargets(manifest);
  const atMax = views.length >= MAX_VIEWS;

  const [prefix, setPrefix] = useState<ViewPrefix>("registry");
  const [target, setTarget] = useState("");

  const targetsFor = (candidate: ViewPrefix): string[] => {
    if (candidate === "report") return targets.reports;
    if (candidate === "assistant") return targets.assistants;
    return targets.entities;
  };

  const replace = (index: number, next: string) => {
    onChange(views.map((view, i) => (i === index ? next : view)));
  };

  const move = (index: number, direction: -1 | 1) => {
    const next = [...views];
    const swap = index + direction;
    if (swap < 0 || swap >= next.length) return;
    [next[index], next[swap]] = [next[swap], next[index]];
    onChange(next);
  };

  const duplicate = target.length > 0 && views.includes(buildView(prefix, target));
  const addTargets = targetsFor(prefix);

  const add = () => {
    if (!target || duplicate || atMax) return;
    onChange([...views, buildView(prefix, target)]);
    setTarget("");
  };

  const addDefaults = () => {
    const next = [...views];
    for (const entity of targets.entities) {
      for (const defaultPrefix of ["registry", "form"] as const) {
        const view = buildView(defaultPrefix, entity);
        if (!next.includes(view) && next.length < MAX_VIEWS) next.push(view);
      }
    }
    onChange(next);
  };

  return (
    <section className="space-y-2">
      <h4 className="font-medium text-muted-foreground">{t("settings.views" as MessageKey)}</h4>

      {views.length === 0 && (
        <div className="space-y-1.5 rounded border bg-muted/10 p-2">
          <p className="text-[11px] text-muted-foreground">{t("settings.emptyViews")}</p>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={addDefaults}
            disabled={targets.entities.length === 0}
          >
            {t("settings.defaultViews")}
          </Button>
        </div>
      )}

      {views.map((raw, index) => {
        const parsed = parseView(raw);
        if (!parsed) {
          return (
            <div
              key={`${raw}-${index}`}
              className="flex items-center justify-between gap-2 rounded border bg-muted/10 p-2"
            >
              <span className="min-w-0 break-all font-mono text-[11px]">{raw}</span>
              <div className="flex shrink-0 items-center gap-1">
                <span className="text-[10px] text-amber-600">{t("views.invalid")}</span>
                <button
                  type="button"
                  aria-label={`${t("inspector.remove")} ${index + 1}`}
                  onClick={() => onChange(views.filter((_, i) => i !== index))}
                  className="text-muted-foreground hover:text-destructive"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>
          );
        }

        const report = parsed.prefix === "report";
        const options = targetsFor(parsed.prefix);
        const invalidTarget = !options.includes(parsed.target);
        return (
          <div key={`${raw}-${index}`} className="space-y-1 rounded border bg-muted/10 p-2">
            <div className="flex min-w-0 gap-1.5">
              <select
                aria-label={`${t("views.prefix")} ${index + 1}`}
                value={parsed.prefix}
                disabled={report}
                onChange={(event) => {
                  const nextPrefix = event.target.value as ViewPrefix;
                  const nextTarget = targetsFor(nextPrefix)[0] ?? "";
                  replace(index, buildView(nextPrefix, nextTarget));
                }}
                className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
              >
                {VIEW_PREFIXES.map((candidate) => (
                  <option key={candidate} value={candidate}>
                    {t(`views.${candidate}` as MessageKey)}
                  </option>
                ))}
              </select>
              <select
                aria-label={`${t("views.target")} ${index + 1}`}
                value={invalidTarget ? "" : parsed.target}
                disabled={report}
                onChange={(event) => replace(index, buildView(parsed.prefix, event.target.value))}
                className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
              >
                <option value="">—</option>
                {options.map((option) => (
                  <option key={option} value={option}>{option}</option>
                ))}
              </select>
            </div>
            {report && (
              <p className="text-[10px] text-muted-foreground">{t("settings.reportManaged")}</p>
            )}
            {invalidTarget && (
              <p className="text-[10px] text-amber-600">{t("views.invalid")}</p>
            )}
            {!report && (
              <div className="flex items-center gap-1">
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  aria-label={`${t("views.moveUp")} ${index + 1}`}
                  disabled={index === 0}
                  onClick={() => move(index, -1)}
                >
                  <ArrowUp className="h-3.5 w-3.5" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  aria-label={`${t("views.moveDown")} ${index + 1}`}
                  disabled={index === views.length - 1}
                  onClick={() => move(index, 1)}
                >
                  <ArrowDown className="h-3.5 w-3.5" />
                </Button>
                <button
                  type="button"
                  aria-label={`${t("inspector.remove")} ${index + 1}`}
                  onClick={() => onChange(views.filter((_, i) => i !== index))}
                  className="text-muted-foreground hover:text-destructive"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </div>
            )}
          </div>
        );
      })}

      <div className="flex min-w-0 gap-1.5 rounded border bg-muted/10 p-2">
        <select
          aria-label={t("views.prefixNew")}
          value={prefix}
          onChange={(event) => {
            setPrefix(event.target.value as ViewPrefix);
            setTarget("");
          }}
          className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
        >
          {VIEW_PREFIXES.map((candidate) => (
            <option key={candidate} value={candidate}>
              {t(`views.${candidate}` as MessageKey)}
            </option>
          ))}
        </select>
        <select
          aria-label={t("views.targetNew")}
          value={target}
          onChange={(event) => setTarget(event.target.value)}
          className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
        >
          <option value="">—</option>
          {addTargets.map((option) => (
            <option key={option} value={option}>{option}</option>
          ))}
        </select>
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={add}
          disabled={!target || duplicate || atMax}
        >
          <Plus className="h-3.5 w-3.5" /> {t("settings.addView")}
        </Button>
      </div>
      {atMax && <p className="text-[10px] text-amber-600">{t("views.maxReached")}</p>}
    </section>
  );
}
