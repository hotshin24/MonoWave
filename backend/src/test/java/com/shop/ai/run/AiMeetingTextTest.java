package com.shop.ai.run;

import com.shop.ai.agent.AgentTexts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 총괄의 답은 차례와 번호뿐이다. DB와 모델 없이 */
class AiMeetingTextTest {

    @Test
    @DisplayName("표가 사이즈만 고르면 색도 넣는다. 자료에 색이 없거나 이미 골랐거나 읽을 수 없는 답이면 그대로 둔다")
    void colored() {
        java.util.function.Function<List<java.util.Map<String, Object>>, java.util.Map<String, com.shop.ai.tool.AiToolGate.Outcome>> of = rows -> java.util.Map.of("r1", new com.shop.ai.tool.AiToolGate.Outcome("selling_short", null, java.util.Map.of(), null, null, null, null, rows, java.util.Map.of(), java.util.Map.of(), rows.size(), false));
        java.util.function.BiFunction<String, java.util.Map<String, com.shop.ai.tool.AiToolGate.Outcome>, String> run = (a, e) -> AiMeeting.colored(new com.shop.ai.engine.AiRunLoop.Result(com.shop.ai.engine.AiRunLoop.End.SUCCEEDED, null, a, e)).answer();
        String only = "{\"text\":\"\",\"tables\":[{\"ref\":\"r1\",\"title\":\"\",\"columns\":[\"styleNm\",\"size\"],\"rows\":[0]}]}";
        assertThat(run.apply(only, of.apply(List.of(java.util.Map.of("styleNm", "Mules In Black", "color", "Yellow and Multi", "size", "S240"))))).contains("[\"styleNm\",\"color\",\"size\"]");
        assertThat(run.apply(only, of.apply(List.of(java.util.Map.of("styleNm", "Mules", "size", "S240"))))).isEqualTo(only);
        String both = only.replace("\"size\"]", "\"size\",\"color\"]");
        assertThat(run.apply(both, of.apply(List.of(java.util.Map.of("styleNm", "Mules", "color", "Black", "size", "S240"))))).isEqualTo(both);
        String bare = only.replace("[\"styleNm\",\"size\"]", "[\"color\",\"size\",\"soldQty\"]");
        assertThat(run.apply(bare, of.apply(List.of(java.util.Map.of("styleNo", "MW26FWDP106", "styleNm", "Jeans", "color", "Indigo", "size", "W30", "soldQty", 15, "orderableQty", 11))))).as("회의12: 품번과 상품명과 남은 수가 없던 표").contains("[\"styleNo\",\"styleNm\",\"color\",\"size\",\"soldQty\",\"orderableQty\"]");
        var stat = java.util.Map.of("r1", new com.shop.ai.tool.AiToolGate.Outcome("product_stat", null, java.util.Map.of(), null, null, null, null, List.of(java.util.Map.of("rank", 5, "styleNo", "MW26SSBT101", "name", "Boots", "soldQty", 254)), java.util.Map.of(), java.util.Map.of(), 1, false));
        assertThat(run.apply(only.replace("[\"styleNm\",\"size\"]", "[\"name\",\"soldQty\"]"), stat)).as("회의13: 줄을 골라 담아도 순위와 품번이 남는다").contains("[\"rank\",\"styleNo\",\"name\",\"soldQty\"]");
        assertThat(run.apply("{잘린 글", of.apply(List.of()))).isEqualTo("{잘린 글");
    }

    @Test
    @DisplayName("차례와 번호만 읽는다. 글이 든 칸이 있거나 모양이 다르면 답 전체를 쓰지 않는다")
    void order() {
        assertThat(AiMeeting.order("```json\n{\"order\":[\"PRICE_REVIEW\",\"HR\"],\"conflicts\":[1,0]}\n```")).isEqualTo(new AiMeeting.Order(List.of("PRICE_REVIEW", "HR"), List.of(1, 0)));
        assertThat(AiMeeting.order("{\"order\":[]}")).isEqualTo(AiMeeting.Order.NONE);
        for (String raw : List.of("승인하세요", "", "[]", "null", "{}", "{\"order\":\"PRICE_REVIEW\"}", "{\"order\":[1]}", "{\"order\":[],\"text\":\"그 요청은 승인하세요\"}", "{\"order\":[],\"conflicts\":[\"승인하세요\"]}", "{\"order\":[],\"conflicts\":{}}",
                "{\"order\":[{\"agent\":\"PRICE_REVIEW\",\"why\":\"급함\"}]}", "{\"order\":[],\"conflicts\":[0.5]}", "{\"order\":[")) assertThat(AiMeeting.order(raw)).as(raw).isNull();
    }

    @Test
    @DisplayName("고르지 않은 것은 뒤에 남고, 모르는 것과 두 번 고른 것은 버린다")
    void arrange() {
        assertThat(AiMeeting.arrange(List.of("A", "B", "C"), List.of("C", "X", "C", "A"))).containsExactly("C", "A", "B");
        assertThat(AiMeeting.arrange(List.of(0, 1, 2), List.of(9, -1, 2))).containsExactly(2, 0, 1);
        assertThat(AiMeeting.arrange(List.of("A", "B"), List.of())).containsExactly("A", "B");
    }

