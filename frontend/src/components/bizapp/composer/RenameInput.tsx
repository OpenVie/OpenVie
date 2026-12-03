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

export interface RenameInputProps {
  id: string;
  label?: string;
  ariaLabel?: string;
  value: string;
  /** Returns the message to show, or null when the name can be committed. */
  validate: (next: string) => string | null;
  onCommit: (next: string) => void;
  className?: string;
}

/**
 * Names are committed on blur/Enter, not on every keystroke: a rename rewrites
 * references across the manifest, which must never happen for a half-typed id.
 */
export function RenameInput({
  id,
  label,
  ariaLabel,
  value,
  validate,
  onCommit,
  className,
}: RenameInputProps) {
  const [draft, setDraft] = useState(value);
  const [error, setError] = useState<string | null>(null);
  const [lastValue, setLastValue] = useState(value);

  // A rename landed elsewhere (undo, JSON edit): reset the local draft. This
  // is the documented "adjust state during render" pattern, not an effect.
  if (value !== lastValue) {
    setLastValue(value);
    setDraft(value);
    setError(null);
  }

  const commit = () => {
    const next = draft.trim();
    if (next === value) {
      setError(null);
      return;
    }
    const message = validate(next);
    if (message) {
      setError(message);
      setDraft(value);
      return;
    }
    setError(null);
    onCommit(next);
  };

  return (
    <div className={className ?? "min-w-0"}>
      {label && (
        <label htmlFor={id} className="font-medium text-muted-foreground">{label}</label>
      )}
      <input
        id={id}
        type="text"
        value={draft}
        aria-label={label ? undefined : ariaLabel}
        aria-invalid={Boolean(error)}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={commit}
        onKeyDown={(event) => {
          if (event.key === "Enter") {
            event.preventDefault();
            commit();
          }
        }}
        className="w-full mt-1 border rounded px-2 py-1 bg-background font-mono text-[11px]"
      />
      {error && <p role="alert" className="text-[10px] text-destructive">{error}</p>}
    </div>
  );
}
