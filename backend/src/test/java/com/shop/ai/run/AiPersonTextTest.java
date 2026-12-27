package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 보안 분석의 질문에서 사람을 가리키는 말을 가리는 일. 이름과 아이디는 지어낸 것이다 */
class AiPersonTextTest {

    private static final List<String> ADMINS = List.of("md.kim", "md.kim2", "admin.root", "김하늘", "김하늘샘", "박서준");

    @Test
    @DisplayName("관리자의 아이디와 이름, 접속 주소, 부르는 말이 붙은 이름은 모두 가려지고 질문의 뜻은 남는다")
    void hidden() {
        assertThat(AiPersonText.hide("md.kim2가 어제 203.0.113.77에서 로그인에 실패했나요?", ADMINS)).isEqualTo("[관리자]가 어제 [접속 주소]에서 로그인에 실패했나요?");
        assertThat(AiPersonText.hide("MD.KIM과 박서준이 받은 자료", ADMINS)).isEqualTo("[관리자]과 [관리자]이 받은 자료");
        assertThat(AiPersonText.hide("김하늘샘의 기록", ADMINS)).isEqualTo("[관리자]의 기록");
        assertThat(AiPersonText.hide("고객 이도윤 님의 결제 실패, 최가온씨 카드", ADMINS)).isEqualTo("고객 [이름]의 결제 실패, [이름] 카드");
        for (String name : List.of("나가람", "라온별", "탁새봄", "국다온", "어진솔")) assertThat(AiPersonText.hide(name + " 님의 결제", ADMINS)).as(name).isEqualTo("[이름]의 결제");
        assertThat(AiPersonText.hide("2001:db8::1 과 2001:db8:0:0:0:0:0:7 의 접속", ADMINS)).doesNotContain("2001").contains("[접속 주소]");
    }

    @Test
    @DisplayName("사람이 아닌 말, 날짜와 시각, 숫자는 그대로다")
    void kept() {
        for (String q : List.of("지난주와 그 앞 주를 견주면 로그인 실패가 늘었나요?", "[지금 2026-12-27(일) 15:30:05 KST]", "12월 1일부터 7일까지 결제 실패가 몇 건이에요?", "고객님 카드 거절은 왜 늘었죠", "담당자님께 드릴 보고서", "어르신 님 할인은요", "날씨가 추운 날의 접속", "버전 1.2.3.4567", "관리자 화면의 권한 거절", "md.kimchi 상품"))
            assertThat(AiPersonText.hide(q, ADMINS)).as(q).isEqualTo(q);
    }
}
