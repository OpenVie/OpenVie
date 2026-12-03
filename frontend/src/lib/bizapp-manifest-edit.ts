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

import type { BizAppBlock, BizAppEntity, BizAppManifest } from "@/types";
import { reportViewsOf, syncReportViews } from "@/lib/bizapp-report";

/**
 * Remove an entity and every UI/report reference that would otherwise become
 * an invalid dangling target. Ref fields on other entities are intentionally
 * kept: silently rewriting another entity's schema is worse than letting the
 * validator surface the dependency.
 */
export function removeEntityFromManifest(
  manifest: BizAppManifest,
  entityName: string,
): BizAppManifest {
  const previousBlocks = manifest.blocks ?? [];
  const entities = (manifest.entities ?? []).filter((entity) => entity.name !== entityName);

  const blocks = previousBlocks
    .map((block) => {
      if (block.type !== "report") return block;
      const views = reportViewsOf(block);
      const kept = views.filter((view) => view.entity !== entityName);
      if (kept.length === views.length) return block;
      return {
        ...block,
        params: { ...block.params, views: kept },
      };
    })
    .filter((block) => block.type !== "report" || reportViewsOf(block).length > 0);

  const remainingBlockIds = new Set(blocks.map((block) => block.id));
  const removedBlockIds = previousBlocks
    .filter((block) => !remainingBlockIds.has(block.id))
    .map((block) => block.id);

  const layout = { ...(manifest.ui?.layout ?? {}) };
  delete layout[entityName];
  removedBlockIds.forEach((blockId) => delete layout[blockId]);

  const views = (manifest.ui?.views ?? []).filter(
    (view) =>
      view !== `registry:${entityName}` &&
      view !== `form:${entityName}` &&
      view !== `timeline:${entityName}`,
  );

  return syncReportViews({
    ...manifest,
    entities,
    blocks,
    ui: { ...manifest.ui, views, layout },
  });
}

/** Assistant blocks only get a runtime tab when `ui.views` names them. */
export function ensureAssistantView(
  manifest: BizAppManifest,
  blockId: string,
): BizAppManifest {
  const view = `assistant:${blockId}`;
  const views = manifest.ui?.views ?? [];
  if (views.includes(view)) return manifest;
  return {
    ...manifest,
    ui: {
      ...manifest.ui,
      views: [...views, view],
    },
  };
}

/**
 * Remove one block, its layout/assistant tab, and any entity hook that targets
 * it. Report tabs are pruned by syncReportViews.
 */
