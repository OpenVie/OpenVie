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
import { Plus, Trash2 } from "lucide-react";
import type { BizAppBlock } from "@/types";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { deleteParamValue, setParamValue } from "@/lib/bizapp-params";

type ValueType = "string" | "number" | "boolean" | "json";

export interface UnknownParamsEditorProps {
  block: BizAppBlock;
  /** Top-level keys a dedicated control or the catalog already renders. */
  handledKeys: ReadonlySet<string>;
  onChange: (block: BizAppBlock) => void;
}

/**
 * Final param escape hatch. Everything the catalog does not describe stays
 * visible here, so a manifest never loses a key just because this build has no
 * widget for it yet.
 */
export function UnknownParamsEditor({
  block,
  handledKeys,
  onChange,
}: UnknownParamsEditorProps) {
  const t = useTranslations("BizApps.composer");
  const params = block.params ?? {};
  const entries = Object.entries(params).filter(([key]) => !handledKeys.has(key));

  const [draftKey, setDraftKey] = useState("");
  const [draftType, setDraftType] = useState<ValueType>("string");
  const [draftValue, setDraftValue] = useState("");
  const [addError, setAddError] = useState<string | null>(null);
  const [rawOpen, setRawOpen] = useState(false);
  const [rawDraft, setRawDraft] = useState("{}");
  const [rawError, setRawError] = useState(false);

  const write = (key: string, value: unknown) => {
    onChange({ ...block, params: setParamValue(params, key, value) });
  };
  const remove = (key: string) => {
    onChange({ ...block, params: deleteParamValue(params, key) });
  };

  const openRaw = () => {
    setRawDraft(JSON.stringify(params, null, 2));
    setRawError(false);
    setRawOpen(true);
  };

  const applyRaw = () => {
    try {
      const parsed: unknown = JSON.parse(rawDraft);
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
        setRawError(true);
        return;
      }
      onChange({ ...block, params: parsed as Record<string, unknown> });
      setRawOpen(false);
    } catch {
      setRawError(true);
    }
  };

  const addParameter = () => {
    const key = draftKey.trim();
    if (!key) return;
    if (Object.hasOwn(params, key)) {
      setAddError(t("rename.duplicateName"));
      return;
    }
    let parsed: unknown = draftValue;
    if (draftType === "number") {
      const numeric = Number(draftValue);
      if (!Number.isFinite(numeric)) {
        setAddError(t("unknownParams.invalidJson"));
        return;
      }
      parsed = numeric;
    } else if (draftType === "boolean") {
      parsed = draftValue === "true";
    } else if (draftType === "json") {
      try {
        parsed = JSON.parse(draftValue);
      } catch {
        setAddError(t("unknownParams.invalidJson"));
        return;
      }
    }
    setAddError(null);
    write(key, parsed);
    setDraftKey("");
    setDraftValue("");
    setDraftType("string");
  };

  return (
    <div className="space-y-3 border-t pt-3">
      <label className="font-medium text-muted-foreground">{t("unknownParams.title")}</label>

      {entries.map(([key, value]) => (
        <div key={key} className="space-y-1 rounded border bg-muted/10 p-2">
          <div className="flex items-center justify-between gap-2">
            <span className="min-w-0 break-all font-mono text-[11px]">{key}</span>
            <button
              type="button"
              aria-label={`${t("unknownParams.delete")} ${key}`}
              onClick={() => remove(key)}
              className="shrink-0 text-muted-foreground hover:text-destructive"
            >
              <Trash2 className="h-3.5 w-3.5" />
            </button>
          </div>
          <UnknownParamValue
            name={key}
            value={value}
            onChange={(next) => write(key, next)}
          />
        </div>
      ))}

      <div className="space-y-1.5 rounded border bg-muted/10 p-2">
        <p className="text-[10px] font-medium text-muted-foreground">
          {t("unknownParams.add")}
        </p>
        <div className="flex min-w-0 gap-1.5">
          <input
            type="text"
            aria-label={t("unknownParams.key")}
            value={draftKey}
            onChange={(event) => {
              setDraftKey(event.target.value);
              setAddError(null);
            }}
            className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
          />
          <select
            aria-label={t("unknownParams.type")}
            value={draftType}
            onChange={(event) => setDraftType(event.target.value as ValueType)}
            className="shrink-0 border rounded px-1.5 py-0.5 bg-background text-[11px]"
          >
            <option value="string">string</option>
            <option value="number">number</option>
            <option value="boolean">boolean</option>
            <option value="json">JSON</option>
          </select>
        </div>
        <input
          type="text"
          aria-label={t("unknownParams.value")}
          value={draftValue}
          onChange={(event) => setDraftValue(event.target.value)}
          className="w-full border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
        />
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={addParameter}
          disabled={draftKey.trim().length === 0}
        >
          <Plus className="h-3.5 w-3.5" /> {t("unknownParams.add")}
        </Button>
        {addError && <p role="alert" className="text-[10px] text-destructive">{addError}</p>}
      </div>

      <Button type="button" variant="outline" size="sm" onClick={openRaw}>
        {t("unknownParams.editAll")}
      </Button>

      <Dialog open={rawOpen} onOpenChange={setRawOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t("rawParams.title")}</DialogTitle>
          </DialogHeader>
          <textarea
            rows={12}
            aria-label={t("rawParams.title")}
            value={rawDraft}
            onChange={(event) => setRawDraft(event.target.value)}
            className="w-full rounded border bg-background px-2 py-1 font-mono text-[11px]"
          />
          {rawError && (
            <p role="alert" className="text-[11px] text-destructive">{t("rawParams.invalid")}</p>
          )}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => setRawOpen(false)}>
              {t("rawParams.cancel")}
            </Button>
            <Button type="button" onClick={applyRaw}>{t("rawParams.apply")}</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}

