package com.shop.ai.answer;

import com.shop.ai.agent.AgentTexts;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 한 종류의 건수를 전체처럼 말한 문장. 자료: 취소 확인 지연 1, 출발 대기 정체 2, 겹친 것을 한 번만 센 전체 2 */
class TotalsTest {

    private static final List<Outcome> STALLS = List.of(new Outcome("shipment_stalls", null, Map.of(), 0, null, null, LocalDateTime.of(2026, 12, 27, 18, 0),
            List.of(Map.of("stalledCnt", 2L, "cancelStalled", 1L, "dispatchStalled", 2L, "cutoffMissed", 0L)), Map.of(), Map.of(), 1, false));

    @ParameterizedTest
    @ValueSource(strings = {"출고가 멈춘 건은 1건 있습니다.", "그다음 출고 정체 3건을 보세요.", "급한 것은 공급 기한이고, 멈춘 출고는 3건입니다."})
    @DisplayName("한 종류만 말하거나 종류끼리 더한 수를 전체라고 하면 막는다")
    void wrong(String s) { assertThat(Totals.partAsWhole(s, STALLS)).isTrue(); }

    @ParameterizedTest
    @ValueSource(strings = {"멈춘 출고는 2건입니다.", "멈춘 출고는 2건이고 그 가운데 취소 확인 지연이 1건입니다.", "취소 확인이 늦어 멈춘 출고가 1건 있습니다.", "출고 정체를 먼저 보세요.", "공급 기한이 지나 출고가 지연된 주문 상품은 15건입니다."})
    @DisplayName("전체를 바로 말하거나 종류의 이름을 함께 적으면 둔다")
    void right(String s) { assertThat(Totals.partAsWhole(s, STALLS)).isFalse(); }

    /** 답 검사를 모두 거친 글. 표의 수를 쓴 답이라 다른 검사에는 걸리지 않는다 */
    private static String shown(String text) {
        Map<String, String> labels = new LinkedHashMap<>();
        AgentTexts.labels().forEach((k, v) -> labels.put(k, v.name()));
        return AiAnswerReader.read("{\"text\":\"" + text + "\"}", "지금 멈춘 출고가 있어?", Map.of("r1", STALLS.getFirst()),
                new AiAnswerReader.Rules(List.of("DLV_SHIPMENT:READ"), labels, Map.of(), AiCatalog.TOOL_NAMES, true)).text();
    }

    @Test
    @DisplayName("답 전체: 틀린 문장만 빠지고, 종류를 밝힌 문장과 전체를 바르게 말한 문장은 남는다")
    void wholeAnswer() {
        for (String s : List.of("취소 확인이 늦은 건은 1건입니다.", "취소 확인 지연 1건, 출발 대기 정체 2건입니다.", "멈춘 출고는 2건입니다.", "멈춘 출고는 2건이고 그 가운데 취소 확인 지연이 1건입니다.")) assertThat(shown(s)).as(s).isEqualTo(s);
        assertThat(shown("출고가 멈춘 건은 1건 있습니다. 취소 확인이 늦은 건은 1건입니다.")).isEqualTo("취소 확인이 늦은 건은 1건입니다.");
        assertThat(shown("멈춘 출고는 2건입니다. 출고 정체 3건을 보세요.")).isEqualTo("멈춘 출고는 2건입니다.");
    }

    @Test
    @DisplayName("출고 정체를 조회하지 않았으면 판단하지 않는다")
    void notRead() { assertThat(Totals.partAsWhole("출고가 멈춘 건은 1건 있습니다.", List.of())).isFalse(); }
}
