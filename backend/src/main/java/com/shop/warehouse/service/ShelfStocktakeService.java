package com.shop.warehouse.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.AdjustStockRow;
import com.shop.inventory.mapper.StocktakeMapper;
import com.shop.inventory.service.StocktakeService;
import com.shop.sourcing.service.SourcingQueryService.Page;
import com.shop.warehouse.domain.*;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.mapper.ShelfMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 선반 실사 (창고). 만들기 → 선반마다 세기 시작 → 센 수량 → (다르면) 다른 사람이 한 번 더 → 확정.
 * <ul>
 *   <li>세기 시작: 그 선반의 줄을 모두 "세는 중"으로 표시하고 그때의 장부 수량을 옮겨 적는다. 피킹이 잡아 둔 줄이나 다른 실사가 세는 줄이 하나라도 있으면 시작하지 못한다.
 *       표시는 확정, 취소, 책임자의 풀기로만 없어진다. 서버가 꺼져도 DB에 남는다.</li>
 *   <li>장부 수량은 다 셀 때까지 응답에 넣지 않는다. 다른 줄은 다시 셀 줄이라는 것만 알린다.</li>
 *   <li>선반 재고를 켜기 전(전환): 전수 실사만 한다. 처음 세는 줄은 장부가 없어 한 번만 센다. 확정하면 센 수량이 첫 선반 재고가 되고 창고 현재고는 건드리지 않는다. 현재고와 같은지는 켤 때 본다.</li>
 *   <li>켠 뒤: 선반을 다 더한 품목 합계가 그대로면 자리만 바뀐 것이라 선반만 고친다. 합계가 다르면 품목마다 사유를 받아, 재고 예외와 실사 조정 원장을 같은 트랜잭션에서 만든다. 하나라도 안 되면 선반도 그대로다.</li>
 *   <li>확정하는 사람은 그 실사에서 한 줄도 세지 않은 사람이다. 재고 조정의 요청자는 센 사람, 승인자는 확정한 사람이다.</li>
 * </ul>
 * 잠그는 순서는 실사 작업 → 창고 현재고 → 로케이션(번호 순) → 선반 재고(번호 순).
 */
@Service
public class ShelfStocktakeService {

    static final Set<String> TYPES = Set.of("CYCLE", "EXCEPTION", "FULL"), PRIORITIES = Set.of("URGENT", "NORMAL", "LOW");
    static final int MAX_QTY = 1_000_000, MAX_ENTRIES = 500;
    private static final String TABLE = "SCM_STOCKTAKE", STATUS = "STOCKTAKE_STATUS_CD";

    public record NewStocktake(long warehouseId, String stocktakeTypeCd, Long zoneId, List<Long> warehouseLocationIds, String workPriorityCd, LocalDateTime targetAt, Long responsibleAdminUserId) {}

    /** 센 줄: 이미 있는 줄이면 stocktakeLineId, 장부에 없던 물건이면 품목과 로트 번호(라벨을 읽을 수 없으면 비움) */
    public record Counted(Long stocktakeLineId, String itemTypeCd, Long itemId, String stockLotNo, Integer qty) {}

    private record Key(String itemType, long itemId, String bucket) {}

    private final ShelfMapper mapper;
    private final ReceiptMapper receipts;
    private final StocktakeService adjustments;
    private final StocktakeMapper stockRows;
    private final StatusHistory history;
    private final NamedLock names;
    private final Clock clock;

