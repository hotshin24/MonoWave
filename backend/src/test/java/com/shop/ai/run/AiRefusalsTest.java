package com.shop.ai.run;

import com.shop.ai.run.AiRefusals.One;
import com.shop.ai.run.AiRefusals.Refused;
import com.shop.ai.run.AiRefusals.Why;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** 접수하지 않은 질문을 세는 규칙. DB 없음 */
class AiRefusalsTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-28T00:00:00Z"));
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return SEOUL; }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final AiRefusals r = new AiRefusals(clock);

    @SuppressWarnings("unchecked")
    private List<One> latest() { return (List<One>) r.read().get("latest"); }

    @Test
    @DisplayName("까닭을 나눈다: 금액 한도는 이용자 응답과 별개로 관제에만 까닭이 남는다")
    void reasons() {
        assertThat(AiRefusals.why(new Refused(ErrorCode.AI_LIMITED, "x", Why.DAILY_COST))).isEqualTo(Why.DAILY_COST);
        assertThat(new Refused(ErrorCode.AI_LIMITED, "x", Why.DAILY_COST).properties()).as("응답에 까닭을 싣지 않음").isEmpty();
        assertThat(AiRefusals.why(new BusinessException(ErrorCode.AI_LIMITED, "x", Map.of("reason", "BUSY")))).isEqualTo(Why.BUSY);
        assertThat(AiRefusals.why(new BusinessException(ErrorCode.AI_LIMITED, "x", Map.of("reason", "DAILY_LIMIT")))).isEqualTo(Why.DAILY_COUNT);
        assertThat(AiRefusals.why(new BusinessException(ErrorCode.AI_LIMITED, "x"))).isEqualTo(Why.CROWDED);
        assertThat(AiRefusals.why(new BusinessException(ErrorCode.AI_NAME_NOT_SENT, "x"))).isEqualTo(Why.PRIVATE_TEXT);
        assertThat(AiRefusals.why(new BusinessException(ErrorCode.AI_UNAVAILABLE, "x"))).isEqualTo(Why.CLOSED);
        assertThat(AiRefusals.why(new BusinessException(ErrorCode.AI_STATE_CHANGED, "x"))).isEqualTo(Why.OTHER);
    }

    @Test
    @DisplayName("최근 것은 20건까지, 건수는 오늘 전부, 날이 바뀌면 비운다")
    void today() {
        for (int i = 0; i < 25; i++) r.add("OPERATIONS_MEETING", false, new Refused(ErrorCode.AI_LIMITED, "x", Why.DAILY_COST));
        r.add(null, true, new BusinessException(ErrorCode.AI_INPUT_INVALID, "x"));
        assertThat(r.read()).containsEntry("total", 26).containsEntry("since", LocalDateTime.parse("2026-12-28T09:00:00"));
        assertThat(latest()).hasSize(AiRefusals.LATEST);
        assertThat(latest().getFirst()).isEqualTo(new One(LocalDateTime.parse("2026-12-28T09:00:00"), null, true, Why.INPUT));
        now.set(Instant.parse("2026-12-28T15:00:01Z"));   // 서울의 다음 날
        assertThat(r.read()).containsEntry("total", 0).containsEntry("since", LocalDateTime.parse("2026-12-29T00:00:00"));
        assertThat(latest()).isEmpty();
    }
}
