package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.order.service.OrderRecords;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 보류 사유는 처리 기록의 변경 사유에 그대로 옮겨 적는다. 한쪽에만 값을 더하면 보류하는 일 전체가 되돌려진다 (V339) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class OrderRecordHoldReasonTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired OrderRecords records;

    @Test
    @Transactional
    @DisplayName("보류 사유마다: 주문과 처리 기록이 모두 받고, 공통코드에도 양쪽에 있다")
    void everyHoldReasonIsRecorded() {
        List<String> reasons = jdbc.queryForList("SELECT CODE_CD FROM SYS_CODE WHERE CODE_GROUP_CD = 'ORDER_HOLD_REASON' ORDER BY SORT_SN", String.class);
        assertThat(reasons).contains("RESALE_SUSPECTED", "EMPLOYEE_ELIGIBILITY_REVIEW");
        assertThat(jdbc.queryForList("SELECT CODE_CD FROM SYS_CODE WHERE CODE_GROUP_CD = 'ORDER_CHANGE_REASON'", String.class)).containsAll(reasons);
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE HOLD_YN = 'Y' OR HOLD_RELEASED_AT IS NOT NULL ORDER BY ORDER_ID LIMIT 1", Long.class);
        Long recordId = jdbc.queryForObject("SELECT MIN(ORDER_RECORD_ID) FROM ORD_ORDER_RECORD WHERE ORDER_CHANGE_TYPE_CD = 'HOLD' AND ORDER_ID = ?", Long.class, orderId);
        assertThat(recordId).isNotNull();
        Long paymentId = jdbc.queryForObject("SELECT MIN(PAYMENT_ID) FROM PAY_PAYMENT WHERE ORDER_ID = ?", Long.class, orderId);
        for (String r : reasons) {
            assertThat(jdbc.update("UPDATE ORD_ORDER SET HOLD_REASON_CD = ? WHERE ORDER_ID = ?", r, orderId)).as("주문 " + r).isEqualTo(1);
            // 결제 확인일 때만 원인 결제를 함께 적는다
            assertThat(jdbc.update("UPDATE ORD_ORDER_RECORD SET CHANGE_REASON_CD = ?, SOURCE_PAYMENT_ID = ? WHERE ORDER_RECORD_ID = ?", r, r.equals("PAYMENT_REVIEW") ? paymentId : null, recordId))
                    .as("처리 기록 " + r).isEqualTo(1);
        }
    }

    @Test
    @Transactional
    @DisplayName("서버가 보류를 적으면 처리 기록의 사유는 보류 사유와 같다. 다른 사유로 바꿔 적지 않는다")
    void serverRecordsTheSameReason() {
        long orderId = jdbc.queryForObject("SELECT MIN(ORDER_ID) FROM PAY_PAYMENT WHERE PAYMENT_STATUS_CD = 'APPROVED'", Long.class);
        for (String r : jdbc.queryForList("SELECT CODE_CD FROM SYS_CODE WHERE CODE_GROUP_CD = 'ORDER_HOLD_REASON'", String.class)) {
            long id = records.hold(orderId, r, "시험", "SYSTEM", "INTERNAL", LocalDateTime.of(2026, 12, 27, 10, 0));
            assertThat(jdbc.queryForMap("SELECT CHANGE_REASON_CD, AFTER_VALUE_JSON->>'$.HOLD_REASON_CD' AS HELD FROM ORD_ORDER_RECORD WHERE ORDER_RECORD_ID = ?", id))
                    .as(r).containsEntry("CHANGE_REASON_CD", r).containsEntry("HELD", r);
        }
    }
}