    public ShelfStocktakeService(ShelfMapper mapper, ReceiptMapper receipts, StocktakeService adjustments, StocktakeMapper stockRows, StatusHistory history, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.receipts = receipts;
        this.adjustments = adjustments;
        this.stockRows = stockRows;
        this.history = history;
        this.names = names;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Page list(List<Long> warehouses, Long warehouseId, boolean openOnly, int page, int size) {
        if (page < 1 || size < 1 || size > 200) throw invalid("쪽 번호는 1부터, 한 쪽은 200행까지입니다.");
        if (warehouses != null && warehouses.isEmpty()) return new Page(page, size, 0, List.of());
        return new Page(page, size, mapper.countStocktakes(warehouses, warehouseId, openOnly), CamelRows.all(mapper.findStocktakes(warehouses, warehouseId, openOnly, size, (page - 1) * size)));
    }

    /** 다 세기 전에는 장부 수량과 첫 번째 사람이 센 수량을 주지 않는다. 맞춰 적는 일을 막는다  */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(String no) {
        Map<String, Object> h = mapper.findStocktake(no);
        if (h == null) throw notFound(no);
        Map<String, Object> o = CamelRows.one(h);
        boolean open = Set.of("CONFIRM_WAITING", "COMPLETED").contains((String) h.get(STATUS));
        o.put("lines", CamelRows.all(mapper.findLines(((Number) h.get("STOCKTAKE_ID")).longValue())).stream().map(l -> {
            if (!open) for (String k : List.of("bookQty", "firstCountedQty", "secondCountedQty")) l.remove(k);
            l.put("startedYn", l.get("countStartedAt") == null ? "N" : "Y");
            l.put("countedYn", l.get("firstCountedAt") == null ? "N" : "Y");
            return l;
        }).toList());
        return o;
    }

    public long warehouseOf(String no) {
        Long id = mapper.findWarehouseOf(no);
        if (id == null) throw notFound(no);
        return id;
    }

    // ---------------------------------------------------------------- 만들기

    @Transactional
    public String create(NewStocktake in) {
        requireAdmin();
        if (in.stocktakeTypeCd() == null || !TYPES.contains(in.stocktakeTypeCd())) throw invalid("실사 종류는 순환, 이상 선반, 전수 중 하나입니다.");
        String priority = in.workPriorityCd() == null ? "NORMAL" : in.workPriorityCd();
        if (!PRIORITIES.contains(priority)) throw invalid("우선순위는 긴급, 보통, 낮음 중 하나입니다.");
        if (in.responsibleAdminUserId() != null && !receipts.usableAdmin(in.responsibleAdminUserId())) throw invalid("사용 중인 관리자를 담당으로 골라 주세요.");
        Map<String, Object> w = mapper.lockWarehouse(in.warehouseId(), true);   // 켜는 일(배타 잠금)과 엇갈리지 않게
        if (w == null) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + in.warehouseId());
        boolean full = "FULL".equals(in.stocktakeTypeCd()), shelfOn = w.get("LOCATION_STOCK_STARTED_AT") != null;
        if (!full && !shelfOn) throw state("선반 재고를 켜기 전에는 전수 실사만 할 수 있습니다.");
        String zoneCd = null;
        if (in.zoneId() != null) {
            ZoneRow z = mapper.findZone(in.zoneId());
            if (z == null || z.warehouseId != in.warehouseId()) throw invalid("이 창고의 구역이 아닙니다.");
            zoneCd = z.zoneCd;
        }
        Set<Long> want = in.warehouseLocationIds() == null || in.warehouseLocationIds().isEmpty() ? null : new TreeSet<>(in.warehouseLocationIds());
        if (!full && want == null) throw invalid("순환과 이상 선반 실사는 셀 로케이션을 골라야 합니다.");
        if (want != null && want.size() > MAX_ENTRIES) throw invalid("한 실사의 로케이션은 " + MAX_ENTRIES + "칸까지입니다.");
        List<Long> locations = mapper.findStockLocationIds(in.warehouseId(), zoneCd, want);
        if (want != null && locations.size() != want.size()) throw invalid("이 창고(구역)에서 쓰고 있는 로케이션만 고를 수 있습니다. 고객 물품 자리는 세지 않습니다.");
        if (locations.isEmpty()) throw invalid("셀 로케이션이 없습니다.");
        mapper.lockLocations(locations);
        List<String> others = mapper.findOpenStocktakesAt(locations, null, false);
        if (!others.isEmpty()) throw new BusinessException(ErrorCode.STOCKTAKE_STATE_CONFLICT, "같은 선반을 세는 끝나지 않은 실사가 있습니다: " + String.join(", ", others), Map.of("stocktakeNos", others));
        List<LocationStockRow> stocks = mapper.lockStocksAt(locations).stream().filter(s -> s.onHandQty > 0).toList();
        if (!full && stocks.isEmpty()) throw state("고른 선반에 물건이 없습니다.");
        LocalDateTime now = now();
        String prefix = "ST" + now.format(ReceiptService.YMD) + "-";
        names.lock(List.of("STOCKTAKE_NO:" + prefix));
        StocktakeRow r = new StocktakeRow();
        r.stocktakeNo = ReceiptService.next(prefix, mapper.maxStocktakeNo(prefix));
        r.warehouseId = in.warehouseId();
        r.stocktakeTypeCd = in.stocktakeTypeCd();
        r.zoneId = in.zoneId();
        r.workPriorityCd = priority;
        r.targetAt = in.targetAt();
        r.responsibleAdminUserId = in.responsibleAdminUserId();
        r.responsibleAssignedAt = in.responsibleAdminUserId() == null ? null : now;
        mapper.insertStocktake(r);
        history.record(TABLE, r.stocktakeId, STATUS, null, "WAITING", "실사 만들기", now);
        for (LocationStockRow s : stocks) mapper.insertLine(line(r.stocktakeId, s.warehouseLocationId, s.stockLotId));
        return r.stocktakeNo;
    }

