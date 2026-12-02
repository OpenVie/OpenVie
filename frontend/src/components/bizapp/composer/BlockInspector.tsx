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
import { Plus, X } from "lucide-react";
import type {
  BizAppBlock,
  BizAppCredentialView,
  BizAppEntity,
  BizAppValidationIssue,
} from "@/types";
import { Button } from "@/components/ui/button";
import { reportViewsOf } from "@/lib/bizapp-report";
import { handledTopLevelKeys, paramGroupsFor } from "@/lib/bizapp-param-catalog";
import { ExternalCallEditor } from "./ExternalCallEditor";
import { ParamForm } from "./ParamForm";
import { ReportBuilder } from "./ReportBuilder";
import { RenameInput } from "./RenameInput";
import { UnknownParamsEditor } from "./UnknownParamsEditor";
import { BLOCK_ID_PATTERN, renameConflict } from "./rename-rules";
import { useBlockLabel, useParamLabel } from "./use-block-label";

export const DEFAULT_APPROVAL_TEMPLATE = "processes/bizapp-single-approval.bpmn20.xml";

type ApprovalPreset = {
  template: string;
  levels: 1 | 2;
};

const APPROVAL_PRESETS: ApprovalPreset[] = [
  { template: DEFAULT_APPROVAL_TEMPLATE, levels: 1 },
  { template: "processes/bizapp-two-level-approval.bpmn20.xml", levels: 2 },
];

const WEBHOOK_EVENTS: Array<{ value: string; labelKey: string; descriptionKey: string }> = [
  { value: "record.created", labelKey: "inspector.eventCreated", descriptionKey: "inspector.eventCreatedDesc" },
  { value: "record.updated", labelKey: "inspector.eventUpdated", descriptionKey: "inspector.eventUpdatedDesc" },
  { value: "record.archived", labelKey: "inspector.eventArchived", descriptionKey: "inspector.eventArchivedDesc" },
  { value: "record.restored", labelKey: "inspector.eventRestored", descriptionKey: "inspector.eventRestoredDesc" },
  { value: "record.submitted", labelKey: "inspector.eventSubmitted", descriptionKey: "inspector.eventSubmittedDesc" },
  { value: "record.decided", labelKey: "inspector.eventDecided", descriptionKey: "inspector.eventDecidedDesc" },
];

export interface BlockInspectorProps {
  block: BizAppBlock;
  onChange: (block: BizAppBlock) => void;
  entities?: BizAppEntity[];
  blocks?: BizAppBlock[];
  credentials?: BizAppCredentialView[];
  issues?: BizAppValidationIssue[];
  onRenameBlock: (oldId: string, newId: string) => void;
}