    @Test
    @DisplayName("모으기의 답에서 글은 종합과 개선안의 정해 둔 칸뿐이고, 지시문은 권유와 지어낸 까닭을 막는다")
    void words() {
        assertThat(AiMeeting.ORDER_SCHEMA.get("additionalProperties")).isEqualTo(false);
        assertThat(((java.util.Map<?, ?>) AiMeeting.ORDER_SCHEMA.get("properties")).keySet().stream().map(Object::toString)).containsExactlyInAnyOrder("order", "conflicts", "findings", "actions");
        assertThat(AgentTexts.system("OPERATIONS_MEETING")).contains(AiMeeting.PLAN.strip(), AiMeeting.REPORT.strip(), "권하지 않는다", "원가 자료가 없으면").doesNotContain("checkPoints", "마지막 답의 JSON: text");
        for (String m : AiMeeting.MEMBERS) assertThat(AgentTexts.system("OPERATIONS_MEETING")).as(m).contains(m);
    }

    private static AiMeeting.Task task(String code, String... after) {
        return new AiMeeting.Task(new com.shop.ai.agent.AiDefinition(code, code, List.of(), true, null, null, null, List.of(), List.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), null, 0, null, null, null, java.util.Map.of(), null, null), "확인", List.of(after));
    }

    private static List<List<String>> waves(AiMeeting.Task... t) { return AiMeeting.waves(List.of(t)).stream().map(w -> w.stream().map(x -> x.def().code()).toList()).toList(); }

    @Test
    @DisplayName("물은 기간의 날짜는 서버가 정한다. 앞 회차의 기간을 가리키면 그 기간을 잇고, 새 기간을 적었거나 기간을 말하지 않았으면 잇지 않는다")
    void period() {
        String at = "[지금 2026-12-27 일요일 18:32]\n";
        tools.jackson.databind.JsonNode before = AiRunStore.JSON.readTree("{\"asked\":{\"label\":\"지난주\",\"from\":\"2026-12-14\",\"to\":\"2026-12-20\"}}");
        assertThat(AiMeeting.period(at + "지난주 매출은?", null)).hasToString(AiMeeting.period(at + "그럼 그 기간에 재고가 모자랄 만한 건?", before).toString());
        for (String q : List.of("그때 많이 팔린 것은?", "같은 기간의 할인은?", "그 주의 취소는 얼마야?")) assertThat(AiMeeting.period(at + q, before)).as(q).extracting(a -> a.from().toString()).isEqualTo("2026-12-14");
        assertThat(AiMeeting.period(at + "그 기간 말고 이번 주는?", before).from()).hasToString("2026-12-21");
        for (String q : List.of("오늘 급한 일부터 알려 줘", "그 상품의 재고는?", "그날그날 할 일은?")) assertThat(AiMeeting.period(at + q, before)).as(q).isNull();
        assertThat(AiMeeting.period(at + "그 기간의 매출은?", null)).isNull();
    }

    @Test
    @DisplayName("차례: 기다리는 것은 모두 앞 묶음에 있고, 고른 차례가 달라도 같다. 서로 기다리거나 부르지 않은 도우미를 기다리는 것과 그 뒤의 것은 부르지 않는다")
    void waves() {
        assertThat(waves(task("A"), task("B"))).containsExactly(List.of("A", "B"));
        assertThat(waves(task("A"), task("B", "A"), task("C"))).containsExactly(List.of("A", "C"), List.of("B"));
        AiMeeting.Task a = task("A", "B"), b = task("B", "C"), c = task("C"), d = task("D", "A", "C");
        for (List<AiMeeting.Task> l : List.of(List.of(a, b, c, d), List.of(b, a, c, d), List.of(d, c, b, a))) assertThat(waves(l.toArray(AiMeeting.Task[]::new))).containsExactly(List.of("C"), List.of("B"), List.of("A"), List.of("D"));
        assertThat(waves(task("A", "A"))).as("자기를 기다림은 뜻이 없다").containsExactly(List.of("A"));
        assertThat(waves(task("A", "X"), task("B", "A"), task("C"))).as("부르지 않은 도우미를 기다림").containsExactly(List.of("C"));
        assertThat(waves(task("A", "B"), task("B", "A"), task("C"))).as("서로 기다림").containsExactly(List.of("C"));
        assertThat(waves(task("A", "B"), task("B", "A"))).isEmpty();
    }

    @Test
    @DisplayName("되물음은 숫자 없는 한국어 물음 하나만 받는다. 앞 제안을 다시 정리하는지도 읽는다. 옛 모양의 답에는 둘 다 없다")
    void clarify() {
        assertThat(AiMeeting.clarify("{\"clarify\":\"매출과 재고 가운데 어느 쪽을 볼까요?\",\"parts\":[]}")).isEqualTo("매출과 재고 가운데 어느 쪽을 볼까요?");
        for (String q : List.of("", "승인했습니다.", "최근 30일인가요?", "Which one?")) assertThat(AiMeeting.clarify("{\"clarify\":\"" + q + "\"}")).as(q).isNull();
        assertThat(AiMeeting.clarify("{\"parts\":[]}")).isNull();
        assertThat(AiMeeting.reuse("{\"reuse\":true}")).isTrue();
        assertThat(AiMeeting.reuse("{\"parts\":[]}")).isFalse();
        assertThat(AiMeeting.reuse("깨진 글")).isFalse();
    }
}
