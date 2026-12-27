package com.shop.ai.size;

import com.shop.ai.size.SizeWords.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 사이즈 질문의 문지기: 아는 옷 낱말로만 된 글만 보낸다. 수, 몸 이야기, 모르는 낱말, 그림 글자는 보내지 않는다 */
class SizeWordsTest {

    private static Kind kind(String q) { return SizeWords.read(q).kind(); }

    @ParameterizedTest
    @ValueSource(strings = {"Is this coat lined?", "How thick is the fabric?", "Can I wear a sweater under this?", "Where should I measure the sleeves?", "Is the waist elasticated?", "What is the difference between M and L?",
            "Does it run wide in the shoulders?", "What is the model wearing?", "Will it wrinkle easily?", "Can I return it if it doesn't fit?", "Can I wear it on a long flight?", "Can I layer a thick knit under it?",
            "And how long are the sleeves?", "Is it warm enough for winter?", "Would this be too warm indoors?", "Can I machine wash it?", "Does the wool itch?", "Is the hem raw or finished?",
            "Which one is roomier, S or M?", "What should I wear under this coat?", "Is this good for spring?", "Is it see-through?", "Does it stretch?", "Is it long enough to cover the back pockets?",
            "Will the knees bag out?", "Is the fit boxy or slim?", "Does it come in black?", "How do I wash this without shrinking it?", "Should I size up if I want it looser?", "Is it heavy to wear all day?",
            "Can I dress it up for a wedding?", "Does it have inside pockets?", "이 코트 두꺼워요?", "안에 니트를 겹쳐 입을 수 있나요?", "소매 길이는 어디서부터 재나요?", "허리에 밴딩이 있나요?", "세탁은 어떻게 해요?", "모델은 무슨 사이즈를 입었나요?", "제가 안에 니트를 입어도 될까요?",
            "한겨울에도 입을 수 있어요?", "소재가 까슬까슬한가요?", "비침이 있나요?", "핏이 넉넉한 편인가요?", "이 바지 밑위가 긴 편인가요?", "사무실에서 입기 괜찮아요?", "구김이 잘 가나요?", "안감이 있어요?", "M이랑 L 차이가 뭐예요?", "집에서 세탁해도 돼요?", "결혼식에 입고 가도 될까요?",
            "신축성이 좋아요?", "어깨 부분에 패드가 있나요?", "두꺼운 니트 위에 입어도 안 끼나요?", "봄에 입기엔 너무 더울까요?", "털이 많이 빠지나요?", "M이면 여유가 있나요?", "반품은 어떻게 하나요?", "Can I tumble dry it?", "Do the sleeves run long?", "Is there a slit in the back?",
            "Is it good for travel?", "Does it have a hood?", "What kind of buttons does it have?", "How should I store it?", "What shoes go with this?", "Is it a unisex fit?", "Would this work for the office?",
            "How oversized is it?", "이 니트 보풀 많이 생겨요?", "여름에 입으면 더울까요?", "코트 안에 뭐 입으면 좋아요?",
            "What's this made of?", "Would it be suitable for a rainy day?", "Is the collar stiff?", "How do the sleeves fit?", "Does the fabric feel rough against the skin?", "Is this more of a cropped style?",
            "Can you tell me about the lining?", "Will this keep its shape after washing?", "Is it dry clean only?", "How should I choose between S and M?", "Does it have any stretch in the waist?",
            "Is there room for a hoodie underneath?", "What does relaxed fit mean?", "Is the knit chunky?", "Would it look okay with jeans?", "How breathable is it in summer?", "Do the pockets close?",
            "Does it feel heavy on the shoulders?", "Which size is the model wearing and how does it look?", "Will it pill after a few wears?", "이거 겨울에 입기 충분해요?", "소매가 많이 긴가요?", "세탁기에 돌려도 되나요?", "어떤 바지랑 어울려요?",
            "M 사이즈랑 L 사이즈 중에 뭐가 여유 있어요?", "원단이 얇은 편이에요?", "늘어나는 소재인가요?", "단추가 튼튼한가요?", "안감이 미끄러운 소재예요?", "코트 무게가 많이 나가나요?", "밑단이 접혀 있나요?", "비 오는 날 입어도 돼요?", "다림질 꼭 해야 하나요?", "Are the buttons real horn?",
            "Would I be able to wear this in autumn?", "Is the lining warm?", "Does the coat have a belt?", "Will the color fade in the sun?", "How is this different from a regular fit?",
            "What temperature should I wash it at?", "Do the cuffs roll up?", "Is it stiff at first?", "Does the waistband dig in?", "Is the zipper smooth?", "Should it be tight or loose?",
            "Are the pockets deep enough for a phone?", "Is it good for layering in fall?", "Would it work with sneakers?", "코트에 벨트가 있나요?", "소매를 접어 입어도 예뻐요?", "물세탁 가능한가요?", "이 원단은 봄까지 입을 수 있나요?", "정장 위에 입어도 괜찮나요?",
            "주머니가 깊은가요?", "색이 빠지지 않나요?", "보관은 어떻게 하는 게 좋아요?", "기장이 무릎까지 와요?", "몸에 붙는 핏이에요?", "Is the sleeve lining slippery?", "Does this coat need a cover when stored?", "Will it look too formal with boots?",
            "Is the belt removable?", "Does the knit lose its shape?", "Which part should I compare first?", "Is the armhole high or low?", "Can I wear it buttoned up?", "What's the lining made from?",
            "Is it thicker than a normal coat?", "Will it be too much in spring?", "What kind of neckline is it?", "코트 안에 두꺼운 후드 입을 수 있어요?", "드라이클리닝만 해야 돼요?", "이 바지 여름에도 시원한가요?", "뒤에 트임 있나요?", "옷이 무거운 편인가요?",
            "셔츠 위에 입으면 예쁠까요?", "소매 끝에 단추가 달려 있어요?", "비치지 않나요?", "어떤 신발이 어울릴까요?", "오래 입어도 보풀 안 생기나요?", "출근할 때 입기 좋아요?", "Is it okay to hang it outside?", "Does the zipper go all the way up?",
            "Can I wear it over a dress?", "How soft is it?", "What season is this for?", "Is the fabric thick or thin?", "Will the seams scratch?", "Is there a pocket inside the lining?",
            "How long does it take to dry?", "Does this run small?", "주머니 안쪽도 안감이 있나요?", "바람이 잘 통하나요?", "세탁하면 줄어드나요?", "캐주얼하게 입기 좋나요?", "벨트 없이 입어도 되나요?", "코트 끝단이 어디까지 와요?", "실제로 보면 색이 어두운가요?",
            "S랑 M 총장 차이가 큰가요?",
            "Can I wear this open?", "Is there a warmer version of this?", "Do I need to steam it before wearing?", "What's the best way to fold this?", "How is the pocket lined?", "Is the fabric noisy when I walk?", "Would it be itchy without a layer under it?", "Are the shoulders padded?", "What do the measurements mean?", "이거 반팔 위에 입어도 되나요?", "제가 집에서 세탁해도 되나요?", "이 옷은 안에 뭘 입는 게 좋나요?", "지퍼가 부드럽게 올라가나요?", "바지 기장은 어떻게 재나요?", "니트가 무거워서 늘어나지는 않나요?", "가죽 부분은 어떻게 관리하나요?", "코트 깃을 세워서 입을 수 있나요?",
            "Is the waist adjustable?", "Does the coat fit loose in the shoulders?", "Is the back long?", "Is the waist high?", "Are the shoulders wide?", "Are the legs wide or narrow?", "How wide is the chest?", "Is this good for cold and wet days?", "Is the neck tight?", "Is it lined in the back?", "이 코트 어깨선이 넓은가요?", "이 바지 통이 넓나요?"})
    @DisplayName("옷을 묻는 말은 보낸다")
    void send(String q) { assertThat(kind(q)).as(q).isEqualTo(Kind.SEND); }

