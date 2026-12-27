package com.shop.ai.answer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("어긋난 문장만 빼기: 나머지는 보이고, 뺀 말에 기대어 뜻이 바뀌는 문장은 함께 뺀다")
class SentencesTest {

    private static final Predicate<String> OK = s -> !s.contains("999");

    private static String keep(String s) { return Sentences.keep(s, OK).text(); }

    @Test
    @DisplayName("이어지지 않은 문장과 줄은 남고, 뺀 수를 알린다")
    void others() {
        Sentences.Kept k = Sentences.keep("오늘 주문은 12건입니다. 매출은 999원입니다. 출고를 기다리는 요청은 3건입니다.\n- 코트는 2장 남았습니다.\n- 니트는 999장 남았습니다.", OK);
        assertThat(k.text()).isEqualTo("오늘 주문은 12건입니다. 출고를 기다리는 요청은 3건입니다.\n- 코트는 2장 남았습니다.");
        assertThat(k.notice()).isEqualTo("확인하지 못한 문장 2개를 뺐습니다.");
        assertThat(Sentences.keep("매출은 999원입니다. 주문은 12건입니다.", OK).notice()).isEqualTo("확인하지 못한 문장 하나를 뺐습니다.");
    }

    @Test
    @DisplayName("앞 문장을 가리키는 문장은 이어서 뺀다. 다음 줄이어도 같다")
    void leaning() {
        assertThat(keep("매출은 999원입니다. 이는 지난주보다 많습니다. 그래서 문제가 없습니다. 주문은 12건입니다.")).isEqualTo("주문은 12건입니다.");
        assertThat(keep("주문은 12건입니다.\n매출은 999원입니다.\n따라서 할인을 끝내도 됩니다.")).isEqualTo("주문은 12건입니다.");
        assertThat(keep("주문은 12건입니다. 그중 3건이 급합니다.")).isEqualTo("주문은 12건입니다. 그중 3건이 급합니다.");
    }

    @Test
    @DisplayName("앞의 말을 제한하던 문장이 빠지면 결론만 남기지 않는다")
    void limits() {
        assertThat(keep("재고는 넉넉합니다. 다만 999장은 불량입니다.\n주문은 12건입니다.")).isEqualTo("주문은 12건입니다.");
        assertThat(keep("주문은 12건입니다.\n\n재고는 넉넉합니다.\n하지만 999장은 불량입니다.")).isEqualTo("주문은 12건입니다.");
    }

    @Test
    @DisplayName("조건을 단 문장이 빠지면 그 문단의 뒷말도 뺀다")
    void premise() {
        assertThat(keep("999장을 더 만든 경우입니다. 이익이 늘어납니다. 재고도 남습니다.\n주문은 12건입니다.")).isEqualTo("주문은 12건입니다.");
    }

    @Test
    @DisplayName("번호는 그 줄의 글과 함께 남거나 빠지고, 뒤가 모두 빠진 머리말은 남지 않는다. 소수점에서 나누지 않는다")
    void lists() {
        assertThat(keep("1. 코트는 2장입니다.\n2. 니트는 999장입니다.")).isEqualTo("1. 코트는 2장입니다.");
        assertThat(keep("주문은 12건입니다.\n급한 것은 다음과 같습니다:\n- 999건")).isEqualTo("주문은 12건입니다.");
        assertThat(keep("비율은 1.5%입니다. 매출은 999원입니다.")).isEqualTo("비율은 1.5%입니다.");
        assertThat(keep("매출은 999원입니다.")).isEmpty();
    }
}
