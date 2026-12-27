package com.shop.warehouse;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.warehouse.service.ShelfCheckRules;
import com.shop.warehouse.service.ShelfStockService;
import com.shop.warehouse.service.ShelfStocktakeService;
import com.shop.warehouse.service.ShelfStocktakeService.Counted;
import com.shop.warehouse.service.WarehouseSetupService;
import com.shop.warehouse.service.ZoneService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 선반 창고 1: 구역, 전수 실사로 켜기, 순환 실사, 세는 중 표시.
 * 부산 창고(2)에는 SKU 1의 정상 3개뿐이고, 선반은 A-10-01(10), A-10-02(14), B-01-01-1(15), 보류 H-01-01(16)이다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@TestPropertySource(properties = "shop.warehouse.shelf.start-enabled=true")
@Import({TestcontainersConfiguration.class, com.shop.EvidencePdfTestConfiguration.class})
class ShelfStocktakeTest {

    static final long BSN = 2, SKU = 1, STOCK = 6, A1 = 10, A2 = 14, CONFIRMER = 1, FIRST = 21, SECOND = 22;

    @Autowired JdbcTemplate jdbc;
    @Autowired ZoneService zones;
    @Autowired ShelfStockService shelves;
    @Autowired ShelfStocktakeService stocktakes;
    @Autowired WarehouseSetupService setup;
    @Autowired ShelfCheckRules rules;

    private List<Map<String, Object>> warehouses;
    private Map<String, Object> stock;
    private long maxMovement, maxShelf, maxStocktake, maxZone, maxLot, maxLedger, maxException;