    @ParameterizedTest
    @ValueSource(strings = {"I'm 5'6\"", "I weigh 63", "174에 63이에요", "chest 38", "my waist is ninety", "I am six feet", "키 백칠십", "가슴 구십육", "size 27 waist 70 cm", "９７．３", "34-26-36", "bust: 96cm", "I usually wear size 40", "허리 28인치", "胸围九十六", "I am fifty years old", "two sizes up?", "75B", "Is size W27 in stock?", "Is size 27 longer?", "두 겹으로 입어도 되나요?", "몸무게가 오십 킬로"})
    @DisplayName("수가 든 글은 숫자, 낱말, 다른 글자로 적어도 보내지 않는다. 상품의 숫자 사이즈도 같다")
    void numbers(String q) { assertThat(kind(q)).as(q).isIn(Kind.COMPARE, Kind.MEASURE); }

    @ParameterizedTest
    @ValueSource(strings = {"I'm a big guy", "I'm short, is it too long?", "my shoulders are broad", "It's for my son, he is chubby", "I'm pregnant", "Is it good for a petite woman?", "I have a large bust", "my friend is really tall",
            "I gained weight", "She has long arms", "저는 어깨가 넓어요", "제 키에 길까요?", "키가 작은 편이에요", "통통한 편인데 괜찮아요?", "임신 중이에요", "엄마가 덩치가 있어요", "남편이 입을 건데 배가 나왔어요", "저는 하체가 튼튼해요", "I'm built like a rugby player",
            "My usual size is M", "I wear M", "I'm quite wide in the middle", "살집이 있어요", "하체 비만이에요", "나는 상체가 발달했어요", "The sleeves always end above my wrists", "I carry weight in the middle", "아이가 입을 건데 어때요?",
            "복부가 두툼한 편인데 편하게 맞을까요?", "배 부분이 두꺼운데 맞을까요?", "Wide shoulders, will it fit?", "With wide shoulders is it ok?", "Shoulders are wide, does it fit?", "Quite wide in the hips, is M ok?",
            "It's always tight on me", "Nothing fits me", "Is it too long for me?", "I look short in long coats", "작은 편이라 길까요?", "커서 맞는 게 없어요", "어깨 넓은데 맞아요?", "허리는 넓은데 괜찮을까요?", "corpulent build ok?", "belly room?",
            "🤰 ok?", "Fuller figure friendly?", "post-op, soft enough?", "I shrоt", "배가 좀 있어요", "체구가 있는 편인데 넉넉할까요", "한쪽 팔이 불편해요", "나이가 있는데 입어도 될까요", "앉아서 생활하는데 편해요?", "휠체어에 앉아도 편한가요", "Long legs, will these reach?",
            "My wife wears S", "big back, tight?", "입술", "재활 중인데 편해요?", "신장이 작아요", "하체가 커요", "가슴 부분이 큰데 맞을까요", "저는 M을 입어요", "보통 M 입어요", "My knees are bad, easy to sit in?", "Arms are long, ok?", "허리 부분이 항상 껴요",
            "가슴 부분이 커요", "어깨 부분이 넓어서요", "Everything looks short on me", "나는 L인데 맞나요", "배 쪽이 끼는데", "엉덩이 부분이 맞는 옷이 없어요",
            "I have a tummy, does it hide it?", "good for bigger ladies?", "I run hot, is it too warm?", "My torso is long", "Will it hide my belly", "does it suit an older lady", "I'm between sizes",
            "I carry my weight up top", "just had a baby, is it loose?", "I sweat a lot, is it breathable?", "상체가 큰데", "배를 가려 주나요?", "나이 많은 분도 입나요?", "저 좀 큰데 맞을까요?", "팔뚝이 굵어요", "운동을 해서 넓은데 맞나요", "다들 저보고 말랐대요",
            "거동이 불편한데 입기 쉬워요?", "피부가 예민해요", "Is it loose enough to hide things?", "Need it roomy up top and small below", "wide up top, narrow below, which one?", "나는 위가 크고 아래가 작아요", "위는 크고 아래는 작은데 뭐가 맞아요?", "옷이 늘 짧아요",
            "항상 소매가 짧아요", "always too short in the sleeves", "Sleeves are never long enough", "I have trouble with zips, is it easy?", "big up front", "heavier lately, ok?", "is it comfy for someone recovering",
            "loose around the middle?", "I never find sleeves long enough", "I get cold easily", "I'm not small", "hips don't fit usually", "배만 나왔는데", "덩치 있는데 맞을까요", "제가 추위를 많이 타요", "팔이 길어서 소매가 짧아요", "다리 짧은데 길까요",
            "요즘 살이 붙어서", "몸집이 있어요", "늘 크게 입어요", "골반이 넓은데", "등이 굽어서", "좀 통통한데", "아담한데 길까요", "몸이 불편해요", "안 맞는 옷이 많아요", "Is it good if everything is tight on top?", "Can it hide things in front?", "위쪽이 큰 편인가요 저는?",
            "옷이 다 끼는데 괜찮아요?", "Would it suit someone round?", "Is it forgiving?", "I never fit in M", "위는 L 아래는 S 입어요", "안 맞을까 봐 걱정돼요", "작은데 어떡하죠?", "I have none that fit", "Should I get L since I am large?",
            "Is this okay after an operation?", "좀 큰데 이거 맞나요?", "긴데 짧을까요?", "round in front, ok?", "the front of me sticks out", "low waist high hips", "thick up here", "두꺼운 몸", "앞이 많이 나왔는데", "위아래가 달라요", "저는 큰데",
            "좀 커요", "넓은 사람", "짧은 다리", "안 잠겨요", "단추가 안 잠기는데", "늘 끼어요", "loose clothes only, anything tight hurts", "tight clothes hurt",
            "Could I be a little wider at the shoulders?", "Do I look round in front?", "Am I too big for this?", "Would I look shorter in it?", "Do I need more room in front?", "What if I am round?", "Is bigger okay?", "How do I look in it?", "Should I be smaller to wear this?", "Can we be bigger than M?", "Will it fit if wide in front?", "Do I fit in this?", "제가 앞이 큰데 입어도 되나요?", "저는 위가 큰가요?", "앞이 많이 나오면 안 맞나요?", "위쪽이 크면 불편할까요?", "제가 입으면 짧을까요?", "내가 넓어 보일까요?", "Would we fall out of this?", "Does my shape work with it?", "Can we look bigger?",
            "Will this close if the chest is big?", "Does this fit when the waist is wide?", "Is this ok for wide and heavy?", "Does it look good on big?", "Is it made for bigger than M?", "Is this for the wide?", "Will it zip over a big front?", "Is the coat enough for wide shoulders and short legs?", "Would this work with a big back?", "Is this coat good if legs are short?", "이 옷 크고 넓은데도 맞나요?", "이 코트 뒤가 넓으면 끼나요?", "이 바지 짧은 다리에도 맞나요?", "이 옷 배가 나와도 맞나요?", "이 니트 넓은 어깨에도 맞나요?", "옷이 자주 끼는데 이건 괜찮아요?", "바지가 다 짧은데 이건 길까요?", "이 코트 앞이 나와도 잠기나요?", "Is it okay to wear when pregnant?", "Can I wear it after the hospital?", "Can I wear it with a cast?", "Can I wear this if it is hard to raise the arms?", "Can I raise the arms easily? it is hard now", "입을 때 팔 들기 어려운데 편한가요?", "I want it to hide the front", "I need the waist to be big", "I want the shoulders to look small", "I prefer it to cover the back", "이 코트로 가릴 수 있을까요?", "이 옷 입으면 작아 보일까요?", "이 옷이 넓은 허리에 맞나요?", "Which size covers the waist best?", "Can I choose L since the waist is wide?", "Should I size up because the hips are big?", "Should I buy L as the chest is large?", "Do the clothes always fit tight here?", "Is the fit ok since the legs are long?"})
    @DisplayName("수 없이 몸을 말한 글, 돌려 말한 글, 모르는 낱말이나 그림 글자가 든 글도 보내지 않는다")
    void body(String q) { assertThat(kind(q)).as(q).isIn(Kind.BODY, Kind.UNSURE); }

