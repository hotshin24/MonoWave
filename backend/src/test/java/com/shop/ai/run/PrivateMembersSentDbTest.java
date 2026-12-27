package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.order.service.SupplyDeadlineService;
import org.junit.jupiter.api.AfterEach;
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

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

 
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE", "shop.ai.private-members=1-,GUEST"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PrivateMembersSentDbTest.Config.class})
class PrivateMembersSentDbTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String OPS = "OPERATIONS_ASSISTANT";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }
        @Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired SupplyDeadlineService supply;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clean() {
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-private'");
    }

    @Test
    @DisplayName("업체로 가는 글에 뺀 회원의 주문 줄이 없고, 저장된 답에 뺀 건수가 있다. 화면의 목록은 그대로다")
    void neverSent() throws Exception {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", NOW.minusDays(1));
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-private')", NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1));
        AiSubject root = new AiSubject.Admin(1, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = 1", Long.class));
        SupplyDeadlineService.Result screen = supply.list(null, 1, 100);
        assertThat(screen.items()).as("화면은 그대로").isNotEmpty();
        long orders = screen.items().stream().map(SupplyDeadlineService.Item::orderNo).distinct().count();

        model.thenTools(OPS, new ToolCall("c1", "supply_deadlines", Map.of())).thenText(OPS, "{\"text\":\"조회했습니다.\"}");
        try (ActorContext.Scope ignored = ActorContext.open(root.actor())) {
            for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions());
            int before = model.requests().size();
            String no = (String) runs.accept(root, null, "key-private-1", new AiRunService.Start(OPS, null, "기한 지난 주문은?", null)).run().get("runNo");
            for (int i = 0; i < 300 && runs.get(root, no).get("finishedAt") == null; i++) Thread.sleep(50);
            Map<String, Object> r = runs.get(root, no);
            assertThat(r).containsEntry("status", "SUCCEEDED");
            assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).contains("주문 " + orders + "건은 AI 분석에서 뺐습니다");
            String sent = model.requests().subList(before, model.requests().size()).toString();
            assertThat(sent).contains("withheldOrderCnt");
            for (SupplyDeadlineService.Item i : screen.items()) assertThat(sent).doesNotContain(i.orderNo(), i.styleNm());
        }
    }
}
