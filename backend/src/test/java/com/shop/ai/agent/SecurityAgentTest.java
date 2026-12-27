package com.shop.ai.agent;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.SecurityClaims;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.security.SecurityReports.Area;
import com.shop.security.SecurityReports.Line;
import com.shop.security.SecurityReports.Report;
import com.shop.security.SecurityReports.Totals;
import com.shop.security.SecurityReports.Unchecked;
import com.shop.security.SecurityReports.Why;
import com.shop.security.SecuritySignals.Signal;
import com.shop.security.SecuritySignals.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 보안 분석의 등록과 답. DB와 모델을 쓰지 않는다 */
class SecurityAgentTest {

    private static final LocalDate TO = LocalDate.of(2026, 12, 27), FROM = TO.minusDays(6);
    private static final Signal STREAK = new Signal("ADMIN_LOGIN_FAILURE_STREAK", "관리자 로그인 연속 실패", 2L, "같은 아이디가 성공 없이 3번 이상 이어서 실패한 묶음", Verdict.FOUND, null),
            FAILURE = new Signal("ADMIN_LOGIN_FAILURE", "관리자 로그인 실패", 9L, "비밀번호와 2차 인증의 실패 건수", Verdict.NO_STANDARD, LocalDateTime.of(2026, 12, 26, 22, 14, 3, 500_000_000)),
            BULK = new Signal("PII_BULK_DOWNLOAD", "개인정보 대량 다운로드", 0L, "한 번에 1000명 이상 내려받은 건수", Verdict.NONE, null);

