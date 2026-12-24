package com.shop.ai.agent;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.ai.answer.AiScreen;
import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunAllowance.Prices;
import com.shop.ai.engine.AiRunExecutor.Lane;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.tool.AiTool;
import com.shop.batch.admin.BatchAdminService;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 지금 쓸 수 있게 만든 에이전트의 정의. 지시문의 문장과 토큰 상한은 구현 명세의 [초안]이고, 고치면 새 설정 버전이 된다 */
@Component
public class AiCatalog {

    private static final String ADMIN_RULES = "관리자용 공개 예시 지침입니다. 허용된 도구와 예시 자료만 사용하고 권한·인자·응답 스키마를 따릅니다. 확인하지 못한 작업을 성공으로 말하지 않습니다.";

    private static final String FORMAT = "공개 예시 응답 JSON: text, tables, links, checkPoints, drafts, products, sources는 서버 스키마를 따른다. 자료가 없는 배열은 비워 둔다. 화면 코드: %s.".formatted(String.join(", ", Arrays.stream(AiScreen.values()).map(Enum::name).toList()));

    private static final String OPERATIONS = "공개 예시 운영 자료를 안내하는 도우미입니다. 제공된 기록만 읽고 식별자·수치·상태를 지어내지 않습니다. 실행이 필요한 작업은 등록된 권한과 도구 계약을 따릅니다.";

    private static final String DAILY_CHECK = "공개 예시의 점검 상태를 읽는 도우미입니다. NONE이나 확인하지 않은 자료를 통과로 바꾸어 말하지 않습니다. 실제 운영 검증이나 모델 품질이 확인되었다는 뜻이 아닙니다.";

    /** 도구가 도는 동안 화면에 보일 문구 */
    private static final Map<String, String> STEPS = Map.ofEntries(Map.entry("today_todo", "오늘 할 일을 조회하는 중"), Map.entry("supply_deadlines", "공급 기한을 조회하는 중"),
            Map.entry("shipment_stalls", "출고 지연을 조회하는 중"), Map.entry("hold_reasons", "주문 보류를 조회하는 중"), Map.entry("payment_exceptions", "결제 예외를 조회하는 중"),
            Map.entry("stock_search", "재고를 조회하는 중"), Map.entry("batch_run", "실행 결과를 조회하는 중"), Map.entry("batch_runs", "실행 이력을 조회하는 중"),
            Map.entry("stock_exceptions", "재고 예외를 조회하는 중"), Map.entry("recon_runs", "재고 대사를 조회하는 중"));

    /** 표의 머리글 */
    private static final Map<String, String> LABELS = Map.ofEntries(Map.entry("code", "항목"), Map.entry("count", "건수"), Map.entry("orderNo", "주문번호"), Map.entry("styleNm", "상품명"),
            Map.entry("colorNm", "컬러"), Map.entry("sizeNm", "사이즈"), Map.entry("dueDt", "공급 기한"), Map.entry("timing", "시점"), Map.entry("remainingQty", "남은 수량"), Map.entry("reason", "사유"),
            Map.entry("cancelStalled", "취소 확인 지연"), Map.entry("dispatchStalled", "출발 대기 정체"), Map.entry("cutoffMissed", "마감 넘긴 미지시"), Map.entry("cutoffTime", "당일 출고 마감"), Map.entry("cutoffPassed", "마감 지남"),
            Map.entry("kind", "구분"), Map.entry("paymentNo", "결제번호"), Map.entry("status", "상태"), Map.entry("amount", "금액"), Map.entry("raisedAt", "생긴 때"), Map.entry("warehouse", "창고"),
            Map.entry("styleNo", "품번"), Map.entry("skuNo", "SKU"), Map.entry("sku", "SKU"), Map.entry("color", "컬러"), Map.entry("size", "사이즈"), Map.entry("orderableQty", "판매 가능"), Map.entry("reservedQty", "예약"), Map.entry("allocatedQty", "할당"),
            Map.entry("runId", "실행 번호"), Map.entry("jobCd", "작업 코드"), Map.entry("jobNm", "작업"), Map.entry("startedAt", "시작"), Map.entry("endedAt", "끝"), Map.entry("targetCnt", "대상 건수"), Map.entry("failedCnt", "실패 건수"), Map.entry("errorSummary", "오류 요약"),
            Map.entry("ruleCd", "규칙"), Map.entry("meaning", "뜻"), Map.entry("screen", "확인할 화면"), Map.entry("exceptionId", "예외 번호"), Map.entry("type", "유형"), Map.entry("bookQty", "장부 수량"), Map.entry("comparedQty", "비교 수량"),
            Map.entry("differenceQty", "차이"), Map.entry("detectedAt", "발견한 때"), Map.entry("target", "대상"), Map.entry("baseDt", "기준일"), Map.entry("comparedCnt", "비교 건수"), Map.entry("differenceCnt", "차이 건수"), Map.entry("newExceptionCnt", "새 예외"));

