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

package com.openvie.api.chat.query;

import com.openvie.api.bizapp.api.BizAppRuntimeApi.InstalledAppSummary;
import com.openvie.api.chat.query.BizAppIntentRouter.Intent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic fallback matcher over the manifest's {@code
 * conversational.actions} examples.
 *
 * <p>No business wording lives here: the only phrases the matcher knows are the
 * examples each installed app declares. Two matches are possible:
 *
 * <ul>
 *   <li>A placeholder-free example that the turn contains verbatim (after
 *       diacritics folding and punctuation collapsing) scores {@code 1.0}. This
 *       is what makes a new example in the composer work with no code change.</li>
 *   <li>Otherwise a containment Jaccard over the tokens ({@code intersection /
 *       min(content, example)}) scores paraphrases; examples shorter than three
 *       tokens are ignored so "tạo mới" cannot claim every create turn.</li>
 * </ul>
 *
 * <p>The router uses the match as a guard (an aggregation question never opens a
 * record card) and as the only fallback when the intent model returns nothing
 * usable. Record actions are never taken from this matcher alone: the card needs
 * an entity, fields and RBAC the model resolves.
 */
public final class ManifestActionMatcher {

    /** Action keys the manifest may declare, in the order the prompt lists them. */
    public static final List<String> ACTION_KEYS =
            List.of("query", "detail", "create", "update", "archive", "submit");

    private static final double EXACT_SCORE = 1.0;
    private static final double MIN_SCORE = 0.8;
    private static final int MIN_EXAMPLE_TOKENS = 3;

    private ManifestActionMatcher() {
    }

    /** One example that matched, with the intent its action key maps to. */
    public record Match(String appKind, Intent intent, String actionKey, String example, double score) {
    }

    /** Intent for a manifest action key, or {@code null} for an unknown key. */
    public static Intent intentFor(String actionKey) {
        if (actionKey == null) {
            return null;
        }
        return switch (actionKey) {
            case "query" -> Intent.APP_DATA;
            case "detail" -> Intent.APP_DETAIL;
            case "create" -> Intent.APP_RECORD_CREATE;
            case "update" -> Intent.APP_RECORD_UPDATE;
            case "archive" -> Intent.APP_RECORD_ARCHIVE;
            case "submit" -> Intent.APP_RECORD_SUBMIT;
            default -> null;
        };
    }

    /**
     * Best example match across the installed apps.
     *
     * @return the single winning match, or {@code null} when nothing reaches
     *         {@code 0.8} or two different apps tie at the top score.
     */
    public static Match match(String content, List<InstalledAppSummary> apps, String preferredKind) {
        String normalizedContent = normalize(content);
        if (normalizedContent.isEmpty() || apps == null || apps.isEmpty()) {
            return null;
        }
        Map<String, Match> best = new LinkedHashMap<>();
        for (InstalledAppSummary app : apps) {
            if (app == null || app.kind() == null || app.actions() == null || app.actions().isEmpty()) {
                continue;
            }
            ManifestActionMatcher.Match appMatch = bestFor(normalizedContent, app);
            if (appMatch == null) {
                continue;
            }
            Match current = best.get(app.kind().toLowerCase(Locale.ROOT));
            if (current == null || appMatch.score() > current.score()) {
                best.put(app.kind().toLowerCase(Locale.ROOT), appMatch);
            }
        }
        return resolveTie(best, preferredKind);
    }

    /**
     * True when the turn matches one of this app's {@code query} examples.
     * Aggregate and "who/when/why" questions are matched here and must read the
     * projected records instead of opening a record action card.
     */
    public static boolean hasQueryMatch(String content, InstalledAppSummary app, double threshold) {
        if (app == null || app.actions() == null) {
            return false;
        }
        ManifestActionMatcher.Match queryMatch = bestFor(normalize(content), app, List.of("query"));
        return queryMatch != null && queryMatch.score() >= threshold;
    }