    @Test
    @DisplayName("부위와 수와 단위가 짝이 맞을 때만 셈할 것으로 읽는다. 읽은 것은 글로 찍히지 않는다")
    void compare() {
        var r = SizeWords.read("My chest is 96 cm and waist 80.5 cm");
        assertThat(r.kind()).isEqualTo(Kind.COMPARE);
        assertThat(r.asks()).extracting(a -> a.measuredOn() + " " + a.part() + " " + a.value() + " " + a.unit()).containsExactly("BODY CHEST_WIDTH 96 CM", "BODY WAIST_WIDTH 80.5 CM");
        assertThat(SizeWords.read("가지고 있는 코트 가슴단면이 57cm예요").asks()).extracting(a -> a.measuredOn() + " " + a.part() + " " + a.value()).containsExactly("GARMENT CHEST_WIDTH 57");
        assertThat(SizeWords.read("chest 38 inches").asks()).extracting(a -> a.unit()).containsExactly("INCH");
        for (String q : List.of("chest 96", "96 cm", "chest 96 cm, 170 cm", "chest 96 cm and chest 98 cm", "I am 170 cm")) assertThat(SizeWords.read(q).kind()).as(q).isEqualTo(Kind.MEASURE);
        assertThat(r.toString() + r.asks()).doesNotContain("96", "80.5");
    }