export function BlockInspector({
  block,
  onChange,
  entities = [],
  blocks = [],
  credentials,
  issues,
  onRenameBlock,
}: BlockInspectorProps) {
  const t = useTranslations("BizApps.composer");
  const labels = useBlockLabel();
  const params = block.params ?? {};

  const updateParam = (key: string, value: unknown) => {
    const updated = { ...params };
    if (value === undefined) delete updated[key];
    else updated[key] = value;
    onChange({ ...block, params: updated });
  };
  const updateParams = (next: Record<string, unknown>) => {
    onChange({ ...block, params: next });
  };

  const knowledgeBlocks = blocks.filter((candidate) => candidate.type === "knowledge_base");
  const takenIds = new Set(
    blocks.filter((candidate) => candidate.id !== block.id).map((candidate) => candidate.id),
  );
  const blockIdValidator = (next: string) => {
    const conflict = renameConflict(next, takenIds, BLOCK_ID_PATTERN);
    if (conflict === "invalid") return t("rename.invalidBlockId");
    if (conflict === "duplicate") return t("rename.duplicateName");
    return null;
  };

  const handledKeys = new Set(handledTopLevelKeys(block.type));
  const unsupportedOcr = block.type === "knowledge_base" && Object.hasOwn(params, "ocrEnabled");
  if (unsupportedOcr) handledKeys.add("ocrEnabled");
  const groups = paramGroupsFor(block.type);

  return (
    <div className="space-y-4">
      <div className="space-y-2 rounded-lg border bg-muted/20 p-2.5">
        <div className="flex items-center justify-between gap-2">
          <p className="font-semibold text-sm">{labels.name(block.type)}</p>
          <span className="shrink-0 rounded bg-muted px-1.5 py-0.5 text-[10px] uppercase tracking-wide text-muted-foreground">
            {block.type}
          </span>
        </div>
        <RenameInput
          id={`block-id-${block.id}`}
          label={t("rename.blockIdTitle")}
          value={block.id}
          validate={blockIdValidator}
          onCommit={(next) => onRenameBlock(block.id, next)}
        />
      </div>

      {block.type === "approval_workitem" && (() => {
        const currentTemplate = String(params.bpmnTemplate || DEFAULT_APPROVAL_TEMPLATE);
        const activePreset = APPROVAL_PRESETS.find((preset) => preset.template === currentTemplate);
        const twoLevel = activePreset?.levels === 2;
        const selectPreset = (template: string) => {
          const preset = APPROVAL_PRESETS.find((candidate) => candidate.template === template);
          const next: Record<string, unknown> = { ...params, bpmnTemplate: template };
          if (preset?.levels === 2 && !next.candidateRole) {
            next.candidateRole = "WORKSPACE_ADMIN";
          }
          onChange({ ...block, params: next });
        };
        return (
          <div className="space-y-3 border-t pt-3">
            <div>
              <label className="font-medium text-muted-foreground">{t("inspector.approvalProcess")}</label>
              <select
                value={currentTemplate}
                onChange={(event) => selectPreset(event.target.value)}
                className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
              >
                {APPROVAL_PRESETS.map((preset) => (
                  <option key={preset.template} value={preset.template}>
                    {preset.levels === 2
                      ? t("inspector.approvalTwo")
                      : t("inspector.approvalSingle")}
                  </option>
                ))}
                {!activePreset && (
                  <option value={currentTemplate}>{t("inspector.customProcess")}</option>
                )}
              </select>
              <p className="mt-1 text-[11px] text-muted-foreground">
                {activePreset
                  ? t(activePreset.levels === 2
                    ? "inspector.approvalTwoDesc"
                    : "inspector.approvalSingleDesc")
                  : t("inspector.customProcessDesc")}
              </p>
            </div>
            {!activePreset && (
              <div>
                <label
                  htmlFor={`bpmn-path-${block.id}`}
                  className="font-medium text-muted-foreground"
                >
                  {t("inspector.customProcess")}
                </label>
                <input
                  id={`bpmn-path-${block.id}`}
                  type="text"
                  value={currentTemplate}
                  onChange={(event) => updateParam("bpmnTemplate", event.target.value)}
                  className="w-full mt-1 border rounded px-2 py-1 bg-background font-mono text-[11px]"
                />
              </div>
            )}
            <div>
              <label className="font-medium text-muted-foreground">
                {twoLevel ? t("inspector.firstLevelApprover") : t("inspector.approverRole")}
              </label>
              <select
                value={String(params.candidateRole || "WORKSPACE_ADMIN")}
                onChange={(event) => updateParam("candidateRole", event.target.value)}
                className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
              >
                <option value="WORKSPACE_ADMIN">{t("inspector.workspaceAdmin")}</option>
                <option value="ORG_OWNER">{t("inspector.orgOwner")}</option>
                <option value="MEMBER">{t("inspector.member")}</option>
              </select>
              {twoLevel && (
                <p className="mt-1 text-[11px] text-muted-foreground">
                  {t("inspector.secondLevel")}
                </p>
              )}
            </div>
            {twoLevel && (
              <p className="rounded border bg-muted/20 px-2 py-1.5 text-[11px] text-muted-foreground">
                {t("inspector.approvalFlow")}
              </p>
            )}
          </div>
        );
      })()}

      {block.type === "external_call" && (
        <ExternalCallEditor
          block={block}
          entities={entities}
          blocks={blocks}
          credentials={credentials}
          issues={issues}
          onChange={onChange}
        />
      )}

      {block.type === "notify" && (
        <div className="space-y-3 border-t pt-3">
          <RecipientListField
            value={Array.isArray(params.to) ? (params.to as string[]) : []}
            entities={entities}
            onChange={(value) => updateParam("to", value)}
          />
        </div>
      )}

      {block.type === "report" && (
        <ReportBuilder
          views={reportViewsOf(block)}
          entities={entities}
          onChange={(views) => updateParam("views", views)}
        />
      )}

      {block.type === "webhook_out" && (
        <WebhookEventsField
          value={Array.isArray(params.events) ? (params.events as string[]) : []}
          onChange={(events) => updateParam("events", events)}
        />
      )}

      {block.type === "knowledge_base" && (
        <div className="rounded-lg border bg-muted/20 p-3 space-y-1 text-[11px] text-muted-foreground">
          <p className="font-medium text-foreground">{t("node.knowledgeBaseAutomaticTitle")}</p>
          <p>{t("node.knowledgeBaseAutomaticBody")}</p>
        </div>
      )}

      {unsupportedOcr && (
        <div className="space-y-1.5 rounded border border-amber-500/40 bg-amber-500/10 p-2 text-[11px] text-amber-800 dark:text-amber-200">
          <p>{t("unknownParams.unsupportedOcr")}</p>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => updateParam("ocrEnabled", undefined)}
          >
            {t("unknownParams.delete")}
          </Button>
        </div>
      )}

      {groups.length > 0 && block.type !== "external_call" && (
        <ParamForm
          groups={groups}
          params={params}
          onChange={updateParams}
          entities={entities}
          blocks={blocks}
          credentials={credentials}
          idPrefix={`${block.id}-params`}
        />
      )}

      {block.type === "assistant" && knowledgeBlocks.length === 0 && (
        <p className="text-[10px] text-amber-600">{t("node.knowledgeBaseMissing")}</p>
      )}

      {block.type !== "external_call" && (
        <UnknownParamsEditor
          block={block}
          handledKeys={handledKeys}
          onChange={onChange}
        />
      )}
    </div>
  );
}

