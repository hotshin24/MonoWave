package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회의실이 도우미를 다시 부를 때 AI 업체로 나가는 글 전부. 실제와 같은 연결부로 이 컴퓨터 안의 가짜 업체에 보내고 받은 HTTP 본문을 [보낸 글]로 남긴다 (비용 0). 실제 모델이 어떻게 고르는지는 알 수 없다
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MeetingAgainSentTest.Config.class})
class MeetingAgainSentTest {

    private static final String MEETING = "OPERATIONS_MEETING", SALES = "SALES_ANALYST", OPS = "OPERATIONS_ASSISTANT";
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,}"), PHONE = Pattern.compile("(?<![0-9])01[016789][- ]?[0-9]{3,4}[- ]?[0-9]{4}(?![0-9])");

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock meetingAgainSentClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
        @Bean VoiceSentTest.Vendor vendor() throws Exception { return new VoiceSentTest.Vendor(); }
        @Bean AiModelClient model(VoiceSentTest.Vendor v) { return v.client(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired VoiceSentTest.Vendor vendor;
    @Autowired JdbcTemplate jdbc;
    private AiSubject root;
    private AiProperties original;
    private int n;

    @BeforeEach
    void setUp() {
        clean();
        original = (AiProperties) org.springframework.test.util.ReflectionTestUtils.getField(runs, "props");
        AiProperties p = original;
        org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", new AiProperties(p.model(), p.applicationVersion(), p.environmentNm(), p.testRecordsDir(), p.spendLimitClearedAt(), "true",
                p.photoExternalEnabled(), p.finderServerText(), AiProperties.HIDDEN.stream().filter(code -> !List.of(MEETING, SALES, OPS).contains(code)).toList(), p.limitNotice(), p.photoOpen()));
        LocalDateTime now = AiRunDbTest.NOW;
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", now.minusDays(1));
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", now.minusHours(1), now.plusHours(8), now.minusMinutes(5), now.minusHours(1));
        root = new AiSubject.Admin(1, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = 1", Long.class));
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) AiHostileBase.as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        vendor.bodies.clear();
        vendor.headers.clear();
        vendor.replies.clear();
        System.setProperty("shop.ai.meeting-again", "true");
    }

    @AfterEach
    void clean() {
        System.clearProperty("shop.ai.meeting-again");
        if (original != null) org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", original);
        AiHostileBase.waitUntil(() -> engine.load().runs() == 0);
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    private Map<String, Object> ask(String more) {
        vendor.text("{\"scope\":\"ALL\",\"decide\":\"NONE\",\"reuse\":false,\"clarify\":\"\",\"parts\":[{\"agent\":\"" + SALES + "\",\"question\":\"지난주 매출을 확인한다\",\"after\":[]}]}");
        vendor.tool("sales_stat", Map.of());
        vendor.text(AiHostileBase.json("매출 정리"));
        String first = "{\"findings\":[{\"text\":\"매출을 조회했습니다.\",\"agents\":[\"" + SALES + "\"]}],\"actions\":[],\"order\":[\"" + SALES + "\"],\"conflicts\":[]";
        vendor.text(first + ",\"more\":{\"agent\":\"" + OPS + "\",\"why\":\"MISSING\",\"question\":\"" + more + "\"}}");
        vendor.tool("stock_search", Map.of());
        vendor.text(AiHostileBase.json("재고 정리"));
        vendor.text(first + "}");
        String no = (String) AiHostileBase.as(root, () -> runs.accept(root, null, "key-again-sent-" + ++n, new Start(MEETING, null, "지난주 매출이 왜 늘었어?", null))).run().get("runNo");
        AiHostileBase.waitUntil(() -> runs.get(root, no).get("finishedAt") != null && engine.load().runs() == 0);
        Map<String, Object> r = runs.get(root, no);
        assertThat(r.get("answer").toString()).contains("result=DONE");
        return r;
    }

    private void print(String title) {
        for (int i = 0; i < vendor.bodies.size(); i++) System.out.println("[보낸 글 다시 부르기 " + title + " " + (i + 1) + "] " + vendor.bodies.get(i));
        System.out.println("[머리글 다시 부르기 " + title + "] " + vendor.headers);
    }

    private static String messages(JsonNode b) { return b.path("messages").toString(); }

    @Test
    @DisplayName("다시 부르는 회의가 보내는 글 일곱: 총괄의 물음은 그 도우미의 글에만 들어가고, 정한 칸 말고는 없으며, 사람을 알 수 있는 값과 비밀이 없다")
    void whatIsSent() {
        ask("잘 팔린 상품의 재고를 확인한다");
        print("보통");
        assertThat(vendor.bodies).hasSize(7);
        List<String> people = new ArrayList<>(List.of("not-a-key"));
        for (String q : List.of("SELECT MEMBER_NM FROM MBR_MEMBER", "SELECT MEMBER_NO FROM MBR_MEMBER", "SELECT RECIPIENT_NM FROM ORD_ORDER_DETAIL", "SELECT ADMIN_NM FROM SYS_ADMIN_USER", "SELECT LOGIN_ID FROM SYS_ADMIN_USER", "SELECT ORDER_NO FROM ORD_ORDER"))
            people.addAll(jdbc.queryForList(q, String.class).stream().filter(v -> v != null && v.length() > 1).distinct().toList());
        for (int i = 0; i < 7; i++) {
            JsonNode b = vendor.bodies.get(i);
            String all = b.toString();
            assertThat(b.propertyNames()).isSubsetOf("model", "max_tokens", "system", "messages", "tools", "output_config", "thinking");
            assertThat(people).allSatisfy(v -> assertThat(all).doesNotContain(v));
            assertThat(EMAIL.matcher(all).find() || PHONE.matcher(all).find()).as("연락처 모양 " + (i + 1)).isFalse();
            // 총괄이 쓴 물음은 다시 부른 도우미의 두 호출에만 있다
            assertThat(messages(b).contains("잘 팔린 상품의 재고를 확인한다")).as("물음 " + (i + 1)).isEqualTo(i == 4 || i == 5);
            assertThat(messages(b).contains("[더 볼 것]")).as("더 볼 것 " + (i + 1)).isEqualTo(i == 3);
        }
        assertThat(messages(vendor.bodies.get(4))).contains("[먼저 끝난 도우미의 결과", "[물은 기간]");
        assertThat(vendor.headers).doesNotContain("cookie", "referer", "x-forwarded-for");
    }

    @Test
    @DisplayName("총괄이 물음에 연락처를 적어도 도우미에게 갈 때는 가려진다")
    void contactInQuestion() {
        ask("담당 010-5487-2716, kim@example.com에 재고를 확인한다");
        print("연락처");
        for (JsonNode b : vendor.bodies) assertThat(b.toString()).doesNotContain("2345-6789", "kim@example.com");
        assertThat(messages(vendor.bodies.get(4))).contains("재고를 확인한다");
    }
}
