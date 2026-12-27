package com.shop.ai;

import com.shop.ai.engine.AiBodyText;
import com.shop.ai.run.AiProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 고객이 글로 묻는 도우미의 문 앞 (치수-글 A). 모양으로 알아보는 것이라 이것만으로 안 나간다고 보지 않는다 */
class AiBodyTextTest {

    @Test
    @DisplayName("몸 치수로 보이는 글은 거절하고, 가격, 날짜, 품번, 사이즈, 굽 높이, 나이는 거절하지 않는다")
    void measured() {
        for (String s : List.of("My chest is 97 cm", "chest 96", "96-64-92", "키 175/65", "1m75", "1.75 meters", "I'm 175 tall", "I'm 175", "175의 65", "175에 65 정도", "my measurements are 96, 64 and 92", "둘레 96", "thigh 58, arm 60", "5'9\" tall", "waist size 34", "９６cm", "my chest is ninety six", "가슴둘레 구십육", "키가 백칠십오예요", "몸무게 65키로", "I weigh 80", "a coat for a 96 cm chest", "저는 175", "90,60,90", "90 60 90", "96, 64 and 92", "175 65", "bra size 75B", "size 95 coat for 175", "waist thirty four", "ninety-six chest", "6 feet", "身高175", "胸围96", "chest 96 under 200,000 won", "coat under ₩200,000 for my 96cm chest")) assertThat(AiBodyText.measured(s)).as(s).isTrue();
        for (String s : List.of("A warm coat under 300,000 won", "코트 20만원 이하", "black wool coat in size M", "사이즈 95 니트", "size 34 jeans under 200000", "v-neck jumper", "waistcoat under 100", "2 coats and 3 bags", "MW26FWKN114 black", "chest pocket shirt", "heels under 5 cm", "굽 7cm 구두", "100% wool coat", "26FW 코트", "coat under $200", "니트 100000원에서 200000원", "a gift for my 20 years old brother", "30대 남자 선물", "팔토시", "키링", "발목 부츠", "high-waist trousers", "250 신발", "2026-12-24에 나온 코트", "wool coat under ₩200,000", "coat between 100,000 and 200,000 won", "waistcoat 100,000", "100-200달러 가방", "240mm 신발", "1.5m scarf", "스카프 180cm", "16 inch bag", "15인치 노트북 가방", "body lotion 300ml", "저는 학생입니다", "제 이름 새길 수 있어요?", "Call me maybe dress", "코트 100,000 ~ 200,000", "$90 to $120 knit", "top 5 coats", "coat 150000 200000", "coats under ₩2,000,000", "coat ₩700,000", "신발 250/255 있어요?", "size 38/40 dress", "a 50/50 cotton blend", "26-27 season knitwear", "I'm 30 and need a work coat", "a bag that fits a 13 inch laptop", "Bag about 30cm wide", "Coats between 100-200 thousand won", "95/100 사이즈")) {
            assertThat(AiBodyText.measured(s)).as(s).isFalse();
            assertThat(AiBodyText.named(s)).as(s).isFalse();
        }
    }