    // ---------------------------------------------------------------- 세기

    /** 선반 한 칸을 세기 시작한다. 이미 시작했으면 그대로 */
    @Transactional
    public void startLocation(String no, long locationId) {
        requireAdmin();
        StocktakeRow h = open(no);
        location(h, locationId);
        Map<Long, LocationStockRow> stocks = byLot(locationId);
        Map<Long, StocktakeLineRow> lines = lines(h.stocktakeId, locationId);
        for (LocationStockRow s : stocks.values())   // 만든 뒤에 새로 놓인 물건
            if (s.onHandQty > 0 && !lines.containsKey(s.stockLotId)) {
                StocktakeLineRow l = line(h.stocktakeId, locationId, s.stockLotId);
                mapper.insertLine(l);
                lines.put(s.stockLotId, l);
            }
        if (lines.isEmpty()) return;   // 장부에 아무것도 없는 칸은 표시할 줄이 없다. 센 수량을 바로 받는다
        LocalDateTime now = now();
        boolean any = false;
        for (StocktakeLineRow l : lines.values()) {
            if (l.countStartedAt != null) continue;
            LocationStockRow s = stocks.get(l.stockLotId);
            if (s != null) mark(s, l);
            l.bookQty = s == null ? 0 : s.onHandQty;
            l.countStartedAt = now;
            mapper.updateLine(l);
            any = true;
        }
        if (any) move(h, statusOf(h), "세기 시작", now);
    }

    /**
     * 선반 한 칸에서 센 수량을 한 번에 받는다. 첫 번째는 그 칸의 모든 줄(없으면 0)과 장부에 없던 물건, 두 번째는 첫 번째가 장부와 달랐던 줄만.
     * 두 번째는 첫 번째와 다른 사람이어야 한다.
     */
    @Transactional
    public void count(String no, long locationId, List<Counted> entries) {
        long me = requireAdmin();
        List<Counted> in = entries == null ? List.of() : entries;
        if (in.size() > MAX_ENTRIES || in.stream().anyMatch(e -> e == null || e.qty() == null || e.qty() < 0 || e.qty() > MAX_QTY)) throw invalid("센 수량은 0~" + MAX_QTY + ", 한 번에 " + MAX_ENTRIES + "줄까지입니다.");
        StocktakeRow h = open(no);
        location(h, locationId);
        Map<Long, StocktakeLineRow> lines = lines(h.stocktakeId, locationId);
        if (lines.values().stream().anyMatch(l -> l.countStartedAt == null)) throw state("이 선반은 아직 세기를 시작하지 않았습니다.");
        LocalDateTime now = now();
        List<StocktakeLineRow> again = lines.values().stream().filter(StocktakeLineRow::needsRecount).toList();
        if (lines.isEmpty() || lines.values().stream().anyMatch(l -> l.firstCountedQty == null)) first(h, locationId, lines, in, me, now);
        else if (!again.isEmpty()) second(again, in, me, now);
        else throw state("이미 다 센 선반입니다. 다시 세려면 창고 책임자가 이 선반을 풀어야 합니다.");
        move(h, statusOf(h), "센 수량 저장", now);
    }

