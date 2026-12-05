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

package com.openvie.api.integration.webhook;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Webhook delivery retry/timeout knobs. Defaults preserve the historical
 * 5-attempt, 30 s → 32 m backoff.
 */
@Component
public class WebhookProperties {

    private final int maxAttempts;
    private final long backoffBaseSeconds;
    private final int backoffMultiplier;
    private final long maxBackoffSeconds;
    private final int connectTimeoutSeconds;
    private final int httpTimeoutSeconds;

    public WebhookProperties(
            @Value("${app.webhooks.max-attempts:5}") int maxAttempts,
            @Value("${app.webhooks.backoff-base-seconds:30}") long backoffBaseSeconds,
            @Value("${app.webhooks.backoff-multiplier:4}") int backoffMultiplier,
            @Value("${app.webhooks.max-backoff-seconds:1920}") long maxBackoffSeconds,
            @Value("${app.webhooks.connect-timeout-seconds:5}") int connectTimeoutSeconds,
            @Value("${app.webhooks.http-timeout-seconds:10}") int httpTimeoutSeconds) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffBaseSeconds = Math.max(1, backoffBaseSeconds);
        this.backoffMultiplier = Math.max(1, backoffMultiplier);
        this.maxBackoffSeconds = Math.max(this.backoffBaseSeconds, maxBackoffSeconds);
        this.connectTimeoutSeconds = Math.max(1, connectTimeoutSeconds);
        this.httpTimeoutSeconds = Math.max(1, httpTimeoutSeconds);
    }

    public int maxAttempts() {
        return maxAttempts;
    }

    public int connectTimeoutSeconds() {
        return connectTimeoutSeconds;
    }

    public int httpTimeoutSeconds() {
        return httpTimeoutSeconds;
    }

    /** Exponential backoff capped at {@code max-backoff-seconds}. */
    public long backoffSeconds(int attempt) {
        long value = backoffBaseSeconds;
        for (int i = 1; i < Math.max(1, attempt); i++) {
            if (value >= maxBackoffSeconds / Math.max(1, backoffMultiplier)) {
                return maxBackoffSeconds;
            }
            value *= backoffMultiplier;
        }
        return Math.min(value, maxBackoffSeconds);
    }
}
