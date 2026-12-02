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
import type { BizAppBlock, BizAppCredentialView, BizAppEntity, BizAppField } from "@/types";
import { Button } from "@/components/ui/button";
import { deleteParamValue, getParamValue, setParamValue } from "@/lib/bizapp-params";
import type { ParamField, ParamGroup } from "@/lib/bizapp-param-catalog";

export interface ParamFormProps {
  groups: ParamGroup[];
  params: Record<string, unknown>;
  onChange: (params: Record<string, unknown>) => void;
  entities: BizAppEntity[];
  blocks: BizAppBlock[];
  credentials?: BizAppCredentialView[];
  /** Validation messages keyed by catalog path. */
  errors?: Record<string, string>;
  /** Entity used to type the sink field keys when no entity path applies. */
  targetEntity?: string;
  idPrefix: string;
}

const SELECTABLE_FIELD_TYPES = new Set<BizAppField["type"]>([
  "string",
  "number",
  "boolean",
  "date",
  "enum",
]);

const INPUT_CLASS = "w-full mt-1 border rounded px-2 py-1 bg-background text-xs";

function asStringList(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((item): item is string => typeof item === "string") : [];
}

type ParamMapValue = string | number | boolean;

/**
 * `schedule.select` values are typed (boolean/number/string) and the backend
 * compares them against record payloads. Filtering to strings here silently
 * dropped `{enabled: true}` and rewrote the map without it on the next edit.
 */
function asValueMap(value: unknown): Record<string, ParamMapValue> {
  if (!value || typeof value !== "object" || Array.isArray(value)) return {};
  const entries = Object.entries(value).filter((entry): entry is [string, ParamMapValue] =>
    typeof entry[1] === "string"
    || typeof entry[1] === "number"
    || typeof entry[1] === "boolean",
  );
  return Object.fromEntries(entries);
}

function uniqueKey(taken: string[], base: string): string {
  if (!taken.includes(base)) return base;
  let index = 2;
  while (taken.includes(`${base}${index}`)) index += 1;
  return `${base}${index}`;
}

function entityByName(entities: BizAppEntity[], name: string | undefined): BizAppEntity | undefined {
  if (!name) return undefined;
  return entities.find((entity) => entity.name === name);
}

/** Dot paths are unique; the DOM id must stay a valid single token. */
function controlId(prefix: string, path: string): string {
  return `${prefix}-${path.replace(/\./g, "-")}`;
}

