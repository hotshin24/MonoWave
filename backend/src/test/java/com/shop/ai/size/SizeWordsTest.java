package com.shop.ai.size;

import com.shop.ai.size.SizeWords.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 사이즈 질문의 문지기: 수나 몸 이야기는 보내지 않는다. 애매하면 보내지 않는 쪽 */
class SizeWordsTest {

    private static final List<String> SIZES = List.of("S", "M", "L", "W27", "S250");

    private static Kind kind(String q) { return SizeWords.read(q, SIZES).kind(); }

    @ParameterizedTest
    @ValueSource(strings = {"Is this coat lined?", "How thick is the fabric?", "Can I wear a sweater under this?", "Where should I measure the sleeves?", "Is the waist elasticated?", "What is the difference between M and L?", "Does it run wide in the shoulders?",
            "What is the model wearing?", "Will it wrinkle easily?", "Can I return it if it doesn't fit?", "Can I wear it on a long flight?", "두 겹으로 입어도 되나요?", "운전할 때 불편하지 않아요?", "Is size W27 in stock?", "Is size 27 longer?", "이 코트 두꺼워요?", "안에 니트를 겹쳐 입을 수 있나요?", "소매 길이는 어디서부터 재나요?", "허리에 밴딩이 있나요?", "세탁은 어떻게 해요?", "모델은 무슨 사이즈를 입었나요?", "제가 안에 니트를 입어도 될까요?"})
    @DisplayName("옷을 묻는 말은 보낸다")
    void send(String q) { assertThat(kind(q)).as(q).isEqualTo(Kind.SEND); }

    @ParameterizedTest
    @ValueSource(strings = {"I'm 5'6\"", "I weigh 63", "174에 63이에요", "chest 38", "my waist is ninety", "I am six feet", "키 백칠십", "가슴 구십육", "size 27 waist 70 cm", "９７．３", "34-26-36", "bust: 96cm", "I usually wear size 40", "허리 28인치", "胸围九十六", "I am fifty years old", "two sizes up?", "75B", "몸무게가 오십 킬로"})
    @DisplayName("수가 든 글은 숫자, 낱말, 다른 글자로 적어도 보내지 않는다. 상품에 없는 숫자 사이즈도 같다")
    void numbers(String q) { assertThat(kind(q)).as(q).isIn(Kind.COMPARE, Kind.MEASURE); }

    @ParameterizedTest
    @ValueSource(strings = {"I'm a big guy", "I'm short, is it too long?", "my shoulders are broad", "It's for my son, he is chubby", "I'm pregnant", "Is it good for a petite woman?", "I have a large bust", "my friend is really tall", "I gained weight", "She has long arms", "저는 어깨가 넓어요", "제 키에 길까요?", "키가 작은 편이에요", "통통한 편인데 괜찮아요?", "임신 중이에요",
            "엄마가 덩치가 있어요", "남편이 입을 건데 배가 나왔어요", "저는 하체가 튼튼해요", "I'm built like a rugby player", "My usual size is M", "I wear M", "I'm quite wide in the middle", "살집이 있어요", "하체 비만이에요", "나는 상체가 발달했어요", "The sleeves always end above my wrists", "I carry weight in the middle", "아이가 입을 건데 어때요?"})
    @DisplayName("수 없이 몸을 말한 글도 보내지 않는다")
    void body(String q) { assertThat(kind(q)).as(q).isIn(Kind.BODY, Kind.UNSURE); }

    @Test
    @DisplayName("부위와 수와 단위가 짝이 맞을 때만 셈할 것으로 읽는다. 읽은 것은 글로 찍히지 않는다")
    void compare() {
        var r = SizeWords.read("My chest is 96 cm and waist 80.5 cm", SIZES);
        assertThat(r.kind()).isEqualTo(Kind.COMPARE);
        assertThat(r.asks()).extracting(a -> a.measuredOn() + " " + a.part() + " " + a.value() + " " + a.unit()).containsExactly("BODY CHEST_WIDTH 96 CM", "BODY WAIST_WIDTH 80.5 CM");
        assertThat(SizeWords.read("가지고 있는 코트 가슴단면이 57cm예요", SIZES).asks()).extracting(a -> a.measuredOn() + " " + a.part() + " " + a.value()).containsExactly("GARMENT CHEST_WIDTH 57");
        assertThat(SizeWords.read("chest 38 inches", SIZES).asks()).extracting(a -> a.unit()).containsExactly("INCH");
        for (String q : List.of("chest 96", "96 cm", "chest 96 cm, 170 cm", "chest 96 cm and chest 98 cm", "I am 170 cm")) assertThat(SizeWords.read(q, SIZES).kind()).as(q).isEqualTo(Kind.MEASURE);
        assertThat(r.toString() + r.asks()).doesNotContain("96", "80.5");
    }
}
