package com.shop.ai.run;

import com.shop.ai.tool.AiSubject;
import com.shop.common.code.PolicyKey;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiDailyLimitExemptionTest {
    final AiMapper mapper = mock(AiMapper.class);
    AiRunService service(Map<String, String> settings) {
        var source = new MapConfigurationPropertySource(settings);
        source.put("shop.ai.application-version", "test");
        AiProperties props = new Binder(source).bind("shop.ai", AiProperties.class).get();
        var service = mock(AiRunService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ReflectionTestUtils.setField(service, "props", props);
        when(mapper.findPolicyValue(PolicyKey.AI_MEMBER_DAILY_RUN_LIMIT.group, PolicyKey.AI_MEMBER_DAILY_RUN_LIMIT.code)).thenReturn("30");
        return service;
    }
    void room(AiRunService s, AiSubject subject, Long member, Long admin) {
        ReflectionTestUtils.invokeMethod(s, "requireRoom", subject, member, admin, LocalDateTime.of(2026, 12, 27, 0, 0));
    }
    @Test void ordinaryMemberThirtyFirstIsDailyLimit() {
        var s = service(Map.of()); when(mapper.countAcceptedSince(eq(1L), isNull(), any())).thenReturn(30);
        assertThatThrownBy(() -> room(s, new AiSubject.Member(1, 1), 1L, null)).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED); assertThat(e.properties()).containsEntry("reason", "DAILY_LIMIT");
            var response = new com.shop.common.web.GlobalExceptionHandler().business(e);
            assertThat(response.getStatus()).isEqualTo(429);
            assertThat(response.getProperties()).containsEntry("code", "AI_LIMITED").containsEntry("reason", "DAILY_LIMIT");
        });
    }
    @Test void testMemberThirtyFirstSkipsOnlyDailyCount() {
        var s = service(Map.of("shop.ai.no-daily-limit-members", "1"));
        when(mapper.countAcceptedSince(eq(1L), isNull(), any())).thenReturn(30);
        assertThatCode(() -> room(s, new AiSubject.Member(1, 1), 1L, null)).doesNotThrowAnyException();
        verify(mapper).countActive(1L, null); verify(mapper, never()).countAcceptedSince(any(), any(), any());
    }
    @Test void testMemberSecondConcurrentIsBusy() {
        var s = service(Map.of("shop.ai.no-daily-limit-members", "1")); when(mapper.countActive(1L, null)).thenReturn(1);
        assertThatThrownBy(() -> room(s, new AiSubject.Member(1, 1), 1L, null)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.properties()).containsEntry("reason", "BUSY"));
        verify(mapper, never()).countAcceptedSince(any(), any(), any());
    }
    @Test void adminExemptionUsesDatabaseLoginId() {
        var s = service(Map.of("shop.ai.no-daily-limit-admins", "test-admin"));
        when(mapper.findAdminLoginId(9)).thenReturn("test-admin");
        assertThatCode(() -> room(s, new AiSubject.Admin(9, 1), null, 9L)).doesNotThrowAnyException();
        verify(mapper).findAdminLoginId(9); verify(mapper, never()).countAcceptedSince(any(), any(), any());
    }
    @Test void ordinaryAdminKeepsDailyLimit() {
        var s = service(Map.of("shop.ai.no-daily-limit-admins", "test-admin"));
        when(mapper.findAdminLoginId(9)).thenReturn("ordinary-admin");
        when(mapper.findPolicyValue(PolicyKey.AI_ADMIN_DAILY_RUN_LIMIT.group, PolicyKey.AI_ADMIN_DAILY_RUN_LIMIT.code)).thenReturn("100");
        when(mapper.countAcceptedSince(isNull(), eq(9L), any())).thenReturn(100);
        assertThatThrownBy(() -> room(s, new AiSubject.Admin(9, 1), null, 9L)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.properties()).containsEntry("reason", "DAILY_LIMIT"));
    }
    @Test void exemptAdminStillRejectsSecondActiveRun() {
        var s = service(Map.of("shop.ai.no-daily-limit-admins", "test-admin"));
        when(mapper.countActive(null, 9L)).thenReturn(1);
        assertThatThrownBy(() -> room(s, new AiSubject.Admin(9, 1), null, 9L)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.properties()).containsEntry("reason", "BUSY"));
        verify(mapper, never()).findAdminLoginId(anyLong());
    }
    @Test void defaultsHaveNoExemptions() {
        var source = new MapConfigurationPropertySource(Map.of("shop.ai.application-version", "test"));
        var props = new Binder(source).bind("shop.ai", AiProperties.class).get();
        assertThat(props.noDailyLimitMembers()).isEmpty(); assertThat(props.noDailyLimitAdmins()).isEmpty();
    }
    @Test void hiddenAgentPolicyPreservesExemptions() {
        var source = new MapConfigurationPropertySource(Map.of("shop.ai.application-version", "test",
                "shop.ai.no-daily-limit-members", "1,2", "shop.ai.no-daily-limit-admins", "dev-admin"));
        var props = new Binder(source).bind("shop.ai", AiProperties.class).get().closed(java.util.Set.of());
        assertThat(props.noDailyLimitMembers()).containsExactly(1L, 2L);
        assertThat(props.noDailyLimitAdmins()).containsExactly("dev-admin");
    }
    @Test void exemptAccountStillFacesCostLimit() {
        var s = service(Map.of("shop.ai.no-daily-limit-members", "1"));
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(s, "check", "limit", "member", new java.math.BigDecimal("1"),
                new java.math.BigDecimal("1"), new java.math.BigDecimal("1")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED));
    }
}