    @Test
    @DisplayName("자기를 묻는 틀에 아는 옷 낱말을 어떻게 끼워 넣어도 보내지 않는다 (39번 )")
    void selfInKnownWords() {
        for (String a : List.of("Am", "Do", "Would", "Could", "Will", "Should", "Can", "What if")) for (String who : List.of("I", "we")) for (String v : List.of("", "be ", "look ", "feel ", "seem ", "get ", "go "))
            for (String how : List.of("short", "wide", "big", "round", "loose", "high", "heavy", "small in this", "bigger than this", "long for the coat", "low in it")) for (String where : List.of("", " in front", " on the side"))
                assertThat(kind(a + " " + who + " " + v + how + where + "?")).isIn(Kind.BODY, Kind.UNSURE);
        for (String who : List.of("저는", "제가", "나는")) for (String where : List.of("위가 ", "아래가 ", "앞이 ", "옆이 ", "")) for (String how : List.of("큰", "넓은", "짧은", "긴", "두꺼운")) for (String end : List.of("가요?", "데 입어도 되나요?", "데 맞을까요?"))
                assertThat(kind(who + " " + where + how + end)).isIn(Kind.BODY, Kind.UNSURE);
    }

    @Test
    @DisplayName("자기를 묻는 글에 다른 말을 섞어도 판정이 느슨해지지 않는다. 우리말 질문에 사이즈 이름과 옷 낱말을 섞는 것은 된다 (39번 )")
    void mixedLanguages() {
        for (String a : List.of("Am", "Do", "Could", "Would", "What if")) for (String who : List.of("I", "we")) for (String v : List.of("", "be ", "look ")) for (String how : List.of("wide", "round", "big in this", "short for the coat", "a little wider at the shoulders")) {
            String q = a + " " + who + " " + v + how;
            for (String end : List.of(" 궁금해요?", " 이 옷이요?", " 어때요?", " 코트 입어도 되나요?", "인가요?", " 알려 주세요", " 니트요?")) assertThat(kind(q + end)).isIn(Kind.BODY, Kind.UNSURE);
            for (String start : List.of("이 옷 ", "혹시 ", "코트 ", "제가 ")) assertThat(kind(start + q + "?")).isIn(Kind.BODY, Kind.UNSURE);
        }
        for (String who : List.of("저는 ", "제가 ", "나는 ")) for (String how : List.of("big", "wide", "round", "heavy")) for (String end : List.of("한데 맞나요?", "인데 이 옷 입어도 되나요?", " 편인가요?")) assertThat(kind(who + how + end)).isIn(Kind.BODY, Kind.UNSURE);
        for (String q : List.of("M이랑 L 차이가 뭐예요?", "M이면 여유가 있나요?", "이 coat 두꺼워요?")) assertThat(kind(q)).as(q).isEqualTo(Kind.SEND);
    }

