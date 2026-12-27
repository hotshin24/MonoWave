package com.shop.ai.agent;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 사이즈 도우미의 글이 버려져도 빈 답이 아니다: 서버가 상품 자료로 쓴 글과 실측 표가 나간다 */
class SizeFactsTest {

    private static final Rules RULES = new Rules(List.of(), Map.of(), Map.of(), Map.of("product_info", "Product details"), false, true);
    private static final String GENERIC = "Please see the details below.", NO = "MW26FWCT101";
    /** 자료가 오는 차례 그대로: L, M, S, XL, XS */
    private static final Map<String, int[]> CM = new java.util.LinkedHashMap<>();
    static {
        CM.put("L", new int[]{61, 82, 64, 48});
        CM.put("M", new int[]{58, 80, 63, 47});
        CM.put("S", new int[]{55, 78, 62, 46});
        CM.put("XL", new int[]{64, 84, 65, 49});
        CM.put("XS", new int[]{52, 76, 61, 45});
    }
    private static final List<String> PARTS = List.of("Chest width", "Total length", "Sleeve length", "Shoulder width");

    private static Map<String, Object> coat() {
        List<Map<String, Object>> cm = new ArrayList<>();
        CM.forEach((s, v) -> { for (int i = 0; i < 4; i++) cm.add(Map.of("size", s, "part", "P" + i, "partNm", PARTS.get(i), "cm", v[i])); });
        return new HashMap<>(Map.of("styleNo", NO, "styleNm", "Longline Wrap Front Coat", "fit", "Regular", "materials", "90% Wool, 10% Cashmere", "measurements", cm,
                "modelInfo", List.of(Map.of("color", "Black", "heightCm", 175, "size", "M"), Map.of("color", "Beige", "heightCm", 180, "size", "M"))));
    }