    private void first(StocktakeRow h, long locationId, Map<Long, StocktakeLineRow> lines, List<Counted> in, long me, LocalDateTime now) {
        if (in.isEmpty()) throw invalid("센 물건이 없습니다.");
        Map<Long, StocktakeLineRow> byId = lines.values().stream().collect(Collectors.toMap(l -> l.stocktakeLineId, l -> l));
        Set<Long> done = new HashSet<>();
        Map<Long, LocationStockRow> stocks = byLot(locationId);
        boolean shelfOn = shelfOn(h.warehouseId);
        for (Counted e : in) {
            StocktakeLineRow l;
            if (e.stocktakeLineId() != null) {
                l = byId.get(e.stocktakeLineId());
                if (l == null) throw invalid("이 선반의 줄이 아닙니다: " + e.stocktakeLineId());
            } else {
                long lotId = lot(e, now);
                l = lines.get(lotId);
                if (l == null) {
                    LocationStockRow s = stocks.get(lotId);   // 비었던 줄이 남아 있으면 그 줄을 쓴다
                    l = line(h.stocktakeId, locationId, lotId);
                    l.bookQty = s != null ? s.onHandQty : shelfOn ? Integer.valueOf(0) : null;   // 켜기 전의 처음 세는 줄만 장부가 없다
                    l.countStartedAt = now;
                    mapper.insertLine(l);
                    if (s != null) mark(s, l);
                    lines.put(lotId, l);
                }
            }
            if (!done.add(l.stocktakeLineId)) throw invalid("같은 물건을 두 줄에 적었습니다. 한 줄로 더해 주세요.");
            l.firstCountedQty = e.qty();
            l.firstCountedAt = now;
            l.firstCountedByAdminUserId = me;
            mapper.updateLine(l);
        }
        long left = lines.values().stream().filter(l -> l.firstCountedQty == null).count();
        if (left > 0) throw invalid("이 선반에서 세지 않은 줄이 " + left + "개 있습니다. 물건이 없으면 0으로 적어 주세요.");
    }

    private void second(List<StocktakeLineRow> again, List<Counted> in, long me, LocalDateTime now) {
        Map<Long, Integer> qty = new HashMap<>();
        for (Counted e : in) if (e.stocktakeLineId() == null || qty.put(e.stocktakeLineId(), e.qty()) != null) throw invalid("다시 셀 줄만 한 번씩 적어 주세요.");
        if (!qty.keySet().equals(again.stream().map(l -> l.stocktakeLineId).collect(Collectors.toSet()))) throw invalid("다시 셀 줄 " + again.size() + "개를 모두 적어 주세요.");
        if (again.stream().anyMatch(l -> l.firstCountedByAdminUserId == me)) throw new BusinessException(ErrorCode.STOCKTAKE_SELF_CONFIRM, "두 번째는 다른 사람이 세어야 합니다.");
        for (StocktakeLineRow l : again) {
            l.secondCountedQty = qty.get(l.stocktakeLineId);
            l.secondCountedAt = now;
            l.secondCountedByAdminUserId = me;
            mapper.updateLine(l);
        }
    }

    /** 창고 책임자가 세는 중 표시를 푼다. 그 선반은 처음부터 다시 센다. 사유는 작업 로그에 남는다 */
    @Transactional
    public void release(String no, long locationId, String reason) {
        requireAdmin();
        reason(reason);
        StocktakeRow h = open(no);
        location(h, locationId);
        Map<Long, StocktakeLineRow> lines = lines(h.stocktakeId, locationId);
        List<StocktakeLineRow> started = lines.values().stream().filter(l -> l.countStartedAt != null).toList();
        if (started.isEmpty()) throw state("세는 중인 선반이 아닙니다.");
        mapper.clearCounting(h.stocktakeId, locationId, new LocationStockRow());
        Map<Long, LocationStockRow> stocks = byLot(locationId);
        for (StocktakeLineRow l : started) {
            if (!stocks.containsKey(l.stockLotId)) {   // 세다가 찾은 물건의 줄. 다시 세면서 새로 적는다
                mapper.deleteLine(l.stocktakeLineId);
                continue;
            }
            l.bookQty = null;
            l.countStartedAt = null;
            l.firstCountedQty = l.secondCountedQty = null;
            l.firstCountedAt = l.secondCountedAt = null;
            l.firstCountedByAdminUserId = l.secondCountedByAdminUserId = null;
            mapper.updateLine(l);
        }
        move(h, statusOf(h), "세는 중 표시를 풀음", now());
    }

