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

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorCircuitBreakerTest {

    private static final String HOST = "ot-gateway.test";

    @Test
    void opensAfterTheThresholdAndAdmitsOneProbeAfterCooldown() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ConnectorCircuitBreaker breaker = new ConnectorCircuitBreaker(true, 2, 60, clock);

        assertTrue(breaker.allow(HOST));
        breaker.recordFailure(HOST);
        assertTrue(breaker.allow(HOST));
        breaker.recordFailure(HOST);

        assertFalse(breaker.allow(HOST), "open circuit must fail fast");

        clock.advance(Duration.ofSeconds(60));
        assertTrue(breaker.allow(HOST), "cooldown admits a probe");
        assertFalse(breaker.allow(HOST), "only one probe at a time");

        breaker.recordSuccess(HOST);
        assertTrue(breaker.allow(HOST), "success closes the circuit");
    }

    @Test
    void aFailedProbeReopensTheCircuit() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ConnectorCircuitBreaker breaker = new ConnectorCircuitBreaker(true, 3, 60, clock);

        for (int i = 0; i < 3; i++) {
            assertTrue(breaker.allow(HOST));
            breaker.recordFailure(HOST);
        }
        assertFalse(breaker.allow(HOST));

        clock.advance(Duration.ofSeconds(60));
        assertTrue(breaker.allow(HOST));
        breaker.recordFailure(HOST);

        assertFalse(breaker.allow(HOST));
        clock.advance(Duration.ofSeconds(60));
        assertTrue(breaker.allow(HOST));
    }

    @Test
    void disabledBreakerAlwaysAllows() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ConnectorCircuitBreaker breaker = new ConnectorCircuitBreaker(false, 1, 60, clock);

        for (int i = 0; i < 10; i++) {
            breaker.recordFailure(HOST);
            assertTrue(breaker.allow(HOST));
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
