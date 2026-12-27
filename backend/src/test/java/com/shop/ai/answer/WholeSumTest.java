package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WholeSumTest {

    private static final Map<String, String> LABELS = Map.of("discount", "할인", "discountShareRt", "할인 비중", "perOrderAmt", "주문당 금액", "orderCnt", "주문 수");

    private static Outcome sales(Map<String, Object> summary, boolean cut, List<Map<String, Object>> rows) { return new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 23, 25), rows, summary, Map.of(), rows.size(), cut); }

    @Test
    @DisplayName("줄을 더한 값이 합계와 같은 칸만 전체로 적는다. 평균, 비중, 잘린 조회, 이미 말한 값은 적지 않는다")
    void whole() {
        List<Map<String, Object>> rows = List.of(Map.of("segment", "등급 할인", "discount", 115_476_400L, "discountShareRt", 100.0, "perOrderAmt", 500L), Map.of("segment", "쿠폰 할인", "discount", 0L, "discountShareRt", 0.0, "perOrderAmt", 700L));
        Map<String, Object> summary = Map.of("discount", 115_476_400L, "perOrderAmt", 600L, "discountShareRt", 100.0);
        assertThat(WholeSum.of("테스트 계정 주문은 빠져 있습니다.", List.of(sales(summary, false, rows)), LABELS)).isEqualTo("조회한 전체: 할인 115,476,400원.");
        assertThat(WholeSum.of("할인은 115,476,400원입니다.", List.of(sales(summary, false, rows)), LABELS)).isNull();
        assertThat(WholeSum.of("", List.of(sales(summary, true, rows)), LABELS)).as("잘린 조회").isNull();
        assertThat(WholeSum.of("", List.of(sales(Map.of("discount", 999L), false, rows)), LABELS)).as("합이 다르면 전체가 아니다").isNull();
        assertThat(WholeSum.of("", List.of(sales(Map.of(), false, rows)), LABELS)).isNull();
    }
}
