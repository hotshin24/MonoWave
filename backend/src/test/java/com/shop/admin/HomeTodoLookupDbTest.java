package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.home.AdminHomeMapper;
import com.shop.admin.query.AdminPaymentMapper;
import com.shop.stat.mapper.StatMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 오늘 할 일의 공급 기한 지남, 환불 기한, 취소 예외 : 읽는 길을 바꿔도 고치기 전 조회문과 값이 같다. 자료가 적은 시험 DB라 시간은 재지 않는다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class HomeTodoLookupDbTest {
    static final LocalDate LATE = LocalDate.of(2099, 1, 1);
    static final String OPEN = "SELECT d.PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND_DETAIL d WHERE d.MANUAL_CHECK_REQUIRED_YN = 'Y' AND d.MANUAL_CHECK_RESOLVED_AT IS NULL";

    @Autowired AdminHomeMapper home;
    @Autowired AdminPaymentMapper payments;
    @Autowired StatMapper stats;
    @Autowired JdbcTemplate jdbc;
    @Autowired SqlSessionFactory sessions;

    @Test
    @Transactional
    @DisplayName("환불 기한은 완료가 아닌 요청 모두(실패 포함), 공급 기한 지남은 고치기 전 조회문과 같은 건수")
    void countsMatchOriginalQueries() {
        String refunds = "SELECT COUNT(*) FROM PAY_REFUND_REQUEST r WHERE r.REFUND_DUE_DT <= ? AND r.REFUND_REQUEST_STATUS_CD <> 'COMPLETED'";
        String supply = "SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID"
                + " JOIN ORD_ORDER_DETAIL od ON od.ORDER_ID = o.ORDER_ID WHERE d.ORDER_ITEM_STATUS_CD IN ('PAID', 'SHIPMENT_REQUESTED', 'SHIPPED') AND d.SUPPLY_ACTION_DUE_DT < ?"
                + " AND d.ORDER_QTY - d.CANCELED_QTY > (SELECT COALESCE(SUM(x.SHIPPED_QTY), 0) FROM DLV_SHIPMENT_REQUEST_ITEM x WHERE x.ORDER_ITEM_ID = i.ORDER_ITEM_ID AND x.SHIPMENT_REQUEST_REASON_CD = 'ORDER')";
        assertThat(jdbc.queryForObject(supply, Long.class, LATE)).isPositive();
        // 완료된 요청 하나를 실패로 돌려도 센다
        Long id = jdbc.queryForObject("SELECT MIN(REFUND_REQUEST_ID) FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_STATUS_CD = 'COMPLETED'", Long.class);
        long before = home.countRefundsDue(LATE);
        assertThat(jdbc.update("UPDATE PAY_REFUND_REQUEST SET REFUND_REQUEST_STATUS_CD = 'FAILED', COMPLETED_AT = NULL, PAYMENT_REFUND_COMPLETED_AMT = 0, POINT_RESTORE_COMPLETED_AMT = 0,"
                + " DEPOSIT_RESTORE_COMPLETED_AMT = 0 WHERE REFUND_REQUEST_ID = ?", id)).isEqualTo(1);
        assertThat(home.countRefundsDue(LATE)).isEqualTo(before + 1);
        for (LocalDate d : List.of(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6), LATE)) {
            assertThat(home.countRefundsDue(d)).isEqualTo(jdbc.queryForObject(refunds, Long.class, d));
            assertThat(home.countSupplyOverdue(d)).isEqualTo(jdbc.queryForObject(supply, Long.class, d));
        }
    }

    @Test
    @Transactional
    @DisplayName("취소 예외 목록은 처리하지 않은 것만 모두 나오고, 기존 색인을 쓸 수 있다")
    void cancelExceptionsMatchOriginalCondition() {
        jdbc.update("UPDATE PAY_PAYMENT_REFUND_DETAIL SET MANUAL_CHECK_REQUIRED_YN = 'Y', REFUND_MANUAL_CHECK_REASON_CD = 'OTHER', MANUAL_CHECK_RESOLVED_AT = NULL,"
                + " MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = NULL ORDER BY PAYMENT_REFUND_ID LIMIT 2");
        List<Long> open = jdbc.queryForList(OPEN, Long.class);
        assertThat(open).hasSizeGreaterThanOrEqualTo(2);
        Map<String, Object> args = new HashMap<>(Map.of("includeResolved", false, "limit", 200));
        String id = "com.shop.admin.query.AdminPaymentMapper.findCancelExceptions";
        List<Map<String, Object>> rows = payments.findCancelExceptions(false, 200);
        assertThat(rows).extracting(r -> ((Number) r.get("PAYMENT_REFUND_ID")).longValue()).containsExactlyInAnyOrderElementsOf(open);
        String sql = sessions.getConfiguration().getMappedStatement(id).getBoundSql(args).getSql();
        assertThat(jdbc.queryForList("EXPLAIN " + sql, 200)).filteredOn(r -> "d".equals(r.get("table"))).singleElement()
                .satisfies(r -> assertThat(String.valueOf(r.get("possible_keys"))).contains("IX_PAY_PAYMENT_REFUND_DETAIL_MANUAL_CHECK_OPEN"));
    }

    @Test
    @Transactional
    @DisplayName("도우미의 가입·탈퇴 건수는 전체 회원 통계의 같은 칸과 날짜·채널마다 같다")
    void memberMovementsMatchFullStatistics() {
        LocalDate from = LocalDate.of(2026, 11, 1), to = LocalDate.of(2026, 12, 6);
        var until = to.plusDays(1).atStartOfDay();
        List<String> cols = List.of("STAT_DT", "JOIN_CHANNEL_CD", "JOIN_CNT", "WITHDRAWAL_CONFIRMED_CNT");
        var full = stats.calcMembers(from, to, until).stream().map(r -> cols.stream().map(c -> String.valueOf(r.get(c))).toList()).toList();
        var light = stats.calcMemberMovements(from, to, until).stream().map(r -> cols.stream().map(c -> String.valueOf(r.get(c))).toList()).toList();
        assertThat(light).hasSize(36 * 3).isEqualTo(full);
    }
}