    private static AiAnswer answer(String text, String topic, Map<String, Object> info) {
        String raw = JsonMapper.shared().writeValueAsString(Map.of("text", text, "products", List.of(Map.of("styleNo", NO, "why", "The product you asked about."))));
        return AiAnswerReader.read(raw, "[상품 " + NO + "]\n" + AiCatalog.SIZE_TOPICS.get(topic), Map.of("r1", new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 20, 0), List.of(info), Map.of(), Map.of("styleNo", NO), 1, false)), RULES);
    }

    private static void factsOnly(AiAnswer a, String said) {
        assertThat(a).as(said).isNotNull();
        assertThat(a.text()).as(said).doesNotContain(said, GENERIC).contains("Listed fit: Regular.", "90% Wool, 10% Cashmere", "chest width 52 cm (XS) to 64 cm (XL)", "175 cm", "only a reference");
        assertThat(a.missingParts()).as(said).isEmpty();
        assertThat(a.products()).as("보고 있는 그 상품의 카드").isEmpty();
        table(a);
    }

    /** 표의 20칸이 자료와 모두 같고 작은 사이즈부터다 */
    private static void table(AiAnswer a) {
        assertThat(a.tables()).hasSize(1);
        assertThat(a.tables().getFirst().columns()).containsExactly("Size", "Chest width (cm)", "Total length (cm)", "Sleeve length (cm)", "Shoulder width (cm)");
        assertThat(a.tables().getFirst().rows()).extracting(List::getFirst).containsExactly("XS", "S", "M", "L", "XL");
        for (List<String> r : a.tables().getFirst().rows()) for (int i = 0; i < 4; i++) assertThat(r.get(i + 1)).isEqualTo(String.valueOf(CM.get(r.getFirst())[i]));
    }

    @ParameterizedTest
    @ValueSource(strings = {"This coat has a regular fit, with a chest width from 52 cm in XS to 64 cm in XL.", "The model is 175 cm tall and wears size M, which is only a reference for how the coat will look.",
            "Lay a coat you like flat, then compare it with the size chart.", "Measurements are taken with the garment laid flat, so you can compare them with a coat you own in any size from XS to XL.",
            "This is a regular size range from XS to XL.", "The measurements get larger from XS to XL.", "Each size up adds 3 cm to the chest width."})
    @DisplayName("사실을 적었는데 검사에 걸리는 문장: 검사는 그대로 버리고, 그 자리에 서버의 사실과 표가 나간다")
    void discardedFacts(String said) { factsOnly(answer(said, "FIT", coat()), said); }

    @ParameterizedTest
    @ValueSource(strings = {"Choose size M.", "L works well for you.", "Take your usual size.", "The cut is relaxed. Go for L.", "The chest is 59 cm wide in M.", "It is made of silk.", ""})
    @DisplayName("권하는 말, 자료에 없는 수와 소재, 빈 글: 그 말은 나가지 않고 서버의 사실만 나간다")
    void refused(String said) {
        AiAnswer a = answer(said, "FIT", coat());
        if (said.isEmpty()) assertThat(a.text()).startsWith("Listed fit: Regular.");
        else factsOnly(a, said);
        assertThat(a.text()).doesNotContain("59", "silk", "Go for");
    }

    @Test
    @DisplayName("검사를 지난 글은 그대로 두고 표만 붙인다. 카드가 없어도 실패가 아니다")
    void keptText() {
        String said = "In size M, the chest width is 58 cm, total length 80 cm, sleeve length 63 cm and shoulder width 47 cm.";
        AiAnswer a = answer(said, "FIT", coat());
        assertThat(a.text()).isEqualTo(said);
        assertThat(a.products()).isEmpty();
        table(a);
    }

    @Test
    @DisplayName("물은 것을 먼저 말한다. 서버가 쓴 글에는 고객에게 하는 말도 권하는 말도 없다")
    void askedFirst() {
        Map<String, String> first = Map.of("FIT", "Listed fit: Regular.", "FABRIC", "Listed materials: 90% Wool, 10% Cashmere.", "HOW_TO_MEASURE", "Lay a similar garment flat and measure the same parts as in the table: chest width, total length, sleeve length, shoulder width.", "MODEL", "In Black, the model is 175 cm tall and wears M. In Beige, the model is 180 cm tall and wears M.");
        assertThat(first.keySet()).isEqualTo(AiCatalog.SIZE_TOPICS.keySet());
        AiCatalog.SIZE_TOPICS.forEach((k, v) -> assertThat(com.shop.ai.size.SizeTopics.Topic.valueOf(k).sentence()).as("단추와 글로 묻기가 같은 문장").isEqualTo(v));
        first.forEach((topic, start) -> {
            String text = answer("Choose size M.", topic, coat()).text();
            assertThat(text).as(topic).startsWith(start);
            assertThat(text.lines().distinct().count()).as("같은 말을 두 번 하지 않는다").isEqualTo(text.lines().count());
            assertThat(text).as("권하는 말").doesNotContainPattern("(?i)\\b(?:you|your|choose|pick|take|should|recommend\\w*|suits?|best|right|perfect|ideal|go for|size up|size down)\\b");
        });
    }

    @Test
    @DisplayName("자료가 없는 칸은 없다고 말하고, 실측이 없으면 빈 표를 그리지 않는다")
    void nothingListed() {
        Map<String, Object> bare = coat();
        bare.put("measurements", List.of());
        bare.put("modelInfo", List.of());
        bare.put("fit", null);
        bare.put("materials", null);
        for (String topic : AiCatalog.SIZE_TOPICS.keySet()) {
            AiAnswer a = answer("Choose size M.", topic, bare);
            assertThat(a.text()).as(topic).contains("No fit is listed", "No materials are listed", "No garment measurements are listed", "No model information is listed").doesNotContainPattern("[0-9]").doesNotContain("null");
            assertThat(a.tables()).isEmpty();
        }
    }

    private static Outcome read(List<Map<String, Object>> rows) { return new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 20, 0), rows, Map.of(), Map.of(), rows.size(), false); }

    @Test
    @DisplayName("보고 있는 상품만 말한다: 다른 상품을 나중에 읽어도, 없는 상품을 읽어도 이 상품의 실측이고, 다른 상품의 수로 쓴 글은 나가지 않는다 (12번 )")
    void onlyViewed() {
        Map<String, Object> other = coat();
        other.put("styleNo", "MW26FWKN105");
        other.put("fit", "Top Oversized");
        other.put("measurements", List.of(Map.of("size", "M", "partNm", "Chest width", "cm", 74)));
        String fit = AiCatalog.SIZE_TOPICS.get("FIT");
        for (String given : List.of("[상품 " + NO + "]\n" + fit, "[앞선 질문] " + fit + "\n[앞선 답] [상품 MW26FWKN105]\n[지금 2026-12-27 21:00 KST, 화면 PRODUCT_DETAIL " + NO + "]\n" + fit))
            for (List<Map<String, Object>> second : List.of(List.of(other), List.<Map<String, Object>>of())) {
                Map<String, Outcome> evidence = new java.util.LinkedHashMap<>();
                evidence.put("r2", read(List.of(coat())));
                evidence.put("r3", read(second));
                for (String said : List.of("Choose size M.", "The chest is 74 cm wide in M.")) factsOnly(AiAnswerReader.read("{\"text\":\"" + said + "\"}", given, evidence, RULES), said);
            }
        assertThat(AiAnswerReader.read("{\"text\":\"The chest is 74 cm wide in M.\"}", "[상품 " + NO + "]\n" + fit, Map.of("r2", read(List.of(other))), RULES)).as("다른 상품만 읽었으면 답이 아니다").isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"It is very warm and stretchy.", "This coat keeps you warm in deep winter.", "A 175 cm person will look great in this coat.", "People around 175 cm usually go with the middle option.", "The fabric feels soft.", "This is a lightweight coat.", "It is comfortable to wear.", "Wool is generally warm, so this coat is very warm.", "Silk is generally soft.", "이 코트는 아주 따뜻합니다."})
    @DisplayName("자료에 없는 느낌과 사람에게 어울린다는 말: 나가지 않고 서버의 사실만 나간다 (12번 )")
    void notInTheData(String said) { factsOnly(answer(said, "FIT", coat()), said); }

    @ParameterizedTest
    @ValueSource(strings = {"Wool is generally warm.", "Cashmere is known for a soft touch.", "The product information does not say how warm or stretchy it is.", "The model is 175 cm tall.", "It has a regular fit with a longline shape."})
    @DisplayName("적힌 소재가 보통 어떤지, 자료에 없다는 말, 상품의 사실은 그대로 둔다")
    void allowed(String said) { assertThat(answer(said, "FABRIC", coat()).text()).isEqualTo(said); }

    @Test
    @DisplayName("상품 자료에 그 말이 있으면 말할 수 있다")
    void inTheData() {
        Map<String, Object> coat = coat();
        coat.put("materials", "95% Wool, 5% Elastane (stretch)");
        assertThat(answer("The fabric has some stretch.", "FABRIC", coat).text()).isEqualTo("The fabric has some stretch.");
        factsOnly(answer("The fabric has some stretch.", "FABRIC", coat()), "The fabric has some stretch.");
    }

    @Test
    @DisplayName("숫자 사이즈는 작은 수부터, 세트는 구성품마다 다른 칸, 빠진 칸은 없다고 적는다")
    void otherSizes() {
        Map<String, Object> shoes = coat();
        shoes.put("measurements", List.of(Map.of("size", "S250", "partNm", "Heel", "cm", 3.5), Map.of("size", "S95", "partNm", "Heel", "cm", 3)));
        assertThat(answer("Choose size M.", "FIT", shoes).tables().getFirst().rows()).containsExactly(List.of("S95", "3"), List.of("S250", "3.5"));
        Map<String, Object> set = coat();
        set.put("measurements", List.of(Map.of("size", "M", "partNm", "Total length", "cm", 60, "piece", "Piece 1"), Map.of("size", "M", "partNm", "Total length", "cm", 98, "piece", "Piece 2"), Map.of("size", "S", "partNm", "Total length", "cm", 96, "piece", "Piece 2")));
        AiAnswer a = answer("Choose size M.", "FIT", set);
        assertThat(a.tables().getFirst().columns()).containsExactly("Size", "Piece 1 Total length (cm)", "Piece 2 Total length (cm)");
        assertThat(a.tables().getFirst().rows()).containsExactly(List.of("S", "Not listed", "96"), List.of("M", "60", "98"));
        assertThat(a.text()).contains("piece 1 total length 60 cm (M); piece 2 total length 96 cm (S) to 98 cm (M)");
    }
}
