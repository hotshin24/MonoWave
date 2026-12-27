package com.shop.admin.query;

import com.shop.TestcontainersConfiguration;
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
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 관리자 출고 목록과 상세가 많은 자료에서도 필요한 행만 읽고, 결과는 전과 같은지 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminShipmentReadTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminQueryMapper mapper;
    @Autowired SqlSessionFactory sessions;

    @Test
    @DisplayName("상세의 상태 이력: 요청의 이력과 그 요청이 담긴 출고의 이력이 전과 같은 행, 같은 순서다")
    void statusHistsSame() {
        List<Long> ids = jdbc.queryForList("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST", Long.class);
        long withShipment = 0;
        for (long id : ids) {
            List<Long> old = jdbc.queryForList("SELECT SHIPMENT_STATUS_HIST_ID FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? OR SHIPMENT_ID IN"
                    + " (SELECT wb.SHIPMENT_ID FROM DLV_SHIPMENT_WAYBILL wb JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_WAYBILL_ID = wb.SHIPMENT_WAYBILL_ID"
                    + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID WHERE ri.SHIPMENT_REQUEST_ID = ?)"
                    + " ORDER BY CHANGED_AT, SHIPMENT_STATUS_HIST_ID", Long.class, id, id);
            List<Map<String, Object>> now = mapper.findRequestStatusHists(id);
            assertThat(now).as("출고 요청 " + id).extracting(h -> ((Number) h.get("SHIPMENT_STATUS_HIST_ID")).longValue()).containsExactlyElementsOf(old);
            withShipment += now.stream().filter(h -> h.get("SHIPMENT_ID") != null).count();
        }
        assertThat(withShipment).as("출고의 이력이 든 사례가 있어야 견준 것이 된다").isPositive();
    }

    @Test
    @DisplayName("목록과 엑셀: 조건마다 건수와 순서가 전의 조회와 같고, 쪽을 나눠 읽어도 빠지거나 겹치지 않는다")
    void listSame() {
        String orderNo = jdbc.queryForObject("SELECT o.ORDER_NO FROM ORD_ORDER o JOIN DLV_SHIPMENT_REQUEST r ON r.ORDER_ID = o.ORDER_ID ORDER BY r.SHIPMENT_REQUEST_ID LIMIT 1", String.class);
        for (boolean due : new boolean[]{true, false}) {
            check(due, "", f -> { });
            check(due, " WHERE r.REQUESTED_AT >= '2026-11-01' AND r.REQUESTED_AT < '2026-12-01'", f -> { f.from = LocalDateTime.of(2026, 11, 1, 0, 0); f.to = LocalDateTime.of(2026, 12, 1, 0, 0); });
            check(due, " WHERE o.ORDER_NO = '" + orderNo + "'", f -> f.orderNo = orderNo);
            check(due, " WHERE r.WAREHOUSE_ID IN (1)", f -> f.warehouseIds = List.of(1L));
            check(due, " WHERE r.SHIPMENT_REQUEST_STATUS_CD NOT IN ('SHIPPED', 'CANCELED')", f -> f.openOnly = true);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID IS NULL", Long.class)).as("주문이 없는 출고 요청도 목록에 남아야 한다").isPositive();
    }

    private void check(boolean due, String where, java.util.function.Consumer<AdminQueryMapper.Filter> set) {
        AdminQueryMapper.Filter f = new AdminQueryMapper.Filter();
        f.sortDue = due;
        set.accept(f);
        List<Long> old = jdbc.queryForList("SELECT r.SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST r LEFT JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID" + where
                + (due ? " ORDER BY r.SHIP_DUE_DT IS NULL, r.SHIP_DUE_DT, r.SHIPMENT_REQUEST_ID" : " ORDER BY r.REQUESTED_AT DESC, r.SHIPMENT_REQUEST_ID DESC"), Long.class);
        assertThat(old).as(where).isNotEmpty();
        assertThat(mapper.countShipments(f)).as(where).isEqualTo(old.size());
        List<Long> paged = new java.util.ArrayList<>();
        for (int at = 0; at < old.size(); at += 2) paged.addAll(ids(mapper.findShipments(f, at, 2)));
        assertThat(paged).as("2개씩" + where).isEqualTo(old);
        assertThat(ids(mapper.findShipmentExports(f, 1000))).as("엑셀" + where).isEqualTo(old);
    }

    private static List<Long> ids(List<Map<String, Object>> rows) { return rows.stream().map(r -> ((Number) r.get("SHIPMENT_REQUEST_ID")).longValue()).toList(); }

    @Test
    @DisplayName("많은 자료: 출고 요청과 상태 이력이 2만 줄 늘어도 목록과 상세는 표 전체를 읽지 않는다")
    void plan() {
        long quiet = jdbc.queryForObject("SELECT MIN(ri.SHIPMENT_REQUEST_ID) FROM DLV_SHIPMENT_REQUEST_ITEM ri JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_REQUEST_ITEM_ID = ri.SHIPMENT_REQUEST_ITEM_ID", Long.class);
        copy("DLV_SHIPMENT_REQUEST", "SHIPMENT_REQUEST_ID", jdbc.queryForObject("SELECT MIN(SHIPMENT_REQUEST_ID) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_STATUS_CD = 'SHIPPED'", Long.class),
                Map.of("SHIPMENT_REQUEST_KEY_VAL", "CONCAT('PLAN:', n.i)", "REQUESTED_AT", "s.REQUESTED_AT - INTERVAL (100 + n.i MOD 400) DAY"));
        copy("DLV_SHIPMENT_STATUS_HIST", "SHIPMENT_STATUS_HIST_ID", jdbc.queryForObject("SELECT MAX(SHIPMENT_STATUS_HIST_ID) FROM DLV_SHIPMENT_STATUS_HIST"
                + " WHERE SHIPMENT_REQUEST_ID <> ? AND RELEASED_SHIPMENT_STATUS_HIST_ID IS NULL AND CORRECTED_SHIPMENT_STATUS_HIST_ID IS NULL", Long.class, quiet),
                Map.of("AFTER_TARGET_ROW_VER", "1000 + n.i"));
        AdminQueryMapper.Filter f = new AdminQueryMapper.Filter();
        f.sortDue = true;
        f.from = LocalDate.of(2026, 12, 1).atStartOfDay();
        f.to = LocalDate.of(2026, 12, 7).atStartOfDay();
        for (String id : List.of("countShipments", "findShipments"))
            assertThat(explain(id, Map.of("f", f, "size", 20, "offset", 0))).as(id).contains("IX_DLV_SHIPMENT_REQUEST_REQUESTED_AT").doesNotContain("Table scan on r");
        assertThat(explain("findRequestStatusHists", Map.of("shipmentRequestId", quiet))).doesNotContain("Table scan on a").doesNotContain("Table scan on b").doesNotContain("Table scan on h");
    }

    @Test
    @DisplayName("다시 보낸 횟수: 발송 키의 밑줄은 글자 그대로다. 밑줄 자리에 다른 글자가 든 키는 세지 않는다")
    void sendKeyUnderscore() {
        long source = jdbc.queryForObject("SELECT MIN(NOTIFICATION_SEND_ID) FROM SYS_NOTIFICATION_SEND WHERE VENDOR_REQUEST_NO IS NULL AND SEND_ATTEMPT_SN = 1", Long.class);
        assertThat(mapper.countSendRequests("DLV_DELAYED:987654:")).isZero();
        for (String key : List.of("DLV_DELAYED:987654:1", "DLVXDELAYED:987654:1"))
            insert("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID", source, Map.of("SEND_KEY_VAL", "'" + key + "'"), "(SELECT 1 AS i)");
        assertThat(mapper.countSendRequests("DLV_DELAYED:987654:")).isEqualTo(1);
    }

    /** 한 줄을 2만 번 베낀다. 값은 실제 행이라 표의 규칙을 그대로 지킨다. 끝나면 되돌린다 */
    private void copy(String table, String pk, long id, Map<String, String> change) {
        jdbc.execute("SET SESSION cte_max_recursion_depth = 30000");
        insert(table, pk, id, change, "(WITH RECURSIVE x AS (SELECT 1 AS i UNION ALL SELECT i + 1 FROM x WHERE i < 20000) SELECT i FROM x)");
    }

    private void insert(String table, String pk, long id, Map<String, String> change, String numbers) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME <> ?"
                + " AND COALESCE(GENERATION_EXPRESSION, '') = '' ORDER BY ORDINAL_POSITION", String.class, table, pk);
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") SELECT " + cols.stream().map(c -> change.getOrDefault(c, "s." + c)).collect(Collectors.joining(", "))
                + " FROM " + table + " s JOIN " + numbers + " n WHERE s." + pk + " = ?", id);
    }

    private String explain(String id, Map<String, Object> args) {
        var conf = sessions.getConfiguration();
        Map<String, Object> a = new LinkedHashMap<>(args);
        var bound = conf.getMappedStatement(AdminQueryMapper.class.getName() + "." + id).getBoundSql(a);
        var meta = conf.newMetaObject(a);
        Object[] v = bound.getParameterMappings().stream().map(p -> bound.hasAdditionalParameter(p.getProperty()) ? bound.getAdditionalParameter(p.getProperty()) : meta.getValue(p.getProperty())).toArray();
        String plan = String.join("\n", jdbc.queryForList("EXPLAIN FORMAT=TREE " + bound.getSql(), String.class, v));
        System.out.println("[계획] " + id + "\n" + plan);
        return plan;
    }
}
