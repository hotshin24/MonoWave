package com.shop.stat;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.DataNotes;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataBreaksTest {

    private static String note(String s, String from, String to) { return DataBreaks.parse(s).note(LocalDate.parse(from), LocalDate.parse(to)); }

    @Test
    @DisplayName("자료의 경계: 기간 안에 경계가 있을 때만 안내하고, 설정이 비면 아무것도 없다. 잘못 적으면 켜지지 않는다")
    void breaks() {
        String s = "2026-12-20=주문 안내; 2026-12-13=환불 안내";
        assertThat(note(s, "2026-12-14", "2026-12-27")).isEqualTo("주문 안내");
        assertThat(note(s, "2026-12-07", "2026-12-27")).isEqualTo("환불 안내 주문 안내");
        assertThat(note(s, "2026-12-20", "2026-12-27")).isNull();
        assertThat(note(s, "2026-12-14", "2026-12-19")).isNull();
        assertThat(note(s, "2026-10-01", "2026-11-30")).isNull();
        assertThat(note("", "2026-01-01", "2026-12-31")).isNull();
        assertThat(note(null, "2026-01-01", "2026-12-31")).isNull();
        assertThatThrownBy(() -> DataBreaks.parse("2026-12-20")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DataBreaks.parse("12월 20일=안내")).isInstanceOf(java.time.DateTimeException.class);
    }

    @Test
    @DisplayName("답에 붙이기: 모델이 빠뜨려도 서버가 한 번만 붙이고, 이미 말했거나 안내가 없으면 그대로 둔다")
    void added() {
        Outcome with = outcome(Map.of(DataBreaks.CONDITION, "주문 안내")), none = outcome(Map.of());
        AiAnswer a = new AiAnswer("순매출이 줄었습니다.", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        assertThat(DataNotes.add(a, List.of(with, with, none)).text()).isEqualTo("순매출이 줄었습니다.\n자료 안내: 주문 안내");
        assertThat(DataNotes.add(a, List.of(none))).isSameAs(a);
        AiAnswer said = a.withText("주문 안내");
        assertThat(DataNotes.add(said, List.of(with))).isSameAs(said);
        assertThat(DataNotes.add(null, List.of(with))).isNull();
    }

    private static Outcome outcome(Map<String, Object> cond) { return new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 28, 10, 0), List.of(), Map.of(), cond, 0, false); }
}
