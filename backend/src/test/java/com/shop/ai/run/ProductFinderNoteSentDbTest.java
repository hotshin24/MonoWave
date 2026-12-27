package com.shop.ai.run;

import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

 
@TestPropertySource(properties = "shop.ai.model-note=PRODUCT_FINDER")
class ProductFinderNoteSentDbTest extends ProductFinderSentDbTest {

    private static final String GOOD = "출근할 때 입기 좋은 단정한 코트예요.";

    @Test
    @DisplayName("켠 칸: 의견만 남고 값, 재고, 개수, 틀린 색과 종류와 소재, 장담, 하지 않은 일, 몸 이야기는 빠진다. 글과 카드의 값은 서버의 것이고, 이 칸의 글은 다음 질문에 실려 나가지 않는다")
    @SuppressWarnings("unchecked")
    void onlyTheOpinionStays() {
        String bad = " 네이비라서 골랐어요. 포근한 니트예요. 가격은 10만 원이에요. 지금 할인 중이에요. 재고가 넉넉해요. 색상은 두 가지예요. 캐시미어 소재예요. 가장 좋은 선택이에요. 장바구니에 담았어요. 체형을 보완해 줘요. 방수가 돼요.";
        Map<String, Object> r = ask(SalesChannel.PC, null, "출근할 때 입을 코트 골라 줘", vendor.tools("find_products", Map.of("categories", "OUTER/COAT")), vendor.text("{\"text\":\"" + GOOD + bad + "\",\"products\":[{\"styleNo\":\"" + COAT + "\",\"why\":\"\"}]}"));
        Map<String, Object> a = (Map<String, Object>) r.get("answer");
        assertThat(a.get("note")).isEqualTo(GOOD);
        assertThat(a.get("text").toString()).as("서버의 문장").doesNotContain("출근할 때 입기", "10만", "넉넉", "담았");
        List<Map<String, Object>> cards = (List<Map<String, Object>>) a.get("products");
        assertThat(cards).hasSize(1);
        assertThat(new BigDecimal(cards.getFirst().get("salePriceAmt").toString())).isEqualByComparingTo(jdbc.queryForObject("SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE WHERE STYLE_NO=?", BigDecimal.class, COAT));

        vendor.bodies.clear();
        Map<String, Object> next = ask(SalesChannel.PC, (String) r.get("conversationNo"), "검은색은?", vendor.tools("find_products", Map.of("colors", "BLACK")), vendor.text("{\"text\":\"10만 원이에요. 품절이에요.\"}"));
        assertThat(String.join("", vendor.bodies)).as("앞의 AI의 말을 사실처럼 다시 주지 않는다").doesNotContain("출근할 때 입기");
        assertThat(((Map<String, Object>) next.get("answer")).get("note")).as("남을 문장이 없으면 칸도 없다").isNull();
    }
}
