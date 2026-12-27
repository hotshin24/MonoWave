package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.sourcing.service.SourcingQueryService.Page;
import com.shop.warehouse.service.ShelfStockService;
import com.shop.warehouse.service.ShelfStocktakeService;
import com.shop.warehouse.service.ZoneService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 선반 창고 관리자 API: 구역, 선반 재고, 실사 (창고, 4차). 모두 담당 창고 안에서만.
 * 구역은 SCM_WAREHOUSE_SETUP, 실사 만들기와 세기는 SCM_WAREHOUSE_WORK WRITE, 확정·표시 풀기·켜기는 창고 책임자의 SCM_WAREHOUSE_APPROVAL APPROVE.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminShelfController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SETUP = "SCM_WAREHOUSE_SETUP", WORK = "SCM_WAREHOUSE_WORK", APPROVAL = "SCM_WAREHOUSE_APPROVAL";

    public record EditZone(@NotNull Long rowVer, String zoneNm, String zoneKindCd, Integer floorVal, Integer pickSequenceSn, Integer maxPickerCnt) {}

    public record StopZone(@NotNull Long rowVer, String reasonCd, String reason) {}

    public record Ver(@NotNull Long rowVer) {}

    public record VerReason(@NotNull Long rowVer, String reason) {}

    public record Reason(String reason) {}

    public record CountBody(List<ShelfStocktakeService.Counted> lines) {}

    public record Confirm(@NotNull Long rowVer, Map<Long, String> reasons, String note) {}

    private final ZoneService zones;
    private final ShelfStockService shelves;
    private final ShelfStocktakeService stocktakes;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminShelfController(ZoneService zones, ShelfStockService shelves, ShelfStocktakeService stocktakes, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.zones = zones;
        this.shelves = shelves;
        this.stocktakes = stocktakes;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 구역

    @GetMapping("/warehouses/{warehouseId}/zones")
    @AdminPermission(menu = "SCM_WAREHOUSE_SETUP", action = "READ")
    public Map<String, Object> zones(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long warehouseId) {
        scope(p, warehouseId);
        Map<String, Object> o = new LinkedHashMap<>(zones.missing(warehouseId));
        o.put("items", zones.list(warehouseId));
        return o;
    }

    @Transactional
    @PostMapping("/warehouses/{warehouseId}/zones")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_WAREHOUSE_SETUP", action = "WRITE")
    public Map<String, Object> addZone(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long warehouseId, @RequestBody ZoneService.ZoneInput b) {
        scope(p, warehouseId);
        long id = zones.add(warehouseId, b);
        log(p, req, "CREATE", SETUP, "SCM_ZONE", id, "작업", "구역 등록", "구역", b.zoneCd());
        return Map.of("zoneId", id);
    }

    @Transactional
    @PutMapping("/zones/{zoneId}")
    @AdminPermission(menu = "SCM_WAREHOUSE_SETUP", action = "WRITE")
    public List<Map<String, Object>> editZone(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long zoneId, @Valid @RequestBody EditZone b) {
        long w = zone(p, zoneId);
        zones.update(zoneId, b.rowVer(), new ZoneService.ZoneInput(null, b.zoneNm(), b.zoneKindCd(), b.floorVal(), b.pickSequenceSn(), b.maxPickerCnt()));
        log(p, req, "UPDATE", SETUP, "SCM_ZONE", zoneId, "작업", "구역 수정");
        return zones.list(w);
    }

    @Transactional
    @PostMapping("/zones/{zoneId}/stop")
    @AdminPermission(menu = "SCM_WAREHOUSE_SETUP", action = "WRITE")
    public List<Map<String, Object>> stopZone(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long zoneId, @Valid @RequestBody StopZone b) {
        long w = zone(p, zoneId);
        zones.stop(zoneId, b.rowVer(), b.reasonCd(), b.reason());
        log(p, req, "STATUS_CHANGE", SETUP, "SCM_ZONE", zoneId, "작업", "구역 사용 중지", "사유", b.reasonCd());
        return zones.list(w);
    }

    @Transactional
    @PostMapping("/zones/{zoneId}/resume")
    @AdminPermission(menu = "SCM_WAREHOUSE_SETUP", action = "WRITE")
    public List<Map<String, Object>> resumeZone(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long zoneId, @Valid @RequestBody Ver b) {
        long w = zone(p, zoneId);
        zones.resume(zoneId, b.rowVer());
        log(p, req, "STATUS_CHANGE", SETUP, "SCM_ZONE", zoneId, "작업", "구역 다시 사용");
        return zones.list(w);
    }

    // ---------------------------------------------------------------- 선반 재고

    @GetMapping("/warehouses/{warehouseId}/shelf-stocks")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Page stocks(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long warehouseId, @RequestParam(required = false) String zoneCd, @RequestParam(required = false) String locationCd,
                       @RequestParam(required = false) String itemTypeCd, @RequestParam(required = false) Long itemId, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        scope(p, warehouseId);
        return shelves.stocks(warehouseId, zoneCd, locationCd, itemTypeCd, itemId, page, size);
    }

    /** 선반 재고를 켤 수 있는지와 막는 것: 끝나지 않은 실사, 구역이 없는 로케이션, 현재고와 다른 품목 */
    @GetMapping("/warehouses/{warehouseId}/shelf-readiness")
    @AdminPermission(menu = "SCM_WAREHOUSE_APPROVAL", action = "READ")
    public Map<String, Object> readiness(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long warehouseId) {
        scope(p, warehouseId);
        return shelves.readiness(warehouseId);
    }

    @Transactional
    @PostMapping("/warehouses/{warehouseId}/shelf-start")
    @AdminPermission(menu = "SCM_WAREHOUSE_APPROVAL", action = "APPROVE")
    public Map<String, Object> start(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long warehouseId) {
        scope(p, warehouseId);
        LocalDateTime at = shelves.start(warehouseId);
        log(p, req, "STATUS_CHANGE", APPROVAL, "SCM_WAREHOUSE", warehouseId, "작업", "선반 재고 켜기");
        return Map.of("startedAt", at);
    }

    // ---------------------------------------------------------------- 실사

    @GetMapping("/shelf-stocktakes")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long warehouseId, @RequestParam(defaultValue = "true") boolean openOnly,
                     @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        List<Long> w = authz.warehouseScopes(p.adminUserId());
        return stocktakes.list(w.contains(-1L) ? null : w, warehouseId, openOnly, page, size);
    }

    @GetMapping("/shelf-stocktakes/{no}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String no) {
        scope(p, stocktakes.warehouseOf(no));
        return stocktakes.detail(no);
    }

    @Transactional
    @PostMapping("/shelf-stocktakes")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody ShelfStocktakeService.NewStocktake b) {
        scope(p, b.warehouseId());
        return done(p, req, "CREATE", WORK, stocktakes.create(b), "실사 만들기", null);
    }

    @Transactional
    @PostMapping("/shelf-stocktakes/{no}/locations/{locationId}/start")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> startLocation(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @PathVariable long locationId) {
        scope(p, stocktakes.warehouseOf(no));
        stocktakes.startLocation(no, locationId);
        return done(p, req, "UPDATE", WORK, no, "세기 시작 로케이션 " + locationId, null);
    }

    @Transactional
    @PutMapping("/shelf-stocktakes/{no}/locations/{locationId}/counts")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> count(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @PathVariable long locationId, @RequestBody CountBody b) {
        scope(p, stocktakes.warehouseOf(no));
        stocktakes.count(no, locationId, b.lines());
        return done(p, req, "UPDATE", WORK, no, "센 수량 저장 로케이션 " + locationId, null);
    }

    @Transactional
    @PostMapping("/shelf-stocktakes/{no}/locations/{locationId}/release")
    @AdminPermission(menu = "SCM_WAREHOUSE_APPROVAL", action = "APPROVE")
    public Map<String, Object> release(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @PathVariable long locationId, @RequestBody Reason b) {
        scope(p, stocktakes.warehouseOf(no));
        stocktakes.release(no, locationId, b.reason());
        return done(p, req, "STATUS_CHANGE", APPROVAL, no, "세는 중 표시 풀기 로케이션 " + locationId, b.reason());
    }

    @Transactional
    @PostMapping("/shelf-stocktakes/{no}/cancel")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @Valid @RequestBody VerReason b) {
        scope(p, stocktakes.warehouseOf(no));
        stocktakes.cancel(no, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", WORK, no, "실사 취소", b.reason());
    }

    @Transactional
    @PostMapping("/shelf-stocktakes/{no}/confirm")
    @AdminPermission(menu = "SCM_WAREHOUSE_APPROVAL", action = "APPROVE")
    public Map<String, Object> confirm(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @Valid @RequestBody Confirm b) {
        scope(p, stocktakes.warehouseOf(no));
        stocktakes.confirm(no, b.rowVer(), b.reasons(), b.note());
        return done(p, req, "APPROVE", APPROVAL, no, "실사 확정", b.note());
    }

    // ---------------------------------------------------------------- 안에서만

    private void scope(AdminPrincipal p, long warehouseId) { authz.requireWarehouses(p.adminUserId(), List.of(warehouseId)); }

    private long zone(AdminPrincipal p, long zoneId) {
        long w = zones.warehouseOf(zoneId);
        scope(p, w);
        return w;
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, String type, String screen, String no, String what, String reason) {
        Map<String, Object> d = stocktakes.detail(no);
        long id = ((Number) d.get("stocktakeId")).longValue();
        if (reason == null || reason.isBlank()) log(p, req, type, screen, "SCM_STOCKTAKE", id, "작업", what, "실사", no);
        else log(p, req, type, screen, "SCM_STOCKTAKE", id, "작업", what, "실사", no, "사유", reason.strip());
        return d;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String screen, String table, long id, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        actionLog.write(p.adminUserId(), type, screen, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), table, id);
    }
}
