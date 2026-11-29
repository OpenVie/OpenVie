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

import com.openvie.api.bizapp.api.BizAppRuntimeApi.EntityDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.FieldDetail;
import com.openvie.api.bizapp.api.BizAppRuntimeApi.InstalledAppSummary;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The matcher knows only the phrases an app declares under
 * {@code conversational.actions}. These tests pin the two match modes (verbatim
 * example, token containment), the tie rules, and the question helper the
 * router uses to keep questions out of record cards.
 */
class ManifestActionMatcherTest {

    private static final double THRESHOLD = 0.8;

    private static InstalledAppSummary app(String kind, Map<String, List<String>> actions) {
        EntityDetail leaveRequest = new EntityDetail(
                "leave_request", "Đơn xin nghỉ",
                List.of(new FieldDetail("employee_name", "string", true, "Tên nhân viên")));
        return new InstalledAppSummary(
                UUID.randomUUID(), kind, kind, 1, "", List.of("leave_request"), List.of(),
                "ACTIVE", List.of(leaveRequest), List.of(), kind, actions);
    }

    private static InstalledAppSummary leaveApp() {
        return app("leave", Map.of(
                "query", List.of("ai đang nghỉ", "lý do nghỉ của {employee_name}",
                        "tại sao {employee_name} xin nghỉ"),
                "detail", List.of("đơn nghỉ phép có những trường gì"),
                "create", List.of("tạo đơn nghỉ cho {employee_name}"),
                "update", List.of("sửa đơn nghỉ của {employee_name}"),
                "archive", List.of("hủy đơn nghỉ của {employee_name}"),
                "submit", List.of("gửi duyệt đơn nghỉ của {employee_name}")
        ));
    }

    @Test
    void verbatimExampleMatchesItsAction() {
        var match = ManifestActionMatcher.match("Ai đang nghỉ?", List.of(leaveApp()), null);

        assertNotNull(match);
        assertEquals("leave", match.appKind());
        assertEquals("query", match.actionKey());
        assertEquals(BizAppIntentRouter.Intent.APP_DATA, match.intent());
        assertEquals(1.0, match.score(), 0.0001);
    }

    @Test
    void diacriticsCaseAndPunctuationAreIgnored() {
        var match = ManifestActionMatcher.match("AI DANG NGHI!!!", List.of(leaveApp()), null);

        assertNotNull(match);
        assertEquals("query", match.actionKey());
        assertEquals(1.0, match.score(), 0.0001);
    }

    @Test
    void exampleWithPlaceholderMatchesWhenTheSlotIsFilled() {
        var create = ManifestActionMatcher.match("Tạo đơn nghỉ cho Nguyễn Văn An", List.of(leaveApp()), null);

        assertNotNull(create);
        assertEquals("create", create.actionKey());
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, create.intent());

        var submit = ManifestActionMatcher.match("Gửi duyệt đơn nghỉ của Châu", List.of(leaveApp()), null);
        assertNotNull(submit);
        assertEquals("submit", submit.actionKey());
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_SUBMIT, submit.intent());
    }

    @Test
    void paraphraseMatchesByTokenContainment() {
        var match = ManifestActionMatcher.match(
                "Những trường gì trong đơn nghỉ phép", List.of(leaveApp()), null);

        assertNotNull(match);
        assertEquals("detail", match.actionKey());
        assertTrue(match.score() >= THRESHOLD, "score=" + match.score());
        assertTrue(match.score() < 1.0, "a paraphrase is not a verbatim example");
    }

    @Test
    void whyPhrasingMatchesTheQueryExample() {
        var match = ManifestActionMatcher.match(
                "Tại sao Phạm Quốc Dũng lại xin nghỉ?", List.of(leaveApp()), null);

        assertNotNull(match);
        assertEquals("query", match.actionKey());
        assertEquals(BizAppIntentRouter.Intent.APP_DATA, match.intent());
        assertTrue(match.score() >= THRESHOLD, "score=" + match.score());
    }

    @Test
    void unmatchedTurnReturnsNull() {
        assertNull(ManifestActionMatcher.match(
                "Quy trình mua sắm gồm mấy bước", List.of(leaveApp()), null));
        assertNull(ManifestActionMatcher.match(null, List.of(leaveApp()), null));
        assertNull(ManifestActionMatcher.match("Ai đang nghỉ", List.of(), null));
    }

    @Test
    void twoAppsAtTheSameScoreReturnNull() {
        InstalledAppSummary first = app("leave-a", Map.of("create", List.of("tạo đơn xin nghỉ phép")));
        InstalledAppSummary second = app("leave-b", Map.of("create", List.of("tạo đơn xin nghỉ phép")));

        assertNull(ManifestActionMatcher.match("tạo đơn xin nghỉ phép cho An",
                List.of(first, second), null));
    }

    @Test
    void preferredKindBreaksTheTie() {
        InstalledAppSummary first = app("leave-a", Map.of("create", List.of("tạo đơn xin nghỉ phép")));
        InstalledAppSummary second = app("leave-b", Map.of("create", List.of("tạo đơn xin nghỉ phép")));

        var match = ManifestActionMatcher.match("tạo đơn xin nghỉ phép cho An",
                List.of(first, second), "leave-b");

        assertNotNull(match);
        assertEquals("leave-b", match.appKind());
    }

    @Test
    void shortExamplesNeverFuzzyMatch() {
        InstalledAppSummary shorty = app("leave-a", Map.of("create", List.of("tạo mới")));

        assertNull(ManifestActionMatcher.match("mới tạo", List.of(shorty), null),
                "a two-token example must not claim a reordered turn");
    }

    @Test
    void queryMatchUsesOnlyQueryExamples() {
        InstalledAppSummary leave = leaveApp();

        assertTrue(ManifestActionMatcher.hasQueryMatch("Lý do nghỉ của Châu", leave, THRESHOLD));
        assertFalse(ManifestActionMatcher.hasQueryMatch("Tạo đơn nghỉ cho An", leave, THRESHOLD));
        assertFalse(ManifestActionMatcher.hasQueryMatch("Ai đang nghỉ",
                app("no-actions", Map.of()), THRESHOLD));
    }

    @Test
    void questionMarkHelperHandlesLatinAndFullWidthMarks() {
        assertTrue(ManifestActionMatcher.isQuestion("Có ai nghỉ không?"));
        assertTrue(ManifestActionMatcher.isQuestion("Có ai nghỉ không？"));
        assertFalse(ManifestActionMatcher.isQuestion("Tạo đơn nghỉ cho An"));
        assertFalse(ManifestActionMatcher.isQuestion(null));
    }

    @Test
    void actionKeysMapToTheirIntents() {
        assertEquals(BizAppIntentRouter.Intent.APP_DATA, ManifestActionMatcher.intentFor("query"));
        assertEquals(BizAppIntentRouter.Intent.APP_DETAIL, ManifestActionMatcher.intentFor("detail"));
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_CREATE, ManifestActionMatcher.intentFor("create"));
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_UPDATE, ManifestActionMatcher.intentFor("update"));
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_ARCHIVE, ManifestActionMatcher.intentFor("archive"));
        assertEquals(BizAppIntentRouter.Intent.APP_RECORD_SUBMIT, ManifestActionMatcher.intentFor("submit"));
        assertNull(ManifestActionMatcher.intentFor("delete-everything"));
    }
}
