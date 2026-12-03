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
import { Code } from "lucide-react";
import type {
  BizAppBlock,
  BizAppCredentialView,
  BizAppEntity,
  BizAppValidationIssue,
} from "@/types";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  inferExternalCallProtocol,
  setParamValue,
  switchExternalCallProtocol,
} from "@/lib/bizapp-params";
import { paramGroupsFor } from "@/lib/bizapp-param-catalog";
import { sinkTargetEntity } from "@/lib/bizapp-manifest-edit";
import { ParamForm } from "./ParamForm";
import { issueMessagesByParamPath } from "./validation-issues";

export interface ExternalCallEditorProps {
  block: BizAppBlock;
  entities: BizAppEntity[];
  blocks: BizAppBlock[];
  credentials?: BizAppCredentialView[];
  issues?: BizAppValidationIssue[];
  onChange: (block: BizAppBlock) => void;
}

const HTTP_ONLY_KEYS = ["url", "method", "bodyTemplate", "auth"] as const;
const MQTT_ONLY_KEYS = ["brokerUrl", "topic", "qos", "maxMessages"] as const;

export function ExternalCallEditor({
  block,
  entities,
  blocks,
  credentials,
  issues,
  onChange,
}: ExternalCallEditorProps) {
  const t = useTranslations("BizApps.composer");
  const params = block.params ?? {};
  const protocol = inferExternalCallProtocol(params);
  const declaredProtocol = typeof params.protocol === "string";
  const staleKeys: readonly string[] = protocol === "mqtt" ? HTTP_ONLY_KEYS : MQTT_ONLY_KEYS;
  const hasStaleParams = staleKeys.some((key) => Object.hasOwn(params, key));
  // The Inspector owns the node-level issue list; this editor only maps
  // `blocks.<id>.params.<path>` issues onto the fields that caused them.
  const paramErrors = issueMessagesByParamPath(issues, block.id);
  const targetEntity = sinkTargetEntity(block, entities);

  const [rawOpen, setRawOpen] = useState(false);
  const [rawDraft, setRawDraft] = useState("{}");
  const [rawError, setRawError] = useState(false);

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

  const handleParamsChange = (next: Record<string, unknown>) => {
    const nextProtocol = inferExternalCallProtocol(next);
    if (nextProtocol !== protocol) {
      // The protocol select is the only widget that changes protocols, so the
      // previous params are the right base: switching drops the other
      // adapter's keys in the same undoable edit.
      onChange({
        ...block,
        params: switchExternalCallProtocol(declaredProtocol ? params : next, nextProtocol),
      });
      return;
    }
    onChange({ ...block, params: next });
  };

  return (
    <div className="space-y-3">
      {!declaredProtocol && (
        <div className="space-y-1.5 rounded border border-amber-500/40 bg-amber-500/10 p-2 text-[11px] text-amber-800 dark:text-amber-200">
          <p>
            {t("externalCall.protocolMissing")} {t("externalCall.treatedAs", { protocol })}
          </p>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => onChange({
              ...block,
              params: setParamValue(params, "protocol", protocol),
            })}
          >
            {t("externalCall.setProtocol")}
          </Button>
        </div>
      )}

      {hasStaleParams && (
        <div className="space-y-1.5 rounded border border-amber-500/40 bg-amber-500/10 p-2 text-[11px] text-amber-800 dark:text-amber-200">
          <p>{t("externalCall.stale")}</p>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => onChange({
              ...block,
              params: switchExternalCallProtocol(params, protocol),
            })}
          >
            {t("externalCall.removeIncompatible")}
          </Button>
        </div>
      )}

      <ParamForm
        groups={paramGroupsFor("external_call")}
        params={{ ...params, protocol }}
        onChange={handleParamsChange}
        entities={entities}
        blocks={blocks}
        credentials={credentials}
        errors={paramErrors}
        targetEntity={targetEntity}
        idPrefix={`${block.id}-params`}
      />

      <Button type="button" variant="outline" size="sm" onClick={openRaw}>
        <Code className="h-3.5 w-3.5" /> {t("externalCall.editRaw")}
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
