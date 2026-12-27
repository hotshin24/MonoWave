package com.shop.ai.answer;

import com.shop.ai.outfit.OutfitState;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.outfit.OutfitState.Want;
import com.shop.ai.outfit.OutfitTurn;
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
    @DisplayName("우리말 문장은 맞댈 수 없어 모두 빼고, 못 고른 답은 까닭마다 서버의 문장이다")
    void koreanAndNone() {
        assertThat(say("장바구니에 담았어요. 따뜻하고 가벼워요.", state(), "출근할 때 입을 옷", Map.of())).isEqualTo("코디를 골랐어요: Tailored Wool Coat, Rib Knit, Wide Trousers.");
        for (String p : List.of("ASK_GENDER", "OVER_BUDGET", "NO_MORE_SETS", "NOTHING_FOR_SHOES", "")) for (boolean ko : new boolean[]{true, false}) assertThat(OutfitWords.none(p, ko)).isNotBlank();
        assertThat(OutfitWords.none("NOTHING_FOR_SHOES", false)).contains("shoes");
        OutfitTurn turn = new OutfitTurn(state(), Map.of(), null);
        assertThat(OutfitWords.note("I ordered it for you.", null, "an outfit", List.of())).isNull();
        assertThat(OutfitWords.text(null, turn, "an outfit", List.of())).contains("couldn't put an outfit together");
    }
}
