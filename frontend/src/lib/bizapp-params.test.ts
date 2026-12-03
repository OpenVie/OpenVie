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

import { describe, expect, it } from "vitest";
import {
  deleteParamValue,
  firstParamSegment,
  getParamValue,
  hasParamValue,
  inferExternalCallProtocol,
  setParamValue,
  switchExternalCallProtocol,
} from "./bizapp-params";

describe("bizapp param paths", () => {
  it("reads nested values and stops at arrays", () => {
    const params = {
      sink: { mapping: { temperature: "/data/temp" } },
      dedupeKey: ["device_code"],
    };
    expect(getParamValue(params, "sink.mapping.temperature")).toBe("/data/temp");
    expect(getParamValue(params, "sink.mapping")).toEqual({ temperature: "/data/temp" });
    expect(getParamValue(params, "dedupeKey.0")).toBeUndefined();
    expect(getParamValue(params, "sink.entity")).toBeUndefined();
    expect(getParamValue(undefined, "sink")).toBeUndefined();
  });

  it("creates missing parents without mutating the input", () => {
    const original = { protocol: "http" };
    const next = setParamValue(original, "timeout.connectMs", 5000);

    expect(next).toEqual({ protocol: "http", timeout: { connectMs: 5000 } });
    expect(original).toEqual({ protocol: "http" });
    expect(next.timeout).not.toBe(original);
  });

  it("deep clones nested values so a shared object cannot be aliased", () => {
    const mapping = { temperature: "/data/temp" };
    const next = setParamValue({}, "sink.mapping", mapping);
    // getParamValue returns `unknown`; the test owns the shape it just wrote.
    const cloned = getParamValue(next, "sink.mapping") as Record<string, string>;
    cloned.temperature = "/changed";

    expect(mapping.temperature).toBe("/data/temp");
    expect(cloned).not.toBe(mapping);
  });

  it("deletes a leaf and prunes parents that became empty", () => {
    const params = { sink: { mapping: { a: "/a", b: "/b" }, entity: "readings" } };
    expect(deleteParamValue(params, "sink.mapping.a")).toEqual({
      sink: { mapping: { b: "/b" }, entity: "readings" },
    });
    // The mapping only held this leaf, so the empty parent chain goes with it.
    expect(deleteParamValue({ sink: { mapping: { a: "/a" } }, protocol: "mqtt" }, "sink.mapping.a"))
      .toEqual({ protocol: "mqtt" });

    const emptied = deleteParamValue({ sink: { mapping: { a: "/a" }, entity: "readings" } }, "sink.mapping");
    expect(emptied).toEqual({ sink: { entity: "readings" } });

    const deeper = deleteParamValue({ auth: { oauth2: { scope: "x" } } }, "auth.oauth2.scope");
    expect(deeper).toEqual({});
  });

  it("returns an equal copy when the path is missing", () => {
    const params = { protocol: "http" };
    const next = deleteParamValue(params, "sink.mapping.temperature");
    expect(next).toEqual(params);
    expect(next).not.toBe(params);
  });

  it("reports whether a path exists and exposes its first segment", () => {
    expect(hasParamValue({ sink: { mapping: {} } }, "sink.mapping")).toBe(true);
    expect(hasParamValue({ sink: { mapping: {} } }, "sink.entity")).toBe(false);
    expect(firstParamSegment("schedule.select.device_code")).toBe("schedule");
    expect(firstParamSegment("protocol")).toBe("protocol");
  });
});

describe("external_call protocol helpers", () => {
  it("prefers an explicit protocol over stale address keys", () => {
    expect(inferExternalCallProtocol({ protocol: "http", topic: "telemetry" })).toBe("http");
    expect(inferExternalCallProtocol({ protocol: "mqtt" })).toBe("mqtt");
    expect(inferExternalCallProtocol({ protocol: "MQTT" })).toBe("mqtt");
  });

  it("infers mqtt from a broker address and http otherwise", () => {
    expect(inferExternalCallProtocol({ brokerUrl: "tcp://localhost:1883" })).toBe("mqtt");
    expect(inferExternalCallProtocol({ topic: "demo/telemetry" })).toBe("mqtt");
    expect(inferExternalCallProtocol({ brokerUrl: "  " })).toBe("http");
    expect(inferExternalCallProtocol({ url: "https://api.example.com" })).toBe("http");
    expect(inferExternalCallProtocol({})).toBe("http");
  });

  it("switching to mqtt removes http-only keys and keeps shared ones", () => {
    const next = switchExternalCallProtocol({
      protocol: "http",
      url: "https://api.example.com",
      method: "POST",
      bodyTemplate: "{{record.title}}",
      auth: { type: "hmac" },
      credentialRef: "vault",
      responseMap: { temperature: "/data/temp" },
      sink: { type: "field" },
      schedule: { every: "PT1M" },
      timeout: { connectMs: 1000 },
      retry: { maxAttempts: 2 },
      egress: { allowedHosts: ["example.com"] },
    }, "mqtt");

    expect(next).toEqual({
      protocol: "mqtt",
      credentialRef: "vault",
      responseMap: { temperature: "/data/temp" },
      sink: { type: "field" },
      schedule: { every: "PT1M" },
      timeout: { connectMs: 1000 },
      retry: { maxAttempts: 2 },
      egress: { allowedHosts: ["example.com"] },
    });
  });

  it("switching to http removes mqtt-only keys", () => {
    const next = switchExternalCallProtocol({
      protocol: "mqtt",
      brokerUrl: "tcp://localhost:1883",
      topic: "demo/telemetry",
      qos: 1,
      maxMessages: 5,
      sink: { type: "record", entity: "readings" },
    }, "http");

    expect(next).toEqual({
      protocol: "http",
      sink: { type: "record", entity: "readings" },
    });
  });
});