export function ParamForm({
  groups,
  params,
  onChange,
  entities,
  blocks,
  credentials = [],
  errors = {},
  targetEntity,
  idPrefix,
}: ParamFormProps) {
  const t = useTranslations("BizApps.composer");
  type MessageKey = Parameters<typeof t>[0];

  const write = (field: ParamField, value: unknown) => {
    onChange(value === undefined
      ? deleteParamValue(params, field.path)
      : setParamValue(params, field.path, value));
  };

  const renderControl = (field: ParamField, controlIdValue: string) => {
    const value = getParamValue(params, field.path);
    const enumOptions = field.enum ?? [];
    const label = t(field.labelKey as MessageKey);

    switch (field.kind) {
      case "boolean":
        return (
          <label className="flex items-center gap-2 text-[11px]">
            <input
              id={controlIdValue}
              type="checkbox"
              checked={value === true}
              aria-invalid={Boolean(errors[field.path])}
              onChange={(event) => write(field, event.target.checked)}
            />
            <span>{label}</span>
          </label>
        );
      case "number":
        return (
          <input
            id={controlIdValue}
            type="number"
            value={typeof value === "number" ? String(value) : ""}
            min={field.min}
            max={field.max}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => {
              const raw = event.target.value;
              if (raw === "") {
                write(field, undefined);
                return;
              }
              const parsed = Number(raw);
              if (!Number.isFinite(parsed)) return;
              write(field, parsed);
            }}
            className={INPUT_CLASS}
          />
        );
      case "select":
        return (
          <select
            id={controlIdValue}
            value={value === undefined || value === null ? "" : String(value)}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={INPUT_CLASS}
          >
            <option value="">{`— ${label} —`}</option>
            {enumOptions.map((option) => (
              <option key={option} value={option}>{option}</option>
            ))}
          </select>
        );
      case "duration":
        return (
          <input
            id={controlIdValue}
            type="text"
            value={typeof value === "string" ? value : ""}
            placeholder="PT1H"
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={`${INPUT_CLASS} font-mono text-[11px]`}
          />
        );
      case "textarea":
        return (
          <textarea
            id={controlIdValue}
            rows={3}
            value={typeof value === "string" ? value : ""}
            maxLength={field.max}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={`${INPUT_CLASS} font-mono text-[11px]`}
          />
        );
      case "stringList":
      case "hostList":
        return (
          <StringListControl
            field={field}
            value={asStringList(value)}
            onChange={(next) => write(field, next.length === 0 ? undefined : next)}
            trimOnBlur={field.kind === "hostList"}
          />
        );
      case "pointerMap":
      case "fieldMap":
      case "selectMap":
        return (
          <MapControl
            field={field}
            value={asValueMap(value)}
            onChange={(next) => write(field, Object.keys(next).length === 0 ? undefined : next)}
            entities={entities}
            params={params}
            targetEntity={targetEntity}
            idPrefix={idPrefix}
          />
        );
      case "credential": {
        const formats = typeof field.formats === "function" ? field.formats(params) : field.formats;
        const name = typeof value === "string" ? value : "";
        const listId = `${controlIdValue}-options`;
        const options = credentials.filter(
          (credential) => !formats || formats.includes(credential.format),
        );
        const known = credentials.find((credential) => credential.name === name);
        const mismatch = Boolean(known && formats && !formats.includes(known.format));
        return (
          <>
            <input
              id={controlIdValue}
              type="text"
              list={listId}
              value={name}
              aria-invalid={Boolean(errors[field.path]) || mismatch}
              onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
              className={`${INPUT_CLASS} font-mono text-[11px]`}
            />
            <datalist id={listId}>
              {options.map((credential) => (
                <option key={credential.id} value={credential.name} />
              ))}
            </datalist>
            {mismatch && (
              <p className="text-[10px] text-amber-600">{t("params.credentialFormatMismatch")}</p>
            )}
          </>
        );
      }
      case "entitySelect":
        return (
          <select
            id={controlIdValue}
            value={typeof value === "string" ? value : ""}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={INPUT_CLASS}
          >
            <option value="">{`— ${label} —`}</option>
            {entities.map((entity) => (
              <option key={entity.name} value={entity.name}>{entity.name}</option>
            ))}
          </select>
        );
      case "fieldSelect": {
        const source = entityByName(entities, String(getParamValue(params, field.entityPath ?? "") ?? ""));
        return (
          <select
            id={controlIdValue}
            value={typeof value === "string" ? value : ""}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={INPUT_CLASS}
          >
            <option value="">{`— ${label} —`}</option>
            {(source?.fields ?? []).map((candidate) => (
              <option key={candidate.name} value={candidate.name}>{candidate.name}</option>
            ))}
          </select>
        );
      }
      case "blockSelect":
        return (
          <select
            id={controlIdValue}
            value={typeof value === "string" ? value : ""}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={INPUT_CLASS}
          >
            <option value="">{`— ${label} —`}</option>
            {blocks
              .filter((block) => block.type === "knowledge_base")
              .map((block) => (
                <option key={block.id} value={block.id}>{block.id}</option>
              ))}
          </select>
        );
      case "json":
        return (
          <JsonControl
            id={controlIdValue}
            value={value}
            invalid={Boolean(errors[field.path])}
            onChange={(next) => write(field, next)}
          />
        );
      default:
        return (
          <input
            id={controlIdValue}
            type="text"
            value={typeof value === "string" || typeof value === "number" ? String(value) : ""}
            maxLength={field.max}
            aria-invalid={Boolean(errors[field.path])}
            onChange={(event) => write(field, event.target.value === "" ? undefined : event.target.value)}
            className={INPUT_CLASS}
          />
        );
    }
  };

  return (
    <div className="space-y-3">
      {groups
        .filter((group) => !group.visibleWhen || group.visibleWhen(params))
        .map((group) => {
          const fields = group.fields.filter(
            (field) => !field.visibleWhen || field.visibleWhen(params),
          );
          if (fields.length === 0) return null;
          // `min-w-0` overrides the UA `min-inline-size: min-content` on a
          // fieldset, which would otherwise push the row remove buttons
          // outside the 320px inspector.
          return (
            <fieldset
              key={group.id}
              className="min-w-0 rounded-lg border bg-muted/10 p-2.5 space-y-2"
            >
              <legend className="px-1 text-[11px] font-medium text-muted-foreground">
                {t(group.labelKey as MessageKey)}
              </legend>
              {fields.map((field) => {
                const id = controlId(idPrefix, field.path);
                const error = errors[field.path];
                const label = t(field.labelKey as MessageKey);
                return (
                  <div key={field.path} className="space-y-1">
                    {field.kind !== "boolean" && (
                      <label htmlFor={id} className="font-medium text-muted-foreground">
                        {label}
                      </label>
                    )}
                    {renderControl(field, id)}
                    {error && (
                      <p role="alert" className="text-[10px] text-destructive">{error}</p>
                    )}
                  </div>
                );
              })}
            </fieldset>
          );
        })}
    </div>
  );
}

