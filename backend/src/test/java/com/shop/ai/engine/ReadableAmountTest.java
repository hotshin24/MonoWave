package com.shop.ai.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReadableAmountTest {
    private static final Map<String, String> UNITS = Map.of("netSales", "원", "orderCnt", "건");

    @Test
    @DisplayName("모델에 주는 금액에만 쉼표를 넣는다. 안쪽 목록의 금액도 넣고, 건수와 이름과 받은 자료는 그대로다")
    void amounts() {
        Map<String, Object> row = Map.of("netSales", 1_840_597_360L, "orderCnt", 5400, "styleNo", "MW26FWCT101", "top", List.of(Map.of("netSales", new BigDecimal("-12500"))));
        assertThat(AiRunLoop.readable(row, UNITS)).isEqualTo(Map.of("netSales", "1,840,597,360", "orderCnt", 5400, "styleNo", "MW26FWCT101", "top", List.of(Map.of("netSales", "-12,500"))));
        assertThat(row.get("netSales")).isEqualTo(1_840_597_360L);
        assertThat(AiRunLoop.readable(Map.of("netSales", 0), UNITS)).isEqualTo(Map.of("netSales", 0));
        assertThat(AiPhoneNumber.hide("{\"netSales\":\"1,840,597,360\"}")).isEqualTo("{\"netSales\":\"1,840,597,360\"}");
    }
}
