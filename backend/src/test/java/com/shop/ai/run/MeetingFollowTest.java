package com.shop.ai.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 회의실의 다음 회차가 이어받는 앞 회의. 최근 것부터 준다 */
class MeetingFollowTest {
    private static final JsonNode NONE = json("{}").path("meeting");
    private static final JsonNode READ = json("{'basis':[{'agent':'운영 도우미','what':'재고'}],'subject':{'scope':'REQUEST','requestNos':['PCR-20261113-002'],'styleNos':['A1']},'products':[{'styleNo':'A1'}],'synthesis':{'findings':[],'actions':[{'no':1,'text':'옛 제안'}]}}");
    private static final JsonNode AGAIN = json("{'basis':[],'synthesis':{'findings':[],'actions':[{'no':1,'text':'새 제안'}]}}");
    private static final JsonNode ASK = json("{'basis':[],'ask':{'question':'어느 요청을 볼까요?','totalCnt':2,'requests':[]}}");

    private static JsonNode json(String s) { return AiRunStore.JSON.readTree(s.replace('\'', '"')); }

    @Test
    @DisplayName("되물은 회차는 건너뛰고, 다시 정리한 회차는 제안만 바꾸고 정한 요청과 상품을 지킨다")
    void keeps() {
        assertThat(AiRunService.lastMeeting(List.of())).isNull();
        assertThat(AiRunService.lastMeeting(List.of(NONE))).isNull();
        assertThat(AiRunService.lastMeeting(List.of(NONE, READ))).isEqualTo(READ);
        JsonNode m = AiRunService.lastMeeting(List.of(NONE, AGAIN, READ));
        assertThat(m.path("subject")).isEqualTo(READ.path("subject"));
        assertThat(m.path("products")).isEqualTo(READ.path("products"));
        assertThat(m.path("synthesis")).isEqualTo(AGAIN.path("synthesis"));
        assertThat(READ.path("synthesis").toString()).as("저장된 답은 바꾸지 않는다").contains("옛 제안");
    }

    @Test
    @DisplayName("어느 요청인지 되물은 회차는 앞 제안만 잇고 앞의 상품은 잇지 않는다. 새로 조회한 회차는 앞 것을 섞지 않는다")
    void replaces() {
        JsonNode m = AiRunService.lastMeeting(List.of(ASK, READ));
        assertThat(m.path("ask").isObject()).isTrue();
        assertThat(m.path("subject").isMissingNode()).isTrue();
        assertThat(m.path("products").isMissingNode()).isTrue();
        assertThat(m.path("synthesis")).isEqualTo(READ.path("synthesis"));
        JsonNode fresh = json("{'basis':[{'agent':'매출 분석 도우미','what':'매출'}]}");
        assertThat(AiRunService.lastMeeting(List.of(fresh, READ))).isEqualTo(fresh);
    }

    @Test
    @DisplayName("다음 총괄에게는 품번, 요청 번호, 순위의 값, 조회한 도우미만 가고 앞 결론의 글은 가지 않는다 ")
    void facts() {
        String t = AiRunService.confirmed(json("{'text':'본문 글','meeting':{'conflicts':[],'compareText':'견준 글','basis':[{'agent':'매출 분석 도우미'},{'agent':'매출 분석 도우미'}],"
                + "'products':[{'styleNo':'A1','discounts':[{'requestNo':'PCR-20261113-002'}],'conclusion':'결론 글'},{'styleNo':'B2'}],'rankings':[{'from':'2026-11-10','to':'2026-12-05','rows':[{'rank':1,'styleNo':'C3','name':'이름','soldQty':7}]}]}}"));
        assertThat(t).isEqualTo("갈린 판단으로 나온 상품 없음 | 다룬 상품: A1 (할인 요청 PCR-20261113-002), B2 | 판매 순위 (2026-11-10~2026-12-05): 1위 C3 7개 | 조회한 도우미: 매출 분석 도우미");
        assertThat(AiRunService.confirmed(json("{'text':'되물음'}"))).isEqualTo("갈린 판단으로 나온 상품 없음");
    }

    @Test
    @DisplayName("넘기는 글이 길면 품번이나 숫자의 가운데가 아니라 값과 값 사이에서 자른다")
    void cutsBetweenValues() {
        List<String> all = java.util.stream.IntStream.range(0, 200).mapToObj(i -> "MW26FWKN" + (100 + i)).toList();
        for (int pad = 0; pad < 15; pad++) {   // 1,000자가 품번의 어느 글자에 닿아도
            String first = "A".repeat(pad + 1);
            String t = AiRunService.confirmed(json("{'meeting':{'products':[{'styleNo':'" + first + "'}," + all.stream().map(n -> "{'styleNo':'" + n + "'}").collect(java.util.stream.Collectors.joining(",")) + "]}}"));
            assertThat(t.length()).isBetween(980, 1_000);
            List<String> given = List.of(t.substring(t.indexOf("다룬 상품: ") + 7).split(", "));
            assertThat(given.getFirst()).isEqualTo(first);
            assertThat(given.subList(1, given.size())).isEqualTo(all.subList(0, given.size() - 1));
        }
    }

    @Test
    @DisplayName("앞의 상품을 가리키지 않는 매출 물음은 앞의 상품으로 좁히지 않고, 가리키면 그대로 잇는다")
    void otherTopic() {
        for (String q : List.of("이번 주 매출은 어때?", "그럼 이번 주 매출은?", "지난주 할인 금액은 얼마야?", "할인을 뺀 매출은?", "오늘 매일 검증은 끝났나요?", "지난달 잘 팔린 순서를 알려 주세요")) assertThat(AiMeeting.otherTopic("ALL", q, List.of("SALES_ANALYST"))).as(q).isTrue();
        for (String q : List.of("그건 얼마나 팔렸어?", "이 상품의 이번 주 매출은?", "그중 가장 많이 팔린 것은?", "지금 할인이 꼭 필요할까요?", "할인해도 괜찮을까?", "그 할인은 얼마나 팔렸을 때야?")) assertThat(AiMeeting.otherTopic("ALL", q, List.of("SALES_ANALYST"))).as(q).isFalse();
        assertThat(AiMeeting.otherTopic("ONE", "이번 주 매출은 어때?", List.of("SALES_ANALYST"))).isFalse();
        assertThat(AiMeeting.otherTopic("ALL", "이번 주 매출은 어때?", List.of("SALES_ANALYST", "OPERATIONS_ASSISTANT"))).isFalse();
    }
}