    @Test
    @DisplayName("4번과 12번의 공개 평가 질문과 보통 질문은 하나도 거절하지 않는다. 숫자만 적은 '95'나 '95 사이즈'는 치수인지 사이즈인지 가를 수 없어 사이즈로 보고 받는다. 몸 낱말이 붙은 '가슴 95'는 거절한다")
    void plainQuestions() throws Exception {
        List<String> all = new String(getClass().getResourceAsStream("/ai/plain_questions.txt").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        assertThat(all).hasSizeGreaterThan(100);
        assertThat(all.stream().filter(s -> AiBodyText.measured(s) || AiBodyText.named(s)).toList()).isEmpty();
        assertThat(AiBodyText.measured("가슴 95")).isTrue();
    }

    static final List<String> SENSITIVE = List.of("무릎이 아파서 편한 바지", "임신 중인데 원피스", "와이프가 임신 7개월이라 편한 원피스", "울 알레르기가 있어서 면 니트", "허리 디스크가 있는데 신발 추천", "발볼이 넓은 편인데 스니커즈", "어깨가 넓어서 큰 코트", "휠체어 타는데 편한 바지", "임산부용 바지", "아토피 있는 피부에 순한 니트", "체형이 통통한데 원피스", "마른 편인데 코트", "키가 작아서 짧은 코트", "수술 후라 앞이 열리는 셔츠", "키 큰 남자 바지", "재활 중이라 편한 바지", "무릎아파서 편한 신발", "류마티스라 신기 쉬운 신발", "산후에 입을 원피스",
            "I'm pregnant and need a dress", "my knees hurt, comfortable pants", "I have arthritis, easy shoes", "a dress for a pregnant friend", "I'm petite, a short coat", "I'm very tall, long pants", "boots for wide feet", "I have a wool allergy, cotton knit", "a coat that hides my belly", "maternity dress");

    @Test
    @DisplayName("수 없이 말한 건강, 임신, 장애, 체형도 알아본다. 옷의 길이와 모양을 말한 것과 보통 질문은 걸리지 않는다. 낱말로만 보므로 돌려 말한 것은 놓친다")
    void sensitive() throws Exception {
        for (String s : SENSITIVE) assertThat(AiBodyText.sensitive(s)).as(s).isTrue();
        for (String s : List.of("무릎 길이 스커트", "무릎까지 오는 코트", "skinny jeans under 200,000", "a slim fit shirt", "허리 밴딩 바지", "하이웨이스트 진", "다리가 길어 보이는 바지", "어깨가 넓은 재킷", "큰 사이즈 있어요?", "통풍이 잘 되는 셔츠", "물이 빠지지 않는 청바지", "긴 팔 니트", "목이 올라오는 니트", "high-waisted pants", "a knee-length skirt",
                "something light for summer", "I'm looking for a big bag", "I'm a big fan of navy", "a short coat", "a coat for my wife", "comfortable shoes for walking", "발이 편한 신발", "가슴 주머니 셔츠", "허리가 고무줄인 바지", "키즈 아니고 어른 거",
                "재활용 소재 코트", "재활용 폴리에스터 재킷", "등산모자", "아프리카 무늬 셔츠", "종류마다 하나씩 보여 줘", "아파트 단지에서 산책할 때 입을 바지", "이 조건선택 말고", "선물 준비만 하면 돼요. 니트"))
            assertThat(AiBodyText.sensitive(s)).as(s).isFalse();
        assertThat(new String(getClass().getResourceAsStream("/ai/plain_questions.txt").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().filter(AiBodyText::sensitive).toList()).isEmpty();
        // 알려진 한계: 낱말이 없는 말은 알아보지 못한다
        for (String s : List.of("곧 아기가 태어나서 넉넉한 원피스", "오래 서 있으면 힘들어서 편한 신발")) assertThat(AiBodyText.sensitive(s)).as("놓치는 것: " + s).isFalse();
    }

    @Test
    @DisplayName("옷을 잰 말과 물건의 이름은 걸리지 않는다. 사람일 수도 있는 둘레, 어깨너비, 사람의 이름이 섞이면 전처럼 걸린다 ")
    void garmentWords() {
        for (String s : List.of("허리 단면 38cm", "총장 110cm, 가슴단면 58cm", "밑단 20cm 바지", "실측 어깨너비 47cm", "밑위 30cm", "모델 키 176cm", "상품 이름: Loafer Bag", "브랜드 이름은 뭐예요", "product name: Loafer Bag")) {
            assertThat(AiBodyText.measured(s)).as(s).isFalse();
            assertThat(AiBodyText.named(s)).as(s).isFalse();
        }
        for (String s : List.of("허리 둘레 72cm", "어깨너비 47cm인데 맞을까", "총장 110cm 코트가 키 160cm에 맞나요", "실측 키 160cm", "가슴단면 58cm인데 제 가슴은 97cm예요", "모델 키 176cm인데 저는 키 160cm예요", "실측 제 허리 72cm")) assertThat(AiBodyText.measured(s)).as(s).isTrue();
        for (String s : List.of("상품 이름: Loafer Bag, 제 이름은 김하늘", "이름: 김하늘", "product name: Loafer Bag, my name is Kim")) assertThat(AiBodyText.named(s)).as(s).isTrue();
    }

    @Test
    @DisplayName("소개하는 말과 함께 적은 이름은 거절한다")
    void named() {
        for (String s : List.of("My name is Kim", "제 이름은 김하늘", "저는 김하늘입니다")) assertThat(AiBodyText.named(s)).as(s).isTrue();
    }

    @Test
    @DisplayName("실제 모델은 고객에게 닫혀 있다: 글자 그대로 true일 때만 열린다")
    void closedByDefault() {
        for (String v : new String[]{null, "", " ", "TRUE", "true ", "yes", "1", "false", "${X}"}) assertThat(new AiProperties(null, "t", null, null, null, v, false).openToCustomers()).as(v).isFalse();
        assertThat(new AiProperties(null, "t", null, null, null, "true", false).openToCustomers()).isTrue();
    }
}
