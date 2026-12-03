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
import { Plus, Trash2 } from "lucide-react";
import type { BizAppEntity, BizAppField } from "@/types";
import { Button } from "@/components/ui/button";
import { RbacEditor } from "./RbacEditor";
import { RenameInput } from "./RenameInput";
import {
  ENTITY_NAME_PATTERN,
  fieldWithoutOptionLabels,
  nextOptionName,
  renameConflict,
} from "./rename-rules";

const FIELD_TYPES: BizAppField["type"][] = [
  "string",
  "number",
  "boolean",
  "enum",
  "date",
  "ref",
];

const STRING_FORMATS = ["email", "uri", "phone"] as const;
const KNOWLEDGE_ROLES = ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"] as const;

function omitFieldKey<K extends keyof BizAppField>(field: BizAppField, key: K): BizAppField {
  const next = { ...field };
  delete next[key];
  return next;
}

export interface EntityInspectorProps {
  entity: BizAppEntity;
  entities: BizAppEntity[];
  rbac?: Record<string, string[]>;
  onChange: (entity: BizAppEntity) => void;
  onRenameEntity: (oldName: string, newName: string) => void;
  onRenameField: (entityName: string, oldFieldName: string, newFieldName: string) => void;
}

export function EntityInspector({
  entity,
  entities,
  rbac,
  onChange,
  onRenameEntity,
  onRenameField,
}: EntityInspectorProps) {
  const t = useTranslations("BizApps.composer");
  type MessageKey = Parameters<typeof t>[0];
  const fields = entity.fields ?? [];

  const updateField = (index: number, next: BizAppField) => {
    onChange({ ...entity, fields: fields.map((field, i) => (i === index ? next : field)) });
  };

  const addField = () => {
    let index = fields.length + 1;
    while (fields.some((field) => field.name === `field${index}`)) index += 1;
    onChange({
      ...entity,
      fields: [...fields, { name: `field${index}`, type: "string", required: false }],
    });
  };

  const validatorFor = (
    taken: Set<string>,
  ) => (next: string): string | null => {
    const conflict = renameConflict(next, taken, ENTITY_NAME_PATTERN);
    if (conflict === "invalid") return t("rename.invalidName");
    if (conflict === "duplicate") return t("rename.duplicateName");
    return null;
  };

  const entityNameValidator = validatorFor(
    new Set(entities.filter((other) => other.name !== entity.name).map((other) => other.name)),
  );

  const changeFieldType = (index: number, type: BizAppField["type"]) => {
    const current = fields[index];
    const next: BizAppField = { ...current, type };
    if (type === "enum" && !next.options?.length) {
      next.options = ["option1", "option2"];
    }
    if (type !== "enum") {
      delete next.options;
      delete next.optionLabels;
    }
    if (type === "ref") {
      const other = entities.find((candidate) => candidate.name !== entity.name);
      if (other) next.entity = other.name;
      else delete next.entity;
    } else {
      delete next.entity;
    }
    updateField(index, next);
  };

  const setEntityLabel = (locale: "vi" | "en", value: string) => {
    const other = locale === "vi" ? "en" : "vi";
    const label = { ...entity.label, [locale]: value };
    // The old composer filled the other locale until it was edited by hand;
    // that keeps a half-translated label from rendering blank.
    if (!entity.label?.[other]) label[other] = value;
    onChange({ ...entity, label });
  };

  const setFieldLabel = (index: number, locale: "vi" | "en", value: string) => {
    updateField(index, {
      ...fields[index],
      label: { ...fields[index].label, [locale]: value },
    });
  };

  const knowledge = entity.knowledge ?? {};
  const readRoles = rbac?.read ?? [];
  const knowledgeRolesMissing = KNOWLEDGE_ROLES.some((role) => !readRoles.includes(role));

  return (
    <div className="space-y-4">
      <RenameInput
        id="entity-name"
        label={t("inspector.entityName")}
        value={entity.name}
        validate={entityNameValidator}
        onCommit={(next) => onRenameEntity(entity.name, next)}
      />

      <div className="flex min-w-0 gap-1.5">
        <div className="min-w-0 flex-1">
          <label htmlFor="entity-label-vi" className="font-medium text-muted-foreground">
            {t("fieldAdvanced.labelVi")}
          </label>
          <input
            id="entity-label-vi"
            type="text"
            value={entity.label?.vi ?? ""}
            onChange={(event) => setEntityLabel("vi", event.target.value)}
            className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
          />
        </div>
        <div className="min-w-0 flex-1">
          <label htmlFor="entity-label-en" className="font-medium text-muted-foreground">
            {t("fieldAdvanced.labelEn")}
          </label>
          <input
            id="entity-label-en"
            type="text"
            value={entity.label?.en ?? ""}
            onChange={(event) => setEntityLabel("en", event.target.value)}
            className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
          />
        </div>
      </div>

      <section className="space-y-2 rounded-lg border bg-muted/10 p-2.5">
        <h4 className="text-[11px] font-medium text-muted-foreground">
          {t("params.groups.knowledge" as MessageKey)}
        </h4>
        <label className="flex items-center gap-2 text-[11px]">
          <input
            type="checkbox"
            checked={Boolean(knowledge.project)}
            onChange={(event) => onChange({
              ...entity,
              knowledge: { ...knowledge, project: event.target.checked },
            })}
          />
          <span>{t("knowledge.project")}</span>
        </label>
        {knowledge.project && (
          <>
            <div>
              <label htmlFor="knowledge-title-field" className="text-[10px] text-muted-foreground">
                {t("knowledge.titleField")}
              </label>
              <select
                id="knowledge-title-field"
                value={knowledge.titleField ?? ""}
                onChange={(event) => onChange({
                  ...entity,
                  knowledge: { ...knowledge, titleField: event.target.value || undefined },
                })}
                className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
              >
                <option value="">{t("fieldAdvanced.none")}</option>
                {fields.map((field) => (
                  <option key={field.name} value={field.name}>{field.name}</option>
                ))}
              </select>
            </div>
            <div className="space-y-1">
              <p className="text-[10px] text-muted-foreground">{t("knowledge.fields")}</p>
              {fields.map((field) => {
                const selected = (knowledge.fields ?? []).includes(field.name);
                return (
                  <label key={field.name} className="flex items-center gap-2 text-[11px]">
                    <input
                      type="checkbox"
                      checked={selected}
                      onChange={(event) => {
                        const current = knowledge.fields ?? [];
                        const next = event.target.checked
                          ? [...current, field.name]
                          : current.filter((name) => name !== field.name);
                        onChange({
                          ...entity,
                          knowledge: { ...knowledge, fields: next },
                        });
                      }}
                    />
                    <span>{field.name}</span>
                  </label>
                );
              })}
            </div>
            {knowledgeRolesMissing && (
              <p className="text-[10px] text-amber-600">{t("knowledge.rbacWarning")}</p>
            )}
          </>
        )}
      </section>

      <details className="rounded-lg border bg-muted/10 p-2.5">
        <summary className="cursor-pointer text-[11px] font-medium text-muted-foreground">
          {t("entityRbac.title")}
        </summary>
        <div className="mt-2">
          <RbacEditor
            hideTitle
            titleKey="entityRbac.title"
            showEntityHint
            value={entity.rbac ?? {}}
            onChange={(next) => {
              const keys = Object.keys(next);
              onChange({ ...entity, rbac: keys.length > 0 ? next : undefined });
            }}
          />
        </div>
      </details>

      <div>
        <div className="mb-1.5 flex items-center justify-between">
          <label className="font-medium text-muted-foreground">{t("inspector.fields")}</label>
          <Button variant="ghost" size="icon-sm" onClick={addField} aria-label={t("inspector.add")}>
            <Plus className="h-3.5 w-3.5" />
          </Button>
        </div>
        <div className="space-y-2 overflow-x-hidden pr-1">
          {fields.map((field, index) => (
            <div key={index} className="space-y-1.5 rounded border bg-muted/20 p-2 overflow-hidden">
              <div className="flex min-w-0 items-start gap-1.5">
                <RenameInput
                  id={`field-name-${index}`}
                  ariaLabel={t("inspector.fieldName")}
                  value={field.name}
                  validate={validatorFor(new Set(
                    fields.filter((_, i) => i !== index).map((other) => other.name),
                  ))}
                  onCommit={(next) => onRenameField(entity.name, field.name, next)}
                  className="min-w-0 flex-1"
                />
                <select
                  aria-label={`${t("inspector.fieldName")} ${field.name} type`}
                  value={field.type}
                  onChange={(event) => changeFieldType(
                    index,
                    event.target.value as BizAppField["type"],
                  )}
                  className="shrink-0 border rounded px-1.5 py-0.5 bg-background text-[11px]"
                >
                  {FIELD_TYPES.map((type) => (
                    <option key={type} value={type}>{type}</option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={() => onChange({
                    ...entity,
                    fields: fields.filter((_, i) => i !== index),
                  })}
                  className="shrink-0 text-muted-foreground hover:text-destructive"
                  aria-label={`${t("inspector.remove")} ${field.name}`}
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </div>

              <div className="flex items-center gap-4 text-[11px]">
                <label className="flex items-center gap-1 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={Boolean(field.required)}
                    onChange={(event) => updateField(index, {
                      ...field,
                      required: event.target.checked,
                    })}
                  />
                  <span>{t("inspector.required")}</span>
                </label>
                <label className="flex items-center gap-1 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={Boolean(field.pii)}
                    onChange={(event) => updateField(index, { ...field, pii: event.target.checked })}
                  />
                  <span>{t("inspector.pii")}</span>
                </label>
              </div>

              {field.type === "string" && (
                <div className="flex min-w-0 gap-1.5">
                  <div className="min-w-0 flex-1">
                    <label
                      htmlFor={`field-maxlen-${index}`}
                      className="text-[10px] text-muted-foreground"
                    >
                      {t("fieldAdvanced.maxLen")}
                    </label>
                    <input
                      id={`field-maxlen-${index}`}
                      type="number"
                      min={1}
                      max={2000}
                      value={field.maxLen ?? ""}
                      onChange={(event) => {
                        const raw = event.target.value;
                        if (raw === "") {
                          updateField(index, omitFieldKey(field, "maxLen"));
                          return;
                        }
                        const parsed = Number(raw);
                        if (!Number.isFinite(parsed)) return;
                        updateField(index, { ...field, maxLen: parsed });
                      }}
                      className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
                    />
                  </div>
                  <div className="min-w-0 flex-1">
                    <label
                      htmlFor={`field-format-${index}`}
                      className="text-[10px] text-muted-foreground"
                    >
                      {t("fieldAdvanced.format")}
                    </label>
                    <select
                      id={`field-format-${index}`}
                      value={field.format ?? ""}
                      onChange={(event) => updateField(
                        index,
                        event.target.value === ""
                          ? omitFieldKey(field, "format")
                          : { ...field, format: event.target.value },
                      )}
                      className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
                    >
                      <option value="">{t("fieldAdvanced.none")}</option>
                      {STRING_FORMATS.map((format) => (
                        <option key={format} value={format}>{format}</option>
                      ))}
                    </select>
                  </div>
                </div>
              )}

              {field.type === "enum" && (
                <EnumOptionsEditor
                  field={field}
                  onChange={(next) => updateField(index, next)}
                />
              )}

              {field.type === "ref" && (
                <div>
                  <label
                    htmlFor={`field-ref-${index}`}
                    className="text-[10px] text-muted-foreground"
                  >
                    {t("fieldAdvanced.refEntity")}
                  </label>
                  <select
                    id={`field-ref-${index}`}
                    value={field.entity ?? ""}
                    onChange={(event) => updateField(
                      index,
                      event.target.value === ""
                        ? omitFieldKey(field, "entity")
                        : { ...field, entity: event.target.value },
                    )}
                    className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
                  >
                    <option value="">{t("fieldAdvanced.none")}</option>
                    {entities
                      .filter((candidate) => candidate.name !== entity.name)
                      .map((candidate) => (
                        <option key={candidate.name} value={candidate.name}>
                          {candidate.name}
                        </option>
                      ))}
                  </select>
                </div>
              )}

              <div className="flex min-w-0 gap-1.5">
                <div className="min-w-0 flex-1">
                  <label
                    htmlFor={`field-label-vi-${index}`}
                    className="text-[10px] text-muted-foreground"
                  >
                    {t("fieldAdvanced.labelVi")}
                  </label>
                  <input
                    id={`field-label-vi-${index}`}
                    type="text"
                    value={field.label?.vi ?? ""}
                    onChange={(event) => setFieldLabel(index, "vi", event.target.value)}
                    className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
                  />
                </div>
                <div className="min-w-0 flex-1">
                  <label
                    htmlFor={`field-label-en-${index}`}
                    className="text-[10px] text-muted-foreground"
                  >
                    {t("fieldAdvanced.labelEn")}
                  </label>
                  <input
                    id={`field-label-en-${index}`}
                    type="text"
                    value={field.label?.en ?? ""}
                    onChange={(event) => setFieldLabel(index, "en", event.target.value)}
                    className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
                  />
                </div>
              </div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

function EnumOptionsEditor({
  field,
  onChange,
}: {
  field: BizAppField;
  onChange: (field: BizAppField) => void;
}) {
  const t = useTranslations("BizApps.composer");
  const options = field.options ?? [];
  const labels = field.optionLabels ?? {};

  const write = (
    nextOptions: string[],
    nextLabels: NonNullable<BizAppField["optionLabels"]>,
  ) => onChange(fieldWithoutOptionLabels({ ...field, options: nextOptions }, nextLabels));

  const renameOption = (index: number, value: string) => {
    const previous = options[index];
    const nextLabels = { ...labels };
    const detail = nextLabels[previous];
    delete nextLabels[previous];
    if (detail && value.length > 0) nextLabels[value] = detail;
    write(options.map((option, i) => (i === index ? value : option)), nextLabels);
  };

  const setDetail = (
    option: string,
    patch: { label?: string; aliases?: string[] },
  ) => {
    const merged = { ...(labels[option] ?? {}), ...patch };
    const cleaned = Object.fromEntries(
      Object.entries(merged).filter(([, value]) =>
        value !== undefined && value !== "" && !(Array.isArray(value) && value.length === 0)),
    );
    const nextLabels = { ...labels };
    if (Object.keys(cleaned).length > 0) {
      nextLabels[option] = cleaned;
    } else {
      delete nextLabels[option];
    }
    write(options, nextLabels);
  };

  return (
    <div className="space-y-1.5">
      <p className="text-[10px] text-muted-foreground">{t("fieldAdvanced.options")}</p>
      {options.map((option, index) => (
        <div key={`${option}-${index}`} className="space-y-1 rounded border bg-background/40 p-1.5">
          <div className="flex min-w-0 gap-1.5">
            <input
              type="text"
              aria-label={`${t("fieldAdvanced.options")} ${index + 1}`}
              value={option}
              onChange={(event) => renameOption(index, event.target.value)}
              className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
            />
            <button
              type="button"
              aria-label={`${t("fieldAdvanced.removeOption")} ${index + 1}`}
              onClick={() => {
                const nextLabels = { ...labels };
                delete nextLabels[option];
                write(options.filter((_, i) => i !== index), nextLabels);
              }}
              className="shrink-0 text-muted-foreground hover:text-destructive"
            >
              <Trash2 className="h-3.5 w-3.5" />
            </button>
          </div>
          <input
            type="text"
            aria-label={`${t("fieldAdvanced.optionLabel")} ${index + 1}`}
            placeholder={t("fieldAdvanced.optionLabel")}
            value={labels[option]?.label ?? ""}
            onChange={(event) => setDetail(option, { label: event.target.value })}
            className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
          />
          <input
            type="text"
            aria-label={`${t("fieldAdvanced.aliases")} ${index + 1}`}
            placeholder={t("fieldAdvanced.aliases")}
            value={(labels[option]?.aliases ?? []).join(", ")}
            onChange={(event) => setDetail(option, {
              aliases: event.target.value
                .split(",")
                .map((alias) => alias.trim())
                .filter((alias) => alias.length > 0),
            })}
            className="w-full border rounded px-1.5 py-0.5 bg-background font-mono text-[11px]"
          />
        </div>
      ))}
      <Button
        type="button"
        variant="outline"
        size="sm"
        onClick={() => write([...options, nextOptionName(options)], labels)}
      >
        <Plus className="h-3.5 w-3.5" /> {t("fieldAdvanced.addOption")}
      </Button>
    </div>
  );
}