    @Transactional
    public void cancel(String no, long rowVer, String reason) {
        requireAdmin();
        StocktakeRow h = open(no);
        version(h, rowVer);
        h.cancelReasonCn = reason(reason);
        h.canceledAt = now();
        mapper.clearCounting(h.stocktakeId, null, new LocationStockRow());
        move(h, "CANCELED", h.cancelReasonCn, h.canceledAt);
    }

    // ---------------------------------------------------------------- 확정

    /**
     * @param reasons 품목 합계가 현재고와 달라지는 SKU마다의 사유 (LOSS, DAMAGE, FOUND, INPUT_ERROR, UNKNOWN)
     * @param noteCn 재고 조정에 남길 내용. 합계가 같으면 없어도 된다
     */
    @Transactional
    public void confirm(String no, long rowVer, Map<Long, String> reasons, String noteCn) {
        long me = requireAdmin();
        StocktakeRow h = open(no);
        version(h, rowVer);
        if (!"CONFIRM_WAITING".equals(h.stocktakeStatusCd)) throw state("아직 다 세지 않았습니다.");
        List<StocktakeLineRow> lines = mapper.lockLines(h.stocktakeId, null);
        if (lines.stream().anyMatch(l -> l.firstCountedByAdminUserId == me || l.secondCountedByAdminUserId != null && l.secondCountedByAdminUserId == me))
            throw new BusinessException(ErrorCode.STOCKTAKE_SELF_CONFIRM, "센 사람은 확정하지 못합니다. 다른 창고 책임자가 확정해 주세요.");
        boolean shelfOn = shelfOn(h.warehouseId);
        LocalDateTime now = now();
        List<Long> locationIds = lines.stream().map(l -> l.warehouseLocationId).distinct().sorted().toList();
        // 현재고를 로케이션보다 먼저 잠근다. 어느 품목이 달라지는지는 줄만으로 안다
        Map<Long, ShelfLotRow> lots = new HashMap<>();
        for (StocktakeLineRow l : lines) lots.computeIfAbsent(l.stockLotId, mapper::findLotById);
        if (shelfOn) {
            Map<Long, String> buckets = new HashMap<>();
            for (Map<String, Object> b : mapper.findBuckets(locationIds)) buckets.put(((Number) b.get("WAREHOUSE_LOCATION_ID")).longValue(), (String) b.get("STOCK_BUCKET_CD"));
            adjustStocks(h, lines, lots, buckets, reasons == null ? Map.of() : reasons, noteCn, now);
        }
        for (ShelfLocation l : mapper.lockLocations(locationIds)) if (!l.warehouseId.equals(h.warehouseId)) throw state("다른 창고의 로케이션입니다: " + l.locationCd);
        Map<String, LocationStockRow> stocks = mapper.lockStocksAt(locationIds).stream().collect(Collectors.toMap(s -> s.warehouseLocationId + ":" + s.stockLotId, s -> s));
        for (StocktakeLineRow l : lines) {
            LocationStockRow s = stocks.get(l.warehouseLocationId + ":" + l.stockLotId);
            int qty = l.counted(), before = s == null ? 0 : s.onHandQty;
            if (s != null && (!l.stocktakeLineId.equals(s.countingStocktakeLineId) || l.bookQty == null || l.bookQty != before)) throw state("세는 사이 선반 수량이 바뀌었습니다. 이 선반을 풀고 다시 세어 주세요: 줄 " + l.stocktakeLineId);
            if (s == null && qty > 0) {
                ShelfLotRow t = lots.get(l.stockLotId);
                LocationStockRow n = new LocationStockRow();
                n.warehouseLocationId = l.warehouseLocationId;
                n.stockLotId = l.stockLotId;
                n.skuId = t.skuId;
                n.freebieItemId = t.freebieItemId;
                n.supplyItemId = t.supplyItemId;
                n.onHandQty = qty;
                n.now = n.lastCountedAt = now;
                mapper.insertStock(n);
            } else if (s != null) {
                s.onHandQty = qty;
                s.now = s.lastCountedAt = now;
                if (mapper.setCounted(s) != 1) throw new BusinessException(ErrorCode.SHELF_COUNTING, "피킹이 잡아 둔 선반입니다.");
            }
            if (qty != before) {
                StockMovementRow m = new StockMovementRow();
                m.stockLotId = l.stockLotId;
                m.stockMovementReasonCd = l.bookQty == null ? "INITIAL" : "STOCKTAKE";
                if (qty > before) m.toWarehouseLocationId = l.warehouseLocationId; else m.fromWarehouseLocationId = l.warehouseLocationId;
                m.movedQty = Math.abs(qty - before);
                m.movedAt = now;
                m.movedByAdminUserId = me;
                m.stocktakeLineId = l.stocktakeLineId;
                mapper.insertMovement(m);
            }
            l.confirmedQty = qty;
            l.lineConfirmedAt = now;
            mapper.updateLine(l);
        }
        h.confirmedByAdminUserId = me;
        h.completedAt = now;
        move(h, "COMPLETED", "실사 확정", now);
    }