    /** A turn phrased as a question (Latin or full-width question mark). */
    public static boolean isQuestion(String content) {
        if (content == null) {
            return false;
        }
        String trimmed = content.trim();
        return trimmed.endsWith("?") || trimmed.endsWith("？");
    }

    private static Match resolveTie(Map<String, Match> best, String preferredKind) {
        Match top = null;
        List<Match> tied = new ArrayList<>();
        for (Match candidate : best.values()) {
            if (candidate.score() < MIN_SCORE) {
                continue;
            }
            if (top == null || candidate.score() > top.score()) {
                top = candidate;
                tied.clear();
                tied.add(candidate);
            } else if (candidate.score() == top.score()) {
                tied.add(candidate);
            }
        }
        if (tied.isEmpty()) {
            return null;
        }
        if (tied.size() == 1) {
            return tied.get(0);
        }
        if (preferredKind != null) {
            List<Match> preferred = tied.stream()
                    .filter(candidate -> candidate.appKind().equalsIgnoreCase(preferredKind))
                    .toList();
            if (preferred.size() == 1) {
                return preferred.get(0);
            }
        }
        return null;
    }

    private static Match bestFor(String normalizedContent, InstalledAppSummary app) {
        return bestFor(normalizedContent, app, ACTION_KEYS);
    }

    private static Match bestFor(String normalizedContent, InstalledAppSummary app, List<String> actionKeys) {
        if (normalizedContent.isEmpty() || app.actions() == null) {
            return null;
        }
        Match best = null;
        for (String actionKey : actionKeys) {
            Intent intent = intentFor(actionKey);
            if (intent == null) {
                continue;
            }
            List<String> examples = app.actions().get(actionKey);
            if (examples == null) {
                continue;
            }
            for (String example : examples) {
                double score = score(normalizedContent, example);
                if (score < MIN_SCORE) {
                    continue;
                }
                if (best == null || score > best.score()) {
                    best = new Match(app.kind(), intent, actionKey, example, score);
                }
            }
        }
        return best;
    }

    private static double score(String normalizedContent, String example) {
        String normalizedExample = normalize(example.replaceAll("\\{[^}]+}", " "));
        if (normalizedExample.isEmpty()) {
            return 0.0;
        }
        if (containsPhrase(normalizedContent, normalizedExample)) {
            return EXACT_SCORE;
        }
        Set<String> exampleTokens = tokens(normalizedExample);
        if (exampleTokens.size() < MIN_EXAMPLE_TOKENS) {
            return 0.0;
        }
        Set<String> contentTokens = tokens(normalizedContent);
        if (contentTokens.isEmpty()) {
            return 0.0;
        }
        int shared = 0;
        for (String token : exampleTokens) {
            if (contentTokens.contains(token)) {
                shared++;
            }
        }
        return (double) shared / Math.min(contentTokens.size(), exampleTokens.size());
    }

    private static boolean containsPhrase(String normalizedContent, String normalizedExample) {
        return (" " + normalizedContent + " ").contains(" " + normalizedExample + " ");
    }

    private static Set<String> tokens(String normalized) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String token : normalized.split("[^a-z0-9]+")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    /**
     * Diacritics-folded, lowercased, punctuation-collapsed form. Everything the
     * matcher compares runs through this, so a manifest example written with
     * or without diacritics matches the same turns.
     */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String folded = BizAppIntentRouter.removeDiacritics(text.toLowerCase(Locale.ROOT));
        StringBuilder sb = new StringBuilder(folded.length());
        boolean pendingSpace = false;
        for (int i = 0; i < folded.length(); i++) {
            char ch = folded.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                if (pendingSpace && sb.length() > 0) {
                    sb.append(' ');
                }
                pendingSpace = false;
                sb.append(ch);
            } else {
                pendingSpace = true;
            }
        }
        return sb.toString();
    }
}