    @BeforeEach
    void setUp() {
        warehouses = jdbc.queryForList("SELECT WAREHOUSE_ID, LOCATION_STOCK_STARTED_AT FROM SCM_WAREHOUSE");
        jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NULL");
        stock = jdbc.queryForMap("SELECT NORMAL_QTY, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK WHERE STOCK_ID = ?", STOCK);
        maxMovement = max("STOCK_MOVEMENT_ID", "SCM_STOCK_MOVEMENT");
        maxShelf = max("LOCATION_STOCK_ID", "SCM_LOCATION_STOCK");
        maxStocktake = max("STOCKTAKE_ID", "SCM_STOCKTAKE");
        maxZone = max("ZONE_ID", "SCM_ZONE");
        maxLot = max("STOCK_LOT_ID", "SCM_STOCK_LOT");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxException = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SCM_STOCK_MOVEMENT WHERE STOCK_MOVEMENT_ID > ?", maxMovement);
        jdbc.update("DELETE FROM SCM_LOCATION_STOCK WHERE LOCATION_STOCK_ID > ?", maxShelf);
        jdbc.update("DELETE FROM SCM_STOCKTAKE_LINE WHERE STOCKTAKE_ID > ?", maxStocktake);
        jdbc.update("DELETE FROM SCM_STOCKTAKE WHERE STOCKTAKE_ID > ?", maxStocktake);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_STOCKTAKE' AND TARGET_ROW_ID > ?", maxStocktake);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxException);
        jdbc.update("DELETE FROM SCM_ZONE WHERE ZONE_ID > ?", maxZone);
        jdbc.update("DELETE FROM SCM_STOCK_LOT WHERE STOCK_LOT_ID > ?", maxLot);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                stock.get("NORMAL_QTY"), stock.get("SOLD_OUT_AT"), stock.get("STOCK_QUANTITY_CHANGED_AT"), STOCK);
        for (var w : warehouses) jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = ? WHERE WAREHOUSE_ID = ?", w.get("LOCATION_STOCK_STARTED_AT"), w.get("WAREHOUSE_ID"));
    }

    @Test
    @DisplayName("켜기: 구역을 등록하고 전수 실사로 첫 수량을 넣는다. 현재고보다 하나 적으면 켜지 못하고, 다시 세어 같아지면 켜진다. 그동안 창고 현재고는 그대로다")
    void switchOn() {
        assertThat(shelves.readiness(BSN).get("missingZoneCds")).isEqualTo(List.of("A", "B", "H"));
        code(FIRST, () -> stocktakes.create(plan("CYCLE", A1)), ErrorCode.STOCKTAKE_STATE_CONFLICT);
        zone("A", "GENERAL_STORAGE");
        code(FIRST, () -> zone("A", "GENERAL_STORAGE"), ErrorCode.ZONE_DUPLICATE);
        zone("B", "GENERAL_STORAGE");
        zone("H", "HOLD");

        String no = as(FIRST, () -> stocktakes.create(plan("FULL")));
        code(FIRST, () -> stocktakes.create(plan("FULL", A1, 999_999)), ErrorCode.STOCKTAKE_INPUT_INVALID);
        code(CONFIRMER, () -> confirm(no, Map.of()), ErrorCode.STOCKTAKE_STATE_CONFLICT);   // 아직 세지 않았다
        count(FIRST, no, A1, found(2));
        assertThat(status(no)).as("장부가 없는 처음은 한 번만 센다").isEqualTo("CONFIRM_WAITING");
        code(FIRST, () -> confirm(no, Map.of()), ErrorCode.STOCKTAKE_SELF_CONFIRM);
        code(CONFIRMER, () -> shelves.start(BSN), ErrorCode.SHELF_START_BLOCKED);   // 끝나지 않은 실사
        as(CONFIRMER, () -> confirm(no, Map.of()));
        assertThat(shelf(A1)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT STOCK_MOVEMENT_REASON_CD FROM SCM_STOCK_MOVEMENT WHERE STOCK_MOVEMENT_ID > ?", String.class, maxMovement)).isEqualTo("INITIAL");
        assertThat((List<?>) shelves.readiness(BSN).get("differences")).hasSize(1);
        code(CONFIRMER, () -> shelves.start(BSN), ErrorCode.SHELF_START_BLOCKED);

        String again = as(FIRST, () -> stocktakes.create(plan("FULL")));
        begin(FIRST, again, A1);
        count(FIRST, again, A1, line(again, A1, 3));
        assertThat(status(again)).as("장부 2와 달라 다시 센다").isEqualTo("RECOUNT_WAITING");
        code(FIRST, () -> { stocktakes.count(again, A1, List.of(line(again, A1, 3))); return null; }, ErrorCode.STOCKTAKE_SELF_CONFIRM);
        count(SECOND, again, A1, line(again, A1, 3));
        as(CONFIRMER, () -> confirm(again, Map.of()));
        assertThat(shelf(A1)).isEqualTo(3);
        assertThat(normal()).as("전환은 현재고를 건드리지 않는다").isEqualTo(3);
        assertThat(max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER")).isEqualTo(maxLedger);
        assertThat(shelves.readiness(BSN)).containsEntry("startable", true);
        as(CONFIRMER, () -> shelves.start(BSN));
        code(CONFIRMER, () -> shelves.start(BSN), ErrorCode.SHELF_START_BLOCKED);
        assertChecks();
    }

    @Test
    @DisplayName("켠 뒤: 옆 칸으로 옮겨진 1개는 선반만 고친다. 없어진 1개는 사유가 있어야 하고 현재고, 원장, 재고 예외가 선반과 함께 바뀐다. 다 세기 전에는 장부 수량이 보이지 않는다")
    void countAfterStart() {
        turnOn(A1);
        String moved = as(FIRST, () -> stocktakes.create(plan("EXCEPTION", A1, A2)));
        code(FIRST, () -> stocktakes.create(plan("CYCLE", A1)), ErrorCode.STOCKTAKE_STATE_CONFLICT);
        code(FIRST, () -> { stocktakes.count(moved, A1, List.of(line(moved, A1, 2))); return null; }, ErrorCode.STOCKTAKE_STATE_CONFLICT);   // 시작 전
        begin(FIRST, moved, A1);
        count(FIRST, moved, A1, line(moved, A1, 2));
        assertThat(lines(moved)).isNotEmpty().allSatisfy(l -> assertThat(l).doesNotContainKeys("bookQty", "firstCountedQty", "secondCountedQty"));
        begin(FIRST, moved, A2);
        count(FIRST, moved, A2, found(1));
        count(SECOND, moved, A1, line(moved, A1, 2));
        count(SECOND, moved, A2, line(moved, A2, 1));
        assertThat(lines(moved)).allSatisfy(l -> assertThat(l).containsKey("bookQty"));
        as(CONFIRMER, () -> confirm(moved, Map.of()));
        assertThat(List.of(shelf(A1), shelf(A2), normal())).containsExactly(2, 1, 3);
        assertThat(max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER")).as("합계가 같으면 원장이 없다").isEqualTo(maxLedger);

        String lost = as(FIRST, () -> stocktakes.create(plan("CYCLE", A2)));
        begin(FIRST, lost, A2);
        count(FIRST, lost, A2, line(lost, A2, 0));
        count(SECOND, lost, A2, line(lost, A2, 0));
        code(CONFIRMER, () -> confirm(lost, Map.of()), ErrorCode.STOCKTAKE_TOTAL_DIFFERENT);
        code(CONFIRMER, () -> confirm(lost, Map.of(SKU, "FOUND")), ErrorCode.STOCK_ADJUST_INPUT_INVALID);   // 줄었는데 초과 발견
        assertThat(List.of(shelf(A2), normal())).as("안 되면 아무것도 바뀌지 않는다").containsExactly(1, 3);
        assertThat(max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION")).isEqualTo(maxException);
        as(CONFIRMER, () -> confirm(lost, Map.of(SKU, "LOSS")));
        assertThat(List.of(shelf(A1), shelf(A2), normal())).containsExactly(2, 0, 2);
        assertThat(jdbc.queryForMap("SELECT NORMAL_DELTA_QTY, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger))
                .containsEntry("NORMAL_DELTA_QTY", -1).containsEntry("REQUESTED_BY_ADMIN_USER_ID", FIRST).containsEntry("APPROVED_BY_ADMIN_USER_ID", CONFIRMER);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_STOCKTAKE_LINE t JOIN SCM_STOCKTAKE h ON h.STOCKTAKE_ID = t.STOCKTAKE_ID WHERE h.STOCKTAKE_NO = ? AND t.STOCK_EXCEPTION_ID > ?",
                Integer.class, lost, maxException)).isEqualTo(1);
        assertChecks();
    }

    @Test
    @DisplayName("세는 중 표시: 피킹이 잡은 선반은 세지 못하고, 세는 선반은 피킹이 잡지 못한다. 풀기와 취소로 표시가 없어지고, 동시에 와도 하나만 된다")
    void counting() throws Exception {
        turnOn(A1);
        String no = as(FIRST, () -> stocktakes.create(plan("CYCLE", A1)));
        assertThat(reserve()).isEqualTo(1);
        code(FIRST, () -> { stocktakes.startLocation(no, A1); return null; }, ErrorCode.SHELF_COUNTING);
        unreserve();
        begin(FIRST, no, A1);
        begin(FIRST, no, A1);   // 두 번 눌러도 그대로
        assertThat(reserve()).isZero();
        code(CONFIRMER, () -> { stocktakes.release(no, A1, " "); return null; }, ErrorCode.STOCKTAKE_INPUT_INVALID);
        as(CONFIRMER, () -> { stocktakes.release(no, A1, "세던 사람이 자리를 비움"); return null; });
        assertThat(marked()).isZero();
        for (int i = 0; i < 6; i++) {
            List<String> r = both(() -> { stocktakes.startLocation(no, A1); return "OK"; }, () -> reserve() == 1 ? "OK" : "LOST");
            assertThat(r).as("세기와 피킹이 겹침 " + i).containsOnlyOnce("OK");
            if ("OK".equals(r.get(0))) as(CONFIRMER, () -> { stocktakes.release(no, A1, "다음 회차"); return null; }); else unreserve();
        }
        begin(FIRST, no, A1);
        code(CONFIRMER, () -> { stocktakes.cancel(no, 0, "그만둠"); return null; }, ErrorCode.ROW_VERSION_CONFLICT);
        as(CONFIRMER, () -> { stocktakes.cancel(no, version(no), "그만둠"); return null; });
        assertThat(marked()).isZero();
        assertThat(shelf(A1)).isEqualTo(3);

        String last = as(FIRST, () -> stocktakes.create(plan("CYCLE", A1)));
        begin(FIRST, last, A1);
        count(FIRST, last, A1, line(last, A1, 3));
        long v = version(last);
        List<String> r = both(() -> { stocktakes.confirm(last, v, Map.of(), null); return "OK"; }, () -> { stocktakes.confirm(last, v, Map.of(), null); return "OK"; });
        assertThat(r).containsOnlyOnce("OK").contains("STOCKTAKE_STATE_CONFLICT");
        assertChecks();
    }

    @Test
    @DisplayName("물건이 있는 구역과 로케이션은 사용 중지하지 못한다. 빈 구역은 중지하고 다시 쓸 수 있다")
    void inUse() {
        turnOn(A2);
        long a = zoneId("A"), b = zoneId("B");
        code(CONFIRMER, () -> { zones.stop(a, 0, "MERGED", null); return null; }, ErrorCode.ZONE_IN_USE);
        as(CONFIRMER, () -> { zones.stop(b, 0, "MERGED", null); return null; });
        code(CONFIRMER, () -> { zones.resume(b, 0); return null; }, ErrorCode.MASTER_CHANGED);
        as(CONFIRMER, () -> { zones.resume(b, 1); return null; });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK WHERE WAREHOUSE_LOCATION_ID = ?", Integer.class, A2)).as("대표 로케이션이 아니다").isZero();
        LocalDateTime seen = jdbc.queryForObject("SELECT UPDATED_AT FROM SCM_WAREHOUSE_LOCATION WHERE WAREHOUSE_LOCATION_ID = ?", LocalDateTime.class, A2);
        code(CONFIRMER, () -> { setup.stopLocation(A2, "LAYOUT_CHANGED", null, seen); return null; }, ErrorCode.LOCATION_IN_USE);
        code(CONFIRMER, () -> setup.changeUsage(A2, "DEFECTIVE", seen), ErrorCode.LOCATION_IN_USE);
        assertThat(shelves.stocks(BSN, "A", null, "SKU", SKU, 1, 50).totalCnt()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 도우미

    /** 구역 3개를 넣고 3개를 모두 한 칸에서 센 것으로 켠다 */
    private void turnOn(long locationId) {
        zone("A", "GENERAL_STORAGE");
        zone("B", "GENERAL_STORAGE");
        zone("H", "HOLD");
        String no = as(FIRST, () -> stocktakes.create(plan("FULL")));
        count(FIRST, no, locationId, found(3));
        as(CONFIRMER, () -> confirm(no, Map.of()));
        as(CONFIRMER, () -> shelves.start(BSN));
    }

    private long zone(String cd, String kind) { return as(FIRST, () -> zones.add(BSN, new ZoneService.ZoneInput(cd, cd + " 구역", kind, 1, null, null))); }

    private long zoneId(String cd) { return jdbc.queryForObject("SELECT ZONE_ID FROM SCM_ZONE WHERE WAREHOUSE_ID = ? AND ZONE_CD = ?", Long.class, BSN, cd); }

    private static ShelfStocktakeService.NewStocktake plan(String type, long... locations) {
        return new ShelfStocktakeService.NewStocktake(BSN, type, null, java.util.Arrays.stream(locations).boxed().toList(), null, null, null);
    }

    private static Counted found(int qty) { return new Counted(null, "SKU", SKU, null, qty); }

    private Counted line(String no, long locationId, int qty) {
        return new Counted(jdbc.queryForObject("SELECT t.STOCKTAKE_LINE_ID FROM SCM_STOCKTAKE_LINE t JOIN SCM_STOCKTAKE h ON h.STOCKTAKE_ID = t.STOCKTAKE_ID WHERE h.STOCKTAKE_NO = ? AND t.WAREHOUSE_LOCATION_ID = ?",
                Long.class, no, locationId), null, null, null, qty);
    }

    private void begin(long admin, String no, long locationId) { as(admin, () -> { stocktakes.startLocation(no, locationId); return null; }); }

    private void count(long admin, String no, long locationId, Counted c) { as(admin, () -> { stocktakes.count(no, locationId, List.of(c)); return null; }); }

    private Object confirm(String no, Map<Long, String> reasons) {
        stocktakes.confirm(no, version(no), reasons, "선반을 다시 세어 봄");
        return null;
    }

    private String status(String no) { return (String) stocktakes.detail(no).get("stocktakeStatusCd"); }

    private long version(String no) { return ((Number) stocktakes.detail(no).get("rowVer")).longValue(); }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> lines(String no) { return (List<Map<String, Object>>) stocktakes.detail(no).get("lines"); }

    /** 피킹이 선반을 잡는 문장. 피킹 서버도 같은 조건을 쓴다 */
    private int reserve() { return jdbc.update("UPDATE SCM_LOCATION_STOCK SET PICK_RESERVED_QTY = 1 WHERE WAREHOUSE_LOCATION_ID = ? AND COUNTING_STOCKTAKE_LINE_ID IS NULL", A1); }

    private void unreserve() { jdbc.update("UPDATE SCM_LOCATION_STOCK SET PICK_RESERVED_QTY = 0 WHERE WAREHOUSE_LOCATION_ID = ?", A1); }

    private int marked() { return jdbc.queryForObject("SELECT COUNT(*) FROM SCM_LOCATION_STOCK WHERE COUNTING_STOCKTAKE_LINE_ID IS NOT NULL", Integer.class); }

    private int shelf(long locationId) { return jdbc.queryForObject("SELECT COALESCE(SUM(ON_HAND_QTY), 0) FROM SCM_LOCATION_STOCK WHERE WAREHOUSE_LOCATION_ID = ?", Integer.class, locationId); }

    private int normal() { return jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, STOCK); }

    private void assertChecks() {
        for (String r : rules.rules()) {
            assertThat(rules.sample(r, 10)).as("매일 검증 " + r).isEmpty();
            assertThat(rules.count(r)).isZero();
        }
    }

    private List<String> both(Callable<String> x, Callable<String> y) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            List<Future<String>> f = List.of(x, y).stream().map(c -> ex.submit(() -> {
                go.await();
                try { return as(CONFIRMER, c); } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            go.countDown();
            return List.of(f.get(0).get(), f.get(1).get());
        }
    }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private void code(long admin, Callable<?> c, ErrorCode code) {
        assertThatThrownBy(() -> as(admin, c)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private <T> T as(long admin, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(admin), () -> {
            try { return c.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        });
    }
}
