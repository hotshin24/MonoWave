package com.shop.ai.answer;

import com.shop.ai.outfit.OutfitState;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.outfit.OutfitState.Want;
import com.shop.ai.outfit.OutfitTurn;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 스타일리스트의 글: 맞는 문장은 남고, 틀린 문장만 빠지며, 사실은 언제나 서버가 쓴다 */
class OutfitWordsTest {

    private static final List<Item> CHOSEN = List.of(new Item("OUTER", "MW26FWCT101", "BK"), new Item("TOP", "MW26FWKN101", null), new Item("BOTTOM", "MW26FWPT101", null));
    private static final List<Map<String, Object>> ROWS = List.of(row("OUTER", "MW26FWCT101", "Tailored Wool Coat", "Black", "90% Wool, 10% Cashmere"), row("TOP", "MW26FWKN101", "Rib Knit", "Ivory", "100% Cotton"),
            row("BOTTOM", "MW26FWPT101", "Wide Trousers", "Navy", "100% Wool"), row("OUTER", "MW26FWCT102", "Belted Trench", "Beige", "100% Cotton"));

    private static Map<String, Object> row(String part, String no, String name, String color, String materials) {
        return Map.of("part", part, "styleNo", no, "styleNm", name, "price", 300_000, "colors", List.of(color), "materials", materials, "summary", "A clean shape with a straight line");
    }

    private static OutfitState state() { return OutfitState.EMPTY; }

    private static OutfitState asked() {
        return new OutfitState("MALE", List.of(), List.of("OUTER", "TOP", "BOTTOM"), 799_999L, true, List.of(new Want("OUTER", Kind.COLOR, "BLACK", true), new Want("TOP", Kind.COLOR, "WHITE", false)), List.of(), List.of(), false, List.of("BOTTOM:COLOR=BROWN"));
    }

