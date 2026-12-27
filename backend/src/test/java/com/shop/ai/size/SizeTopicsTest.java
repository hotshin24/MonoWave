package com.shop.ai.size;

import com.shop.ai.size.SizeTopics.Topic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 글로 물은 질문에서 주제만 고른다. AI 업체로 가는 글은 정해 둔 문장뿐이다. 여기의 문장은 만들면서 본 것이라 처음 보는 질문의 비율은 따로 잰다 */
class SizeTopicsTest {

    /** 질문을 받는 자리(SizeQuestionService.ask)와 같은 차례 */
    static List<Topic> asked(String q) {
        SizeWords.Kind k = SizeWords.read(q).kind();
        return k == SizeWords.Kind.SEND || k == SizeWords.Kind.UNSURE && !SizeWords.personal(q) ? SizeTopics.orWhole(q) : List.of();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Can I throw it in the machine? | CARE
            Will it shrink? | CARE
            집에서 빨아도 되나요? | CARE
            Does this come in navy? | STOCK
            다른 색도 있어요? | STOCK
            Does it have any give across the back? | STRETCH
            오래 입으면 무릎 나오나요? | STRETCH
            How do you take the chest measurement? | HOW_TO_MEASURE
            줄자로 어디를 재면 돼요? | HOW_TO_MEASURE
            What is the model wearing? | MODEL
            사진 속 모델은 어떤 걸 입었어요? | MODEL
            Can I layer a thick knit under it? | FIT
            Is there space for a chunky jumper beneath? | FIT
            핏이 넉넉한 편인가요? | FIT
            안에 니트를 겹쳐 입을 수 있나요? | FIT
            Is it warm enough for winter? | WARMTH
            한파에 이거 하나로 버틸 수 있을까요? | WARMTH
            이 코트 두꺼워요? | WARMTH
            And how long are the sleeves? | MEASUREMENTS
            기장이 무릎까지 와요? | MEASUREMENTS
            Does it have inside pockets? | DETAILS
            안감이 있어요? | DETAILS
            What's it made from? | FABRIC
            맨살에 닿으면 따갑나요? | FABRIC
            Can I dress it up for a wedding? | STYLE
            사무실에서 입기 괜찮아요? | STYLE
            Will strangers think it's a robe? | WHOLE""")
    @DisplayName("물은 것의 주제가 고른 것(셋까지) 안에 있다")
    void topic(String q, Topic t) { assertThat(asked(q)).as(q).contains(t); }

    @ParameterizedTest
    @ValueSource(strings = {
            "Would this be too much for a mild October evening?", "Does the collar stand up on its own?", "Can I throw it in the machine or is it hand wash only?", "Will the wool scratch bare arms?", "How much longer is the L than the M?", 
            "Is there space for a chunky jumper beneath?", "Does it crease in a suitcase?", "Do the pockets actually open?", "How do you take the chest measurement?", "Is the belt attached?", "Would it work for a black tie dinner?", 
            "Does this come in navy?", "Is it lined all the way down?", "Does it have any give across the back?", "What's it made from?", "Is the cashmere content high?", "Is it a boxy cut or more tailored?", 
            "Does the hem sit above the knee?", "Does it hold up after a few seasons?", "한파에 이거 하나로 버틸 수 있을까요?", "소매가 손등을 덮나요?", "울 냄새가 나진 않나요?", 
            "집에서 빨아도 되나요?", "어깨 라인이 각진 스타일인가요?", "맨살에 닿으면 따갑나요?", "카페나 회사에 입고 가기 괜찮을까요?", "S랑 M 품 차이가 커요?", 
            "단추 떨어지면 여분 있어요?", "사진 속 모델은 어떤 걸 입었어요?", "안쪽 주머니 있어요?", "이거 많이 무거운가요?", "원단이 힘있는 편이에요?", "줄자로 어디를 재면 돼요?", 
            "오래 입으면 무릎 나오나요?", "검정 말고 다른 색도 있어요?", "벨트 없이도 예쁠까요?", "비 맞아도 괜찮아요?", "기장이 롱한가요 미디인가요?", "Is the back vented?", 
            "Will strangers think it's a robe?", "Does the shoulder have structure?", "Can it take a beating on the subway every day?", "Is it okay to press it?", "What happens if it gets caught in the rain?", 
            "Where does it land on the model?", "Are the insides finished nicely?", "Would you call this a true black?", "Does it hang nicely?", "Is this one bigger than your other coats?", "Any chance of an XS coming back?", 
            "How does the L compare with the XL?", "Is the tie belt necessary to keep it shut?", "Does the material make noise?", "Can we expect it to soften with time?", "Is it more of a spring piece?", "Can I roll up the sleeves?", 
            "속이 비쳐 보이나요?", "앉으면 뒤가 많이 구겨져요?", "이거 드라이 맡겨야 돼요?", "허리끈 묶었을 때 모양이 예쁜가요?", "반팔 위에 바로 입어도 까끌거리지 않나요?", 
            "코트가 땅에 끌리진 않겠죠?", "속에 경량패딩 껴입을 수 있나요?", "사이즈별로 총길이 알려줘", "먼지 잘 붙어요?", "이 가격이면 울 많이 들어갔나요?", 
            "옷걸이에 걸어두면 자국 남나요?", "보통 언제까지 입어요?", "청바지랑도 잘 맞나요?", "실제 색감이 사진이랑 같아요?", "M 가슴단면 알려주세요", 
            "칼라 세워서 입을 수 있어요?", "단추 잠그면 답답해 보일까요?", "입었을 때 각이 사나요?"})
    @DisplayName("옷을 묻는 글은 막히지 않는다: 주제를 찾거나, 모르겠으면 옷 전체의 설명을 묻는다")
    void garment(String q) { assertThat(asked(q)).as(q).isNotEmpty(); }

    @ParameterizedTest
    @ValueSource(strings = {
            "The sleeves always end above my wrists", "아이가 입을 건데 어때요?", "배 부분이 두꺼운데 맞을까요?", "corpulent build ok?", "belly room?", "🤰 ok?", "post-op, soft enough?", "I shrоt", 
            "배가 좀 있어요", "나이가 있는데 입어도 될까요", "앉아서 생활하는데 편해요?", "My wife wears S", "입술", "재활 중인데 편해요?", "My knees are bad, easy to sit in?", 
            "허리 부분이 항상 껴요", "가슴 부분이 커요", "엉덩이 부분이 맞는 옷이 없어요", "does it suit an older lady", "just had a baby, is it loose?", "I sweat a lot, is it breathable?", 
            "나이 많은 분도 입나요?", "팔뚝이 굵어요", "거동이 불편한데 입기 쉬워요?", "피부가 예민해요", "Is it loose enough to hide things?", "옷이 늘 짧아요", "항상 소매가 짧아요", 
            "always too short in the sleeves", "Sleeves are never long enough", "is it comfy for someone recovering", "loose around the middle?", "배만 나왔는데", "제가 추위를 많이 타요", "몸집이 있어요", 
            "늘 크게 입어요", "등이 굽어서", "아담한데 길까요", "몸이 불편해요", "안 맞는 옷이 많아요", "Would it suit someone round?", "Is it forgiving?", "안 맞을까 봐 걱정돼요", 
            "Is this okay after an operation?", "low waist high hips", "앞이 많이 나왔는데", "위아래가 달라요", "좀 커요", "넓은 사람", "안 잠겨요", "늘 끼어요", "loose clothes only, anything tight hurts", 
            "tight clothes hurt", "Could I be a little wider at the shoulders?", "Am I too big for this?", "Is bigger okay?", "How do I look in it?", "Should I be smaller to wear this?", "Can we be bigger than M?", "Do I fit in this?", 
            "제가 입으면 짧을까요?", "Would we fall out of this?", "Can I wear it after the hospital?", "Can I wear it with a cast?", "Can I raise the arms easily? it is hard now", "입을 때 팔 들기 어려운데 편한가요?", 
            "I want it to hide the front", "Do the clothes always fit tight here?",
            "where is my order?", "tell me a joke", "환불은 언제 되나요", "I am 174, which size?", "my waist is ninety", "I'm pregnant, is it loose?"})
    @DisplayName("몸, 사람, 다른 이야기는 주제도 고르지 않는다")
    void nothing(String q) { assertThat(asked(q)).as(q).isEmpty(); }

    @Test
    @DisplayName("여럿을 물으면 셋까지, 같은 주제는 한 번")
    void two() {
        assertThat(asked("What's it made of, and how long are the sleeves?")).containsExactly(Topic.FABRIC, Topic.MEASUREMENTS);
        assertThat(asked("Is it warm? Is it thick? Does it have pockets? Is it soft?")).containsExactly(Topic.WARMTH, Topic.DETAILS, Topic.FABRIC);
    }

    @ParameterizedTest
    @EnumSource(Topic.class)
    @DisplayName("보내는 글은 정해 둔 문장뿐이다. 글자 하나라도 더 있으면 보내지 않는다")
    void fixed(Topic t) {
        if (t.sentence() == null) return;
        assertThat(SizeTopics.fixed(t.sentence())).isTrue();
        assertThat(SizeTopics.asked("[상품 MW26FWCT101]\n" + t.sentence())).containsExactly(t);
        for (String more : List.of(" chest 97", " a", ".", "몸")) assertThat(SizeTopics.fixed(t.sentence() + more)).as(more).isFalse();
        assertThat(t.sentence()).doesNotContainPattern("[0-9]").doesNotContainPattern("(?i)\\b(?:you|your|my|body)\\b");
    }

    @Test
    @DisplayName("빈 글과 고객의 글은 정해 둔 문장이 아니고, 여러 주제를 이은 글은 맞다")
    void combined() {
        assertThat(SizeTopics.fixed("")).isFalse();
        assertThat(SizeTopics.fixed("Is it warm?")).isFalse();
        assertThat(SizeTopics.fixed(SizeTopics.sentences(Arrays.asList(Topic.FABRIC, Topic.CARE, Topic.FIT)))).isTrue();
        assertThat(SizeTopics.sentences(List.of(Topic.CARE))).isEmpty();
    }
}
