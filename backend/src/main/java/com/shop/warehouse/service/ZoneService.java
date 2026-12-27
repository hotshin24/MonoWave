package com.shop.warehouse.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.warehouse.domain.ZoneRow;
import com.shop.warehouse.mapper.ShelfMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 창고 구역 (창고). 로케이션은 (창고, 구역 코드)로 구역을 가리킨다. 구역 행은 선반 재고를 켜기 전에 모두 있어야 한다.
 * 구역 코드는 등록한 뒤 바꾸지 않는다(로케이션 코드의 앞부분). 물건이 남은 구역은 중지하지 못한다.
 */
@Service
public class ZoneService {

    static final Set<String> KINDS = Set.of("FAST_PICKING", "GENERAL_STORAGE", "RECEIVING", "PACKING", "HOLD", "DEFECTIVE", "CUSTOMER_GOODS");
    static final Set<String> STOPS = Set.of("LAYOUT_CHANGED", "MAINTENANCE", "MERGED", "OTHER");

    public record ZoneInput(String zoneCd, String zoneNm, String zoneKindCd, Integer floorVal, Integer pickSequenceSn, Integer maxPickerCnt) {}

    private final ShelfMapper mapper;
    private final Clock clock;

    public ZoneService(ShelfMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(long warehouseId) { return CamelRows.all(mapper.findZones(warehouseId)); }

    @Transactional(readOnly = true)
    public Map<String, Object> missing(long warehouseId) { return Map.of("missingZoneCds", mapper.findMissingZones(warehouseId)); }

    @Transactional
    public long add(long warehouseId, ZoneInput in) {
        if (mapper.lockWarehouse(warehouseId, true) == null) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + warehouseId);
        ZoneRow r = new ZoneRow();
        r.warehouseId = warehouseId;
        r.zoneCd = in.zoneCd() == null ? "" : in.zoneCd().trim();
        if (!r.zoneCd.matches("[A-Z0-9]{1,5}")) throw invalid("구역 코드는 영문 대문자와 숫자 1~5자입니다.");
        fill(r, in);
        if (mapper.existsZone(warehouseId, r.zoneCd)) throw duplicate(r.zoneCd);
        r.useStatusChangedAt = now();
        try {
            mapper.insertZone(r);
        } catch (DuplicateKeyException e) {   // 같은 순간에 등록한 경우
            throw duplicate(r.zoneCd);
        }
        return r.zoneId;
    }

    /** 코드 말고 나머지를 고친다 */
    @Transactional
    public void update(long zoneId, long rowVer, ZoneInput in) {
        ZoneRow r = lock(zoneId, rowVer);
        fill(r, in);
        save(r);
    }

    @Transactional
    public void stop(long zoneId, long rowVer, String reasonCd, String reasonCn) {
        ZoneRow r = lock(zoneId, rowVer);
        if ("N".equals(r.useYn)) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중지한 구역입니다.");
        if (reasonCd == null || !STOPS.contains(reasonCd)) throw invalid("중지 사유를 골라 주세요.");
        String cn = reasonCn == null || reasonCn.isBlank() ? null : reasonCn.strip();
        if ("OTHER".equals(reasonCd) && cn == null) throw invalid("기타 사유는 상세 내용을 적어야 합니다.");
        if (cn != null && cn.length() > 167) throw invalid("상세 사유는 167자까지입니다.");
        long left = mapper.sumZoneStock(r.warehouseId, r.zoneCd);
        if (left > 0) throw new BusinessException(ErrorCode.ZONE_IN_USE, "이 구역의 선반에 " + left + "개가 남아 있습니다. 먼저 다른 구역으로 옮겨 주세요.", Map.of("onHandQty", left));
        r.useYn = "N";
        r.useStatusChangedAt = now();
        r.zoneStopReasonCd = reasonCd;
        r.zoneStopReasonCn = cn;
        save(r);
    }

    @Transactional
    public void resume(long zoneId, long rowVer) {
        ZoneRow r = lock(zoneId, rowVer);
        if ("Y".equals(r.useYn)) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중인 구역입니다.");
        r.useYn = "Y";
        r.useStatusChangedAt = now();
        r.zoneStopReasonCd = null;
        r.zoneStopReasonCn = null;
        save(r);
    }

    public long warehouseOf(long zoneId) {
        ZoneRow r = mapper.findZone(zoneId);
        if (r == null) throw notFound(zoneId);
        return r.warehouseId;
    }

    private void fill(ZoneRow r, ZoneInput in) {
        String nm = in.zoneNm() == null ? "" : in.zoneNm().strip();
        if (nm.isEmpty() || nm.length() > 34) throw invalid("구역 이름은 1~34자입니다.");
        if (in.zoneKindCd() == null || !KINDS.contains(in.zoneKindCd())) throw invalid("구역 종류를 골라 주세요.");
        if (in.pickSequenceSn() != null && in.pickSequenceSn() < 1 || in.maxPickerCnt() != null && in.maxPickerCnt() < 1) throw invalid("피킹 순서와 작업 인원 한도는 1 이상입니다.");
        r.zoneNm = nm;
        r.zoneKindCd = in.zoneKindCd();
        r.floorVal = in.floorVal();
        r.pickSequenceSn = in.pickSequenceSn();
        r.maxPickerCnt = in.maxPickerCnt();
    }

    private ZoneRow lock(long zoneId, long rowVer) {
        ZoneRow r = mapper.lockZone(zoneId);
        if (r == null) throw notFound(zoneId);
        if (r.rowVer != rowVer) throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
        return r;
    }

    private void save(ZoneRow r) {
        if (mapper.updateZone(r) != 1) throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException notFound(long id) { return new BusinessException(ErrorCode.ZONE_NOT_FOUND, "없는 구역입니다: " + id); }

    private static BusinessException duplicate(String cd) { return new BusinessException(ErrorCode.ZONE_DUPLICATE, "이미 있는 구역입니다: " + cd); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.ZONE_INPUT_INVALID, m); }
}
