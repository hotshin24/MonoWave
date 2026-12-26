package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.assertThat;

/** CTE로만 만든 자료: 원본 알림과 템플릿에 쓰지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class DashboardTemplateReadDbTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void versionsDoNotMultiplySendsAndPeriodIsHalfOpen() throws Exception {
        String fixture = """
            WITH SYS_NOTIFICATION_TEMPLATE AS (
                SELECT 'A' NOTIFICATION_TYPE_CD, 'SMS' NOTIFICATION_CHANNEL_CD, 1 TEMPLATE_VER,
                    CAST('2026-12-01' AS DATETIME) USE_START_AT, CAST('2026-12-27 12:00:00' AS DATETIME) USE_END_AT,
                    'APPROVED' TEMPLATE_APPROVAL_STATUS_CD
                UNION ALL SELECT 'A', 'SMS', 2, '2026-12-27 12:00:00', NULL, 'IN_REVIEW'
                UNION ALL SELECT 'A', 'EMAIL', 1, '2026-12-01', NULL, 'APPROVED'
                UNION ALL SELECT 'B', 'SMS', 1, '2026-12-01', NULL, 'IN_REVIEW'
            ), SYS_NOTIFICATION_SEND AS (
                SELECT 'A' NOTIFICATION_TYPE_CD, 'SMS' NOTIFICATION_CHANNEL_CD,
                    CAST('2026-12-27 00:00:00' AS DATETIME) CREATED_AT, 'ACCEPTED' NOTIFICATION_SEND_STATUS_CD
                UNION ALL SELECT 'A', 'SMS', '2026-12-27 23:59:59', 'DELIVERED'
                UNION ALL SELECT 'A', 'SMS', '2026-12-27 12:00:00', 'FAILED'
                UNION ALL SELECT 'A', 'SMS', '2026-12-27 12:00:00', 'PENDING'
                UNION ALL SELECT 'A', 'SMS', '2026-12-28 00:00:00', 'FAILED'
                UNION ALL SELECT 'A', 'SMS', '2026-12-26 23:59:59', 'ACCEPTED'
                UNION ALL SELECT 'A', 'EMAIL', '2026-12-27 10:00:00', 'FAILED'
                UNION ALL SELECT 'C', 'SMS', '2026-12-27 10:00:00', 'ACCEPTED'
            )
            """;
        var rows = jdbc.queryForList(fixture + DashboardTemplateReadTest.sql(),
                "2026-12-27 12:00:00", "2026-12-27 12:00:00", "2026-12-27 00:00:00", "2026-12-28 00:00:00");
        assertThat(rows).hasSize(3);
        var sms = rows.stream().filter(r -> "A".equals(r.get("typeCd")) && "SMS".equals(r.get("channelCd"))).findFirst().orElseThrow();
        assertThat(((Number)sms.get("currentVersionNo")).longValue()).isEqualTo(2);
        assertThat(((Number)sms.get("inReviewCnt")).longValue()).isEqualTo(1);
        assertThat(((Number)sms.get("todaySentCnt")).longValue()).isEqualTo(2);
        assertThat(((Number)sms.get("todayFailedCnt")).longValue()).isEqualTo(1);
        var empty = rows.stream().filter(r -> "B".equals(r.get("typeCd"))).findFirst().orElseThrow();
        assertThat(((Number)empty.get("todaySentCnt")).longValue()).isZero();
        assertThat(((Number)empty.get("todayFailedCnt")).longValue()).isZero();
        var email = rows.stream().filter(r -> "EMAIL".equals(r.get("channelCd"))).findFirst().orElseThrow();
        assertThat(((Number)email.get("todaySentCnt")).longValue()).isZero();
        assertThat(((Number)email.get("todayFailedCnt")).longValue()).isEqualTo(1);
    }
}
