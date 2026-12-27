package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 한도와 개인정보로 접수하지 않은 질문이 관제에 보이는가. 가짜 모델, 실제 DB */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiRefusalsDbTest extends AiHostileBase {

    @Autowired com.shop.ops.AiOpsService ops;

    @SuppressWarnings("unchecked")
    private Map<String, Object> refusals() { return (Map<String, Object>) ops.now().get("refusals"); }

    private BusinessException refused(AiSubject s, String key, String question) {
        return catchThrowableOfType(BusinessException.class, () -> accept(s, OPS, key, null, question));
    }

    @Test
    @DisplayName("하루 금액 한도와 개인정보로 거절한 질문은 행 없이 까닭만 관제에 남고, 응답은 전과 같다")
    void shown() {
        AiSubject root = login(1);
        int before = (int) refusals().get("total");
        String set = "UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'AI_POLICY' AND CODE_CD = 'ADMIN_DAILY_COST_LIMIT'";
        String was = jdbc.queryForObject("SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_GROUP_CD = 'AI_POLICY' AND CODE_CD = 'ADMIN_DAILY_COST_LIMIT'", String.class);
        try {
            jdbc.update(set, "0");
            BusinessException e = refused(root, "refusal-cost", "보류 주문이 있나요?");
            assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED);
            assertThat(e.properties()).as("이용자에게 까닭을 알리지 않음").isEmpty();
        } finally {
            jdbc.update(set, was);
        }
        assertThat(refused(root, "refusal-phone", "010-1234-5678 고객의 주문은?").code()).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        Map<String, Object> now = refusals();
        assertThat(now).containsEntry("total", before + 2);
        List<?> latest = (List<?>) now.get("latest");
        assertThat(((AiRefusals.One) latest.get(0)).why()).isEqualTo(AiRefusals.Why.PRIVATE_TEXT);
        assertThat(((AiRefusals.One) latest.get(1)).why()).isEqualTo(AiRefusals.Why.DAILY_COST);
        assertThat(latest.toString()).as("질문의 글이 없음").doesNotContain("1234").doesNotContain("보류");
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN")).as("실행 행을 만들지 않음").isZero();
    }
}