    /** Claude Haiku 5.5, 100만 토큰당 USD. 입력이 10만 토큰을 넘으면 더 비싸므로 요청 입력을 그 아래로 막는다 (공식 문서 2026-12-24 확인) */
    private static final String MODEL = "claude-haiku-5-5";
    private static final Prices PRICES = new Prices(new BigDecimal("0.20"), new BigDecimal("0.80"), new BigDecimal("0.02"), new BigDecimal("0.25"));
    private static final LocalDate PRICE_VERIFIED = LocalDate.of(2026, 12, 24);

    private final OperationsTools operations;
    private final BatchTools batches;

    public AiCatalog(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks,
                     BatchAdminService batches, StockExceptionService exceptions, Clock clock) {
        this.operations = new OperationsTools(home, supply, queries, payments, stocks);
        this.batches = new BatchTools(batches, exceptions, guides(), clock);
    }

    public static String step(String progress) { return STEPS.getOrDefault(progress, "답을 만드는 중"); }

    /** @param vendor ANTHROPIC 또는 FAKE */
    public Map<String, AiDefinition> definitions(String vendor) {
        Map<String, AiDefinition> m = new LinkedHashMap<>();
        for (AiDefinition d : List.of(
                admin("OPERATIONS_ASSISTANT", "운영 도우미", List.of("오늘 급한 일부터 알려 주세요.", "공급 기한이 지난 주문이 있나요?", "품절된 재고를 보여 주세요."), OPERATIONS, operations.all(), 64_000, 8_000, vendor),
                admin("DAILY_CHECK_EXPLAINER", "매일 검증 해설", List.of("이 실행 결과를 설명해 주세요.", "어젯밤 실패한 작업이 있나요?"), DAILY_CHECK, batches.all(), 64_000, 8_000, vendor)))
            m.put(d.code(), d);
        return m;
    }

    private static AiDefinition admin(String code, String name, List<String> examples, String instruction, List<AiTool> tools, long input, long output, String vendor) {
        Caps full = new Caps(8, 12, input, output, input, 3_000, BigDecimal.ZERO, PRICES);
        Caps caps = new Caps(8, 12, input, output, input, 3_000, full.fullCost(), PRICES);   // 비용 상한 = 토큰을 끝까지 쓸 때의 금액
        return new AiDefinition(code, name, examples, true, Lane.REALTIME, "ADMIN", ADMIN_RULES + FORMAT + instruction, tools, LABELS, Map.of(), caps, 0,
                vendor, MODEL, Options.DEFAULT, RESULT, AiRunLoop.Timing.initial(), PRICE_VERIFIED);
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties, "required", properties.keySet().stream().sorted().toList(), "additionalProperties", false);
    }

    private static Map<String, Object> array(Map<String, Object> items) { return Map.of("type", "array", "items", items); }

    private static final Map<String, Object> TEXT = Map.of("type", "string");

    /** 마지막 답의 모양 (구현 명세 2장) */
    private static final Map<String, Object> RESULT = object(Map.of("text", TEXT,
            "tables", array(object(Map.of("ref", TEXT, "title", TEXT, "columns", array(TEXT), "rows", array(Map.of("type", "integer"))))),
            "links", array(TEXT), "checkPoints", array(TEXT), "drafts", array(object(Map.of("field", TEXT, "value", TEXT))),
            "products", array(object(Map.of("styleNo", TEXT, "why", TEXT))), "sources", array(TEXT)));

    /** 매일 검증 규칙과 재고 예외 유형의 뜻. 원본은 */
    static Map<String, BatchTools.Guide> guides() {
        try (InputStream in = AiCatalog.class.getResourceAsStream("/ai/rule_guide.tsv")) {
            Map<String, BatchTools.Guide> m = new LinkedHashMap<>();
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).filter(l -> !l.isBlank()).map(l -> l.split("\t", -1)).forEach(c ->
                    m.putIfAbsent(c[1], new BatchTools.Guide(c[2], c[3].equals("-") ? null : c[3])));
            return m;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