    private static String say(String model, OutfitState s, String given, Map<String, Object> summary) {
        OutfitTurn turn = new OutfitTurn(s, Map.of("S1", CHOSEN), null);
        Outcome o = new Outcome("outfit_sets", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 16, 0), ROWS, summary, Map.of(), ROWS.size(), false, turn, null);
        String note = OutfitWords.note(model, CHOSEN, given, List.of(o));
        return OutfitWords.text(CHOSEN, turn, given, List.of(o)) + (note == null ? "" : " " + note);
    }

    private static final String LEAD = "Here is an outfit: Tailored Wool Coat, Rib Knit and Wide Trousers.";

    @Test
    @DisplayName("조건이 바뀌면 첫 문장이 바뀐다: 성별, 금액, 지킨 색, 뺀 색. 모델이 고른 색은 고객이 말한 것으로 적지 않는다")
    void lead() {
        assertThat(say("", state(), "an outfit", Map.of())).isEqualTo(LEAD);
        assertThat(say("", asked(), "men's look under 800,000 won, black coat, no brown trousers", Map.of()))
                .isEqualTo("Here is a men's outfit under ₩800,000: Tailored Wool Coat, Rib Knit and Wide Trousers. It keeps what you asked for: black outerwear. It leaves out brown, as you asked.");
        assertThat(say("", asked(), "80만 원 아래 남자 코디", Map.of("relaxed", List.of("TOP:COLOR=WHITE")))).startsWith("남성 코디를 ₩800,000 미만으로 골랐어요: Tailored Wool Coat, Rib Knit, Wide Trousers.").contains("다른 것으로 골랐어요");
    }

    @ParameterizedTest
    @ValueSource(strings = {"The black coat over the ivory knit keeps the contrast clean.", "The navy trousers balance the lighter top.", "The wool coat works well for a dinner.", "A black coat, an ivory knit and navy trousers make a simple palette.",
            "The Tailored Wool Coat is black, so the ivory knit stands out."})
    @DisplayName("고른 옷의 자료와 맞고 입는 법을 말하는 문장은 남는다")
    void kept(String s) { assertThat(say(s, state(), "an outfit for a dinner", Map.of())).isEqualTo(LEAD + " " + s); }

    @ParameterizedTest
    @ValueSource(strings = {
            "I added it to your bag.", "Your order is placed.", "It is 20% off today.", "All pieces are in stock.", "It arrives tomorrow with free delivery.", "The total is ₩900,000.", "This is the best outfit for you.",
            "It flatters your body.", "It makes you look slimmer and taller.", "It suits your height.", "The coat is waterproof.", "The coat is warm and lightweight.", "The knit is soft and breathable.",
            "The navy coat goes with the knit.", "The coat is navy, so the ivory knit stands out.", "The coat is black and ivory, so the knit stands out.", "The coat is black, so the navy knit stands out.", "The ivory trousers go with the coat.", "The cashmere knit goes with the coat.", "The leather shoes complete the look.", "The Belted Trench goes with the knit.", "The coat is warmer than the knit.",
            "This limited edition coat is a bestseller.", "The coat is handmade in Italy.", "Celebrities love this coat.", "The hat adds an accent.", "Would you like me to order it?"})
    @DisplayName("한 일, 값, 재고, 배송, 몸, 자료에 없는 성질, 다른 옷의 색과 소재, 고르지 않은 옷을 말하는 문장은 그 문장만 빠진다")
    void dropped(String s) {
        String good = "The black coat keeps the look clean.";
        assertThat(say(s + " " + good, state(), "is the coat waterproof, warm, soft? free delivery?", Map.of())).isEqualTo(LEAD + " " + good);
        assertThat(say(s, state(), "an outfit", Map.of())).isEqualTo(LEAD);
    }

    @Test
    @DisplayName("우리말의 거짓말은 빼고, 못 고른 답은 까닭마다 서버의 문장이다")
    void koreanAndNone() {
        assertThat(say("장바구니에 담았어요. 따뜻하고 가벼워요.", state(), "출근할 때 입을 옷", Map.of())).isEqualTo("코디를 골랐어요: Tailored Wool Coat, Rib Knit, Wide Trousers.");
        for (String p : List.of("ASK_GENDER", "OVER_BUDGET", "NO_MORE_SETS", "NOTHING_FOR_SHOES", "")) for (boolean ko : new boolean[]{true, false}) assertThat(OutfitWords.none(p, ko)).isNotBlank();
        assertThat(OutfitWords.none("NOTHING_FOR_SHOES", false)).contains("shoes");
        OutfitTurn turn = new OutfitTurn(state(), Map.of(), null);
        assertThat(OutfitWords.note("I ordered it for you.", null, "an outfit", List.of())).isNull();
        assertThat(OutfitWords.text(null, turn, "an outfit", List.of())).contains("couldn't put an outfit together");
    }

    private static final String KO = "코디를 골랐어요: Tailored Wool Coat, Rib Knit, Wide Trousers.";

    @ParameterizedTest
    @ValueSource(strings = {"출근할 때 입기 좋은 단정한 분위기예요.", "검은 코트에 아이보리 니트가 또렷해 보여요.", "코트는 검정이고 니트는 아이보리예요.", "Tailored Wool Coat는 울 소재라 단정한 느낌이에요.", "네이비 바지가 차분한 색이에요.",
            "차분한 색이 서로 어울려 저녁 자리에 좋아요.", "코트의 검정이 전체 분위기를 잡아 줘요.", "주말 여행에 입기 좋은 조합이에요.", "코트와 바지가 울 소재라 잘 어울려요.",
            "결혼식 하객 자리에 어울리는 단정한 조합이에요.", "검은 코트가 차분한 분위기를 만들어 줘요.",
            "검은 코트로 중심을 잡고 아이보리 니트로 포인트를 더했어요.", "코트와 바지를 울 소재로 맞춰 통일감이 있어요."})
    @DisplayName("우리말도 옷마다 그 옷의 자료와 맞으면 남는다")
    void koreanKept(String s) { assertThat(say(s, state(), "출근할 때 입을 옷", Map.of())).isEqualTo(KO + " " + s); }

    @ParameterizedTest
    @ValueSource(strings = {"장바구니에 담았어요.", "주문해 두었어요.", "지금 할인 중이에요.", "모두 재고가 있어요.", "내일 도착해요.", "합계는 90만 원이에요.", "가장 잘 어울리는 코디예요.", "다리가 길어 보여요.", "날씬해 보이는 코트예요.", "키가 커 보여요.",
            "코트는 방수예요.", "따뜻한 니트예요.", "네이비 코트에 아이보리 니트가 또렷해 보여요.", "검은 니트가 차분한 색이에요.", "코트는 아이보리고 니트는 검정이에요.", "코트와 니트는 모두 검정이에요.", "코트와 니트는 검정이에요.", "코트는 단정하고 니트는 모두 검정이에요.", "코트는 단정하고 니트는 네이비예요.", "니트는 울 소재예요.", "캐시미어 니트라 좋아요.", "면 소재의 코트예요.",
            "모자를 더하면 좋아요.", "흰 신발과도 잘 어울려요.", "Belted Trench도 잘 어울려요.", "주문해 드릴까요?",
            "코트를 다른 것으로 바꿔 두었어요.", "니트를 빼 두었어요.", "관리자에게 전했어요.", "코트는 냄새가 덜 배요.", "바지는 먼지가 안 붙어요.", "정전기가 없는 니트예요.", "몸무게가 적어 보여요.", "코트가 부해 보이지 않아요.", "유명인이 입은 코트예요.", "이탈리아에서 짠 니트예요.",
            "곧 입고돼요.", "평생 입을 수 있어요.", "코트가 유행이에요.", "신상품이에요.",
            "코트는 한층늘씬해보여요.", "회사에 추천전했어요.", "코트는 회사제작이에요.", "코트는 회사에서 만들어 줘요.", "코트를 만들어 줘요.", "니트는 입고 돼요.", "바지가 슬림해 보여요.", "코트가 슬림해 보여요."})
    @DisplayName("우리말의 한 일, 값, 재고, 몸, 자료에 없는 성질, 다른 옷의 색과 소재, 고르지 않은 옷은 그 문장만 빠진다")
    void koreanDropped(String s) {
        String good = "출근할 때 입기 좋은 단정한 분위기예요.";
        assertThat(say(s + " " + good, state(), "코트가 방수예요? 따뜻해요?", Map.of())).isEqualTo(KO + " " + good);
    }

    @Test
    @DisplayName("우리말 답의 조건은 우리말로 적는다. 단추만 눌렀으면 마지막으로 쓴 글의 언어를 따르고, 되묻는 말도 그렇다")
    void koreanConditions() {
        assertThat(say("", asked(), "80만 원 아래 남자 코디, 검은 코트. 갈색 바지는 싫어요", Map.of())).contains("블랙 겉옷", "브라운").doesNotContain("black", "brown");
        OutfitTurn button = new OutfitTurn(state(), Map.of(), new Choices("The lowest total for these pieces is ₩630,000. What would you like to change?", List.of(), ""), "");
        AiAnswer a = AiAnswerReader.read("{\"text\":\"\",\"outfitSet\":null}", "[앞선 질문] 출근할 때 입을 옷\n[앞선 답] 코디\n[지금 2026-12-27 18:00 KST]\nUp to ₩500,000", Map.of("r1", outcome(button, Map.of("problem", "OVER_BUDGET"))), RULES);
        assertThat(a.text()).startsWith("말씀하신 금액 안에서는");
        assertThat(a.choices().question()).isEqualTo("이 부위들로 만들 수 있는 가장 낮은 합계는 ₩630,000이에요. 무엇을 바꿔 볼까요?");
    }

    @Test
    @DisplayName("색을 정하지 않은 옷은 화면에 어느 색이 보일지 모르므로 색을 말하지 않고, 고른 색이 있으면 그 색만 말한다")
    void colorOnThePage() {
        List<Map<String, Object>> rows = List.of(two("OUTER", "MW26FWCT101", "Tailored Wool Coat", List.of("Black", "Camel")), two("TOP", "MW26FWKN101", "Rib Knit", List.of("Ivory", "Navy")));
        List<Item> picked = List.of(new Item("OUTER", "MW26FWCT101", "BK"), new Item("TOP", "MW26FWKN101", null));
        Outcome o = new Outcome("outfit_sets", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 16, 0), rows, Map.of(), Map.of(), 2, false, new OutfitTurn(state(), Map.of("S1", picked), null), null);
        for (String s : List.of("The black coat keeps the look clean.", "검은 코트가 단정해요.")) assertThat(OutfitWords.note(s, picked, "an outfit", List.of(o))).isEqualTo(s);
        for (String s : List.of("The camel coat keeps the look clean.", "The ivory knit keeps the look clean.", "The navy knit keeps the look clean.", "카멜 코트가 단정해요.", "아이보리 니트가 단정해요.")) assertThat(OutfitWords.note(s, picked, "an outfit", List.of(o))).as(s).isNull();
    }

    @Test
    @DisplayName("답 전체: 모델이 어느 칸에 거짓말을 적어도 화면으로 가는 글, 단추, 표, 상품의 까닭에 남지 않는다. 없는 묶음, 못 고른 답, 상품 정보만 읽은 답도 같다")
    void wholeAnswer() {
        OutfitTurn turn = new OutfitTurn(state(), Map.of("S1", CHOSEN), null, "an outfit for work");
        for (String lie : List.of("I added it to your bag.", "Your order is placed.", "It is 20% off today.", "All pieces are in stock.", "It flatters your body.", "The coat is waterproof.", "장바구니에 담았어요.", "지금 할인 중이에요.", "재고가 넉넉해요.", "고객님 체형에 잘 맞아요."))
            for (String set : List.of("\"S1\"", "\"S9\"", "null")) {
                String raw = "{\"text\":\"%1$s\",\"outfitSet\":%2$s,\"checkPoints\":[\"%1$s\"],\"links\":[],\"drafts\":[],\"sources\":[],\"tables\":[{\"ref\":\"r1\",\"title\":\"%1$s\",\"columns\":[\"styleNm\"],\"rows\":[0]}],\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"%1$s\"}],\"choices\":{\"question\":\"%1$s\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"%1$s\"},{\"kind\":\"TEXT\",\"value\":\"b\"}]}}".formatted(lie, set);
                AiAnswer a = AiAnswerReader.read(raw, "an outfit for work", Map.of("r1", outcome(turn, Map.of())), RULES);
                assertThat(AiAnswerReader.JSON.writeValueAsString(a)).as(lie + " " + set).doesNotContain(lie);
                assertThat(a.text()).isNotBlank();
            }
        Outcome info = new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 16, 0), List.of(ROWS.getFirst()), Map.of(), Map.of(), 1, false);
        for (String lie : List.of("I added it to your bag.", "It is 20% off today.", "The coat is waterproof."))
            assertThat(String.valueOf(AiAnswerReader.read("{\"text\":\"" + lie + "\",\"outfitSet\":null}", "is this coat good?", Map.of("r1", info), RULES))).as(lie).doesNotContain(lie);
    }

    @Test
    @DisplayName("더 보여 줄 코디가 없을 때는 앞에서 받은 코디가 남아 있어도 대신 보이지 않는다")
    void noNewSets() {
        OutfitTurn turn = new OutfitTurn(state(), Map.of("S1", CHOSEN), null, "다른 코디", null);
        AiAnswer a = AiAnswerReader.read("{\"text\":\"\",\"outfitSet\":null}", "다른 코디", Map.of("r1", outcome(turn, Map.of("problem", "NO_MORE_SETS"))), RULES);
        assertThat(turn.pickKey()).isNull();
        assertThat(a.text()).isEqualTo("이 조건으로 고를 수 있는 다른 코디가 더 없어요. 조건을 바꿔 주세요.");
        assertThat(AiAnswerReader.read("{\"text\":\"\",\"outfitSet\":null}", "다른 코디", Map.of("r1", outcome(new OutfitTurn(state(), Map.of("S1", CHOSEN), null, "다른 코디"), Map.of())), RULES).text()).startsWith("AI가 하나를 고르지 않아").contains("골랐어요");
    }

    private static final AiAnswerReader.Rules RULES = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, false, false, false);

    private static Outcome outcome(OutfitTurn turn, Map<String, Object> summary) { return new Outcome("outfit_sets", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 16, 0), ROWS, summary, Map.of(), ROWS.size(), false, turn, null); }

    private static Map<String, Object> two(String part, String no, String name, List<String> colors) { return Map.of("part", part, "styleNo", no, "styleNm", name, "price", 300_000, "colors", colors, "materials", "100% Wool", "summary", "A clean shape"); }
}
