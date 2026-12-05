-- Copyright 2026 LinkedNodeDigital
--
-- Licensed under the Apache License, Version 2.0 (the "License");
-- you may not use this file except in compliance with the License.
-- You may obtain a copy of the License at
--
--     http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing, software
-- distributed under the License is distributed on an "AS IS" BASIS,
-- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
-- See the License for the specific language governing permissions and
-- limitations under the License.

-- V27: integration hardening.
--
-- * bizapp_records.version gives PATCH an optimistic-concurrency token.
-- * idempotency_hash keeps the original create payload fingerprint so a
--   replayed Idempotency-Key returns the current record instead of creating a
--   duplicate, while a different payload on the same key is rejected.
-- * webhook_deliveries.replay_count records owner-triggered replays.
-- * api_keys.scopes optionally narrows a machine key to BizApp kinds/entities;
--   NULL keeps the historical unrestricted behaviour.

ALTER TABLE public.bizapp_records
  ADD COLUMN version bigint DEFAULT 0 NOT NULL;
ALTER TABLE public.bizapp_records
  ADD COLUMN idempotency_hash character varying(64);

COMMENT ON COLUMN public.bizapp_records.version IS
  'Optimistic-concurrency token; incremented by JPA on every update.';
COMMENT ON COLUMN public.bizapp_records.idempotency_hash IS
  'SHA-256 of the original sanitized create payload for the Idempotency-Key.';

ALTER TABLE public.webhook_deliveries
  ADD COLUMN replay_count integer DEFAULT 0 NOT NULL;

COMMENT ON COLUMN public.webhook_deliveries.replay_count IS
  'How many times an owner re-queued a DEAD delivery.';

ALTER TABLE public.api_keys
  ADD COLUMN scopes jsonb;

COMMENT ON COLUMN public.api_keys.scopes IS
  'Optional BizApp scope list such as bizapp:crm or bizapp:crm:leads; NULL means unrestricted.';