function WebhookEventsField({
  value,
  onChange,
}: {
  value: string[];
  onChange: (events: string[]) => void;
}) {
  const t = useTranslations("BizApps.composer");
  const [draft, setDraft] = useState("");
  const [error, setError] = useState<string | null>(null);

  const toggle = (event: string, checked: boolean) => {
    onChange(checked ? [...value, event] : value.filter((candidate) => candidate !== event));
  };

  const addCustom = () => {
    const next = draft.trim();
    if (!next) return;
    if (value.includes(next)) {
      setError(t("rename.duplicateName"));
      return;
    }
    setError(null);
    onChange([...value, next]);
    setDraft("");
  };

  return (
    <div className="space-y-2 border-t pt-3">
      <label className="font-medium text-muted-foreground">{t("inspector.eventsToSend")}</label>
      <div className="space-y-1.5">
        {WEBHOOK_EVENTS.map((event) => (
          <label
            key={event.value}
            className="flex items-start gap-2 rounded border bg-muted/10 p-2 cursor-pointer"
          >
            <input
              type="checkbox"
              className="mt-0.5"
              checked={value.includes(event.value)}
              onChange={(changeEvent) => toggle(event.value, changeEvent.target.checked)}
            />
            <span>
              <span className="block text-[11px] font-medium">
                {t(event.labelKey as Parameters<typeof t>[0])}
              </span>
              <span className="block text-[10px] text-muted-foreground">
                {t(event.descriptionKey as Parameters<typeof t>[0])}
              </span>
            </span>
          </label>
        ))}
      </div>
      {value.length === 0 && (
        <p className="rounded border border-amber-500/40 bg-amber-500/10 p-2 text-[10px] text-amber-700 dark:text-amber-300">
          {t("inspector.chooseEvent")}
        </p>
      )}
      <div className="flex min-w-0 gap-1.5">
        <input
          type="text"
          aria-label={t("inspector.customEvent")}
          placeholder="record.event"
          value={draft}
          onChange={(event) => {
            setDraft(event.target.value);
            setError(null);
          }}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              event.preventDefault();
              addCustom();
            }
          }}
          className="min-w-0 flex-1 border rounded px-2 py-1 bg-background font-mono text-[11px]"
        />
        <Button type="button" variant="outline" size="sm" onClick={addCustom} disabled={!draft.trim()}>
          <Plus className="h-3.5 w-3.5" /> {t("inspector.add")}
        </Button>
      </div>
      {error && <p role="alert" className="text-[10px] text-destructive">{error}</p>}
      <p className="text-[10px] text-muted-foreground">{t("inspector.webhookHint")}</p>
    </div>
  );
}

