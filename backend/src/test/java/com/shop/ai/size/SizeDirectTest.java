package com.shop.ai.size;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 글로 물은 것에 서버가 먼저 하는 답. 여기의 문장은 만들면서 본 것이라 처음 보는 질문에 맞는지는 따로 잰다 */
class SizeDirectTest {

    /** 데모 코트 MW26FWCT101과 같은 모양 */
    static final Map<String, Object> COAT = Map.of("styleNo", "MW26FWCT101", "fit", "Regular", "materials", "90% Wool, 10% Cashmere", "measurements", cm(),
            "modelInfo", List.of(Map.of("color", "Black", "heightCm", 175, "size", "M")),
            "colors", List.of(Map.of("color", "Black", "sizes", List.of(Map.of("size", "S", "inStock", true), Map.of("size", "M", "inStock", false))), Map.of("color", "Camel", "sizes", List.of(Map.of("size", "M", "inStock", false)))));
    static final List<String> PAGE = List.of("Classic cut with room to layer", "A wrap front closed with horn buttons.", "The wool traps warmth without bulk.", "Take your usual size for this collar.", "Wool may pill slightly with wear.");

    static List<Map<String, Object>> cm() {
        List<Map<String, Object>> all = new ArrayList<>();
        String[] sizes = {"L", "M", "S", "XL", "XS"};
        int[][] v = {{61, 49, 65, 82}, {58, 47, 63, 80}, {55, 45, 62, 78}, {64, 51, 66, 84}, {52, 43, 60, 76}};
        String[] parts = {"CHEST_WIDTH", "SHOULDER_WIDTH", "SLEEVE_LENGTH", "TOTAL_LENGTH"};
        for (int i = 0; i < 5; i++) for (int j = 0; j < 4; j++) all.add(Map.of("size", sizes[i], "part", parts[j], "partNm", parts[j], "cm", v[i][j]));
        return all;
    }

    private static String say(String q) { return String.join("\n", SizeDirect.lines(q, COAT, PAGE, q.matches(".*[가-힣].*"))); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Can I wear a thick knit under it? | Chest width 52 cm (XS) to 64 cm (XL); Shoulder width 43 cm (XS) to 51 cm (XL)
            Is there space for a chunky jumper beneath? | Classic cut with room to layer
            두꺼운 니트를 안에 입을 수 있나요? | 가슴 단면 52 cm (XS) ~ 64 cm (XL)
            How do the sleeves run in M? | Sleeve length 63 cm (M)
            M이랑 L 총장 차이가 커요? | 총장 80 cm (M), 82 cm (L)
            Do the buttons feel solid? | horn buttons
            Does it have pockets? | Pockets: not mentioned in the product details.
            안주머니 있어요? | 주머니에 대한 설명은 상품 자료에 없어요.
            Will it be warm in January? | traps warmth without bulk
            한파에 버틸 수 있을까요? | 소재: 90% Wool, 10% Cashmere
            Does it have any give? | No stretch fibre is listed.
            What is she wearing in the photo? | 175 cm, wearing M (Black)
            Does it come in navy? | Black: S; Camel: sold out
            보풀 잘 생기나요? | Wool may pill slightly with wear.""")
    @DisplayName("물은 낱말에 이어지는 상품 자료를 고른다")
    void picks(String q, String expected) { assertThat(say(q)).as(q).contains(expected); }

    @Test
    @DisplayName("상품 화면의 글이라도 사이즈를 고르라는 문장은 옮기지 않고, 고객의 글을 되적지 않는다")
    void noAdvice() {
        assertThat(say("What is the collar like?")).isEqualTo("Collar and neckline: not mentioned in the product details.");
        assertThat(say("Can I wear my zanzibar jumper under it?")).doesNotContain("zanzibar", "jumper");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"The collar suits a medium build.", "For a close collar, go down one size.", "Collar runs small, so opt for L.", "You will love this collar.", "Best worn with the collar up in M.", "We suggest buttoning the collar.", "The collar fits everyone.", "Try the larger collar.", "A collar ideal for tall wearers.", "The collar is decorative; select medium."})
    @DisplayName("상품 화면의 글에서 읽는 사람에게 하는 말은 옮기지 않는다 (39번 )")
    void toReader(String said) {
        assertThat(SizeDirect.lines("What is the collar like?", COAT, List.of(said), false)).containsExactly("Collar and neckline: not mentioned in the product details.");
        assertThat(SizeDirect.lines("What is the collar like?", COAT, List.of(said, "A soft notched collar."), false)).containsExactly("Product page: “A soft notched collar.”");
    }

    @Test
    @DisplayName("소매 길이를 물으면 총장은 말하지 않는다")
    void sleevesOnly() {
        assertThat(say("How long are the sleeves?")).isEqualTo("Laid flat: Sleeve length 60 cm (XS) to 66 cm (XL).");
        assertThat(SizeDirect.lines("M 가슴 단면이랑 총장 알려줘", COAT, PAGE, true)).as("단면은 면이 아니다").noneMatch(x -> x.startsWith("소재"));
        assertThat(say("How long is it?")).isEqualTo("Laid flat: Total length 76 cm (XS) to 84 cm (XL).");
    }

    @Test
    @DisplayName("벨트를 물으면 벨트만 말한다: 여미는 모양이나 허리로 대신하지 않는다 ")
    void belt() {
        assertThat(say("Is there a belt?")).isEqualTo("Belt: not mentioned in the product details.");
        assertThat(say("허리끈이 있나요?")).isEqualTo("벨트에 대한 설명은 상품 자료에 없어요.");
        assertThat(say("허리가 조절되나요?")).isEqualTo("허리에 대한 설명은 상품 자료에 없어요.");
    }

    @Test
    @DisplayName("많아도 네 줄이고, 모르는 말에는 아무것도 하지 않는다")
    void few() {
        assertThat(SizeDirect.lines("buttons pockets lining hood collar belt sleeves shoulders?", COAT, PAGE, false)).hasSizeLessThanOrEqualTo(4);
        assertThat(SizeDirect.lines("Is it any good?", COAT, PAGE, false)).isEmpty();
        assertThat(SizeDirect.lines("How long is it?", Map.of(), List.of(), false)).isEmpty();
    }

    @Test
    @DisplayName("상품 화면의 글: 다른 핏의 안내는 빼고 문장으로 나눈다")
    void story() {
        assertThat(SizeDirect.story("{\"keyPoints\":[{\"text\":\"Room to layer\"}],\"intro\":{\"body\":\"One. Two!\"},\"fitGuide\":{\"options\":[{\"note\":\"Close to the body\"}]},\"notices\":[\"May pill.\"]}")).containsExactly("Room to layer", "One.", "Two!", "May pill.");
        assertThat(SizeDirect.story(null)).isEmpty();
    }
}
