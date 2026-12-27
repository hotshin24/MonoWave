package com.shop.ai.agent;

import com.shop.ai.answer.AiPhrases.Pick;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DiscountLimitExplanationTest {
    @Test
    void specialApprovalInsideRaisedLimitIsNotCalledOverTheLimit() {
        var row = Map.<String, Object>of("styleNo", "TEST-3", "styleMaxDiscountRt", new BigDecimal("45"), "styleLimitRt", 50, "overLimit", "예");
        var summary = Map.<String, Object>of("requestNo", "TEST", "approvalRequired", "예", "approvalStatus", "결재 대기", "styleCnt", 1, "maxDiscountRt", new BigDecimal("45"), "overLimitStyleCnt", 1);
        var checks = PriceTools.checks(List.of(row), summary, LocalDateTime.of(2026, 12, 6, 12, 0));
        assertThat(checks).noneMatch(s -> s.contains("한도를 넘"));
        var out = new Outcome("price_request", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 6, 12, 0), List.of(row), summary, Map.of(), 1, false);
        assertThat(new PricePhrases().write(new Pick("APPROVAL_BASIS", null, "e"), out))
                .contains("45%", "50%", "한도 안", "특별 할인").doesNotContain("한도를 넘");
    }
}