export function removeBlockFromManifest(
  manifest: BizAppManifest,
  blockId: string,
): BizAppManifest {
  const blocks = (manifest.blocks ?? [])
    .filter((block) => block.id !== blockId)
    .map((block) => {
      if (block.type !== "assistant" || block.params?.knowledgeBaseBlock !== blockId) {
        return block;
      }
      const params = { ...block.params };
      delete params.knowledgeBaseBlock;
      return { ...block, params };
    });

  const entities = (manifest.entities ?? []).map((entity): BizAppEntity => {
    if (!entity.hooks) return entity;
    const hooks: Record<string, string[]> = {};
    Object.entries(entity.hooks).forEach(([hook, targets]) => {
      const kept = targets.filter((target) => target !== blockId);
      if (kept.length > 0) hooks[hook] = kept;
    });
    return {
      ...entity,
      hooks: Object.keys(hooks).length > 0 ? hooks : undefined,
    };
  });

  const layout = { ...(manifest.ui?.layout ?? {}) };
  delete layout[blockId];
  const views = (manifest.ui?.views ?? []).filter((view) => view !== `assistant:${blockId}`);

  return syncReportViews({
    ...manifest,
    entities,
    blocks,
    ui: { ...manifest.ui, views, layout },
  });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Rename one key in a string-keyed map, preserving insertion order. */
function renameMapKey(
  map: Record<string, unknown>,
  oldName: string,
  newName: string,
): Record<string, unknown> {
  if (!Object.hasOwn(map, oldName)) return map;
  return Object.fromEntries(
    Object.entries(map).map(([key, value]) => [key === oldName ? newName : key, value]),
  );
}

function replaceTokenIn(value: string, from: string, to: string): string {
  return value.split(from).join(to);
}

function renameListEntry(value: unknown, oldName: string, newName: string): unknown {
  return Array.isArray(value)
    ? value.map((entry) => (entry === oldName ? newName : entry))
    : value;
}

/**
 * The entity a connector writes into. `record` sinks name it explicitly; a
 * `field` sink follows the schedule, then the single entity that hooks the
 * block. Anything ambiguous stays undefined so the UI falls back to a text key.
 */
export function sinkTargetEntity(
  block: BizAppBlock,
  entities: BizAppEntity[],
): string | undefined {
  if (block.type !== "external_call") return undefined;
  const sink = isRecord(block.params?.sink) ? block.params.sink : undefined;
  const sinkType = typeof sink?.type === "string" ? sink.type : "field";
  if (sinkType === "record") {
    return typeof sink?.entity === "string" ? sink.entity : undefined;
  }
  const schedule = isRecord(block.params?.schedule) ? block.params.schedule : undefined;
  if (typeof schedule?.entity === "string") return schedule.entity;

  const hooking = entities.filter((entity) =>
    Object.values(entity.hooks ?? {}).some((targets) => (targets ?? []).includes(block.id)),
  );
  return hooking.length === 1 ? hooking[0].name : undefined;
}

/**
 * Rename an entity and every reference the validator resolves by name. Ids
 * (blocks) and field names are untouched; a rename that collides or is blank
 * returns the manifest unchanged so the caller can show the reason.
 */
export function renameEntityInManifest(
  manifest: BizAppManifest,
  oldName: string,
  newName: string,
): BizAppManifest {
  const entities = manifest.entities ?? [];
  if (oldName === newName || newName.trim().length === 0) return manifest;
  if (!entities.some((entity) => entity.name === oldName)) return manifest;
  if (entities.some((entity) => entity.name === newName)) return manifest;

  const renamedEntities = entities.map((entity) => ({
    ...entity,
    ...(entity.name === oldName ? { name: newName } : {}),
    fields: (entity.fields ?? []).map((field) =>
      field.type === "ref" && field.entity === oldName ? { ...field, entity: newName } : field),
  }));

  const blocks = (manifest.blocks ?? []).map((block) => {
    if (block.type === "external_call") {
      const params = { ...(block.params ?? {}) };
      const sink = isRecord(params.sink) ? params.sink : undefined;
      if (sink?.entity === oldName) params.sink = { ...sink, entity: newName };
      const schedule = isRecord(params.schedule) ? params.schedule : undefined;
      if (schedule?.entity === oldName) params.schedule = { ...schedule, entity: newName };
      return { ...block, params };
    }
    if (block.type === "report" && Array.isArray(block.params?.views)) {
      const views = block.params.views.map((view) =>
        isRecord(view) && view.entity === oldName ? { ...view, entity: newName } : view);
      return { ...block, params: { ...block.params, views } };
    }
    return block;
  });

  const layout = { ...(manifest.ui?.layout ?? {}) };
  if (Object.hasOwn(layout, oldName)) {
    layout[newName] = layout[oldName];
    delete layout[oldName];
  }
  const views = (manifest.ui?.views ?? []).map((view) => {
    const [prefix, target] = view.split(":", 2);
    return target === oldName && ["registry", "form", "timeline"].includes(prefix)
      ? `${prefix}:${newName}`
      : view;
  });

  return {
    ...manifest,
    entities: renamedEntities,
    blocks,
    ui: { ...manifest.ui, views, layout },
  };
}

/**
 * Rename a field inside one entity and rewrite the references that would
 * otherwise point at a field that no longer exists: knowledge projection,
 * sink mappings, schedule selections, templates and report views.
 */
export function renameFieldInManifest(
  manifest: BizAppManifest,
  entityName: string,
  oldName: string,
  newName: string,
): BizAppManifest {
  const entities = manifest.entities ?? [];
  const target = entities.find((entity) => entity.name === entityName);
  if (oldName === newName || newName.trim().length === 0) return manifest;
  if (!target || !(target.fields ?? []).some((field) => field.name === oldName)) return manifest;
  if ((target.fields ?? []).some((field) => field.name === newName)) return manifest;

  const fieldToken = `{{record.${oldName}}}`;
  const renamedFieldToken = `{{record.${newName}}}`;
  const hookedBy = (blockId: string) =>
    Object.values(target.hooks ?? {}).some((targets) => (targets ?? []).includes(blockId));

  const renamedEntities = entities.map((entity) => {
    if (entity.name !== entityName) return entity;
    const knowledge = entity.knowledge
      ? {
        ...entity.knowledge,
        ...(entity.knowledge.titleField === oldName ? { titleField: newName } : {}),
        ...(Array.isArray(entity.knowledge.fields)
          ? { fields: entity.knowledge.fields.map((name) => (name === oldName ? newName : name)) }
          : {}),
      }
      : entity.knowledge;
    return {
      ...entity,
      fields: (entity.fields ?? []).map((field) =>
        field.name === oldName ? { ...field, name: newName } : field),
      ...(knowledge ? { knowledge } : {}),
    };
  });

  const blocks = (manifest.blocks ?? []).map((block) => {
    const params = { ...(block.params ?? {}) };
    if (block.type === "external_call") {
      const sink = isRecord(params.sink) ? params.sink : undefined;
      const writesHere = sinkTargetEntity(block, entities) === entityName;
      if (sink && writesHere) {
        params.sink = {
          ...sink,
          ...(isRecord(sink.mapping)
            ? { mapping: renameMapKey(sink.mapping, oldName, newName) }
            : {}),
          ...(Array.isArray(sink.dedupeKey)
            ? { dedupeKey: renameListEntry(sink.dedupeKey, oldName, newName) }
            : {}),
        };
      }
      const schedule = isRecord(params.schedule) ? params.schedule : undefined;
      if (schedule?.entity === entityName && isRecord(schedule.select)) {
        params.schedule = {
          ...schedule,
          select: renameMapKey(schedule.select, oldName, newName),
        };
      }
      if (
        typeof params.bodyTemplate === "string"
        && (hookedBy(block.id) || schedule?.entity === entityName)
      ) {
        params.bodyTemplate = replaceTokenIn(
          params.bodyTemplate,
          fieldToken,
          renamedFieldToken,
        );
      }
      return { ...block, params };
    }

    if (block.type === "notify" && hookedBy(block.id)) {
      if (typeof params.title === "string") {
        params.title = replaceTokenIn(
          replaceTokenIn(params.title, fieldToken, renamedFieldToken),
          `{{${oldName}}}`,
          `{{${newName}}}`,
        );
      }
      if (typeof params.subject === "string") {
        params.subject = replaceTokenIn(
          replaceTokenIn(params.subject, fieldToken, renamedFieldToken),
          `{{${oldName}}}`,
          `{{${newName}}}`,
        );
      }
      if (Array.isArray(params.to)) {
        params.to = params.to.map((entry) =>
          entry === `record.${oldName}` ? `record.${newName}` : entry);
      }
      return { ...block, params };
    }

    if (block.type === "report" && Array.isArray(params.views)) {
      const views = params.views.map((view) => {
        if (!isRecord(view) || view.entity !== entityName) return view;
        const next = { ...view };
        if (Array.isArray(view.fields)) next.fields = renameListEntry(view.fields, oldName, newName);
        if (Array.isArray(view.groupBy)) next.groupBy = renameListEntry(view.groupBy, oldName, newName);
        if (Array.isArray(view.metrics)) {
          next.metrics = view.metrics.map((metric) =>
            isRecord(metric) && metric.field === oldName ? { ...metric, field: newName } : metric);
        }
        if (Array.isArray(view.filters)) {
          next.filters = view.filters.map((filter) =>
            isRecord(filter) && filter.field === oldName ? { ...filter, field: newName } : filter);
        }
        if (Array.isArray(view.orderBy)) {
          next.orderBy = view.orderBy.map((order) =>
            isRecord(order) && order.by === oldName ? { ...order, by: newName } : order);
        }
        return next;
      });
      return { ...block, params: { ...params, views } };
    }
    return block;
  });

  const actions = manifest.conversational?.actions;
  const conversational = manifest.conversational && actions
    ? {
      ...manifest.conversational,
      actions: Object.fromEntries(
        Object.entries(actions).map(([action, examples]) => [
          action,
          Array.isArray(examples)
            ? examples.map((example) =>
              typeof example === "string"
                ? replaceTokenIn(example, `{${oldName}}`, `{${newName}}`)
                : example)
            : examples,
        ]),
      ),
    }
    : manifest.conversational;

  return {
    ...manifest,
    entities: renamedEntities,
    blocks,
    ...(conversational ? { conversational } : {}),
  };
}

/**
 * Rename a block id and the hooks, layout slots, assistant tabs and knowledge
 * links that address it. Event targets (`webhook_out:<event>`) are preserved.
 */
export function renameBlockIdInManifest(
  manifest: BizAppManifest,
  oldId: string,
  newId: string,
): BizAppManifest {
  const blocks = manifest.blocks ?? [];
  if (oldId === newId || newId.trim().length === 0) return manifest;
  if (!blocks.some((block) => block.id === oldId)) return manifest;
  if (blocks.some((block) => block.id === newId)) return manifest;

  const renamedBlocks = blocks.map((block) => {
    const next = block.id === oldId ? { ...block, id: newId } : block;
    if (
      next.type === "assistant"
      && next.params?.knowledgeBaseBlock === oldId
    ) {
      return { ...next, params: { ...next.params, knowledgeBaseBlock: newId } };
    }
    return next;
  });

  const entities = (manifest.entities ?? []).map((entity) => {
    if (!entity.hooks) return entity;
    const hooks: Record<string, string[]> = {};
    Object.entries(entity.hooks).forEach(([hook, targets]) => {
      hooks[hook] = (targets ?? []).map((target) => (target === oldId ? newId : target));
    });
    return { ...entity, hooks };
  });

  const layout = { ...(manifest.ui?.layout ?? {}) };
  if (Object.hasOwn(layout, oldId)) {
    layout[newId] = layout[oldId];
    delete layout[oldId];
  }
  const views = (manifest.ui?.views ?? []).map((view) =>
    view === `assistant:${oldId}` ? `assistant:${newId}` : view);

  return {
    ...manifest,
    entities,
    blocks: renamedBlocks,
    ui: { ...manifest.ui, views, layout },
  };
}