type ParamTranslator = (key: string) => string | null;

function friendlyLabel(key: string, translate: ParamTranslator): string {
  const translated = translate(key);
  if (translated) return translated;
  return key
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .replace(/[_-]+/g, " ")
    .replace(/\b\w/g, (char) => char.toUpperCase());
}

function RecipientListField({
  value,
  entities,
  onChange,
}: {
  value: string[];
  entities: BizAppEntity[];
  onChange: (value: string[]) => void;
}) {
  const t = useTranslations("BizApps.composer");
  const translate = useParamLabel();
  const [draft, setDraft] = useState("");
  const suggestions = [
    { value: "creator", label: t("inspector.recordCreator") },
    ...entities.flatMap((entity) =>
      (entity.fields || [])
        .filter((field) => /email|mail/i.test(field.name) || /email/i.test(field.format || ""))
        .map((field) => ({
          value: `record.${field.name}`,
          label: `${entity.label?.en || entity.label?.vi || entity.name} · ${
            field.label?.en || field.label?.vi || friendlyLabel(field.name, translate)
          }`,
        })),
    ),
  ];

  const add = () => {
    const next = draft.trim();
    if (!next || value.includes(next)) return;
    onChange([...value, next]);
    setDraft("");
  };

  return (
    <div className="space-y-2">
      <label className="font-medium text-muted-foreground">{t("inspector.recipients")}</label>
      {value.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {value.map((recipient, index) => (
            <span
              key={`${recipient}-${index}`}
              title={recipient}
              className="inline-flex items-center gap-1 rounded-full border bg-muted px-2 py-0.5 text-[11px]"
            >
              {recipientLabel(recipient, entities, t("inspector.recordCreator"), translate)}
              <button
                type="button"
                onClick={() => onChange(value.filter((_, i) => i !== index))}
                className="text-muted-foreground hover:text-destructive"
                title={t("inspector.removeRecipient")}
              >
                <X className="h-3 w-3" />
              </button>
            </span>
          ))}
        </div>
      )}
      <div className="flex min-w-0 gap-1.5">
        <input
          type="text"
          list="recipient-suggestions"
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              event.preventDefault();
              add();
            }
          }}
          placeholder={t("inspector.recipientPlaceholder")}
          className="min-w-0 flex-1 border rounded px-2 py-1 bg-background text-[11px]"
        />
        <datalist id="recipient-suggestions">
          {suggestions.map((suggestion) => (
            <option key={suggestion.value} value={suggestion.value}>
              {suggestion.label}
            </option>
          ))}
        </datalist>
        <Button type="button" variant="outline" size="sm" onClick={add} disabled={!draft.trim()}>
          <Plus className="h-3.5 w-3.5" /> {t("inspector.add")}
        </Button>
      </div>
      <p className="text-[10px] text-muted-foreground">{t("inspector.recipientHint")}</p>
    </div>
  );
}

function recipientLabel(
  value: string,
  entities: BizAppEntity[],
  creatorLabel: string,
  translate: ParamTranslator,
): string {
  if (value === "creator") return creatorLabel;
  if (value.startsWith("record.")) {
    const fieldName = value.slice("record.".length);
    for (const entity of entities) {
      const field = (entity.fields || []).find((candidate) => candidate.name === fieldName);
      if (field) {
        return field.label?.en || field.label?.vi || friendlyLabel(field.name, translate);
      }
    }
    return friendlyLabel(fieldName, translate);
  }
  if (value.startsWith("config.")) {
    return `Config · ${friendlyLabel(value.slice("config.".length), translate)}`;
  }
  return value;
}