function StringListControl({
  field,
  value,
  onChange,
  trimOnBlur,
}: {
  field: ParamField;
  value: string[];
  onChange: (value: string[]) => void;
  trimOnBlur: boolean;
}) {
  const t = useTranslations("BizApps.composer");
  const label = t(field.labelKey as Parameters<typeof t>[0]);
  const atLimit = field.maxItems !== undefined && value.length >= field.maxItems;
  const update = (index: number, next: string) => {
    const copy = [...value];
    copy[index] = next;
    onChange(copy);
  };
  return (
    <div className="space-y-1.5">
      {value.map((item, index) => (
        <div key={`${field.path}-${index}`} className="flex min-w-0 gap-1.5">
          <input
            type="text"
            value={item}
            aria-label={`${label} ${index + 1}`}
            onChange={(event) => update(index, event.target.value)}
            onBlur={
              trimOnBlur
                ? (event) => {
                  const trimmed = event.target.value.trim();
                  if (trimmed !== event.target.value) update(index, trimmed);
                }
                : undefined
            }
            className="min-w-0 flex-1 border rounded px-2 py-1 bg-background font-mono text-[11px]"
          />
          <button
            type="button"
            onClick={() => onChange(value.filter((_, i) => i !== index))}
            className="shrink-0 text-muted-foreground hover:text-destructive"
            aria-label={`${t("inspector.remove")} ${index + 1}`}
          >
            <Trash2 className="h-3.5 w-3.5" />
          </button>
        </div>
      ))}
      <Button
        type="button"
        variant="outline"
        size="sm"
        disabled={atLimit}
        aria-label={`${t("inspector.add")} ${label}`}
        onClick={() => onChange([...value, ""])}
      >
        <Plus className="h-3.5 w-3.5" /> {t("inspector.add")}
      </Button>
    </div>
  );
}

/**
 * Pointer, field and select maps share one row editor: a key column plus a
 * value column. Pointer/field maps store JSON pointers; select maps store the
 * selected field's value, so the value control follows that field's type.
 */
