package com.shop.ai.size;

import com.shop.ai.size.SizeQuestionService.Heard;
import com.shop.ai.size.SizeTopics.Topic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

 
class SizeSaidTest {

    private static final List<String> LABELS = List.of("XS", "S", "M", "L", "95", "100", "W27");

    private static Heard hear(String q) { return SizeQuestionService.hear(q, LABELS); }

    @ParameterizedTest
    @ValueSource(strings = {"안감이 뭐야", "이 바지 밑단 폭 알려줘", "M 사이즈 가슴 단면이랑 총장이 몇 cm야?", "이거 사이즈가 크게 나왔나요?", "모델 키가 몇이고 뭐 입었어?", "모델 키랑 몸무게 알려줘", "모델분 키 몇이에요", "사진 속 분 키가 어떻게 되나요?", "안감 있어?", "소매 길이", "총장", "기장 몇 센치?", "어깨너비 알려줘", "어깨가 좁게 나왔나요?",
            "어깨가 넓은가요?", "허리가 고무줄인가요?", "허리 밴딩이야?", "허리 단면 몇이야", "허리둘레가 어떻게 돼요?", "허벅지 통 넓어?", "가슴 품 여유 있어?", "엉덩이 덮어?", "무릎까지 와?", "발목까지 내려와요?", "이거 두꺼워?", "두껍냐", "따뜻함?", "세탁기 돌려도 됨?", "드라이 맡겨야 돼?", "물빨래 되나", "소재 뭐임",
            "원단 뭐야", "울 몇 프로야?", "울 100%인가요?", "30도 물로 빨아도 되나요?", "단추 몇 개야?", "주머니 두 개예요?", "색깔 뭐뭐 있어", "블랙 재고 있어?", "L 품절이야?", "95 사이즈 총장 알려줘", "사이즈 100 재고 있나요", "신축성 좋아?", "보풀 안 나?", "비쳐?", "구김 많이 가?", "겨울에 입어도 돼?",
            "봄에도 입을만해?", "핏 어때", "오버핏이야?", "정사이즈야?", "딱 맞게 나온 옷이야?", "코디 추천해줘", "어떤 신발이랑 어울려", "결혼식에 입고 가도 돼?", "후드 떼어지나", "지퍼 투웨이야?", "목 부분 까슬해?", "목이 많이 파였나요?", "팔 기장 긴 편이야?", "S랑 M 중에 뭐가 더 길어?", "사이즈표 보여줘", "실측 알려줘",
            "실측은 cm로 알려줘", "이 코트 안에 패딩 조끼 들어가?", "가방 메면 어깨 눌려?", "안감이 폴리에스터인가요, 아니면 큐프로인가요?", "무게가 얼마나 나가?", "냄새 안 나?", "털 빠져?", "어깨 패드 있음?", "이 옷 원산지 어디야?", "이거 여름용이야 겨울용이야", "soft?", "what's the lining", "sleeve length",
            "sleeve length in cm?", "how many cm is the chest in M?", "how tall is the model", "What's the model's height?", "model height", "how wide are the shoulders", "is the waist elastic?", "does it have shoulder pads?",
            "are there knee pleats?", "does it run big", "is it tight in the chest?", "is the back long enough to cover a blazer?", "how long is it in the back?", "what's the inseam in inches?", "fabric?", "care instructions",
            "measurements for size M", "can u wash it", "is it warm af", "does this thing itch", "100% wool?", "does it have two pockets?", "is it half lined?", "how much does it weigh?", "what is the weight of the coat?",
            "is size 27 long?", "is the neck high?", "where does it hit on the leg?", "does the waist have belt loops", "whats it made of", "are the arms roomy?", "is there room in the shoulders?", "how does M compare to L",
            "will a hoodie fit under", "is it see through", "stretchy?", "tell me about the fit", "is this more of a boxy cut", "이거 겨울 코트야 간절기 코트야", "허리 조절돼?", "허리에 고무줄 들어갔어?", "소매통 좁아?", "암홀 좁게 나왔어?", "가슴 단면 L로 알려줘",
            "총장이랑 어깨 단면 알려줘", "S 기장이 어떻게 돼", "M이랑 L 어깨 차이 몇 센치 나?", "모델 착용 사이즈 알려줘", "모델이 입은 거 무슨 사이즈야", "모델은 키가 큰 편이에요?", "깃 세울 수 있어?", "단추 다 잠그면 답답해?", "캐시미어 섞였어?", "맨살에 입어도 안 따가워?", "보관 어떻게 해", "장마철에 입기 괜찮아?",
            "비행기에서 입기 편해?", "속에 히트텍 입으면 겨울 가능?", "색 실물이랑 똑같아?", "브랜드 어디야", "이거 유니섹스야?", "세트로 파나요", "밑위 짧아?", "바지 끝 접어 입어도 이뻐?", "무릎 나와?", "앉으면 허리 배겨?", "어깨 안 불편해?", "팔 올리기 편해?", "목 답답해?", "does the neckline sit high",
            "can i roll the sleeves", "hem width of L", "is M longer than S", "does size L have longer sleeves", "is it boxy across the back?", "can i close it over a chunky knit", "whats the model wearing", "does it crease when you sit",
            "will the shoulders droop", "is the lining silk or poly", "how's the quality", "pls tell me chest width for M thx", "hi! quick q - is it warm?", "Is this ok for -10 degrees?", "is there an inner pocket big enough for a phone",
            "does it have a two-way zip", "what colour is the brown one really", "how many pockets"})
    @DisplayName("반말, 토막글, 상품의 치수와 모델을 묻는 말에서 주제를 고른다. AI로 갈 글은 정해 둔 문장뿐이다")
    void understood(String q) {
        List<Topic> t = hear(q).topics();
        assertThat(t).as(q).isNotEmpty();
        String sent = SizeTopics.sentences(t);
        assertThat(sent.isEmpty() || SizeTopics.fixed(sent)).as(q).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"어깨가 넓은데 맞아?", "어깨가 넓어서 그런데 여유 있어?", "제 어깨가 넓은가요?", "허리가 굵어요", "허리가 27인데 맞아?", "허리 27 사이즈인데 맞아?", "키가 작아", "키 작은 사람 입어도 돼?", "모델보다 키가 큰데 길까?", "모델 키가 저보다 큰데 저한테 길까요?", "모델 키랑 제 키랑 비슷해요", "나 L 입는데 맞아?",
            "95 사이즈 입어요", "뱃살 가려져?", "배가 크게 나왔어", "배가 나온 편이야", "가슴이 커서 단추가 벌어질까", "가슴둘레가 큰 편인데", "허벅지가 두꺼워", "허벅지가 두꺼운데 껴?", "팔이 길어", "팔이 짧은 편이에요", "다리가 짧아 보이나요?", "임신했는데 입어도 돼?", "임신 중 알려줘", "살쪘는데 맞나", "수술해서 부드러운 거 찾아",
            "아토피 있는데 소재 뭐야", "우리 엄마 어깨가 넓은가요?", "엄마 사이즈 알려줘", "아들 입힐 건데 총장 알려줘", "휠체어 타는데 기장 어때", "몸무게 60인데 핏 어때", "175에 70인데 M 맞아?", "사이즈 100 입는데 맞나요", "my shoulder width is big", "my waist measurement is big, ok?",
            "I have wide hips, is it tight in the hips?", "the model is tall but I am short", "is the model taller than me?", "I'm the model's height", "how big is my waist", "does it have room for my belly", "does it hide a big back?",
            "wide back", "my mom has a bad back, is it soft?", "is it tight on big arms?", "I wear size 27", "I'm size 27, ok?", "size 27 waist, ok?", "pregnant, lining?", "weight 63", "broad shoulders", "shoulders broad, room in the shoulders?",
            "petite length?", "어깨 넓음", "허리 큼", "가슴 큼", "배 나옴", "뚱뚱하면 핏 어때", "말랐는데 핏 어때", "당뇨가 있는데 양말 조이나", "키 큰데 기장 어때", "다리 긴 사람한테 짧아?", "어깨 좁은 사람이 입으면 어때", "가슴 큰 사람도 단추 잠겨?", "허벅지 튼실한데 통 어때", "허리가 아파서 그런데 조이나요",
            "허리가 아픈데 밴딩이야?", "가슴이 작은데 품 남아?", "제가 좀 큰데 핏 어때요", "나 뚱뚱한데 소재 뭐야", "키 백육십인데 총장 알려줘", "160인데 총장 알려줘", "40대인데 색상 어때", "할머니 드릴 건데 가벼워?", "my arms are long, sleeve length?", "i have a big chest, chest width?",
            "for a short person, length?", "i'm 5'3, length?", "is it good if im heavy", "im chubby whats the fit", "recovering from surgery is it soft", "어깨가 넓은 편인데요?", "가슴이 큰 편이에요?", "허리가 굵은 편이에요. 맞을까요?", "팔이 긴 편이라 소매 길이 알려줘"})
    @DisplayName("몸을 말한 글, 잰 값, 다른 사람 이야기: 옷의 말이 섞여 있어도 주제를 고르지 않는다. 몸의 말만 지우고 보내는 길은 없다")
    void body(String q) { assertThat(hear(q).topics()).as(q).isEmpty(); }

    @Test
    @DisplayName("물은 것을 맞게 고른다")
    void right() {
        assertThat(hear("모델 키가 몇이야").topics()).containsExactly(Topic.MODEL);
        assertThat(hear("how tall is the model").topics()).containsExactly(Topic.MODEL);
        assertThat(hear("안감이 뭐야").topics()).containsExactly(Topic.DETAILS);
        assertThat(hear("이 바지 밑단 폭 알려줘").topics()).containsExactly(Topic.MEASUREMENTS);
        assertThat(hear("M 사이즈 가슴 단면이랑 총장이 몇 cm야?").topics()).containsExactly(Topic.MEASUREMENTS);
        assertThat(hear("블랙 재고 있어?").topics()).containsExactly(Topic.STOCK);
        assertThat(hear("30도 물로 빨아도 되나요?").topics()).startsWith(Topic.CARE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"tell me a joke", "가격 얼마야", "배송 언제 와", "좀 커", "asdf", "반품은 어떻게 하나요?", "소매가 길어", "😊"})
    @DisplayName("옷의 무엇을 물었는지 모르면 몸 이야기나 숫자라고 하지 않고 고를 것을 준다")
    void unclear(String q) {
        Heard h = hear(q);
        assertThat(h.topics()).as(q).isEmpty();
        assertThat(h.unclear()).as(q).isTrue();
    }

    @Test
    @DisplayName("고르게 하는 물음은 모두 서버가 아는 주제다")
    void choices() {
        for (boolean korean : new boolean[]{true, false}) {
            List<String> all = SizeSaid.choices(korean, true);
            assertThat(all.stream().map(q -> hear(q).topics()).toList()).containsExactly(List.of(Topic.MEASUREMENTS), List.of(Topic.FIT), List.of(Topic.FABRIC), List.of(Topic.DETAILS), List.of(Topic.CARE), List.of(Topic.MODEL), List.of(Topic.STOCK));
            assertThat(SizeSaid.choices(korean, false)).as("실측이 없는 상품").hasSize(6).allMatch(all::contains);
        }
    }
}
