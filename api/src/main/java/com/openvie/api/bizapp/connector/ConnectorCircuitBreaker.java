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

package com.openvie.api.bizapp.connector;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-instance circuit breaker for outbound connector hosts.
 *
 * <p>After {@code failure-threshold} transient failures the host is denied for
 * {@code open-seconds}; the next request after the cooldown is a single probe.
 * State is intentionally process-local: it blunts a retry storm in one API
 * instance without pretending to coordinate a cluster. Durable retries remain
 * in {@code bizapp_connector_jobs}.
 */
@Component
public class ConnectorCircuitBreaker {

    private final boolean enabled;
    private final int failureThreshold;
    private final long openSeconds;
    private final Clock clock;
    private final ConcurrentHashMap<String, State> states = new ConcurrentHashMap<>();

    public ConnectorCircuitBreaker(
            @Value("${app.bizapps.connectors.circuit-breaker.enabled:true}") boolean enabled,
            @Value("${app.bizapps.connectors.circuit-breaker.failure-threshold:5}") int failureThreshold,
            @Value("${app.bizapps.connectors.circuit-breaker.open-seconds:60}") long openSeconds,
            Clock clock) {
        this.enabled = enabled;
        this.failureThreshold = Math.max(1, failureThreshold);
        this.openSeconds = Math.max(1, openSeconds);
        this.clock = clock;
    }

    /** Whether one call to the host may proceed now. */
    public boolean allow(String host) {
        if (!enabled || host == null) {
            return true;
        }
        State state = states.computeIfAbsent(host, ignored -> new State());
        synchronized (state) {
            Instant now = clock.instant();
            if (state.openUntil == null) {
                return true;
            }
            if (now.isBefore(state.openUntil)) {
                return false;
            }
            // Cooldown elapsed: admit one probe, then wait for its result.
            if (state.probeStartedAt != null
                    && now.isBefore(state.probeStartedAt.plusSeconds(openSeconds))) {
                return false;
            }
            state.probeStartedAt = now;
            return true;
        }
    }

    public void recordSuccess(String host) {
        if (!enabled || host == null) {
            return;
        }
        State state = states.get(host);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.failures = 0;
            state.openUntil = null;
            state.probeStartedAt = null;
        }
    }

    public void recordFailure(String host) {
        if (!enabled || host == null) {
            return;
        }
        State state = states.computeIfAbsent(host, ignored -> new State());
        synchronized (state) {
            Instant now = clock.instant();
            if (state.openUntil != null && now.isBefore(state.openUntil)) {
                state.probeStartedAt = null;
                return;
            }
            boolean failedProbe = state.probeStartedAt != null;
            state.probeStartedAt = null;
            if (failedProbe) {
                // A half-open probe failed: reopen immediately, regardless of
                // how many failures accumulated before the cooldown.
                state.failures = 0;
                state.openUntil = now.plusSeconds(openSeconds);
                return;
            }
            state.failures++;
            if (state.failures >= failureThreshold) {
                state.openUntil = now.plusSeconds(openSeconds);
                state.failures = 0;
            }
        }
    }

    private static final class State {
        private int failures;
        private Instant openUntil;
        private Instant probeStartedAt;
    }
}
