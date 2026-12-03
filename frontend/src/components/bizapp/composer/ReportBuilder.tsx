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
import { BarChart3, Plus, Trash2 } from "lucide-react";
import type { BizAppEntity, BizAppField } from "@/types";
import { Button } from "@/components/ui/button";
import { RenameInput } from "./RenameInput";
import {
  defaultReportView,
  entityLabel,
  fieldLabel,
  humanizeReportName,
  isSummaryView,
  reportViewTitle,
  uniqueReportName,
  type ReportFilter,
  type ReportFilterOperator,
  type ReportMetric,
  type ReportMetricFunction,
  type ReportOrder,
  type ReportView,
} from "@/lib/bizapp-report";

/** Mirrors the backend rule for `metrics[].as`. */
const ALIAS_PATTERN = /^[a-z][a-z0-9_]{0,63}$/;

const METRIC_OPTIONS: Array<{ value: ReportMetricFunction; labelKey: string }> = [
  { value: "count", labelKey: "report.metricCount" },
  { value: "sum", labelKey: "report.metricSum" },
  { value: "avg", labelKey: "report.metricAverage" },
  { value: "min", labelKey: "report.metricMinimum" },
  { value: "max", labelKey: "report.metricMaximum" },
];

const FILTER_OPTIONS: Array<{ value: ReportFilterOperator; labelKey: string }> = [
  { value: "eq", labelKey: "report.filterIs" },
  { value: "ne", labelKey: "report.filterIsNot" },
  { value: "contains", labelKey: "report.filterContains" },
  { value: "gt", labelKey: "report.filterGreater" },
  { value: "gte", labelKey: "report.filterAtLeast" },
  { value: "lt", labelKey: "report.filterLess" },
  { value: "lte", labelKey: "report.filterAtMost" },
  { value: "isnull", labelKey: "report.filterEmpty" },
];

interface ReportBuilderProps {
  views: ReportView[];
  entities: BizAppEntity[];
  onChange: (views: ReportView[]) => void;
}

/**
 * Friendly report configuration: a non-technical user picks an entity, a
 * display style, fields and optional filters. The stored shape stays the
 * declarative manifest view contract; no SQL or raw JSON reaches the UI.
 */
