package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 연습한 시간의 설정값. 화면의 셈은 AiUsageDailyTest */
class AiPracticePeriodsTest {

    private static final LocalDateTime AT = LocalDateTime.parse("2026-12-27T16:54:00");

    @Test
    @DisplayName("비면 업체 이름대로다")
    void empty() {
        for (String v : new String[] {null, "", "  "}) {
            AiPracticePeriods p = new AiPracticePeriods(v, null);
            assertThat(p.list()).isEmpty();
            assertThat(p.fake("FAKE", AT)).isTrue();
            assertThat(p.fake("ANTHROPIC", AT)).isFalse();
        }
    }

    @Test
    @DisplayName("여러 구간. 시작은 넣고 끝은 뺀다. 접수 시각을 모르면 실제로 둔다")
    void bounds() {
        AiPracticePeriods p = new AiPracticePeriods("2026-12-27T16:54:00~2026-12-27T16:55:00, 2026-12-28T09:00~2026-12-28T10:00", null);
        assertThat(p.list()).hasSize(2);
        assertThat(p.fake("ANTHROPIC", AT.minusNanos(1000))).isFalse();
        assertThat(p.fake("ANTHROPIC", AT)).isTrue();
        assertThat(p.fake("ANTHROPIC", AT.plusMinutes(1).minusNanos(1000))).isTrue();
        assertThat(p.fake("ANTHROPIC", AT.plusMinutes(1))).isFalse();
        assertThat(p.fake("ANTHROPIC", LocalDateTime.parse("2026-12-28T09:59:59"))).isTrue();
        assertThat(p.fake("ANTHROPIC", null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-12-27", "2026-12-27T16:54:00", "2026-12-27T16:54:00~", "2026-12-27T16:54:00~2026-12-27T16:54:00", "2026-12-27T16:55:00~2026-12-27T16:54:00",
            "2026-12-27T16:00:00~2026-12-27T17:00:00.000001", "2026-12-27 16:54~2026-12-27 16:55", "2026-12-27T16:54:00Z~2026-12-27T16:55:00Z", "2026-12-27T16:54:00~2026-12-27T16:55:00,"})
    @DisplayName("틀린 값이면 켜지지 않는다")
    void wrong(String value) {
        assertThatThrownBy(() -> new AiPracticePeriods(value, null)).isInstanceOf(IllegalStateException.class).hasMessageContaining("shop.ai.practice-periods");
    }
}