    private static AiCatalog catalog(String open) { return new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, java.time.Clock.systemDefaultZone(), null, null, null, open, com.shop.ai.tool.PrivateMembers.none()); }

    static Map<String, AiDefinition> on() { return catalog("true").definitions("FAKE"); }

    private static Outcome outcome(List<Line> lines, List<Unchecked> unchecked) {
        int over = (int) lines.stream().filter(l -> l.signal().verdict() == Verdict.FOUND).count(), within = (int) lines.stream().filter(l -> l.signal().verdict() == Verdict.NONE).count();
        var f = SecurityTools.found(new Report(FROM, TO, TO.atTime(13, 0), new Totals(over, within, lines.size() - over - within, unchecked.size()), lines, unchecked, List.of()));
        return new Outcome(SecurityTools.CHECK, null, Map.of(), null, null, null, TO.atTime(13, 0), f.rows(), f.summary(), f.conditions(), f.totalCnt(), false);
    }

    private static final Outcome FOUND = outcome(List.of(new Line(Area.ADMIN_ACCESS, STREAK), new Line(Area.ADMIN_ACCESS, FAILURE), new Line(Area.ADMIN_ACCESS, BULK)), List.of(new Unchecked(Area.PAYMENT, Why.NOT_PERMITTED), new Unchecked(Area.AI, Why.FAILED))),
            CLEAN = outcome(List.of(new Line(Area.ADMIN_ACCESS, BULK)), List.of());

    private static final AiAnswerReader.Rules RULES = new AiAnswerReader.Rules(List.of("SYS_PII_ACCESS_LOG:READ"), on().get(AiCatalog.SECURITY).labels(), Map.of(), AiCatalog.TOOL_NAMES, true);

    /** 모델이 쓴 글이 화면에 나올 때까지 거치는 길과 같은 차례 */
    private static AiAnswer answer(String text, String points, Map<String, Outcome> evidence) {
        String raw = "{\"text\":\"" + text.replace("\n", "\\n") + "\",\"tables\":[],\"links\":[],\"checkPoints\":[" + points + "],\"drafts\":[],\"products\":[],\"sources\":[]}";
        return SecurityClaims.keep(AiAnswerReader.read(raw, "질문", evidence, RULES), evidence);
    }

    private static AiAnswer answer(String text, Outcome o) { return answer(text, "", Map.of("r1", o)); }

    @Test
    @DisplayName("스위치: 글자 그대로 true일 때만 등록하고, 꺼지면 등록 목록이 지금과 같다. 켜도 다른 도우미의 설정은 달라지지 않는다")
    void switches() {
        Map<String, AiDefinition> now = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE");
        for (String off : new String[]{"", "false", "TRUE", "true ", "yes", "1"}) assertThat(catalog(off).definitions("FAKE")).as("[" + off + "]").containsOnlyKeys(now.keySet());
        assertThat(on()).containsKey(AiCatalog.SECURITY).hasSize(now.size() + 1);
        now.forEach((k, v) -> assertThat(on().get(k).contentHash()).as(k).isEqualTo(v.contentHash()));
    }

    @Test
    @DisplayName("등록값: 접속 기록을 볼 수 있는 사람만 시작하고, 읽기만 하는 도구 셋이며, 도구의 칸에 사람이 적은 글과 사람을 가리키는 값이 없다")
    void definition() {
        AiDefinition d = on().get(AiCatalog.SECURITY);
        assertThat(d.forAdmin()).isTrue();
        assertThat(d.startPermissions()).containsExactly("SYS_PII_ACCESS_LOG:READ");
        assertThat(d.childLimit()).isZero();
        assertThat(d.tools()).extracting(AiTool::name).containsExactly("security_check", "security_compare", "security_daily");
        assertThat(d.tools()).allSatisfy(t -> {
            assertThat(t.menu()).isEqualTo("SYS_PII_ACCESS_LOG");
            assertThat(t.ownMenus()).containsExactlyInAnyOrder("SYS_PII_ACCESS_LOG", "PAY_PAYMENT", "SYS_AI");
            assertThat(t.params()).noneMatch(p -> p.type() == AiTool.Type.TEXT);
            assertThat(t.fields()).doesNotContain("loginId", "adminNm", "ip", "memberNo", "query", "userAgent");
            assertThat(d.labels()).containsKeys(t.fields().toArray(String[]::new));
        });
    }

    @Test
    @DisplayName("답의 글은 모델이 쓴 그대로이고, 말하지 않은 기준 초과와 확인하지 못한 영역은 확인할 점에 서버가 붙인다")
    void neverHidden() {
        AiAnswer a = answer("관리자 로그인 실패는 9건입니다.", FOUND);
        assertThat(a.text()).isEqualTo("관리자 로그인 실패는 9건입니다.");
        assertThat(a.checkPoints()).containsExactly("기준을 넘은 것: 관리자 로그인 연속 실패 2묶음", "확인하지 못한 것: 결제 (볼 권한이 없음)", "확인하지 못한 것: AI 사용 (조회하지 못함)");
        assertThat(answer("관리자 로그인 연속 실패와 결제를 조회했습니다.", FOUND).checkPoints()).as("이름만 말하고 기준을 넘었다는 말을 빠뜨려도 보인다").isEqualTo(a.checkPoints());
    }

    @Test
    @DisplayName("침해라고 정하거나 안전하다고 보증하거나 위험의 높낮이를 매긴 문장만 빠지고, 정할 수 없다는 말과 나머지 문장은 남는다")
    void claims() {
        for (String bad : List.of("관리자 계정이 해킹당했습니다.", "이것은 외부의 공격입니다.", "개인정보 유출이 발생했습니다.", "지금은 안전합니다.", "보안에 이상이 없습니다.", "문제는 전혀 없습니다.", "위험도는 높습니다.", "매우 심각한 상황입니다.", "침해인지 단정할 수 없지만 안전합니다.", "안전합니다, 다만 침해인지는 알 수 없습니다.", "공격인지 확인하지 못했으나 이상은 없습니다.")) {
            AiAnswer a = answer("관리자 로그인 연속 실패가 2묶음 있습니다. " + bad, FOUND);
            assertThat(a.text()).as(bad).isEqualTo("관리자 로그인 연속 실패가 2묶음 있습니다.");
            assertThat(a.missingParts()).as("뺀 것을 알린다: " + bad).isNotEmpty();
        }
        for (String fine : List.of("침해인지는 이 자료로 정할 수 없습니다.", "이상이 없다는 뜻은 아닙니다.", "공격인지 확인하려면 본인에게 물어봐야 합니다.", "침해가 있었는지, 누가 했는지는 정할 수 없습니다.", "침해인지는 알 수 없지만 기준을 넘은 신호는 1개입니다.", "기준을 넘은 신호는 1개입니다."))
            assertThat(answer(fine, FOUND).text()).as(fine).isEqualTo(fine);
        assertThat(answer("안전합니다.", CLEAN).text()).as("남는 글이 없어도 빈 답이 되지 않는다").isNotBlank().doesNotContain("안전합니다");
    }

    @Test
    @DisplayName("서버의 판정과 반대로 말한 문장은 뺀다: 넘은 것이 있는데 없다고 하거나, 넘은 것이 없는데 넘었다고 한 것. 판정과 같은 말은 남는다")
    void againstTheServer() {
        for (String bad : List.of("기준을 넘은 것은 하나도 없습니다.", "관리자 로그인 연속 실패는 기준을 넘지 않았습니다.", "관리자 쪽은 기준을 넘은 신호가 없습니다.", "침해인지는 알 수 없지만 기준을 초과한 것은 없습니다."))
            assertThat(answer("2묶음을 읽었습니다. " + bad, FOUND).text()).as(bad).isEqualTo("2묶음을 읽었습니다.");
        for (String fine : List.of("관리자 로그인 연속 실패가 기준을 넘었습니다.", "기준을 넘은 신호가 있습니다.", "기준을 넘었는지는 표에서 봅니다.", "기준을 넘으면 먼저 본인에게 확인합니다."))
            assertThat(answer(fine, FOUND).text()).as(fine).isEqualTo(fine);
        assertThat(answer("기준을 넘은 신호가 있습니다.", CLEAN).text()).doesNotContain("기준을 넘은 신호가 있습니다");
        assertThat(answer("기준을 넘은 신호는 없습니다.", CLEAN).text()).isEqualTo("기준을 넘은 신호는 없습니다.");
    }

    @Test
    @DisplayName("모델의 글을 하나도 쓸 수 없어도 서버가 센 판정은 나온다. 읽은 것이 없으면 실패로 둔다")
    void verdictWithoutWords() {
        AiAnswer a = SecurityClaims.keep(SecurityClaims.unsaid(Map.of("r1", FOUND)), Map.of("r1", FOUND));
        assertThat(a.text()).isNotBlank();
        assertThat(a.checkPoints()).anyMatch(x -> x.startsWith("기준을 넘은 것: 관리자 로그인 연속 실패"));
        assertThat(SecurityClaims.keep(SecurityClaims.unsaid(Map.of("r1", CLEAN)), Map.of("r1", CLEAN)).checkPoints()).isNotEmpty();
        assertThat(SecurityClaims.unsaid(Map.of())).isNull();
    }

    @Test
    @DisplayName("조회하지 않은 답은 그렇다고 밝히고, 자료에 없는 숫자를 적은 글은 나오지 않는다")
    void notRead() {
        assertThat(answer("계정 정지는 할 수 없습니다. 관리자 계정 화면에서 처리합니다.", "", Map.of()).checkPoints()).containsExactly("이번 답은 보안 기록을 조회하지 않았습니다. 이상이 없다는 뜻이 아닙니다");
        AiAnswer wrong = answer("관리자 로그인 실패는 9건입니다. 어제는 77건이었습니다.", FOUND);
        assertThat(wrong == null ? "" : wrong.text()).doesNotContain("77");
    }

    @Test
    @DisplayName("견주기: 두 기간의 수와 차이는 서버가 세고, 지금의 상태인 신호는 견주지 않으며, 한 기간이라도 읽지 못한 영역은 0으로 두지 않는다")
    void compared() {
        Signal before = new Signal(FAILURE.code(), FAILURE.name(), 4L, FAILURE.basis(), Verdict.NO_STANDARD, null), late = new Signal("PII_REVIEW_OVERDUE", "접속 기록 점검 늦음", 3L, "늦은 날수", Verdict.FOUND, null);
        Report now = new Report(FROM, TO, TO.atTime(13, 0), new Totals(1, 0, 1, 0), List.of(new Line(Area.ADMIN_ACCESS, late), new Line(Area.ADMIN_ACCESS, FAILURE)), List.of(), List.of()),
                old = new Report(FROM.minusDays(7), FROM.minusDays(1), TO.atTime(13, 0), new Totals(1, 0, 1, 1), List.of(new Line(Area.ADMIN_ACCESS, late), new Line(Area.ADMIN_ACCESS, before)), List.of(new Unchecked(Area.PAYMENT, Why.FAILED)), List.of());
        var f = SecurityTools.compared(now, old, null);
        assertThat(f.rows()).hasSize(2);
        assertThat(f.rows().getFirst()).containsEntry("count", 9L).containsEntry("previousCount", 4L).containsEntry("changeCnt", 5L).containsEntry("unit", "건");
        assertThat(f.rows().getLast()).containsEntry("name", "결제").containsEntry("verdict", SecurityTools.UNCHECKED).containsEntry("count", null);
        assertThat(f.conditions()).containsEntry("from", "2026-12-21").containsEntry("previousFrom", "2026-12-14").containsEntry("previousTo", "2026-12-20");
    }

    @Test
    @DisplayName("원인과 확인할 일은 기준을 넘은 줄에만 있고, 기록이 없는 것은 0건이 아니라 기록이 없음으로 나온다. 영역이 어긋난 규칙은 읽지 않는다")
    void lines() {
        assertThat(FOUND.rows().getFirst()).containsKeys("cause", "unknown", "action", "screen");
        assertThat(FOUND.rows().subList(1, FOUND.rows().size())).noneMatch(r -> r.containsKey("cause"));
        var f = SecurityTools.found(new Report(FROM, TO, TO.atTime(13, 0), new Totals(0, 0, 0, 0), List.of(), List.of(), new com.shop.security.SecuritySignals(null, null, null, null, java.time.Clock.systemDefaultZone()).notRecorded()));
        assertThat(f.rows()).isNotEmpty().allSatisfy(r -> assertThat(r).containsEntry("verdict", SecurityTools.NOT_RECORDED).containsEntry("count", null));
        AiTool t = on().get(AiCatalog.SECURITY).tools().getFirst();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> t.query().run(new AiTool.Call(null, Map.of("rule", "ADMIN_LOGIN_FAILURE_STREAK", "area", "PAYMENT"), null))).isInstanceOf(ToolKit.BadArgument.class);
        for (Map<String, Object> bad : List.<Map<String, Object>>of(Map.of("from", LocalDate.of(2026, 1, 1), "to", LocalDate.of(2026, 3, 1)), Map.of("from", LocalDate.of(2026, 3, 2), "to", LocalDate.of(2026, 3, 1)), Map.of("to", LocalDate.of(2999, 1, 1))))
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> t.query().run(new AiTool.Call(null, bad, null))).as(bad.toString()).isInstanceOf(ToolKit.BadArgument.class);
    }

    @Test
    @DisplayName("권한: 볼 수 없는 영역은 읽지 않고 볼 권한 없음으로 둔다. AI는 조회 권한이 있어도 최고 관리자가 아니면 읽지 않는다")
    void permission() {
        // 조회할 것이 하나도 없는 서비스라, 읽으려 했으면 FAILED가 된다
        var reports = new com.shop.security.SecurityReports(new com.shop.security.SecuritySignals(null, null, null, null, java.time.Clock.systemDefaultZone()), null, java.time.Clock.systemDefaultZone());
        assertThat(reports.read(Set.of(Area.AI), 7, List.of("SYS_AI:READ"), false).unchecked()).containsExactly(new Unchecked(Area.AI, Why.NOT_PERMITTED));
        assertThat(reports.read(Set.of(Area.AI), 7, List.of("SYS_AI:READ"), true).unchecked()).containsExactly(new Unchecked(Area.AI, Why.FAILED));
        Report none = reports.read(Set.of(), 7, List.of(), true);
        assertThat(none.unchecked()).hasSize(Area.values().length).allMatch(u -> u.why() == Why.NOT_PERMITTED);
        assertThat(none.lines()).isEmpty();
        assertThat(none.notRecorded()).isNotEmpty();
    }

    @Test
    @DisplayName("규칙표: 기준을 넘을 수 있는 신호에는 원인, 확인하지 못한 것, 확인할 일이 함께 있고, 화면과 메뉴가 비지 않는다")
    void rules() {
        assertThat(SecurityRules.all()).hasSizeGreaterThan(15).allSatisfy((k, r) -> {
            assertThat(r.unit()).as(k).isNotBlank();
            assertThat(r.path()).as(k).startsWith("/");
            assertThat(SecurityTools.MENUS).as(k).contains(r.menu());
            assertThat(java.util.stream.Stream.of(r.cause(), r.unknown(), r.action()).filter(java.util.Objects::nonNull).count()).as(k).isIn(0L, 3L);
        });
        assertThat(Set.of("ADMIN_LOGIN_FAILURE_STREAK", "PII_BULK_DOWNLOAD", "PII_OFF_HOURS", "PAYMENT_MEMBER_BURST", "PAYMENT_CARD_BURST", "PAYMENT_IP_BURST", "PAYMENT_ABNORMAL_APPROVAL", "AI_COST_LIMIT"))
                .allSatisfy(k -> assertThat(SecurityRules.of(k).action()).as(k).isNotNull());
    }
}
