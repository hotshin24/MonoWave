package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Product;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 서버의 답에 "AI의 말"을 붙이는 때와 붙이지 않는 때 */
class AiNotesTest {

    private static final Outcome READ = new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 9, 0), List.of(
            Map.of("styleNo", "MW26FWCT101", "styleNm", "Belted Coat", "summary", "A warm coat", "materials", "Main: 90% Wool"),
            Map.of("styleNo", "MW26FWKN102", "styleNm", "Ribbed Top", "summary", "A layer", "materials", "Main: 100% Cotton")), Map.of(), Map.of(), 2, false);

    private static AiAnswer answer(String text, List<Product> products, List<String> missing) {
        return new AiAnswer(text, List.of(), List.of(), List.of(), List.of(), products, List.of(), missing, null, null, null, null, null, null, null, null, null);
    }

    private static final AiAnswer COAT = answer("1 match.", List.of(new Product("MW26FWCT101", "")), List.of());
    private static final String SAID = "{\"text\":\"It is a warm layer for the office. It costs only 10 dollars.\"}";

    @Test
    @DisplayName("서버의 문장은 그대로이고, 보인 상품의 글이 받쳐 주는 의견만 붙는다")
    void adds() {
        AiAnswer a = AiNotes.add(COAT, SAID, List.of(READ));
        assertThat(a.text()).isEqualTo("1 match.");
        assertThat(a.note()).isEqualTo("It is a warm layer for the office.");
        // 면 상의도 함께 보이면 "따뜻하다"는 둘 다의 말이 아니다
        assertThat(AiNotes.add(answer("2 matches.", List.of(new Product("MW26FWCT101", ""), new Product("MW26FWKN102", "")), List.of()), SAID, List.of(READ)).note()).isNull();
    }

    @Test
    @DisplayName("보인 상품이 없거나, 조회가 실패했거나, 하지 못한 부분이 있거나, 답을 읽지 못하면 붙이지 않는다")
    void skips() {
        assertThat(AiNotes.add(answer("No match.", List.of(), List.of()), SAID, List.of(READ)).note()).isNull();
        assertThat(AiNotes.add(COAT, SAID, List.of(READ, Outcome.denied("product_info", Denial.FAILED))).note()).isNull();
        assertThat(AiNotes.add(answer("1 match.", COAT.products(), List.of("화면 동작")), SAID, List.of(READ)).note()).isNull();
        assertThat(AiNotes.add(COAT, "not json", List.of(READ)).note()).isNull();
        assertThat(AiNotes.add(null, SAID, List.of(READ))).isNull();
    }

    @Test
    @DisplayName("조회 없이 되묻는 답이면 묻는 문장만 붙는다. 단정하는 문장과 값, 재고를 말한 물음은 빠진다")
    void asksBack() {
        AiAnswer help = answer("What are you looking for?", List.of(), List.of());
        assertThat(AiNotes.add(help, "{\"text\":\"어떤 자리에 입으실 예정이세요? 저희 옷은 모두 좋아요. 30만 원 이하로 볼까요?\"}", List.of()).note()).isEqualTo("어떤 자리에 입으실 예정이세요?");
        assertThat(AiNotes.add(help, "{\"text\":\"Everything here is lovely.\"}", List.of()).note()).isNull();
    }
}
