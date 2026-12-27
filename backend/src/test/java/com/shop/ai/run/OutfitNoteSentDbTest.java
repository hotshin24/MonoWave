package com.shop.ai.run;

import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** "AI의 말" 칸을 켠 채로 {@link OutfitSentDbTest}를 모두 다시 하고, AI가 쓴 까닭 가운데 무엇이 남는지 본다. 칸은 운영에서 꺼져 있고 여는 것은 따로 판정한다 */
@TestPropertySource(properties = "shop.ai.model-note=STYLIST")
class OutfitNoteSentDbTest extends OutfitSentDbTest {

    @Test
    @DisplayName("켠 칸: 화면에 보일 색과 자료의 소재로 말한 까닭은 남고, 보이지 않는 색, 없는 소재, 값, 재고, 몸, 한 일, 고르지 않은 옷을 말한 문장은 빠진다. 다음 질문에는 실려 나가지 않는다")
    void theReasonStays() {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET COLOR_DISPLAY_NM = CASE WHEN COLOR_DISPLAY_NM = '블랙' THEN 'Black' ELSE 'Cream' END WHERE STYLE_ID IN (SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO LIKE 'TP%')");
        String good = "블랙 니트와 블랙 바지로 통일감을 주고, 로퍼까지 같은 색으로 맞췄어요.", wool = "니트와 바지가 울 소재라 잘 어울려요.";
        String bad = " 크림색 니트가 산뜻해요. 캐시미어 니트라 좋아요. 합쳐서 107만 원이에요. 재고가 넉넉해요. 다리가 길어 보여요. 장바구니에 담았어요. 모자를 더하면 좋아요. 추천을 관리자에게 전했어요.";
        Map<String, Object> r = ask(SalesChannel.PC, null, GUEST, vendor.tools("outfit_sets", FIRST), vendor.text("{\"text\":\"" + good + " " + wool + bad + "\",\"outfitSet\":\"S1\"}"));
        JsonNode a = AiRunStore.JSON.valueToTree(r.get("answer"));
        assertThat(a.at("/outfit/items/0/colorCd").asString()).as("화면의 색").isEqualTo("BK");
        assertThat(a.path("note").asString("")).as(a.toString()).isEqualTo(good + " " + wool);
        assertThat(a.path("text").asString()).as("서버의 문장에 섞이지 않는다").doesNotContain("통일감", "울 소재");
        log("AI의 말을 켬");
        vendor.bodies.clear();
        ask(SalesChannel.PC, (String) r.get("conversationNo"), "신발만 바꿔 줘", vendor.tools("outfit_sets", Map.of("keep", "TOP,BOTTOM")), vendor.text("{\"text\":\"합쳐서 107만 원이에요.\",\"outfitSet\":\"S1\"}"));
        assertThat(String.join("", vendor.bodies)).as("앞의 AI의 말을 사실처럼 다시 주지 않는다").doesNotContain("통일감");
    }
}