function UnknownParamValue({
  name,
  value,
  onChange,
}: {
  name: string;
  value: unknown;
  onChange: (value: unknown) => void;
}) {
  if (typeof value === "boolean") {
    return (
      <label className="flex items-center gap-2 text-[11px]">
        <input
          type="checkbox"
          aria-label={name}
          checked={value}
          onChange={(event) => onChange(event.target.checked)}
        />
        <span className="font-mono">{String(value)}</span>
      </label>
    );
  }
  if (typeof value === "number") {
    return (
      <input
        type="number"
        aria-label={name}
        value={value}
        onChange={(event) => {
          if (event.target.value === "") return;
          const parsed = Number(event.target.value);
          if (Number.isFinite(parsed)) onChange(parsed);
        }}
        className="w-full border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
      />
    );
  }
  if (typeof value === "string") {
    return (
      <input
        type="text"
        aria-label={name}
        value={value}
        onChange={(event) => onChange(event.target.value)}
        className="w-full border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
      />
    );
  }
  return <JsonValueEditor name={name} value={value} onChange={onChange} />;
}

function JsonValueEditor({
  name,
  value,
  onChange,
}: {
  name: string;
  value: unknown;
  onChange: (value: unknown) => void;
}) {
  const t = useTranslations("BizApps.composer");
  const serialized = JSON.stringify(value ?? null, null, 2);
  const [draft, setDraft] = useState(serialized);
  const [error, setError] = useState(false);
  const [lastSerialized, setLastSerialized] = useState(serialized);

  if (serialized !== lastSerialized) {
    setLastSerialized(serialized);
    setDraft(serialized);
    setError(false);
  }

  const apply = () => {
    try {
      onChange(JSON.parse(draft));
      setError(false);
    } catch {
      setError(true);
    }
  };

  return (
    <>
      <textarea
        rows={3}
        aria-label={name}
        value={draft}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={apply}
        className="w-full border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
      />
      {error && (
        <p role="alert" className="text-[10px] text-destructive">{t("unknownParams.invalidJson")}</p>
      )}
    </>
  );
}