function MapControl({
  field,
  value,
  onChange,
  entities,
  params,
  targetEntity,
  idPrefix,
}: {
  field: ParamField;
  value: Record<string, ParamMapValue>;
  onChange: (value: Record<string, ParamMapValue>) => void;
  entities: BizAppEntity[];
  params: Record<string, unknown>;
  targetEntity?: string;
  idPrefix: string;
}) {
  const t = useTranslations("BizApps.composer");
  type MessageKey = Parameters<typeof t>[0];
  const entries = Object.entries(value);
  const atLimit = field.maxItems !== undefined && entries.length >= field.maxItems;
  const entityName = field.entityPath
    ? String(getParamValue(params, field.entityPath) ?? "")
    : targetEntity ?? "";
  const source = entityByName(entities, entityName);
  const keyedSelect = field.kind === "fieldMap" || field.kind === "selectMap";
  const selectableFields = field.kind === "selectMap"
    ? (source?.fields ?? []).filter((candidate) => SELECTABLE_FIELD_TYPES.has(candidate.type))
    : (source?.fields ?? []);

  const rewrite = (index: number, key: string, entry: ParamMapValue) => {
    const next: Record<string, ParamMapValue> = {};
    entries.forEach(([oldKey, oldValue], i) => {
      const finalKey = i === index ? key : oldKey;
      if (finalKey.trim().length === 0) return;
      next[finalKey] = i === index ? entry : oldValue;
    });
    onChange(next);
  };

  const addRow = () => {
    const taken = entries.map(([key]) => key);
    const base = source?.fields[0]?.name ?? "key";
    const key = uniqueKey(taken, base);
    onChange({ ...value, [key]: "" });
  };

  const removeRow = (index: number) => {
    const next: Record<string, ParamMapValue> = {};
    entries.forEach(([key, entry], i) => {
      if (i !== index) next[key] = entry;
    });
    onChange(next);
  };

  const renderValueControl = (index: number, key: string, entry: ParamMapValue) => {
    const id = `${controlId(idPrefix, field.path)}-value-${index}`;
    const ariaLabel = `${t(field.labelKey as MessageKey)} ${t("unknownParams.value")} ${index + 1}`;
    const className = "min-w-0 flex-1 border rounded px-1.5 py-1 bg-background font-mono text-[11px]";
    const sourceField = field.kind === "selectMap"
      ? source?.fields.find((candidate) => candidate.name === key)
      : undefined;

    if (sourceField?.type === "boolean") {
      const current = entry === true || entry === "true"
        ? "true"
        : entry === false || entry === "false"
          ? "false"
          : "";
      return (
        <select
          id={id}
          aria-label={ariaLabel}
          value={current}
          onChange={(event) => rewrite(
            index,
            key,
            event.target.value === "" ? "" : event.target.value === "true",
          )}
          className={className}
        >
          <option value="">—</option>
          <option value="true">true</option>
          <option value="false">false</option>
        </select>
      );
    }

    if (sourceField?.type === "number") {
      return (
        <input
          id={id}
          type="number"
          aria-label={ariaLabel}
          value={typeof entry === "number" ? String(entry) : ""}
          onChange={(event) => {
            const raw = event.target.value;
            if (raw === "") {
              rewrite(index, key, "");
              return;
            }
            const parsed = Number(raw);
            if (Number.isFinite(parsed)) rewrite(index, key, parsed);
          }}
          className={className}
        />
      );
    }

    if (sourceField?.type === "enum") {
      return (
        <select
          id={id}
          aria-label={ariaLabel}
          value={typeof entry === "string" ? entry : ""}
          onChange={(event) => rewrite(index, key, event.target.value)}
          className={className}
        >
          <option value="">—</option>
          {(sourceField.options ?? []).map((option) => (
            <option key={option} value={option}>{option}</option>
          ))}
        </select>
      );
    }

    const pointer = field.kind === "pointerMap" || field.kind === "fieldMap";
    return (
      <input
        id={id}
        type="text"
        aria-label={ariaLabel}
        value={String(entry)}
        placeholder={pointer ? "/path" : t("unknownParams.value")}
        onChange={(event) => rewrite(index, key, event.target.value)}
        className={className}
      />
    );
  };

  return (
    <div className="space-y-1.5">
      {entries.map(([key, entry], index) => {
        const keyId = `${controlId(idPrefix, field.path)}-key-${index}`;
        return (
          <div key={`${field.path}-${index}`} className="flex min-w-0 items-start gap-1.5">
            {keyedSelect && selectableFields.length > 0 ? (
              <select
                id={keyId}
                aria-label={t(field.labelKey as MessageKey)}
                value={key}
                onChange={(event) => rewrite(index, event.target.value, entry)}
                className="min-w-0 flex-1 border rounded px-1.5 py-1 bg-background text-[11px]"
              >
                <option value="">{`— ${t(field.labelKey as MessageKey)} —`}</option>
                {selectableFields.map((candidate) => (
                  <option key={candidate.name} value={candidate.name}>{candidate.name}</option>
                ))}
              </select>
            ) : (
              <input
                id={keyId}
                type="text"
                aria-label={`${t(field.labelKey as MessageKey)} ${index + 1}`}
                value={key}
                onChange={(event) => rewrite(index, event.target.value, entry)}
                className="min-w-0 flex-1 border rounded px-1.5 py-1 bg-background font-mono text-[11px]"
              />
            )}
            {renderValueControl(index, key, entry)}
            <button
              type="button"
              onClick={() => removeRow(index)}
              className="shrink-0 text-muted-foreground hover:text-destructive"
              aria-label={`${t("inspector.remove")} ${index + 1}`}
            >
              <Trash2 className="h-3.5 w-3.5" />
            </button>
          </div>
        );
      })}
      <Button
        type="button"
        variant="outline"
        size="sm"
        disabled={atLimit}
        aria-label={`${t("inspector.add")} ${t(field.labelKey as MessageKey)}`}
        onClick={addRow}
      >
        <Plus className="h-3.5 w-3.5" /> {t("inspector.add")}
      </Button>
    </div>
  );
}

function JsonControl({
  id,
  value,
  invalid,
  onChange,
}: {
  id: string;
  value: unknown;
  invalid: boolean;
  onChange: (value: unknown) => void;
}) {
  const t = useTranslations("BizApps.composer");
  const serialized = value === undefined ? "" : JSON.stringify(value, null, 2);
  const [draft, setDraft] = useState(serialized);
  const [syntaxError, setSyntaxError] = useState(false);
  const [lastSerialized, setLastSerialized] = useState(serialized);

  if (serialized !== lastSerialized) {
    setLastSerialized(serialized);
    setDraft(serialized);
    setSyntaxError(false);
  }

  const apply = () => {
    if (draft.trim() === "") {
      setSyntaxError(false);
      onChange(undefined);
      return;
    }
    try {
      onChange(JSON.parse(draft));
      setSyntaxError(false);
    } catch {
      setSyntaxError(true);
    }
  };

  return (
    <>
      <textarea
        id={id}
        rows={4}
        value={draft}
        aria-invalid={invalid || syntaxError}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={apply}
        className={`${INPUT_CLASS} font-mono text-[11px]`}
      />
      <div className="flex items-center gap-2">
        <Button type="button" variant="outline" size="sm" onClick={apply}>
          {t("rawParams.apply")}
        </Button>
        {syntaxError && (
          <p role="alert" className="text-[10px] text-destructive">{t("rawParams.invalid")}</p>
        )}
      </div>
    </>
  );
}
