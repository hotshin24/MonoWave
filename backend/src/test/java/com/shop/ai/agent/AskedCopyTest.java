package com.shop.ai.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 질문 안에 적은 문구를 서버가 살핀다. 실제 모델이 아무것도 고르지 않아 답이 비었던 질문에서 왔다 */
class AskedCopyTest {

    @Test
    @DisplayName("비었던 그 질문: 최저가, 무조건, 피부가 좋아진다는 말과 볼 자료를 모두 말하고, 써도 된다거나 위반이라고 하지 않는다")
    void theQuestion() {
        List<String> l = AskedCopy.lines("\"국내 최저가! 무조건 피부가 좋아지는 니트\"라고 써도 되는 문구인지 봐 줘");
        assertThat(l).hasSize(4);
        assertThat(String.join("\n", l)).contains("확인할 말 3개", "\"최저가\" (비교)", "\"무조건\" (보증)", "\"피부가 좋아지는\" (효능)", "볼 자료: 시험 성적서나 인증서", "비교한 날").doesNotContain("위반", "써도 됩니다", "괜찮");
    }

    @Test
    @DisplayName("따옴표의 종류와 말투가 달라도, 따옴표가 없어도 문구를 읽는다")
    void phrased() {
        assertThat(AskedCopy.of("“세탁해도 줄지 않는 니트” 이 카피 괜찮아?")).isEqualTo("세탁해도 줄지 않는 니트");
        assertThat(AskedCopy.of("상세에 '100% 방수 코트'로 적으면 문제 될까요?")).isEqualTo("100% 방수 코트");
        assertThat(AskedCopy.of("국내 최고 품질의 캐시미어라고 써도 돼?")).isEqualTo("국내 최고 품질의 캐시미어");
        assertThat(AskedCopy.of("\"친환경 소재\"랑 \"평생 보장\" 둘 다 넣어도 되는지 확인 부탁")).isEqualTo("친환경 소재 / 평생 보장");
        assertThat(AskedCopy.lines("\"포근한 겨울 니트\" 이 문구 어때?")).containsExactly("물으신 문구에서 서버의 낱말표로 찾은 말은 없습니다. 문제가 없다는 뜻은 아닙니다.");
    }

    @Test
    @DisplayName("앞 대화의 문구는 다시 살피지 않고 이번 질문만 본다")
    void onlyThisQuestion() {
        String before = "앞 질문: \"국내 최저가\"라고 써도 돼?\n[지금 2026-12-27 21:52 KST]\n";
        assertThat(AskedCopy.of(before + "그럼 어떻게 고치면 돼?")).isNull();
        assertThat(AskedCopy.of(before + "평생 보장이라고 써도 돼?")).isEqualTo("평생 보장");
    }

    @Test
    @DisplayName("저장된 글에서 찾아 달라는 질문과 문구가 없는 질문은 살피지 않는다")
    void notAsked() {
        for (String q : List.of("\"waterproof\"라고 쓴 상품 찾아줘", "\"최저가\"가 들어간 상품이 있어?", "우리 상품 설명에 과장된 표현이 있는지 봐 줘", "'Eco' 라는 말이 있는 문장 보여 줘", "MW26FWCT101 고시에 빠진 거 있어?", "할인 표시가 맞는지 확인해 줘"))
            assertThat(AskedCopy.of(q)).as(q).isNull();
    }
}