    /** 품목과 수량 구분마다 차이를 더해, 0이 아닌 것만 재고 예외와 실사 조정으로 넘긴다  */
    private void adjustStocks(StocktakeRow h, List<StocktakeLineRow> lines, Map<Long, ShelfLotRow> lots, Map<Long, String> buckets, Map<Long, String> reasons, String noteCn, LocalDateTime now) {
        Map<Key, Integer> diff = new TreeMap<>(Comparator.comparing(Key::itemType).thenComparing(Key::itemId).thenComparing(Key::bucket));
        for (StocktakeLineRow l : lines) {
            int d = l.counted() - l.bookQty;
            if (d != 0) diff.merge(key(lots.get(l.stockLotId), buckets.get(l.warehouseLocationId)), d, Integer::sum);
        }
        diff.values().removeIf(v -> v == 0);
        if (diff.isEmpty()) return;
        List<Map<String, Object>> shown = diff.entrySet().stream().<Map<String, Object>>map(e -> Map.of("itemTypeCd", e.getKey().itemType(), "itemId", e.getKey().itemId(), "stockBucketCd", e.getKey().bucket(), "deltaQty", e.getValue())).toList();
        if (diff.keySet().stream().anyMatch(k -> !"SKU".equals(k.itemType()) || !Set.of("NORMAL", "DEFECTIVE").contains(k.bucket())))
            throw new BusinessException(ErrorCode.STOCKTAKE_TOTAL_DIFFERENT, "사은품, 운영자재, 검수 대기와 보류 수량은 이 화면에서 현재고까지 고치지 못합니다. 선반을 풀고 다시 세거나, 먼저 현재고를 바로잡아 주세요.", Map.of("differences", shown));
        TreeSet<Long> skus = diff.keySet().stream().map(Key::itemId).collect(Collectors.toCollection(TreeSet::new));
        if (!reasons.keySet().containsAll(skus))
            throw new BusinessException(ErrorCode.STOCKTAKE_TOTAL_DIFFERENT, "선반을 다 더해도 현재고와 다른 상품이 있습니다. 상품마다 사유를 골라 주세요.", Map.of("differences", shown));
        String note = "실사 " + h.stocktakeNo + ": " + reason(noteCn);
        if (note.length() > StocktakeService.NOTE_MAX) throw invalid("재고 조정 내용이 너무 깁니다.");
        TreeMap<Long, Long> stockIds = new TreeMap<>();   // 현재고 번호 순서로 잠근다
        for (long sku : skus) {
            Long id = mapper.findStockId(h.warehouseId, sku);
            if (id == null) throw new BusinessException(ErrorCode.STOCKTAKE_TOTAL_DIFFERENT, "이 창고에 현재고 행이 없는 상품입니다: " + sku, Map.of("differences", shown));
            stockIds.put(id, sku);
        }
        for (Map.Entry<Long, Long> e : stockIds.entrySet()) {
            long sku = e.getValue();
            StocktakeLineRow by = lines.stream().filter(l -> Objects.equals(lots.get(l.stockLotId).skuId, sku) && l.counted() != l.bookQty).findFirst().orElseThrow();
            AdjustStockRow s = stockRows.lockStock(e.getKey());
            long ex = adjustments.registerFieldDiscovery(e.getKey(), h.warehouseId, note).exception().stockExceptionId;
            adjustments.adjust(ex, new StocktakeService.AdjustRequest(diff.getOrDefault(new Key("SKU", sku, "NORMAL"), 0), diff.getOrDefault(new Key("SKU", sku, "DEFECTIVE"), 0),
                    reasons.get(sku), s.normalQty, s.defectiveQty, note, by.firstCountedByAdminUserId));
            for (StocktakeLineRow l : lines) if (Objects.equals(lots.get(l.stockLotId).skuId, sku) && l.counted() != l.bookQty) l.stockExceptionId = ex;
        }
    }

