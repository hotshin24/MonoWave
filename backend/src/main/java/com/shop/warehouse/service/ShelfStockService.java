package com.shop.warehouse.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.sourcing.service.SourcingQueryService.Page;
import com.shop.warehouse.domain.ZoneRow;
import com.shop.warehouse.mapper.ShelfMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 선반 재고 조회와 켜기 (창고).
 * <p>창고 행의 "선반 재고 관리 시작 일시"가 비어 있으면 지금 방식 그대로다. 켜려면 전수 실사로 넣은 선반 합계가 창고 현재고와 품목·수량 구분마다 같아야 한다.
 * <p>켠 뒤에는 입고, 출고, 이동, 처분이 모두 선반도 함께 고쳐야 한다. 그 연결이 다 되기 전에 켜면 다음 출고부터 합계가 어긋나므로 설정(shop.warehouse.shelf.start-enabled)으로 막아 둔다.
 */
@Service
public class ShelfStockService {

    private static final Set<String> ITEM_TYPES = Set.of("SKU", "FREEBIE", "SUPPLY");
    private static final int DIFF_LIMIT = 100;

    private final ShelfMapper mapper;
    private final Clock clock;
    private final boolean startEnabled;

    public ShelfStockService(ShelfMapper mapper, Clock clock, @Value("${shop.warehouse.shelf.start-enabled:false}") boolean startEnabled) {
        this.mapper = mapper;
        this.clock = clock;
        this.startEnabled = startEnabled;
    }

    @Transactional(readOnly = true)
    public Page stocks(long warehouseId, String zoneCd, String locationCd, String itemTypeCd, Long itemId, int page, int size) {
        if (page < 1 || size < 1 || size > 200) throw new BusinessException(ErrorCode.INVALID_REQUEST, "쪽 번호는 1부터, 한 쪽은 200행까지입니다.");
        if (itemId != null && (itemTypeCd == null || !ITEM_TYPES.contains(itemTypeCd))) throw new BusinessException(ErrorCode.INVALID_REQUEST, "품목 종류는 SKU, FREEBIE, SUPPLY 중 하나입니다.");
        String z = blank(zoneCd), l = blank(locationCd);
        return new Page(page, size, mapper.countStocks(warehouseId, z, l, itemTypeCd, itemId), CamelRows.all(mapper.findStocks(warehouseId, z, l, itemTypeCd, itemId, size, (page - 1) * size)));
    }

    /** 켤 수 있는지: 막는 것을 모두 보인다 */
    @Transactional
    public Map<String, Object> readiness(long warehouseId) {
        Map<String, Object> w = mapper.lockWarehouse(warehouseId, true);
        if (w == null) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + warehouseId);
        Map<String, Object> o = blockers(warehouseId);
        Object started = w.get("LOCATION_STOCK_STARTED_AT");
        o.put("startedAt", started);
        o.put("startEnabled", startEnabled);
        o.put("startable", startEnabled && started == null && clear(o));
        return o;
    }

    /** 창고 행과 그 창고의 현재고를 모두 잠그고 견준 뒤 켠다. 견주는 사이에 출고나 입고가 끼어들지 못한다 */
    @Transactional
    public LocalDateTime start(long warehouseId) {
        if (!startEnabled) throw new BusinessException(ErrorCode.SHELF_START_BLOCKED, "선반 재고 켜기가 아직 잠겨 있습니다. 입고, 출고, 이동이 선반과 이어진 뒤에 엽니다.");
        Map<String, Object> w = mapper.lockWarehouse(warehouseId, false);
        if (w == null) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + warehouseId);
        if (w.get("LOCATION_STOCK_STARTED_AT") != null) throw new BusinessException(ErrorCode.SHELF_START_BLOCKED, "이미 선반 재고를 켠 창고입니다.");
        mapper.lockSkuStocks(warehouseId);
        mapper.lockFreebieStocks(warehouseId);
        mapper.lockSupplyStocks(warehouseId);
        Map<String, Object> b = blockers(warehouseId);
        if (!clear(b)) throw new BusinessException(ErrorCode.SHELF_START_BLOCKED, "끝나지 않은 실사, 구역이 없는 로케이션, 현재고와 다른 선반이 있으면 켤 수 없습니다.", b);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (mapper.startWarehouse(warehouseId, new ZoneRow(), now) != 1) throw new BusinessException(ErrorCode.SHELF_START_BLOCKED, "다른 관리자가 먼저 켰습니다.");
        return now;
    }

    private Map<String, Object> blockers(long warehouseId) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("openStocktakeNos", mapper.findOpenStocktakes(warehouseId));
        o.put("missingZoneCds", mapper.findMissingZones(warehouseId));
        o.put("differences", CamelRows.all(mapper.findDifferences(warehouseId, DIFF_LIMIT)));
        return o;
    }

    private static boolean clear(Map<String, Object> blockers) {
        return List.of("openStocktakeNos", "missingZoneCds", "differences").stream().allMatch(k -> ((List<?>) blockers.get(k)).isEmpty());
    }

    private static String blank(String v) { return v == null || v.isBlank() ? null : v.trim(); }
}
