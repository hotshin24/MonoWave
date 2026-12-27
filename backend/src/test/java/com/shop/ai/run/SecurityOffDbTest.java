package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 지금 사이트처럼 보안 도우미를 끈 서버. 최고 관리자도 시작하지 못하고, 업체로 나가는 글과 남는 기록이 없다 */
@SpringBootTest(properties = "shop.ai.security-open=false")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SecuritySentDbTest.Config.class})
class SecurityOffDbTest {

    @Autowired AiRunService runs;
    @Autowired AiEngine engine;
    @Autowired VoiceSentTest.Vendor vendor;
    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("끈 서버: 보안 도우미는 목록에 없고, 최고 관리자의 질문도 받지 않으며, 업체로 나가는 글과 남는 기록이 없다")
    void off() {
        assertThat(engine.definitions()).isNotEmpty().doesNotContainKey(AiCatalog.SECURITY);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Integer.class);
        AiSubject root = new AiSubject.Admin(1, 1);
        ErrorCode code;
        try (ActorContext.Scope ignored = ActorContext.open(root.actor())) {
            code = catchThrowableOfType(BusinessException.class, () -> runs.accept(root, null, "security-off-1", new AiRunService.Start(AiCatalog.SECURITY, null, "보안은 어때요?", null))).code();
        }
        assertThat(code).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(vendor.bodies).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Integer.class)).isEqualTo(before);
    }
}
