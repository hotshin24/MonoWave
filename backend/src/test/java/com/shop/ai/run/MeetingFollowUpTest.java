package com.shop.ai.run;

import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.run.MeetingFollowUp.More;
import com.shop.ai.run.MeetingFollowUp.Result;
import com.shop.ai.run.MeetingFollowUp.Why;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 다시 부르기의 읽기와 셈. DB와 모델 없이 */
class MeetingFollowUpTest {

    private static final List<String> MEMBERS = AiMeeting.MEMBERS;
    private static final String OPS = "OPERATIONS_ASSISTANT";
    private static final AiRunAllowance.Caps CAPS = new AiRunAllowance.Caps(12, 12, 120_000, 16_000, 60_000, 2_400, BigDecimal.ONE, new AiRunAllowance.Prices(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE));
    private static final long TOTAL = 120_000_000_000L;

    private static String reply(String agent, String why, String question) { return "{\"order\":[\"" + OPS + "\"],\"conflicts\":[],\"findings\":[],\"actions\":[],\"more\":{\"agent\":\"" + agent + "\",\"why\":\"" + why + "\",\"question\":\"" + question + "\"}}"; }

    @Test
    @DisplayName("고른 도우미와 까닭, 물음을 읽는다. 고르지 않았거나 모양이 틀리면 다시 부르지 않는다")
    void reads() {
        assertThat(MeetingFollowUp.read(reply(OPS, "MISSING", "  MW26FWSD108의  재고를 확인한다 "), MEMBERS)).isEqualTo(new More(OPS, Why.MISSING, "MW26FWSD108의 재고를 확인한다"));
        for (String no : List.of(reply("NONE", "NONE", ""), reply(OPS, "NONE", "재고를 확인한다"), reply("NONE", "MISSING", "재고를 확인한다"), reply("SECURITY", "MISSING", "로그를 확인한다"), reply(OPS, "BORED", "재고를 확인한다"),
                reply(OPS, "MISMATCH", "음"), reply(OPS, "MISSING", "가".repeat(MeetingFollowUp.QUESTION + 1)), "{\"order\":[],\"conflicts\":[]}", "글로 답함"))
            assertThat(MeetingFollowUp.read(no, MEMBERS)).as(no).isNull();
    }

    @Test
    @DisplayName("다시 부를 것을 떼어 내면 모으기의 답은 예전 모양으로 읽힌다. 그대로 두면 답 전체가 버려진다")
    void strips() {
        String raw = reply(OPS, "MISSING", "재고를 확인한다");
        assertThat(AiMeeting.order(raw)).isNull();
        assertThat(AiMeeting.order(MeetingFollowUp.without(raw)).agents()).containsExactly(OPS);
        assertThat(MeetingFollowUp.without("글로 답함")).isEqualTo("글로 답함");
    }

    @Test
    @DisplayName("켰을 때의 답 모양은 지금 모양에 한 칸을 더한 것이고, 지금 모양은 바뀌지 않는다")
    void schema() {
        Map<?, ?> on = MeetingFollowUp.schema(AiMeeting.ORDER_SCHEMA, MEMBERS);
        assertThat(((Map<?, ?>) on.get("properties")).keySet().toString()).contains("more", "findings", "order");
        assertThat(on.get("required").toString()).contains("more");
        assertThat(AiMeeting.ORDER_SCHEMA.toString()).doesNotContain("more");
    }

    private static Result blocked(int calls, long input, long output, long leftSeconds) { return MeetingFollowUp.blocked(CAPS, calls, input, output, 30_000, 1_500, leftSeconds * 1_000_000_000L, TOTAL); }

    @Test
    @DisplayName("호출, 입력, 답, 시간 가운데 하나라도 모자라면 부르지 않는다. 꼭 맞으면 부른다")
    void affords() {
        assertThat(blocked(9, 65_000, 12_700, 40)).isNull();
        assertThat(blocked(10, 0, 0, 100)).isEqualTo(Result.NO_BUDGET);
        assertThat(blocked(0, 65_001, 0, 100)).isEqualTo(Result.NO_BUDGET);
        assertThat(blocked(0, 0, 12_701, 100)).isEqualTo(Result.NO_BUDGET);
        assertThat(blocked(0, 0, 0, 39)).isEqualTo(Result.NO_TIME);
    }
}