    // ---------------------------------------------------------------- 안에서만

    private static Key key(ShelfLotRow t, String bucket) {
        return t.skuId != null ? new Key("SKU", t.skuId, bucket) : t.freebieItemId != null ? new Key("FREEBIE", t.freebieItemId, bucket) : new Key("SUPPLY", t.supplyItemId, bucket);
    }

    private void mark(LocationStockRow s, StocktakeLineRow l) {
        s.countingStocktakeLineId = l.stocktakeLineId;
        if (mapper.markCounting(s) != 1) throw new BusinessException(ErrorCode.SHELF_COUNTING, "피킹이 잡아 두었거나 다른 실사가 세는 중인 선반입니다. 끝난 뒤에 시작해 주세요.");
    }

    /** 로케이션을 잠그고, 이 실사의 창고이고 다른 실사가 세는 중이 아닌지 본다 */
    private void location(StocktakeRow h, long locationId) {
        List<ShelfLocation> found = mapper.lockLocations(List.of(locationId));
        if (found.isEmpty()) throw new BusinessException(ErrorCode.LOCATION_NOT_FOUND, "없는 로케이션입니다: " + locationId);
        ShelfLocation l = found.get(0);
        String zone = h.zoneId == null ? null : mapper.findZone(h.zoneId).zoneCd;
        if (l.warehouseId != h.warehouseId.longValue() || zone != null && !zone.equals(l.zoneCd)) throw invalid("이 실사의 창고나 구역에 없는 로케이션입니다: " + l.locationCd);
        if (!"Y".equals(l.useYn) || l.stockBucketCd == null) throw invalid("쓰지 않거나 고객 물품을 두는 로케이션은 세지 않습니다: " + l.locationCd);
        List<String> others = mapper.findOpenStocktakesAt(List.of(locationId), h.stocktakeId, true);
        if (!others.isEmpty()) throw new BusinessException(ErrorCode.SHELF_COUNTING, "다른 실사가 세는 중인 선반입니다: " + String.join(", ", others), Map.of("stocktakeNos", others));
    }

    private Map<Long, LocationStockRow> byLot(long locationId) {
        Map<Long, LocationStockRow> m = new LinkedHashMap<>();
        for (LocationStockRow s : mapper.lockStocksAt(List.of(locationId))) m.put(s.stockLotId, s);
        return m;
    }

    private Map<Long, StocktakeLineRow> lines(long stocktakeId, long locationId) {
        Map<Long, StocktakeLineRow> m = new LinkedHashMap<>();
        for (StocktakeLineRow l : mapper.lockLines(stocktakeId, locationId)) m.put(l.stockLotId, l);
        return m;
    }

    private static StocktakeLineRow line(long stocktakeId, long locationId, long lotId) {
        StocktakeLineRow l = new StocktakeLineRow();
        l.stocktakeId = stocktakeId;
        l.warehouseLocationId = locationId;
        l.stockLotId = lotId;
        return l;
    }