export function ReportBuilder({ views, entities, onChange }: ReportBuilderProps) {
  const t = useTranslations("BizApps.composer");
  type MessageKey = Parameters<typeof t>[0];
  const [selected, setSelected] = useState(0);

  const addView = () => {
    const next = defaultReportView(entities, views);
    if (!next) return;
    onChange([...views, next]);
    setSelected(views.length);
  };

  if (views.length === 0) {
    return (
      <div className="rounded-lg border bg-muted/20 p-3 text-center space-y-2">
        <BarChart3 className="mx-auto h-5 w-5 text-muted-foreground" />
        <p className="font-medium text-muted-foreground">{t("report.emptyTitle")}</p>
        <p className="text-[11px] text-muted-foreground">
          {entities.length === 0 ? t("report.emptyNoEntity") : t("report.emptyBody")}
        </p>
        <Button type="button" size="sm" onClick={addView} disabled={entities.length === 0}>
          <Plus className="h-3.5 w-3.5" /> {t("report.createReport")}
        </Button>
      </div>
    );
  }

  const index = Math.min(selected, views.length - 1);
  const view = views[index];
  const entity =
    entities.find((candidate) => candidate.name === view.entity) || entities[0];
  const fields = entity?.fields || [];
  const summary = isSummaryView(view);

  const patch = (next: Partial<ReportView>) => {
    onChange(views.map((candidate, i) => (i === index ? { ...candidate, ...next } : candidate)));
  };

  const title = view.title ?? humanizeReportName(view.name);

  const changeTitle = (nextTitle: string) => {
    patch({
      title: nextTitle,
      name: uniqueReportName(nextTitle || "report", views, view.name),
    });
  };

  const changeEntity = (entityName: string) => {
    const nextEntity = entities.find((candidate) => candidate.name === entityName);
    patch({
      entity: entityName,
      title: view.title || `${entityLabel(nextEntity)} overview`,
      groupBy: [],
      metrics: [],
      filters: [],
      orderBy: [],
    });
  };

  const changeMode = (mode: "list" | "summary") => {
    if (mode === "list") {
      patch({
        groupBy: undefined,
        metrics: undefined,
        orderBy: view.orderBy?.filter((order) => fields.some((field) => field.name === order.by)),
      });
      return;
    }
    patch({
      groupBy: view.groupBy?.length ? view.groupBy : [fields[0]?.name].filter(Boolean),
      metrics: view.metrics?.length ? view.metrics : [newMetric("count", undefined, views[index]?.metrics || [])],
      orderBy: [],
    });
  };

  const updateMetric = (metricIndex: number, next: Partial<ReportMetric>) => {
    const metrics = [...(view.metrics || [])];
    const current = metrics[metricIndex] || { fn: "count", as: "count" };
    const merged: ReportMetric = { ...current, ...next };
    if (merged.fn === "count") {
      merged.field = undefined;
    } else if (!merged.field) {
      merged.field = metricFields(merged.fn, fields)[0]?.name;
    }
    merged.as = uniqueMetricAlias(merged, metrics, metricIndex);
    metrics[metricIndex] = merged;
    patch({ metrics });
  };

  const addMetric = () => {
    const metrics = [...(view.metrics || [])];
    metrics.push(newMetric("count", undefined, metrics));
    patch({ metrics });
  };

  const removeMetric = (metricIndex: number) => {
    patch({ metrics: (view.metrics || []).filter((_, i) => i !== metricIndex) });
  };

  const addFilter = () => {
    const first = fields[0];
    if (!first) return;
    patch({
      filters: [...(view.filters || []), { field: first.name, op: "eq", value: "" }],
    });
  };

  const updateFilter = (filterIndex: number, next: Partial<ReportFilter>) => {
    const filters = [...(view.filters || [])];
    const merged: ReportFilter = { ...filters[filterIndex], ...next };
    if (merged.op === "isnull") {
      delete merged.value;
      delete merged.values;
    }
    filters[filterIndex] = merged;
    patch({ filters });
  };

  const removeFilter = (filterIndex: number) => {
    patch({ filters: (view.filters || []).filter((_, i) => i !== filterIndex) });
  };

  const sortOptions = summary
    ? [
        ...(view.groupBy || []).map((name) => ({
          value: name,
          label: fieldLabelOf(fields, name),
        })),
        ...(view.metrics || []).map((metric) => ({
          value: metric.as,
          label: humanizeReportName(metric.as),
        })),
      ]
    : fields.map((field) => ({ value: field.name, label: fieldLabel(field) }));

  const addSort = () => {
    const first = sortOptions[0];
    if (!first) return;
    patch({
      orderBy: [...(view.orderBy || []), { by: first.value, dir: "asc" }],
    });
  };

  const updateSort = (sortIndex: number, next: Partial<ReportOrder>) => {
    const orderBy = [...(view.orderBy || [])];
    orderBy[sortIndex] = { ...orderBy[sortIndex], ...next };
    patch({ orderBy });
  };

  const removeSort = (sortIndex: number) => {
    patch({ orderBy: (view.orderBy || []).filter((_, i) => i !== sortIndex) });
  };

  /**
   * `as` is an identifier other parts of the view reference, so renaming it
   * has to move every `orderBy.by` that used the old alias in the same edit.
   */
  const renameMetricAlias = (metricIndex: number, nextAlias: string) => {
    const metrics = [...(view.metrics || [])];
    const current = metrics[metricIndex];
    if (!current || current.as === nextAlias) return;
    metrics[metricIndex] = { ...current, as: nextAlias };
    const orderBy = view.orderBy?.map((order) =>
      order.by === current.as ? { ...order, by: nextAlias } : order);
    patch({ metrics, ...(orderBy ? { orderBy } : {}) });
  };

  const metricAliasValidator = (metricIndex: number) => (next: string): string | null => {
    if (!ALIAS_PATTERN.test(next)) return t("rename.invalidName");
    const taken = new Set<string>();
    (view.metrics || []).forEach((metric, index) => {
      if (index !== metricIndex && metric.as) taken.add(metric.as);
    });
    // groupBy names are declared aliases too, so an alias must not shadow one.
    (view.groupBy || []).forEach((name) => taken.add(name));
    return taken.has(next) ? t("rename.duplicateName") : null;
  };

  return (
    <div className="space-y-3 border-t pt-3">
      <div className="flex min-w-0 gap-1.5">
        <select
          value={index}
          onChange={(event) => setSelected(Number(event.target.value))}
          className="min-w-0 flex-1 border rounded px-2 py-1 bg-background text-xs"
          aria-label="Choose report"
        >
          {views.map((candidate, i) => (
            <option key={`${candidate.name}-${i}`} value={i}>
              {reportViewTitle(candidate)}
            </option>
          ))}
        </select>
        <Button type="button" variant="outline" size="icon-sm" onClick={addView} disabled={!entities.length} title="Add report">
          <Plus className="h-3.5 w-3.5" />
        </Button>
        <Button
          type="button"
          variant="outline"
          size="icon-sm"
          onClick={() => onChange(views.filter((_, i) => i !== index))}
          title={t("report.deleteReport")}
        >
          <Trash2 className="h-3.5 w-3.5" />
        </Button>
      </div>

      <div>
        <label className="font-medium text-muted-foreground">{t("report.reportTitle")}</label>
        <input
          type="text"
          value={title}
          onChange={(event) => changeTitle(event.target.value)}
          className="w-full mt-1 border rounded px-2 py-1 bg-background"
        />
      </div>

      <div>
        <label className="font-medium text-muted-foreground">{t("report.dataSource")}</label>
        <select
          value={entity?.name || ""}
          onChange={(event) => changeEntity(event.target.value)}
          className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
        >
          {entities.map((candidate) => (
            <option key={candidate.name} value={candidate.name}>
              {entityLabel(candidate)}
            </option>
          ))}
        </select>
      </div>

      <div>
        <label className="font-medium text-muted-foreground">{t("report.showAs")}</label>
        <select
          value={summary ? "summary" : "list"}
          onChange={(event) => changeMode(event.target.value as "list" | "summary")}
          className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
        >
          <option value="list">{t("report.listMode")}</option>
          <option value="summary">{t("report.summaryMode")}</option>
        </select>
      </div>

      {!summary && (
        <div className="space-y-1.5">
          <label className="font-medium text-muted-foreground">{t("report.columns")}</label>
          <div className="grid grid-cols-2 gap-1">
            {fields.map((field) => {
              const selectedFields = view.fields?.length
                ? view.fields
                : fields.map((candidate) => candidate.name);
              const checked = selectedFields.includes(field.name);
              return (
                <label key={field.name} className="flex items-center gap-1.5 text-[10px]">
                  <input
                    type="checkbox"
                    checked={checked}
                    onChange={() => {
                      const next = checked
                        ? selectedFields.filter((name) => name !== field.name)
                        : [...selectedFields, field.name];
                      if (next.length === 0) return;
                      patch({
                        fields: next.length === fields.length ? undefined : next,
                      });
                    }}
                  />
                  <span className="truncate">{fieldLabel(field)}</span>
                </label>
              );
            })}
          </div>
        </div>
      )}

      {summary && (
        <>
          <div>
            <label className="font-medium text-muted-foreground">{t("report.groupBy")}</label>
            <select
              value={view.groupBy?.[0] || ""}
              onChange={(event) =>
                patch({ groupBy: event.target.value ? [event.target.value] : [] })
              }
              className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
            >
              <option value="">{t("report.chooseField")}</option>
              {fields.map((field) => (
                <option key={field.name} value={field.name}>
                  {fieldLabel(field)}
                </option>
              ))}
            </select>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <label className="font-medium text-muted-foreground">{t("report.summaryValues")}</label>
              <Button type="button" variant="ghost" size="icon-sm" onClick={addMetric} title={t("report.addSummaryValue")}>
                <Plus className="h-3.5 w-3.5" />
              </Button>
            </div>
            {(view.metrics || []).map((metric, metricIndex) => (
              <div key={`${metric.as}-${metricIndex}`} className="rounded border bg-muted/10 p-2 space-y-1.5">
                <div className="flex min-w-0 gap-1.5">
                  <select
                    value={metric.fn}
                    onChange={(event) =>
                      updateMetric(metricIndex, {
                        fn: event.target.value as ReportMetricFunction,
                        field: undefined,
                      })
                    }
                    className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
                  >
                    {METRIC_OPTIONS.map((option) => (
                      <option key={option.value} value={option.value}>
                        {t(option.labelKey as MessageKey)}
                      </option>
                    ))}
                  </select>
                  <button
                    type="button"
                    onClick={() => removeMetric(metricIndex)}
                    className="shrink-0 text-muted-foreground hover:text-destructive"
                    title={t("report.removeSummaryValue")}
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
                {metric.fn !== "count" && (
                  <select
                    value={metric.field || ""}
                    onChange={(event) => updateMetric(metricIndex, { field: event.target.value })}
                    className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
                  >
                    {metricFields(metric.fn, fields).map((field) => (
                      <option key={field.name} value={field.name}>
                        {fieldLabel(field)}
                      </option>
                    ))}
                  </select>
                )}
              </div>
            ))}
          </div>
        </>
      )}

      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <label className="font-medium text-muted-foreground">{t("report.filters")}</label>
          <Button type="button" variant="ghost" size="icon-sm" onClick={addFilter} disabled={!fields.length} title={t("report.addFilter")}>
            <Plus className="h-3.5 w-3.5" />
          </Button>
        </div>
        {(view.filters || []).map((filter, filterIndex) => {
          const field = fields.find((candidate) => candidate.name === filter.field);
          return (
            <div key={`${filter.field}-${filterIndex}`} className="rounded border bg-muted/10 p-2 space-y-1.5">
              <div className="flex min-w-0 gap-1.5">
                <select
                  value={filter.field}
                  onChange={(event) =>
                    updateFilter(filterIndex, { field: event.target.value, value: "", values: undefined })
                  }
                  className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
                >
                  {fields.map((candidate) => (
                    <option key={candidate.name} value={candidate.name}>
                      {fieldLabel(candidate)}
                    </option>
                  ))}
                </select>
                <select
                  value={filter.op}
                  onChange={(event) =>
                    updateFilter(filterIndex, { op: event.target.value as ReportFilterOperator })
                  }
                  className="w-24 shrink-0 border rounded px-1.5 py-0.5 bg-background text-[11px]"
                >
                  {FILTER_OPTIONS.map((option) => (
                    <option key={option.value} value={option.value}>
                      {t(option.labelKey as MessageKey)}
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={() => removeFilter(filterIndex)}
                  className="shrink-0 text-muted-foreground hover:text-destructive"
                  title={t("report.removeFilter")}
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </div>
              {filter.op !== "isnull" && (
                <FilterValueInput
                  field={field}
                  value={filter.value}
                  onChange={(value) => updateFilter(filterIndex, { value })}
                />
              )}
            </div>
          );
        })}
      </div>

      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <label className="font-medium text-muted-foreground">{t("report.sort")}</label>
          <Button type="button" variant="ghost" size="icon-sm" onClick={addSort} disabled={!sortOptions.length} title={t("report.addSort")}>
            <Plus className="h-3.5 w-3.5" />
          </Button>
        </div>
        {(view.orderBy || []).map((order, sortIndex) => (
          <div key={`${order.by}-${sortIndex}`} className="flex min-w-0 gap-1.5">
            <select
              value={order.by}
              onChange={(event) => updateSort(sortIndex, { by: event.target.value })}
              className="min-w-0 flex-1 border rounded px-1.5 py-0.5 bg-background text-[11px]"
            >
              {sortOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
            <select
              value={order.dir || "asc"}
              onChange={(event) => updateSort(sortIndex, { dir: event.target.value as "asc" | "desc" })}
              className="w-20 shrink-0 border rounded px-1.5 py-0.5 bg-background text-[11px]"
            >
              <option value="asc">{t("report.asc")}</option>
              <option value="desc">{t("report.desc")}</option>
            </select>
            <button
              type="button"
              onClick={() => removeSort(sortIndex)}
              className="shrink-0 text-muted-foreground hover:text-destructive"
              title={t("report.removeSort")}
            >
              <Trash2 className="h-3.5 w-3.5" />
            </button>
          </div>
        ))}
      </div>

      <div className="flex min-w-0 gap-1.5">
        <div className="min-w-0 flex-1">
          <label
            htmlFor={`report-limit-${index}`}
            className="font-medium text-muted-foreground"
          >
            {t("report.limit")}
          </label>
          <input
            id={`report-limit-${index}`}
            type="number"
            min={1}
            max={500}
            value={view.limit ?? 100}
            onChange={(event) => {
              const raw = event.target.value;
              if (raw === "") {
                patch({ limit: undefined });
                return;
              }
              const parsed = Number(raw);
              if (!Number.isFinite(parsed)) return;
              patch({ limit: Math.min(500, Math.max(1, Math.trunc(parsed))) });
            }}
            className="w-full mt-1 border rounded px-2 py-1 bg-background"
          />
        </div>
        <div className="min-w-0 flex-1">
          <label
            htmlFor={`report-engine-${index}`}
            className="font-medium text-muted-foreground"
          >
            {t("report.engine")}
          </label>
          <select
            id={`report-engine-${index}`}
            value={view.engine ?? "postgres"}
            onChange={(event) => patch({
              engine: event.target.value as "postgres" | "lakehouse",
            })}
            className="w-full mt-1 border rounded px-2 py-1 bg-background text-xs"
          >
            <option value="postgres">{t("report.enginePostgres")}</option>
            <option value="lakehouse">{t("report.engineLakehouse")}</option>
          </select>
        </div>
      </div>

      <div className="rounded border bg-muted/20 px-2 py-1.5 text-[11px] text-muted-foreground">
        {summary
          ? t("report.summaryText", {
            entity: entityLabel(entity),
            group: view.groupBy?.[0]
              ? t("report.groupSuffix", { field: fieldLabelOf(fields, view.groupBy[0]) })
              : "",
          })
          : t("report.tableText", {
            entity: entityLabel(entity),
            columns: view.fields?.length
              ? t("report.columnsSuffix", { count: view.fields.length })
              : "",
          })}{" "}
        {t("report.appearsAsTab")}
      </div>

      <details className="text-[10px] text-muted-foreground">
        <summary className="cursor-pointer">{t("report.advanced")}</summary>
        <p className="mt-1 break-all font-mono">{t("report.internalViewName")}: {view.name}</p>
        {(view.metrics || []).length > 0 && (
          <div className="mt-2 space-y-2 text-[11px]">
            {(view.metrics || []).map((metric, metricIndex) => (
              <RenameInput
                key={`${metric.as}-${metricIndex}`}
                id={`metric-alias-${index}-${metricIndex}`}
                label={`${t("report.metricAlias")} ${metricIndex + 1}`}
                value={metric.as}
                validate={metricAliasValidator(metricIndex)}
                onCommit={(next) => renameMetricAlias(metricIndex, next)}
              />
            ))}
          </div>
        )}
      </details>
    </div>
  );
}

function FilterValueInput({
  field,
  value,
  onChange,
}: {
  field: BizAppField | undefined;
  value: unknown;
  onChange: (value: unknown) => void;
}) {
  const t = useTranslations("BizApps.composer");
  if (field?.type === "boolean") {
    return (
      <select
        value={String(value ?? "")}
        onChange={(event) => onChange(event.target.value === "" ? "" : event.target.value === "true")}
        className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
      >
        <option value="">{t("report.chooseValue")}</option>
        <option value="true">{t("report.yes")}</option>
        <option value="false">{t("report.no")}</option>
      </select>
    );
  }
  if (field?.type === "enum") {
    return (
      <select
        value={String(value ?? "")}
        onChange={(event) => onChange(event.target.value)}
        className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
      >
        <option value="">{t("report.chooseValue")}</option>
        {(field.options || []).map((option) => (
          <option key={option} value={option}>
            {option}
          </option>
        ))}
      </select>
    );
  }
  return (
    <input
      type={field?.type === "number" ? "number" : "text"}
      value={value == null ? "" : String(value)}
      onChange={(event) =>
        onChange(
          field?.type === "number" && event.target.value !== ""
            ? Number(event.target.value)
            : event.target.value,
        )
      }
      placeholder="Value"
      className="w-full border rounded px-1.5 py-0.5 bg-background text-[11px]"
    />
  );
}

function metricFields(fn: ReportMetricFunction, fields: BizAppField[]): BizAppField[] {
  if (fn === "sum" || fn === "avg") {
    return fields.filter((field) => field.type === "number");
  }
  return fields;
}

function newMetric(
  fn: ReportMetricFunction,
  field: string | undefined,
  metrics: ReportMetric[],
): ReportMetric {
  const candidate: ReportMetric = { fn, field, as: "" };
  return { ...candidate, as: uniqueMetricAlias(candidate, metrics) };
}

function uniqueMetricAlias(
  metric: ReportMetric,
  metrics: ReportMetric[],
  currentIndex?: number,
): string {
  const base =
    metric.fn === "count"
      ? "count"
      : `${metric.fn}_${metric.field || "value"}`;
  const used = new Set(
    metrics
      .filter((_, index) => index !== currentIndex)
      .map((candidate) => candidate.as)
      .filter(Boolean),
  );
  let alias = base.replace(/[^a-z0-9_]/gi, "_").toLowerCase();
  if (!/^[a-z]/.test(alias)) alias = `value_${alias}`;
  if (!used.has(alias)) return alias;
  let suffix = 2;
  while (used.has(`${alias}_${suffix}`)) suffix += 1;
  return `${alias}_${suffix}`;
}

function fieldLabelOf(fields: BizAppField[], name: string): string {
  const field = fields.find((candidate) => candidate.name === name);
  return field ? fieldLabel(field) : humanizeReportName(name);
}
