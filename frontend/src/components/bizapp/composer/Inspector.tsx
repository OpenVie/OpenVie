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
import { Trash2, X } from "lucide-react";
import type {
  BizAppBlock,
  BizAppCredentialView,
  BizAppEntity,
  BizAppValidationIssue,
} from "@/types";
import { Button } from "@/components/ui/button";
import { BlockInspector } from "./BlockInspector";
import { EntityInspector } from "./EntityInspector";
import { issuesForNode } from "./validation-issues";

export interface InspectorProps {
  selectedNode:
    | { type: "entity"; data: BizAppEntity }
    | { type: "block"; data: BizAppBlock }
    | null;
  onUpdateEntity: (entity: BizAppEntity) => void;
  onUpdateBlock: (block: BizAppBlock) => void;
  onRenameEntity: (oldName: string, newName: string) => void;
  onRenameField: (entityName: string, oldFieldName: string, newFieldName: string) => void;
  onRenameBlock: (oldId: string, newId: string) => void;
  onDeleteNode: () => void;
  onClose: () => void;
  entities: BizAppEntity[];
  blocks: BizAppBlock[];
  rbac?: Record<string, string[]>;
  credentials?: BizAppCredentialView[];
  issues?: BizAppValidationIssue[];
}

export function Inspector({
  selectedNode,
  onUpdateEntity,
  onUpdateBlock,
  onRenameEntity,
  onRenameField,
  onRenameBlock,
  onDeleteNode,
  onClose,
  entities,
  blocks,
  rbac,
  credentials,
  issues,
}: InspectorProps) {
  const t = useTranslations("BizApps.composer");

  if (!selectedNode) {
    return (
      <div className="w-80 border-l bg-muted/10 p-4 text-xs text-muted-foreground flex flex-col justify-center items-center text-center">
        <p>{t("noSelection")}</p>
      </div>
    );
  }

  const nodeIssues = selectedNode.type === "entity"
    ? issuesForNode(issues, { type: "entity", name: selectedNode.data.name })
    : issuesForNode(issues, { type: "block", id: selectedNode.data.id });

  return (
    <div className="w-80 border-l bg-card p-4 space-y-4 overflow-y-auto text-xs shrink-0 flex flex-col">
      <div className="flex items-center justify-between border-b pb-2">
        <h3 className="font-semibold text-sm">
          {selectedNode.type === "entity" ? t("entityProperties") : t("blockProperties")}
        </h3>
        <div className="flex items-center gap-1">
          <Button
            variant="ghost"
            size="icon-sm"
            onClick={onDeleteNode}
            title={`${t("delete")} (Delete / Backspace)`}
            aria-keyshortcuts="Delete Backspace"
          >
            <Trash2 className="h-4 w-4 text-destructive" />
          </Button>
          <Button variant="ghost" size="icon-sm" onClick={onClose} title={t("close")}>
            <X className="h-4 w-4" />
          </Button>
        </div>
      </div>

      {nodeIssues.length > 0 && (
        <ul className="space-y-1 rounded border border-destructive/40 bg-destructive/5 p-2 text-[10px] text-destructive">
          {nodeIssues.map((issue) => (
            <li key={`${issue.path}-${issue.message}`}>{issue.message}</li>
          ))}
        </ul>
      )}

      {selectedNode.type === "entity" ? (
        <EntityInspector
          entity={selectedNode.data}
          entities={entities}
          rbac={rbac}
          onChange={onUpdateEntity}
          onRenameEntity={onRenameEntity}
          onRenameField={onRenameField}
        />
      ) : (
        <BlockInspector
          block={selectedNode.data}
          onChange={onUpdateBlock}
          entities={entities}
          blocks={blocks}
          credentials={credentials}
          issues={issues}
          onRenameBlock={onRenameBlock}
        />
      )}
    </div>
  );
}