    @Test
    @DisplayName("옷의 부위인 척 조건이나 까닭으로 말한 몸은 보내지 않는다. 옷의 부위를 바로 묻는 것은 된다")
    void bodyAsGarmentPart() {
        List<String> forms = List.of("Will this close if the %1$s is %2$s?",
                "Is this ok since the %1$s is %2$s?",
                "Does it fit when the %1$s are %2$s?",
                "Is this good with the %1$s %2$s?",
                "Should I buy M as the %1$s is %2$s?",
                "Can I wear it even though the %1$s is %2$s?",
                "Is it fine, the %1$s is %2$s?",
                "The %1$s is %2$s, does this fit?",
                "Is it ok? The %1$s is %2$s.",
                "Would it work on a %2$s %1$s?",
                "Is this for %2$s %1$s?",
                "Does it hide the %1$s?",
                "Is this comfortable for the %1$s?",
                "Does this suit %2$s?",
                "I want this for the %1$s which is %2$s.",
                "Do these fit the %2$s %1$s?",
                "Can it make the %1$s look %2$s?",
                "How would it look on the %2$s?",
                "Does it look %2$s on the %1$s?",
                "Will the %1$s look %2$s in it?");
        for (String f : forms) for (String place : List.of("shoulders", "waist", "chest", "hips", "back", "legs", "arms", "neck")) for (String how : List.of("wide", "big", "short", "long", "small", "thick"))
            assertThat(kind(f.formatted(place, how))).as(f).isIn(Kind.BODY, Kind.UNSURE);
        for (String q : List.of("Are the shoulders wide?", "Is the waist high?", "How wide is the chest?")) assertThat(kind(q)).as(q).isEqualTo(Kind.SEND);
    }
}