    /** 라벨의 로트 번호가 있으면 그 로트(품목이 같아야 함), 없으면 품목마다 하나뿐인 로트 미상 */
    private long lot(Counted e, LocalDateTime now) {
        if (e.itemTypeCd() == null || !Set.of("SKU", "FREEBIE", "SUPPLY").contains(e.itemTypeCd()) || e.itemId() == null) throw invalid("새로 찾은 물건은 품목을 골라 주세요.");
        String no = e.stockLotNo() == null || e.stockLotNo().isBlank() ? null : e.stockLotNo().trim();
        if (no != null) {
            ShelfLotRow t = mapper.findLot(no);
            if (t == null) throw invalid("없는 로트 번호입니다: " + no);
            Key k = key(t, "");
            if (!k.itemType().equals(e.itemTypeCd()) || k.itemId() != e.itemId()) throw invalid("로트 " + no + "은(는) 다른 품목의 로트입니다.");
            return t.stockLotId;
        }
        ShelfLotRow t = mapper.findUnknownLot(e.itemTypeCd(), e.itemId());
        if (t != null) return t.stockLotId;
        if (!mapper.existsItem(e.itemTypeCd(), e.itemId())) throw invalid("없는 품목입니다: " + e.itemTypeCd() + " " + e.itemId());
        String prefix = "LT" + now.format(ReceiptService.YMD) + "-";
        names.lock(List.of("STOCK_LOT_NO:" + prefix));
        t = mapper.findUnknownLot(e.itemTypeCd(), e.itemId());
        if (t != null) return t.stockLotId;
        t = new ShelfLotRow();
        t.stockLotNo = ReceiptService.next(prefix, receipts.maxLotNo(prefix));
        if ("SKU".equals(e.itemTypeCd())) t.skuId = e.itemId(); else if ("FREEBIE".equals(e.itemTypeCd())) t.freebieItemId = e.itemId(); else t.supplyItemId = e.itemId();
        t.firstReceivedAt = now;
        mapper.insertUnknownLot(t);
        return t.stockLotId;
    }

    private StocktakeRow open(String no) {
        StocktakeRow h = mapper.lockStocktake(no);
        if (h == null) throw notFound(no);
        if (Set.of("COMPLETED", "CANCELED").contains(h.stocktakeStatusCd)) throw state("이미 끝난 실사입니다.");
        return h;
    }

    private boolean shelfOn(long warehouseId) { return mapper.lockWarehouse(warehouseId, true).get("LOCATION_STOCK_STARTED_AT") != null; }

    /** 줄을 보고 다음 상태를 정한다: 덜 셈 → 진행 중, 다른 줄이 남음 → 재실사 대기, 다 셈 → 확정 대기 */
    private String statusOf(StocktakeRow h) {
        List<StocktakeLineRow> l = mapper.lockLines(h.stocktakeId, null);
        if (l.isEmpty() || l.stream().anyMatch(x -> x.firstCountedQty == null)) return "IN_PROGRESS";
        return l.stream().anyMatch(StocktakeLineRow::needsRecount) ? "RECOUNT_WAITING" : "CONFIRM_WAITING";
    }

    private void move(StocktakeRow h, String next, String why, LocalDateTime now) {
        String before = h.stocktakeStatusCd;
        h.stocktakeStatusCd = next;
        if (h.startedAt == null && !"CANCELED".equals(next)) h.startedAt = now;
        if (mapper.updateStocktake(h) != 1) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 바꿨습니다. 다시 불러오세요.");
        if (!next.equals(before)) history.record(TABLE, h.stocktakeId, STATUS, before, next, why, now);
    }

    private static void version(StocktakeRow h, long rowVer) {
        if (h.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 바꿨습니다. 다시 불러오세요.");
    }

    private static String reason(String v) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > 167) throw invalid("사유는 1~167자입니다.");
        return s;
    }

    private static long requireAdmin() {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "실사는 관리자만 합니다.");
        return Long.parseLong(a.id());
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException notFound(String no) { return new BusinessException(ErrorCode.STOCKTAKE_NOT_FOUND, "없는 실사입니다: " + no); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.STOCKTAKE_STATE_CONFLICT, m); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.STOCKTAKE_INPUT_INVALID, m); }
}
