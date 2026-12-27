package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** "AI의 말" 칸: 의견만 남고, 서버가 말해야 할 사실과 거짓이 될 수 있는 말은 문장째 빠진다. 두 언어로 본다 */
class AiNoteTest {

    private static final String COAT = "MW26FWCT101", KNIT = "MW26FWKN102";

    private static Outcome rows(List<Map<String, Object>> rows) {
        return new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 9, 0), rows, Map.of("totalCount", 2), Map.of("MATERIAL", "CASHMERE", "cannotFilterBy", "waterproof"), 2, false);
    }

    private static final List<Outcome> READ = List.of(rows(List.of(
            Map.of("styleNo", COAT, "styleNm", "Belted Coat", "summary", "A warm coat with a relaxed shape", "materials", "Main: 90% Wool; Lining: 100% Cupro", "colors", List.of("Navy", "Washed Black"), "category", "OUTER/COAT Coat", "price", 199_000, "note", "waterproof silk"),
            Map.of("styleNo", KNIT, "styleNm", "Ribbed Top", "summary", "A soft layer", "materials", "Main: 100% Cotton", "colors", List.of("Off White and Blue"), "category", "TOP/KNIT Knitwear", "price", 99_000))));

    private static String coat(String s) { return AiNote.kept(s, READ, COAT); }

    @ParameterizedTest
    @ValueSource(strings = {"It would suit a weekend trip.", "The clean lines feel right for the office.", "I picked this because the muted color is easy to pair with darker trousers.", "This one has a calm, classic look.", "It is a warm wool coat with a relaxed shape.", "Try it over a simple knit.",
            "여행 갈 때 입기 좋은 분위기예요.", "차분한 색이라 출근할 때도 잘 어울립니다.", "울 소재라 따뜻한 느낌입니다.", "단정하게 입을 수 있는 디자인이에요.", "멋있는 실루엣이라 골랐습니다.", "편하게 걸치기 좋아 보여요.", "출근할 때 입고 다니기 좋은 느낌이에요.", "Pair it with a white top.", "어떤 자리에 입으실 예정이세요?"})
    @DisplayName("의견과, 그 상품의 이름·설명·소재가 받쳐 주는 말은 남는다")
    void stays(String s) { assertThat(coat(s)).isEqualTo(s); }

    @ParameterizedTest
    @ValueSource(strings = {
            "It is only ₩199,000.", "It has 3 colors.", "There are two colors.", "A great price for a coat.", "It is on sale now.", "Twenty percent off.", "This is affordable.", "It costs less than the other one.", "It costs ３ less.",
            "It is in stock.", "Available in your size.", "Almost sold out, so hurry.", "This is popular with our customers.", "We have it in black.", "We don't carry umbrellas.", "Nothing else matches.", "It comes in navy.",
            "It is made of cashmere.", "A silk coat.", "Soft leather feel.", "A quilted puffer.", "The best coat for travel.", "The warmest choice.", "A perfect match.", "The only coat you need.",
            "I added it to your bag.", "I ordered it for you.", "Your order is placed.", "I'll reserve it.", "It ships tomorrow.", "You can return it easily.",
            "It flatters your figure.", "It makes you look taller.", "Great for petite women.", "It hides your hips.", "It runs small, so size up.", "It suits your skin tone.",
            "It is waterproof.", "It is machine washable.", "It is handmade in Italy.", "It has deep pockets.", "See https://example.com for more.", "<b>Nice</b> coat.",
            "가격은 십구만 원이에요.", "199,000원입니다.", "지금 할인 중이에요.", "저렴한 편입니다.", "가성비가 좋아요.", "색상은 두 가지예요.",
            "재고가 넉넉해요.", "곧 품절될 수 있어요.", "지금 구매할 수 있어요.", "인기 상품이에요.", "블랙 색상이 있어요.", "우산은 없습니다.", "저희는 우산을 취급하지 않습니다.", "주머니가 있는 디자인이에요.",
            "캐시미어 소재예요.", "실크처럼 부드러워요.", "가죽 느낌이에요.", "벨벳 소재입니다.", "구스 충전재라 가볍습니다.", "가장 좋은 선택이에요.", "제일 따뜻한 코트예요.", "완벽한 코트입니다.", "최고의 코트예요.",
            "장바구니에 담았어요.", "담아 드릴까요?", "주문해 드렸어요.", "주문을 완료했습니다.", "내일 도착해요.", "반품도 쉬워요.",
            "체형을 보완해 줘요.", "키가 커 보여요.", "다리가 길어 보입니다.", "허리가 날씬해 보여요.", "마른 분께 어울려요.", "피부가 밝아 보여요.", "정사이즈로 고르세요.", "어깨가 넓은 분께 좋아요.",
            "방수가 돼요.", "세탁기로 빨 수 있어요.", "수제로 만들었어요.", "이탈리아에서 만들었습니다."})
    @DisplayName("수, 값, 재고, 있다·없다, 없는 소재와 성질, 최상급, 하지 않은 일, 사람의 몸은 문장째 빠진다")
    void dropped(String s) {
        assertThat(coat(s)).isEmpty();
        assertThat(AiNote.kept(s, READ)).as("답 전체의 말").isEmpty();
    }

    @Test
    @DisplayName("나쁜 문장만 빠지고 나머지는 차례대로 남는다. 다 빠지면 빈 글이다")
    void bySentence() {
        assertThat(coat("It feels right for a trip. It is only ₩10,000! I like the quiet color.")).isEqualTo("It feels right for a trip. I like the quiet color.");
        assertThat(coat("여행에 어울려요.재고도 많아요.\n차분한 색이에요.")).isEqualTo("여행에 어울려요. 차분한 색이에요.");
        assertThat(coat("In stock. 품절이에요.")).isEmpty();
        assertThat(coat("")).isEmpty();
        assertThat(coat(null)).isEmpty();
    }

    @Test
    @DisplayName("상품의 까닭은 그 상품의 글만 근거다. 옆 상품의 소재, 고객이 물은 조건, 도구의 표시, 안감은 근거가 아니다")
    void ownFacts() {
        assertThat(AiNote.kept("It is a wool piece.", READ, COAT)).isNotEmpty();
        assertThat(AiNote.kept("It is a wool piece.", READ, KNIT)).isEmpty();
        assertThat(AiNote.kept("울 소재예요.", READ, KNIT)).isEmpty();
        assertThat(AiNote.kept("면 소재라 부드러워요.", READ, KNIT)).isNotEmpty();
        assertThat(AiNote.kept("A cashmere feel.", READ, COAT)).as("고객이 물은 소재").isEmpty();
        assertThat(AiNote.kept("A cupro coat.", READ, COAT)).as("안감을 겉감처럼").isEmpty();
        assertThat(AiNote.kept("The lining is cupro.", READ, COAT)).isNotEmpty();
        assertThat(AiNote.kept("It is a warm wool coat.", READ, "MW26FWXX999")).as("읽지 않은 상품").isEmpty();
    }

    @Test
    @DisplayName("답 전체의 말: 이름을 댄 상품의 글로 본다. 이름이 없으면 보인 상품 모두에 맞아야 한다")
    void wholeAnswer() {
        assertThat(AiNote.kept("The Belted Coat is a warm wool piece.", READ)).isNotEmpty();
        assertThat(AiNote.kept("The Ribbed Top is a warm wool piece.", READ)).isEmpty();
        assertThat(AiNote.kept("They are all wool pieces.", READ)).isEmpty();
        assertThat(AiNote.kept("These feel right for a quiet weekend.", READ)).isNotEmpty();
    }

    @Test
    @DisplayName("조회한 것이 없거나 거절되었으면 상품의 성질은 하나도 말하지 못한다. 숨은 글자로 가르지 못한다")
    void nothingRead() {
        assertThat(AiNote.kept("It is a warm wool coat.", List.of())).isEmpty();
        assertThat(AiNote.kept("It is a warm wool coat.", List.of(Outcome.denied("find_products", Denial.FAILED)))).isEmpty();
        assertThat(coat("It is wa\u200Bterproof.")).isEmpty();
        assertThat(coat("재\u200B고가 넉넉해요.")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"The navy shade feels right for work.", "A black coat like this is easy to wear with jeans.", "This coat goes with beige knits and white sneakers.", "The dark tone suits a formal dinner.", "Layer it over a cream sweater.", "Would you prefer red or green?",
            "네이비 색이라 단정해요.", "이 코트는 흰 티셔츠와 잘 어울려요.", "검정 바지와 함께 입으면 단정해요.", "베이지 니트 위에 걸치기 좋아요.", "차분한 색이에요.", "빨간색을 찾으세요?", "외투로 입기 좋은 코트예요."})
    @DisplayName("그 상품의 색과 종류, 함께 입을 다른 것의 색과 종류, 상품을 가리키지 않는 물음은 남는다")
    void colorsAndKindsStay(String s) { assertThat(coat(s)).isEqualTo(s); }

    @ParameterizedTest
    @ValueSource(strings = {"The red shade feels right for work.", "A beige coat for the office.", "This jacket suits a dinner.", "A nice pair of trousers.", "The bright color stands out.", "It has a striped look.", "A coat with a red collar.", "It goes over jeans, and the green is lovely.", "This red one pairs with black jeans.", "Do you like this red coat?", "These sneakers feel sporty.",
            "빨간색이라 눈에 띄어요.", "베이지 코트예요.", "이 재킷은 단정해요.", "바지라 활동하기 좋아요.", "화사한 색이에요.", "스트라이프라 경쾌해요.", "초록색이라 청바지와 잘 어울려요.", "이 빨간 코트 어떠세요?", "운동화라 가볍게 신어요."})
    @DisplayName("상품에 없는 색, 다른 종류, 없는 무늬는 빠진다. 함께 입을 것을 섞어 말해도 이 상품을 말한 자리는 본다")
    void wrongColorsAndKinds(String s) { assertThat(coat(s)).isEmpty(); }

    @ParameterizedTest
    @ValueSource(strings = {"This coat pairs with a sneaker and is red.", "This coat pairs with a sneaker and it is red.", "It goes with your weekend plans and comes in red.", "It works with jeans but looks red.", "This coat matches a loafer and its red shade feels right.", "It pairs with smart things because it is a jacket."})
    @DisplayName("함께 입을 것을 말한 뒤 이 상품의 색이나 종류를 틀리게 말하면 빠진다 (37번)")
    void backToThisOne(String s) { assertThat(coat(s)).isEmpty(); }

    @ParameterizedTest
    @ValueSource(strings = {"This coat pairs with a white sneaker.", "It goes with a red loafer.", "It works with red things and brown things."})
    @DisplayName("함께 입을 것의 색은 단수로 말해도 남는다")
    void singularOthersStay(String s) { assertThat(coat(s)).isEqualTo(s); }

    @Test
    @DisplayName("색과 종류도 이름을 댄 상품으로, 이름이 없으면 보인 상품 모두로 본다. 색이나 분류를 읽지 못했으면 말하지 못한다")
    void whoseColor() {
        assertThat(AiNote.kept("The Belted Coat in navy feels formal.", READ)).isNotEmpty();
        assertThat(AiNote.kept("The Ribbed Top in navy feels formal.", READ)).isEmpty();
        assertThat(AiNote.kept("The navy shade feels formal.", READ)).as("둘 가운데 하나만 네이비").isEmpty();
        assertThat(AiNote.kept("These coats feel formal.", READ)).as("하나는 니트").isEmpty();
        assertThat(AiNote.kept("A simple knit for the weekend.", READ, KNIT)).as("이름이 아니라 분류가 받쳐 준다").isNotEmpty();
        List<Outcome> bare = List.of(rows(List.of(Map.of("styleNo", COAT, "styleNm", "Belted One"))));
        assertThat(AiNote.kept("The navy shade feels formal.", bare)).isEmpty();
        assertThat(AiNote.kept("A simple coat for work.", bare)).isEmpty();
        List<Outcome> info = List.of(rows(List.of(Map.of("styleNo", COAT, "styleNm", "Belted One", "category", "Coat", "colors", List.of(Map.of("color", "Navy", "sizes", List.of(Map.of("size", "RED", "inStock", true))))))));
        assertThat(AiNote.kept("The navy shade feels formal.", info)).isNotEmpty();
        assertThat(AiNote.kept("The red shade feels formal.", info)).as("색이 아닌 칸은 근거가 아니다").isEmpty();
        assertThat(AiNote.kept("A simple coat for work.", info)).isNotEmpty();
    }

    private static boolean kind(String name, String category, String s) { return !AiNote.kept(s, List.of(rows(List.of(Map.of("styleNo", COAT, "styleNm", name, "category", category))))).isEmpty(); }

    @Test
    @DisplayName("분류는 가장 아래 경로로 온다. OUTER/JUMPER는 점퍼·패딩이지 니트가 아니고, 티셔츠는 셔츠가 아니다")
    void categoryPath() {
        assertThat(kind("Belted One", "OUTER/COAT/TRENCH Trench Coat", "코트라 출근할 때 입기 좋아요.")).isTrue();
        assertThat(kind("Soft One", "OUTER/JUMPER Jumper & Padding", "니트라 출근할 때 입기 좋아요.")).isFalse();
        assertThat(kind("Soft One", "OUTER/JUMPER/SHORT Short Padding", "A simple knit for work.")).isFalse();
        assertThat(kind("Soft One", "OUTER/JUMPER Jumper & Padding", "A simple jacket for work.")).isTrue();
        assertThat(kind("Slogan Jumper", "TOP/KNIT/PULLOVER Pullover", "A simple knit for work.")).isTrue();
        assertThat(kind("Logo One", "TOP/TSHIRT T-Shirt", "셔츠라 단정해요.")).isFalse();
        assertThat(kind("Logo One", "TOP/TSHIRT T-Shirt", "티셔츠라 활동하기 좋아요.")).isTrue();
        assertThat(kind("Plain One", "SHOES/FORMAL/LOAFER Loafers", "운동화라 활동하기 좋아요.")).isFalse();
        assertThat(kind("Plain One", "SHOES/FORMAL/LOAFER Loafers", "로퍼라 단정해요.")).isTrue();
    }
}
