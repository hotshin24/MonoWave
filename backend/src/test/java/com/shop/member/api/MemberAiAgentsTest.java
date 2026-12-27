package com.shop.member.api;

import com.shop.ai.run.AiRunService;
import com.shop.ai.size.SizeQuestionService;
import com.shop.common.security.JwtService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 화면은 도우미 목록의 typed를 읽어 글 칸을 보인다. 서버의 스위치가 꺼지면 사이즈 도우미만 거짓이다 */
class MemberAiAgentsTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("사이즈 도우미의 typed는 서버의 스위치와 같고, 다른 도우미는 늘 글로 물을 수 있다")
    void typed(boolean open) {
        AiRunService runs = mock(AiRunService.class);
        when(runs.agents(any())).thenReturn(List.of(new AiRunService.Agent("PRODUCT_FINDER", "Finder", List.of("a")), new AiRunService.Agent("SIZE_HELPER", "Size Helper", List.of())));
        when(runs.testModel("PRODUCT_FINDER")).thenReturn(true);   // 하나는 테스트 모델, 하나는 실제 모델
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("1").claim(JwtService.DEVICE, 7L).build();
        var list = new MemberAiController(runs, null, null, new SizeQuestionService(null, null, null, null, open)).agents(jwt);
        assertThat(list).extracting(MemberAiController.Agent::agentCd, MemberAiController.Agent::typed, MemberAiController.Agent::fake)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("PRODUCT_FINDER", true, true), org.assertj.core.groups.Tuple.tuple("SIZE_HELPER", open, false));
    }
}
