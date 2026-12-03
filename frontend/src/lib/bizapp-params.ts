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

/**
 * Immutable access to block params addressed by dot paths (`sink.mapping`,
 * `timeout.connectMs`). Arrays are always leaf values: the composer edits them
 * with list widgets, never by index path, because a path into an array would
 * silently break when a row is removed.
 */

export type ParamObject = Record<string, unknown>;

function isPlainObject(value: unknown): value is ParamObject {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function cloneValue<T>(value: T): T {
  if (Array.isArray(value)) return value.map((item) => cloneValue(item)) as unknown as T;
  if (isPlainObject(value)) {
    const copy: ParamObject = {};
    for (const [key, child] of Object.entries(value)) copy[key] = cloneValue(child);
    return copy as unknown as T;
  }
  return value;
}

function splitPath(path: string): string[] {
  return path.split(".").filter((segment) => segment.length > 0);
}

export function getParamValue(params: ParamObject | undefined, path: string): unknown {
  const segments = splitPath(path);
  if (segments.length === 0) return undefined;
  let cursor: unknown = params;
  for (const segment of segments) {
    if (!isPlainObject(cursor) || !Object.prototype.hasOwnProperty.call(cursor, segment)) {
      return undefined;
    }
    cursor = cursor[segment];
  }
  return cursor;
}

export function setParamValue(
  params: ParamObject | undefined,
  path: string,
  value: unknown,
): ParamObject {
  const segments = splitPath(path);
  const next = cloneValue(params ?? {});
  if (segments.length === 0) return next;

  let cursor = next;
  for (const segment of segments.slice(0, -1)) {
    const child = cursor[segment];
    cursor[segment] = isPlainObject(child) ? cloneValue(child) : {};
    cursor = cursor[segment] as ParamObject;
  }
  cursor[segments[segments.length - 1]] = cloneValue(value);
  return next;
}

export function deleteParamValue(params: ParamObject | undefined, path: string): ParamObject {
  const segments = splitPath(path);
  const next = cloneValue(params ?? {});
  if (segments.length === 0) return next;

  const remove = (target: ParamObject, index: number): void => {
    const segment = segments[index];
    if (!Object.prototype.hasOwnProperty.call(target, segment)) return;
    if (index === segments.length - 1) {
      delete target[segment];
      return;
    }
    const child = target[segment];
    if (!isPlainObject(child)) return;
    remove(child, index + 1);
    // A parent object that only existed for the deleted leaf would otherwise
    // linger as `{}` and render an empty section.
    if (Object.keys(child).length === 0) delete target[segment];
  };

  remove(next, 0);
  return next;
}

export function hasParamValue(params: ParamObject | undefined, path: string): boolean {
  const segments = splitPath(path);
  if (segments.length === 0) return false;
  let cursor: unknown = params;
  for (const segment of segments) {
    if (!isPlainObject(cursor) || !Object.prototype.hasOwnProperty.call(cursor, segment)) {
      return false;
    }
    cursor = cursor[segment];
  }
  return true;
}

export function firstParamSegment(path: string): string {
  return splitPath(path)[0] ?? "";
}

/**
 * The backend treats a missing protocol as HTTP, so every UI affordance must
 * derive the same answer instead of defaulting to a possibly stale field set.
 */
export function inferExternalCallProtocol(
  params: ParamObject | undefined,
): "http" | "mqtt" {
  const explicit = params?.protocol;
  if (typeof explicit === "string") {
    const normalized = explicit.toLowerCase();
    if (normalized === "http" || normalized === "mqtt") return normalized;
  }
  const hasAddress = [params?.brokerUrl, params?.topic].some(
    (value) => typeof value === "string" && value.trim().length > 0,
  );
  return hasAddress ? "mqtt" : "http";
}

const HTTP_ONLY_KEYS = ["url", "method", "bodyTemplate", "auth"] as const;
const MQTT_ONLY_KEYS = ["brokerUrl", "topic", "qos", "maxMessages"] as const;

/**
 * Switching protocol must not leave the other adapter's keys behind: the
 * backend rejects inapplicable params instead of ignoring them. Fields shared
 * by both protocols (credentialRef, responseMap, sink, schedule, timeout,
 * retry, egress) are preserved.
 */
export function switchExternalCallProtocol(
  params: ParamObject | undefined,
  next: "http" | "mqtt",
): ParamObject {
  let result = setParamValue(params, "protocol", next);
  for (const key of next === "mqtt" ? HTTP_ONLY_KEYS : MQTT_ONLY_KEYS) {
    result = deleteParamValue(result, key);
  }
  return result;
}
