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

import { X } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";

import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import type { BizAppActionKey, BizAppManifest } from "@/types";

/** Mirrors the manifest contract: 20 examples per list, 200 characters each. */
const MAX_EXAMPLES = 20;

const ACTION_KEYS: BizAppActionKey[] = [
  "query",
  "detail",
  "create",
  "update",
  "archive",
  "submit",
];

interface ExampleListProps {
  id: string;
  label: string;
  values: string[];
  onChange: (values: string[]) => void;
}

function ExampleList({ id, label, values, onChange }: ExampleListProps) {
  const t = useTranslations("BizApps.composer.conversational");
  const [draft, setDraft] = useState("");
  const atLimit = values.length >= MAX_EXAMPLES;

  const add = () => {
    const value = draft.trim();
    if (!value || atLimit || values.includes(value)) {
      return;
    }
    onChange([...values, value]);
    setDraft("");
  };

  const remove = (value: string) => {
    onChange(values.filter((item) => item !== value));
  };

  return (
    <div className="space-y-2">
      <div className="flex gap-2">
        <Input
          id={id}
          value={draft}
          maxLength={200}
          placeholder={t("examplePlaceholder")}
          onChange={(event) => setDraft(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              event.preventDefault();
              add();
            }
          }}
        />
        <Button
          type="button"
          variant="outline"
          size="sm"
          aria-label={`${t("add")} ${label}`}
          onClick={add}
          disabled={atLimit}
        >
          {t("add")}
        </Button>
      </div>
      {values.length === 0 ? (
        <p className="text-xs text-muted-foreground">{t("emptyExamples")}</p>
      ) : (
        <ul className="flex flex-wrap gap-2">
          {values.map((value) => (
            <li
              key={value}
              className="flex items-center gap-1 rounded-md border border-border bg-muted/40 px-2 py-1 text-xs"
            >
              <span>{value}</span>
              <button
                type="button"
                aria-label={`${t("remove")} ${value}`}
                className="text-muted-foreground hover:text-foreground"
                onClick={() => remove(value)}
              >
                <X className="size-3" />
              </button>
            </li>
          ))}
        </ul>
      )}
      {atLimit ? <p className="text-xs text-muted-foreground">{t("maxExamples", { max: MAX_EXAMPLES })}</p> : null}
    </div>
  );
}

export interface ConversationalTabProps {
  manifest: BizAppManifest;
  onChange: (manifest: BizAppManifest) => void;
}

/**
 * Editor for the manifest's conversational contract: the trigger phrases that
 * name the app, its description, and the per-action example utterances the
 * intent router matches against. Examples may carry `{field}` placeholders the
 * slot agent fills at runtime, so nothing here is app-specific.
 */
export function ConversationalTab({ manifest, onChange }: ConversationalTabProps) {
  const t = useTranslations("BizApps.composer.conversational");
  const triggers = manifest.conversational?.triggers ?? [];
  const description = manifest.conversational?.description ?? "";
  const actions = manifest.conversational?.actions ?? {};

  const commit = (next: {
    triggers?: string[];
    description?: string;
    actions?: Partial<Record<BizAppActionKey, string[]>>;
  }) => {
    onChange({
      ...manifest,
      conversational: {
        ...manifest.conversational,
        triggers,
        description,
        actions,
        ...next,
      },
    });
  };

  const setActionExamples = (key: BizAppActionKey, values: string[]) => {
    const nextActions = { ...actions };
    if (values.length === 0) {
      delete nextActions[key];
    } else {
      nextActions[key] = values;
    }
    commit({ actions: nextActions });
  };

  return (
    <div className="h-full overflow-y-auto p-4">
      <div className="mx-auto max-w-2xl space-y-6">
        <div className="space-y-1">
          <h2 className="text-sm font-semibold">{t("title")}</h2>
          <p className="text-xs text-muted-foreground">{t("triggersHint")}</p>
        </div>

        <div className="space-y-2">
          <Label htmlFor="conversational-triggers">{t("triggers")}</Label>
          <ExampleList
            id="conversational-triggers"
            label={t("triggers")}
            values={triggers}
            onChange={(values) => commit({ triggers: values })}
          />
        </div>

        <div className="space-y-2">
          <Label htmlFor="conversational-description">{t("description")}</Label>
          <Textarea
            id="conversational-description"
            value={description}
            rows={3}
            maxLength={2000}
            onChange={(event) => commit({ description: event.target.value })}
          />
        </div>

        <div className="space-y-1">
          <h3 className="text-sm font-semibold">{t("actions")}</h3>
          <p className="text-xs text-muted-foreground">{t("actionsHint")}</p>
        </div>

        {ACTION_KEYS.map((key) => (
          <div key={key} className="space-y-2">
            <Label htmlFor={`conversational-action-${key}`}>{t(`action.${key}`)}</Label>
            <ExampleList
              id={`conversational-action-${key}`}
              label={t(`action.${key}`)}
              values={actions[key] ?? []}
              onChange={(values) => setActionExamples(key, values)}
            />
          </div>
        ))}
      </div>
    </div>
  );
}
