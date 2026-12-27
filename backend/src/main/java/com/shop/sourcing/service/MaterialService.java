package com.shop.sourcing.service;

import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.sourcing.domain.MaterialRow;
import com.shop.sourcing.mapper.MaterialMapper;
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
 * 부자재 마스터 (생산, 소싱). 지퍼, 단추, 라벨, 심지, 실처럼 옷에 들어가는 자재. 원단은 상품의 원단 마스터를 쓴다.
 * 코드는 TR + 5자리로 서버가 매기고 다시 쓰지 않는다. 등록하면 바로 사용 중이다(표의 기본값).
 * 종류와 단위는 등록한 뒤 바꾸지 않는다. 발주 수량의 뜻이 달라지기 때문이다.
 */
@Service
public class MaterialService {

    static final Set<String> KINDS = Set.of("ZIPPER", "BUTTON", "LABEL", "INTERLINING", "THREAD", "PADDING", "TAG", "OTHER");
    static final Set<String> UNITS = Set.of("EA", "M", "YD", "KG", "SET");
    static final Set<String> STOPS = Set.of("SUPPLY_ENDED", "QUALITY_ISSUE", "REPLACED", "OTHER");
    static final int MAX_SIZE = 100;

    public record NewMaterial(String materialKindCd, String materialNm, String specDesc, String colorDesc, String stockUnitCd) {}

    public record EditMaterial(long rowVer, String materialNm, String specDesc, String colorDesc, Long substituteMaterialId) {}

    private final MaterialMapper mapper;
    private final NamedLock names;
    private final Clock clock;

    public MaterialService(MaterialMapper mapper, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.names = names;
        this.clock = clock;
    }

    @Transactional
    public long register(NewMaterial f) {
        if (f.materialKindCd() == null || !KINDS.contains(f.materialKindCd())) throw invalid("부자재 종류를 골라 주세요.");
        if (f.stockUnitCd() == null || !UNITS.contains(f.stockUnitCd())) throw invalid("단위는 EA, M, YD, KG, SET 중 하나입니다.");
        MaterialRow r = new MaterialRow();
        r.materialKindCd = f.materialKindCd();
        r.stockUnitCd = f.stockUnitCd();
        texts(r, f.materialNm(), f.specDesc(), f.colorDesc());
        r.useYn = "Y";
        r.useStatusChangedAt = now();
        names.lock(List.of("MATERIAL_CD"));
        String max = mapper.maxCd();
        int n = max == null ? 1 : Integer.parseInt(max.substring(2)) + 1;
        if (n > 99999) throw new BusinessException(ErrorCode.MATERIAL_STATE_CONFLICT, "부자재 코드를 모두 썼습니다.");
        r.materialCd = "TR%05d".formatted(n);
        mapper.insert(r);
        return r.materialId;
    }

    @Transactional
    public void edit(long id, EditMaterial f) {
        MaterialRow r = lock(id, f.rowVer());
        texts(r, f.materialNm(), f.specDesc(), f.colorDesc());
        r.substituteMaterialId = substitute(id, f.substituteMaterialId());
        save(r);
    }

    /** 사용 중지. 이미 낸 발주와 자재 명세는 그대로다. 대신 쓸 부자재를 함께 적을 수 있다  */
    @Transactional
    public void stop(long id, long rowVer, String reasonCd, String reason, Long substituteId) {
        MaterialRow r = lock(id, rowVer);
        if ("N".equals(r.useYn)) throw new BusinessException(ErrorCode.MATERIAL_STATE_CONFLICT, "이미 사용 중지한 부자재입니다.");
        if (reasonCd == null || !STOPS.contains(reasonCd)) throw invalid("사용 중지 사유를 골라 주세요.");
        String cn = text(reason, 167, "상세 사유");
        if ("OTHER".equals(reasonCd) && cn == null) throw invalid("기타 사유는 상세 사유를 적어 주세요.");
        r.useYn = "N";
        r.materialStopReasonCd = reasonCd;
        r.materialStopReasonCn = cn;
        if (substituteId != null) r.substituteMaterialId = substitute(id, substituteId);
        r.useStatusChangedAt = now();
        save(r);
    }

    @Transactional
    public void resume(long id, long rowVer) {
        MaterialRow r = lock(id, rowVer);
        if ("Y".equals(r.useYn)) throw new BusinessException(ErrorCode.MATERIAL_STATE_CONFLICT, "이미 사용 중입니다.");
        r.useYn = "Y";
        r.materialStopReasonCd = null;
        r.materialStopReasonCn = null;
        r.useStatusChangedAt = now();
        save(r);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(String kindCd, String useYn, String q, int page, int size) {
        if (page < 1 || size < 1 || size > MAX_SIZE) throw invalid("쪽 번호는 1부터, 한 쪽은 " + MAX_SIZE + "건까지입니다.");
        String word = q == null || q.isBlank() ? null : q.strip(), kind = blank(kindCd), use = blank(useYn);
        if (kind != null && !KINDS.contains(kind) || use != null && !Set.of("Y", "N").contains(use)) throw invalid("조회 조건이 맞지 않습니다.");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("page", page);
        r.put("size", size);
        r.put("totalCnt", mapper.count(kind, use, word));
        r.put("items", CamelRows.all(mapper.list(kind, use, word, Math.multiplyExact(page - 1, size), size)));
        return r;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(long id) {
        Map<String, Object> r = mapper.find(id);
        if (r == null) throw notFound();
        return CamelRows.one(r);
    }

    private Long substitute(long id, Long to) {
        if (to == null) return null;
        if (to == id) throw invalid("자기 자신을 대체 부자재로 적을 수 없습니다.");
        if (!mapper.exists(to)) throw invalid("대체 부자재를 찾을 수 없습니다.");
        return to;
    }

    private static void texts(MaterialRow r, String nm, String spec, String color) {
        r.materialNm = text(nm, 34, "이름");
        if (r.materialNm == null) throw invalid("이름을 적어 주세요.");
        r.specDesc = text(spec, 67, "규격");
        r.colorDesc = text(color, 34, "색상");
    }

    private static String text(String s, int max, String label) {
        String v = blank(s);
        if (v == null) return null;
        v = v.strip();
        if (v.length() > max) throw invalid(label + "은(는) " + max + "자까지입니다.");
        return v;
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    private MaterialRow lock(long id, long rowVer) {
        MaterialRow r = mapper.lock(id);
        if (r == null) throw notFound();
        if (r.rowVer != rowVer) throw stale();
        return r;
    }

    private void save(MaterialRow r) { if (mapper.update(r) == 0) throw stale(); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException stale() { return new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 관리자가 먼저 고쳤습니다. 다시 불러와 주세요."); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.MATERIAL_INPUT_INVALID, m); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.MATERIAL_NOT_FOUND, "부자재를 찾을 수 없습니다."); }
}
