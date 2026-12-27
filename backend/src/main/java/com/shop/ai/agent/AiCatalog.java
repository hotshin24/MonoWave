package com.shop.ai.agent;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.ai.answer.AiAnswerReader.DraftField;
import com.shop.ai.answer.AiScreen;
import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunAllowance.Prices;
import com.shop.ai.engine.AiRunExecutor.Lane;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.tool.AiTool;
import com.shop.batch.admin.BatchAdminService;
import com.shop.common.code.CodeCache;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleAdminService;
import com.shop.stat.StatProperties;
import com.shop.stat.service.StatService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 에이전트 등록 목록: 어느 에이전트가 어느 도구를 쓰고 누가 시작할 수 있는가. 지시문과 이름표는 resources/ai, 토큰 상한은 구현 명세의 [초안]이고, 고치면 새 설정 버전이 된다 */
@Component
public class AiCatalog {

    /** 답의 형식은 엔진의 약속이라 지시문 뒤에 붙인다 */
    private static final String FORMAT = "공개 예시 응답 JSON: text, tables, links, checkPoints, drafts, products, sources는 서버 스키마를 따른다. 자료가 없는 배열은 비워 둔다. 화면 코드: %s.".formatted(String.join(", ", Arrays.stream(AiScreen.values()).map(Enum::name).toList()));

    private static final String CUSTOMER_FORMAT = "Public example JSON: text, tables, links, checkPoints, drafts, products, sources, choices follow the supplied schema. Use only product facts from tool results; leave unsupported arrays empty.";

    /** 답은 소리 내어 읽힌다. 화면 동작의 값은 서버가 채우므로 모델은 무엇을 할지와 품번만 적는다 */
    private static final String VOICE_FORMAT = "공개 음성 응답 JSON: text, products, actions, choices, tables, links, checkPoints, drafts, sources는 서버 스키마를 따른다. 실행하지 않은 일을 했다고 말하지 않는다.";

    private static final String PHOTO_FORMAT = "Public photo example: imageFeatures follows the supplied schema. type: %s. color: %s. fit: %s. pattern: %s. Unknown features are null.".formatted(words(com.shop.ai.answer.PhotoWords.TYPES), words(com.shop.ai.answer.PhotoWords.COLORS), words(com.shop.ai.answer.PhotoWords.FITS), words(com.shop.ai.answer.PhotoWords.PATTERNS));

    private static final String OUTFIT_FORMAT = "Public outfit example JSON: outfitSet is the chosen set ID or null when no choices exist. products remains empty. Use only the supplied product facts.";

    /** 차례를 정해야 지시문의 해시가 서버마다 같다 */
    private static String words(java.util.Set<String> s) { return String.join(", ", new java.util.TreeSet<>(s)); }

    /** 도구 이름. 답의 출처와 "조회 중" 표시에 쓴다. 고객 도구는 영어 */
    public static final Map<String, String> TOOL_NAMES = Map.ofEntries(Map.entry("today_todo", "오늘 할 일"), Map.entry("supply_deadlines", "공급 기한"), Map.entry("shipment_stalls", "출고 지연"),
            Map.entry("hold_reasons", "주문 보류"), Map.entry("payment_exceptions", "결제 예외"), Map.entry("stock_search", "재고"), Map.entry("batch_run", "배치 실행 결과"), Map.entry("batch_runs", "배치 실행 이력"), Map.entry("data_checks", "자료 검증 결과"),
            Map.entry("copy_sentences", "상품의 글"), Map.entry("price_requests_review", "여러 가격 변경 요청 점검"), Map.entry("order_status", "주문 상태"), Map.entry("open_shipments", "진행 중인 출고"), Map.entry("warehouse_stock", "창고별 재고"), Map.entry("selling_short", "잘 팔리는데 모자란 재고"), Map.entry("open_refunds", "끝나지 않은 환불"), Map.entry("inquiry_status", "고객 문의"),
            Map.entry("stock_exceptions", "재고 예외"), Map.entry("recon_runs", "재고 대사"), Map.entry("sales_stat", "매출 통계"), Map.entry("product_stat", "상품 통계"), Map.entry("member_stat", "가입·탈퇴 통계"), Map.entry("assumed_profit", "매출총이익 가정 계산"),
            Map.entry("attribution_stat", "유입 경로 통계"), Map.entry("simulate_sales", "전체 매출 시뮬레이션"), Map.entry("simulate_product", "상품 시뮬레이션"), Map.entry("price_requests", "가격 변경 요청 목록"), Map.entry("price_request", "가격 변경 요청"), Map.entry("style_prices", "상품 가격 이력"), Map.entry("style_facts", "상품의 재고와 판매량"), Map.entry(SecurityTools.CHECK, "보안 신호"), Map.entry(SecurityTools.COMPARE, "보안 신호의 기간 비교"), Map.entry(SecurityTools.DAILY, "보안 신호의 날짜별 건수"),
            Map.entry("styles", "상품 목록"), Map.entry("style_info", "상품 등록 내용"), Map.entry("scan_copy", "상품 문구 점검"), Map.entry("check_notice", "상품 고시 점검"),
            Map.entry("check_price_display", "가격 표시 점검"), Map.entry("search_docs", "설계 기록 찾기"), Map.entry("read_doc", "설계 기록"), Map.entry("product_info", "Product details"), Map.entry("compare_products", "Product comparison"), Map.entry("find_products", "Product search"), Map.entry("outfit_sets", "Outfit sets"), Map.entry("choose_item", "Item to add"));

    public static final String SECURITY = "SECURITY_ANALYST";

    /** 글을 쓰지 않고 항목만 고르는 도우미의 문장표. 여기에 있으면 지시문의 답 형식, 답의 모양, 답 검사가 모두 이 방식으로 바뀐다 */
    private static final Map<String, com.shop.ai.answer.AiPhrases> PHRASES = Map.of("PRICE_REVIEW", new PricePhrases(), "AD_LABEL_REVIEW", new AdPhrases());
    /** 화면이 부르는 이름 → 그 도우미. 글로 묻는 것은 도우미 하나의 다른 쓰임이라 새 코드(DB의 값)를 만들지 않는다 */
    public static final Map<String, String> QUESTIONS = Map.of("AD_LABEL_ASK", "AD_LABEL_REVIEW");
    /** 고르는 답에 의견 칸을 둘 때만 붙인다 */
    private static final String NOTE_FORMAT = "공개용 응답 형식 예시입니다. 응답 스키마와 일치하는 JSON을 출력하고, 근거가 없는 배열은 비워 두세요. Response keys: action actions additionalProperties afterApplyEndAt afterCostAmt afterCostDiffAmt afterCostFromFirstAmt ageDays allStyleCnt allocatedQty among amount anyOf appliedAt applyEndAt applyFailedAt applyStartAt approval approvalBasis approvalDecidedAt approvalRequired approvalStatus approvalStatusCd area array askToRemove assumedCostAmt assumedCostRt assumedNetSalesAmt assumedProfitAmt assumedProfitDiffAmt assumedProfitRt assumedProfitRtDiff assumed_profit assumption attribution_stat avoidColors baseAfterCostAmt baseAmt baseDt baseFee basePrice basis batch_run batch_runs beforeApplyEndAt beforeEndAt bestDate bestNetSales bookQty breakEvenAfterCostRt breakEvenRt campaignNm cancelPart cancelStalled canceled canceledAmt canceledDiff canceledQty canceledRt canceledShareRt candidateCount cannotFilterBy care categories category cause changeCnt changedBy channel channels checkPoints check_notice check_price_display checkedRuleCnt checks checksOnly choices choose_item cm code color colorNm colorOptions colors columns compare compareFrom compareNote compareTo compare_products comparedCnt comparedQty content copy_sentences costRt count countOnlyRuleCnt couponDiscountAmt coverageNote currentPrice cutAmt cutoffMissed cutoffPassed cutoffTime dailyNetSales data_checks date dayCnt days decidedAt deliveryFee deliveryFeeAmt description designerNote detail detectedAt differenceCm differenceCnt differenceQty differences discount discountDiff discountGivenAmt discountRt discountShareRt dispatchStalled domain domains drafts dropped dueDt dueTodayCnt employeeDiscountAmt emptyField emptyNote endAt endChanges endedAt enum errorSummary exceptionId exclude failed failedCnt false field fields find_products firstDetectedAt firstSoldOut firstSoldOutDt firstStyleNo fit flagged found freeFrom from fromFirstPlanAmt gender gradeDiscountAmt group groupBy guestNetSalesAmt guestPaidOrderCnt heightCm hold_reasons id imageFeatures inStock inquiry_status integer item items jobCd jobNm joinCnt joinRt keyCd keyId keyNm keyVal keyword kind knownExceptionCnt lastAt lastDetectedAt lateCnt leftAmt limit limitRt line links listPrice liveDate look looks low lowestIn20Days materials maxDiscountRt maxPrice maxRequestedDiscountRt maxRows meaning measurements mediumNm member_stat menu metaDescription metaTitle minPrice missing missingCnt missingDates modelInfo more moreThanCounted movers name names neededQty neededQtyChangeRt needs netQty netSales netSalesAmt netSalesDiff netSalesDiffRt netSalesShareRt new newExceptionCnt newPrice newPrices noFilter noResultAreas normalQty notApplied notBuiltCnt note notice null object ok oldestDueDt oldestResultAt onSale openExceptionCnt open_refunds open_shipments options order orderAmt orderCnt orderCntDiff orderCntDiffRt orderNo orderPart orderQty order_status orderableQty otherPlannedCnt outfitSet outfit_sets overLimit overLimitStyleCnt overRuleCnt overdueCnt overdueDays page paidAmt paidDiff paidOrderCnt paidShareRt params part partNm passedCnt pastPassedCnt pattern paymentAmt paymentCnt paymentMethodDiscountAmt paymentNo payment_exceptions perOrderAmt perOrderDiff perOrderPart period picks piece plan plannedCnt prefer previousCanceled previousCount previousDailyNetSales previousFrom previousNetSales previousNote previousOrderCnt previousPaidAmt previousPerOrderAmt previousSalesAmt previousTo price priceBelow priceChangeAmt priceChangeReasonCd priceHistId priceRowTypeCd price_request price_requests price_requests_review problem productSalesAmt product_info product_stat products projectedQty projectedSalesAmt promotionDiscountAmt properties qty qtyChangeRt question raisedAt rank rankNote readStyleCnt read_doc ready reason recon_runs recons ref refundAmt refundCnt refundTotalAmt relaxed remainingCount remainingQty removedByShopper requestDefaultDiscountLimitRt requestNo requestedAt required reservedQty resultAt returnAt returnNote returnPrice returnedQty returnedRt revokedAt row rowVer rows rule ruleCd ruleCnt rules runId salePriceAmt saleStatus salesAmt salesAmtDiff salesAmtDiffRt salesChannelCd salesDiffAmt salesDiffRt salesDt sales_stat sameQtyAfterCostAmt sameQtyAfterCostDiffAmt sameQtyDiffAmt sameQtyDiffRt sameQtySalesAmt scan_copy scope screen search_docs section sections security_check security_compare security_daily segment sellOutAmt sellOutQty selling_short sentence sentenceCnt setPriceAmt shipment_stalls shownPrice signals simulate_product simulate_sales size sizeNm sizeOptions sizes sizesInStock skipped sku skuCnt skuId skuNo snippet soldOut soldOutCnt soldOutCount soldPeriod soldQty sort sortBy sortNote source sourceNm sources stage stalledCnt startAt startedAt statDt state status statusCd stockExceptions stockLimitedAmt stock_exceptions stock_search string style styleCnt styleColorId styleId styleLimitRt styleMaxDiscountRt styleNm styleNo styleNos style_facts style_info style_prices styles stylingTip summary summaryDesc supply_deadlines tables target targetAmt targetCnt targetSalesManwon targetSalesRt targetStyleCnt text timing title to today_todo todo topBy topByQty topBySales topRank total totalCount true type unchecked uncheckedAreaCnt unconfirmedDays unit unknown unread unsaidNote unverifiedCnt urgency value verdict violatedCnt violations waitingForMe warehouse warehouse_stock why withdrawalConfirmedCnt withdrawn withdrawnCnt withheldNote withinRuleCnt withoutColors word words";

    /** 회의실의 규칙이 직접 읽는 것 : 상품 하나의 재고 모두, 가격 변경 요청 하나, 오늘의 검사 실행. 모델에는 주지 않는다 */
    public Map<String, AiTool> meetingReads() {
        return java.util.stream.Stream.of(java.util.stream.Stream.of(operations.wholeStock()), prices.all().stream().filter(t -> t.name().equals("price_request") || t.name().equals("price_requests")), batches.all().stream().filter(t -> t.name().equals("batch_runs")),
                        simulation.all().stream().filter(t -> t.name().equals("simulate_product"))).flatMap(s -> s)
                .collect(java.util.stream.Collectors.toMap(AiTool::name, t -> t));
    }

    /** 매일 검증과 재고 대사의 작업 코드 */
    public static java.util.Set<String> checkJobs() { return BatchTools.CHECK_JOBS; }

    public static com.shop.ai.answer.AiPhrases phrases(String agentCd) { return PHRASES.get(agentCd); }

    /** Claude Haiku 5.5, 100만 토큰당 USD. 입력이 10만 토큰을 넘으면 더 비싸므로 요청 입력을 그 아래로 막는다 (공식 문서 2026-12-24 확인) */
    private static final String MODEL = "claude-haiku-5-5";
    private static final Prices PRICES = new Prices(new BigDecimal("0.20"), new BigDecimal("0.80"), new BigDecimal("0.02"), new BigDecimal("0.25"));
    private static final LocalDate PRICE_VERIFIED = LocalDate.of(2026, 12, 24);

    /** 고객 화면의 표 머리. 고객 화면의 말은 영어다 */
    private static final Map<String, String> CUSTOMER_LABELS = Map.ofEntries(Map.entry("styleNo", "Style no."), Map.entry("styleNm", "Product"), Map.entry("category", "Category"), Map.entry("fit", "Fit"), Map.entry("materials", "Materials"),
            Map.entry("measurements", "Measurements"), Map.entry("modelInfo", "Model"), Map.entry("colors", "Colors"), Map.entry("deliveryFee", "Delivery fee"), Map.entry("size", "Size"), Map.entry("part", "Part code"), Map.entry("partNm", "Measured part"),
            Map.entry("piece", "Piece"), Map.entry("cm", "This product (cm)"), Map.entry("differenceCm", "Difference (cm)"), Map.entry("inStock", "In stock"), Map.entry("price", "Price (KRW)"), Map.entry("sizesInStock", "Sizes in stock"),
            Map.entry("discountRt", "Discount (%)"), Map.entry("summary", "Summary"), Map.entry("note", "Note"));
    private static final Map<String, String> LABELS = new LinkedHashMap<>(), UNITS = new LinkedHashMap<>();
    static {
        AgentTexts.labels().forEach((k, v) -> {
            LABELS.put(k, v.name());
            if (v.unit() != null) UNITS.put(k, v.unit());
        });
    }

    private final OperationsTools operations;
    private final BatchTools batches;
    private final StatTools stats;
    private final PriceTools prices;
    private final StyleFactTools facts;
    private final StyleTools styles;
    private final SizeTools sizes;
    private final AdReviewChecks review;
    private final FindTools find;
    private final SimulationTools simulation;
    private final BagTools bag;
    private final com.shop.ai.outfit.OutfitTools outfits;
    /** 스위치가 꺼졌으면 null */
    private final SecurityTools security;

    /** 자료 검증 도구와 보안 분석 없이 만든다 (DB 없는 시험) */
    public AiCatalog(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks,
                     BatchAdminService batches, StockExceptionService exceptions, StatService stats, StatProperties statProps, PriceChangeService prices,
                     StyleAdminService styles, ProductQueryService products, com.shop.ai.search.ProductSearch search, com.shop.stat.service.SimulationService simulation, CodeCache codes, Clock clock) {
        this(home, supply, queries, payments, stocks, batches, exceptions, stats, statProps, prices, styles, products, search, simulation, codes, clock, null, null, null, "", com.shop.ai.tool.PrivateMembers.none());
    }

    /**
     * @param securityOpen 보안 분석의 1:1을 연다 (shop.ai.security-open). 글자 그대로 true일 때만 켜지고, 꺼지면 등록하지 않는다:
     * 다른 도우미와 회의실의 설정이 한 글자도 달라지지 않는다
     */
    @org.springframework.beans.factory.annotation.Autowired
    public AiCatalog(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks,
                     BatchAdminService batches, StockExceptionService exceptions, StatService stats, StatProperties statProps, PriceChangeService prices,
                     StyleAdminService styles, ProductQueryService products, com.shop.ai.search.ProductSearch search, com.shop.stat.service.SimulationService simulation, CodeCache codes, Clock clock, com.shop.ops.IntegrityService integrity,
                     com.shop.security.SecurityReports security, com.shop.admin.service.AdminAuthorization authz,
                     @org.springframework.beans.factory.annotation.Value("${shop.ai.security-open:}") String securityOpen, com.shop.ai.tool.PrivateMembers hidden) {
        this.security = "true".equals(securityOpen) ? new SecurityTools(security, authz, clock) : null;
        this.operations = new OperationsTools(home, supply, queries, payments, stocks, codes, hidden);
        this.batches = new BatchTools(batches, exceptions, guides(), codes, clock, integrity);
        this.stats = new StatTools(stats, statProps, codes, clock);
        this.prices = new PriceTools(prices, styles, codes, clock);
        this.facts = new StyleFactTools(simulation, styles);
        this.styles = new StyleTools(styles, codes);
        this.sizes = new SizeTools(products, codes);
        this.review = new AdReviewChecks(styles, products, prices, codes, clock);
        this.find = new FindTools(products, search);
        this.simulation = new SimulationTools(simulation);
        this.bag = new BagTools(products);
        this.outfits = new com.shop.ai.outfit.OutfitTools(products, new com.shop.ai.outfit.Outfits(products, search, clock));
    }

    public static String step(String progress, boolean forAdmin) {
        String name = TOOL_NAMES.get(progress);
        return forAdmin ? name == null ? "답을 만드는 중" : name + " 조회 중" : name == null ? "Preparing your answer" : "Checking: " + name;
    }

    /** 질문 앞에 붙일 지금의 자료를 읽는 조회. 없으면 null. 자주 바뀌어 설정 버전에 넣지 않는다 */
    public java.util.concurrent.Callable<String> context(String agentCd, com.shop.common.web.SalesChannel channel) { return java.util.Set.of("PRODUCT_FINDER", "VOICE_SHOPPING", "IMAGE_PRODUCT_FINDER").contains(agentCd) ? () -> find.categories(channel) : null; }

    public AdReviewChecks review() { return review; }

    /** @param vendor ANTHROPIC 또는 FAKE */
    public Map<String, AiDefinition> definitions(String vendor) { return definitions(vendor, java.util.Set.of()); }

    /** @param note 의견 칸을 켠 서비스({@link NoteServices}). 고르기만 하는 도우미에게 의견 한두 문장을 쓰게 한다. 서버가 문장마다 거른 것만 "AI 의견"으로 따로 보인다 */
    public Map<String, AiDefinition> definitions(String vendor, java.util.Set<String> note) {
        Map<String, AiDefinition> all = base(vendor);
        if (!note.isEmpty()) all.replaceAll((code, d) -> !note.contains(code) ? d : d.question() != null ? d.withQuestion(more(d.question(), NOTE_FORMAT, "note", MAYBE)) : phrases(code) != null ? more(d, NOTE_FORMAT, "note", MAYBE) : d);
        return all;
    }

    private Map<String, AiDefinition> base(String vendor) {
        List<AiTool> forOperations = new ArrayList<>(operations.all());
        forOperations.add(stats.all().stream().filter(t -> t.name().equals("sales_stat")).findFirst().orElseThrow());
        List<AiTool> forDraft = styles.all(), forStats = stats.all(), forSimulation = simulation.all();
        // 상품 이름으로 품번을 찾게 한다. 시작할 수 있는 권한은 넓히지 않는다: 상품만 볼 수 있는 관리자에게 시뮬레이터를 열지 않는다
        List<AiTool> withNames = java.util.stream.Stream.concat(forSimulation.stream(), forDraft.stream().filter(t -> t.name().equals("styles"))).toList();
        Map<String, AiDefinition> m = new LinkedHashMap<>();
        for (AiDefinition d : List.of(
                admin("OPERATIONS_ASSISTANT", "운영 도우미", List.of("오늘 급한 일부터 알려 주세요.", "공급 기한이 지난 주문이 있나요?", "품절된 재고를 보여 주세요."), forOperations, readMenus(forOperations), Map.of(), 64_000, 8_000, vendor),
                admin("DAILY_CHECK_EXPLAINER", "매일 검증 해설", List.of("이 실행 결과를 설명해 주세요.", "어젯밤 실패한 작업이 있나요?", "주문, 결제, 재고 자료에 문제가 있나요?"), batches.all(), List.of("SYS_BATCH:READ"), Map.of(), 64_000, 8_000, vendor),
                admin("SALES_ANALYST", "매출 분석", List.of("지난 7일 매출을 앞 기간과 비교해 주세요.", "많이 팔린 상품을 알려 주세요."), forStats, readMenus(forStats), Map.of(), 64_000, 8_000, vendor),
                admin("BUSINESS_SIMULATOR", "경영 시뮬레이터", List.of("세 안을 견줘 주세요.", "빠뜨린 점이 있나요?"), withNames, readMenus(forSimulation), Map.of(), 64_000, 8_000, vendor),
                admin("PRICE_REVIEW", "가격 결재 도우미", List.of("이 요청에서 확인할 점을 정리해 주세요.", "내가 결재할 요청이 있나요?"), java.util.stream.Stream.concat(prices.all().stream(), java.util.stream.Stream.of(facts.facts())).toList(), List.of("PRD_PRICE_CHANGE:READ"), Map.of(), 64_000, 8_000, vendor),
                admin("PRODUCT_DRAFT", "상품 등록 도우미", List.of("빠진 항목을 알려 주세요.", "요약 설명 초안을 써 주세요."), forDraft, List.of("PRD_STYLE:WRITE"), DRAFTS, 64_000, 8_000, vendor),
                review("AD_LABEL_REVIEW", "표시·광고 점검", List.of("이 상품의 문구, 고시, 할인 표시를 점검해 주세요."), review.all(), vendor)
                        .withQuestion(questions("AD_LABEL_REVIEW", "표시·광고 질문", "AD_LABEL_ASK", review.asks(), 64_000, 8_000, vendor)),
                define("PRODUCT_FINDER", "Product Finder", List.of("Show me wool coats under ₩2,000,000 for work.", "I need a gift. A hat or a scarf, please."), false, "CUSTOMER", List.of(find.find(), sizes.compare(), sizes.info()), List.of(), Map.of(), 64_000, 4_000, vendor),
                define("SIZE_HELPER", "Size Helper", List.of(), false, "CUSTOMER", List.of(sizes.info()), List.of(), Map.of(), 64_000, 4_000, vendor).asking(SIZE_TOPICS),
                more(define("VOICE_SHOPPING", "Voice Shopping", List.of("검은색 코트 보여 줘", "M으로 하나 담아 줘"), false, "CUSTOMER", List.of(find.find(), sizes.info(), bag.choose()), List.of(), Map.of(), 64_000, 4_000, vendor), VOICE_FORMAT,
                        "actions", array(object(Map.of("type", TEXT, "styleNo", Map.of("type", List.of("string", "null")))))),
                more(define("IMAGE_PRODUCT_FINDER", "Search with a photo", List.of("Find something like this.", "Like this, but under ₩1,000,000."), false, "CUSTOMER", List.of(find.find(), sizes.compare(), sizes.info()), List.of(), Map.of(), 64_000, 4_000, vendor), PHOTO_FORMAT,
                        "imageFeatures", Map.of("anyOf", List.of(object(Map.of("type", MAYBE, "color", MAYBE, "fit", MAYBE, "pattern", MAYBE)), Map.of("type", "null")))),
                more(define("STYLIST", "Stylist", List.of("A men's weekend outfit, up to ₩800,000.", "A dress and shoes for a dinner, under ₩1,000,000."), false, "CUSTOMER", List.of(outfits.sets(), sizes.info()), List.of(), Map.of(), 64_000, 4_000, vendor), OUTFIT_FORMAT,
                        "outfitSet", MAYBE)))
            m.put(d.code(), d);
        if (security != null) m.put(SECURITY, security(vendor));
        m.put("OPERATIONS_MEETING", meeting(m, vendor));
        return m;
    }

    /** 이름표와 단위를 따로 둔다: 함께 쓰는 표에 더하면 다른 도우미의 설정 해시가 모두 바뀌어 사용을 다시 시작해야 한다. 세는 말은 신호마다 달라 단위를 주지 않는다 */
    private AiDefinition security(String vendor) {
        AiDefinition d = admin(SECURITY, "보안 분석", List.of("요즘 보안에서 신경 쓸 일이 있어요?", "지난주와 그 앞 주를 견주면 로그인 실패가 늘었나요?", "이번 달 보안 점검 보고서를 만들어 주세요."), security.all(), List.of("SYS_PII_ACCESS_LOG:READ"), Map.of(), 64_000, 8_000, vendor);
        Map<String, String> labels = new LinkedHashMap<>(LABELS);
        labels.putAll(Map.of("code", "신호 코드", "name", "신호", "area", "영역", "verdict", "판정", "basis", "세는 기준", "lastAt", "마지막 시각",
                "overRuleCnt", "기준을 넘은 규칙", "withinRuleCnt", "넘지 않은 규칙", "countOnlyRuleCnt", "건수만 있는 규칙", "uncheckedAreaCnt", "권한이 없거나 조회하지 못한 영역"));
        labels.putAll(Map.of("rule", "규칙", "previousCount", "앞 기간의 수", "changeCnt", "달라진 수", "unit", "세는 말", "cause", "가능한 원인", "unknown", "이 자료로 알 수 없는 것", "action", "확인할 일", "screen", "처리할 화면", "date", "날짜"));
        return new AiDefinition(d.code(), d.name(), d.examples(), d.forAdmin(), d.lane(), d.budgetType(), d.instruction(), d.tools(), d.startPermissions(), labels, Map.of(), d.drafts(), d.caps(), d.childLimit(),
                d.vendor(), d.model(), d.options(), d.resultSchema(), d.timing(), d.priceVerified());
    }

    /** 사이즈 도우미가 받는 물음 전부. 고객을 가리키는 말이 없어 누가 눌러도 같다 (치수-한계 B) */
    static final Map<String, String> SIZE_TOPICS = Map.of(
            "FIT", "Explain how this product is cut and what its garment measurements mean.",
            "FABRIC", "Explain what this product's materials are generally like to wear.",
            "HOW_TO_MEASURE", "Explain which parts are useful to compare for this product and how to measure clothes laid flat.",
            "MODEL", "Tell the model's height and the size the model wears.");
    /** 답 칸 하나를 더한 정의. 음성은 답 모양을 스스로 다 적었고, 나머지는 공통 모양 뒤에 그 칸만 잇는다 */
    private static AiDefinition more(AiDefinition d, String format, String key, Map<String, Object> schema) {
        @SuppressWarnings("unchecked") Map<String, Object> all = new LinkedHashMap<>((Map<String, Object>) d.resultSchema().get("properties"));
        all.put(key, schema);
        return new AiDefinition(d.code(), d.name(), d.examples(), d.forAdmin(), d.lane(), d.budgetType(), (d.voice() ? AgentTexts.system(d.code()) : d.instruction()) + format, d.tools(), d.startPermissions(), d.labels(), d.units(), d.drafts(), d.caps(), d.childLimit(),
                d.vendor(), d.model(), d.options(), object(all), d.timing(), d.priceVerified());
    }

    /** 시험 환경에서만 등록한다. 한 명의 상한은 40단계(키보드 전용 50), 10분, 누적 12만/8천. 모델 호출 상한은 단계와 같다 */
    public AiDefinition virtualCustomer(String vendor) {
        Caps full = new Caps(48, 0, 96_000, 8_000, 32_000, 2_400, BigDecimal.ZERO, PRICES);
        AiRunLoop.Timing t = AiRunLoop.Timing.initial();
        String says = AgentTexts.system("VIRTUAL_CUSTOMER").replace("this customer: {persona}. Your task: {task}.", "the customer described in the input, to do the task given there.");
        return new AiDefinition("VIRTUAL_CUSTOMER", "가상 고객 시험", List.of(), true, Lane.BACKGROUND, "TEST", says, List.of(), List.of("SYS_AI:READ"), Map.of(), Map.of(), Map.of(),
                new Caps(48, 0, 96_000, 8_000, 32_000, 2_400, full.fullCost(), PRICES), 4, vendor, MODEL, new Options(null, true), STEP,
                new AiRunLoop.Timing(t.maxRetries(), t.retryMin(), t.retryMax(), t.modelTimeout(), java.time.Duration.ofMinutes(10)), PRICE_VERIFIED);
    }

    /** 초안을 쓸 수 있는 칸. 이름은 style_info의 칸, 글자 수는 저장할 때의 한도와 같다 */
    private static final Map<String, DraftField> DRAFTS = Map.of("summaryDesc", new DraftField("요약 설명", 333), "designerNote", new DraftField("디자이너 노트", 667), "stylingTip", new DraftField("스타일링 팁", 667),
            "metaTitle", new DraftField("검색 노출 제목", 66), "metaDescription", new DraftField("검색 노출 설명", 166));

    private static AiDefinition admin(String code, String name, List<String> examples, List<AiTool> tools, List<String> start, Map<String, DraftField> drafts, long input, long output, String vendor) {
        return define(code, name, examples, true, "ADMIN", tools, start, drafts, input, output, vendor);
    }

    /** 설계·아키텍처 검토 (#21). 자료(색인)가 있는 서버에서만 등록한다. 도구마다 최고 관리자인지 다시 확인한다 (켜기-문서 A) */
    public AiDefinition designDoc(List<AiTool> tools, String vendor) {
        return admin("DESIGN_DOC", "설계·아키텍처 검토", List.of("비교 기준가는 왜 20일로 정했나요?", "환불 관련 표가 서로 어떻게 이어지나요?"), tools, readMenus(tools), Map.of(), 64_000, 8_000, vendor);
    }

    /** 부모 1 + 자식 3. 도구는 서버가 직접 돌리고 모델은 부르지 않는다. 몫은 부모와 자식이 함께 쓴다: 자식마다 한 번 묻고 한 번까지 다시 */
    private static AiDefinition review(String code, String name, List<String> examples, List<AiTool> tools, String vendor) {
        Caps full = new Caps(6, 10, 96_000, 8_000, 32_000, 2_400, BigDecimal.ZERO, PRICES);
        return new AiDefinition(code, name, examples, true, Lane.REALTIME, "ADMIN", AgentTexts.system(code) + ReviewLooks.FORMAT, tools, List.of("PRD_STYLE:READ"), LABELS, UNITS, Map.of(),
                new Caps(6, 10, 96_000, 8_000, 32_000, 2_400, full.fullCost(), PRICES), 3, vendor, MODEL, new Options("low", false), ReviewLooks.result(), AiRunLoop.Timing.initial(), PRICE_VERIFIED);
    }

    /** 점검 도우미에게 글로 묻는 쓰임. 지시문의 파일만 다르고 고르는 답은 가격 심사와 같다 */
    private static AiDefinition questions(String code, String name, String text, List<AiTool> tools, long input, long output, String vendor) {
        AiDefinition d = define(code, name, List.of(), true, "ADMIN", tools, List.of("PRD_STYLE:READ"), Map.of(), input, output, vendor);
        return new AiDefinition(code, name, List.of(), true, d.lane(), d.budgetType(), AgentTexts.system(text) + pickFormat(phrases(code)), d.tools(), d.startPermissions(), d.labels(), d.units(), d.drafts(), d.caps(), 0, vendor, d.model(), d.options(), d.resultSchema(), d.timing(), d.priceVerified());
    }

    /** 운영 회의실 (켜기-회의 A): 도구가 없는 총괄 하나와 자식 넷까지. 한 부분이라도 볼 수 있으면 시작할 수 있고, 볼 수 없는 부분은 실행하지 않는다. 모델은 다시 부르는 것까지 */
    private static AiDefinition meeting(Map<String, AiDefinition> all, String vendor) {
        List<String> start = List.of("SALES_ANALYST", "OPERATIONS_ASSISTANT", "PRICE_REVIEW", "DAILY_CHECK_EXPLAINER").stream().flatMap(c -> all.get(c).startPermissions().stream()).distinct().sorted().toList();
        // 한 번 답 2,400: 12-27의 실제 회의에서 도우미의 답이 1,600에서 잘렸다. 합계 16,000은 넷이 함께 떠서 저마다 도구를 고르고(400) 끝까지 답하는 몫(2,400)에 나누기 1,000, 종합 1,500, 끊긴 호출 하나를 더한 것이다. DB의 최대 40,000까지 올리지 않는다 (V374)
        Caps full = new Caps(24, 16, 96_000, 8_000, 32_000, 2_400, BigDecimal.ZERO, PRICES);
        return new AiDefinition("OPERATIONS_MEETING", "운영 회의실", List.of("오늘 아침 회의를 준비해 주세요. 급한 일, 밤사이 검증 결과, 최근 7일 매출을 정리해 주세요.", "지난주 매출을 앞 주와 비교하고 확인할 상품을 정리해 주세요.", "결재할 가격 변경 요청과 그 상품의 재고, 판매 순위를 함께 정리해 주세요."),
                true, Lane.REALTIME, "ADMIN", AgentTexts.system("OPERATIONS_MEETING"), List.of(), start, LABELS, UNITS, Map.of(),
                new Caps(24, 16, 96_000, 8_000, 32_000, 2_400, full.fullCost(), PRICES), 4, vendor, MODEL, new Options(null, true), RESULT, AiRunLoop.Timing.initial(), PRICE_VERIFIED);
    }

    private static AiDefinition define(String code, String name, List<String> examples, boolean forAdmin, String budget, List<AiTool> tools, List<String> start, Map<String, DraftField> drafts, long input, long output, String vendor) {
        // 모델이 생각하는 데 쓴 토큰도 답의 몫에 든다. 12-27의 첫 실제 호출에서 1,200으로는 답이 모두 잘렸다. 실행의 합계 8,000은 DB의 제약이다
        int reply = (int) Math.min(output, 4_000);
        // 끊긴 호출은 요금이 나갔을 수 있어 답 몫이 그대로 묶인다. 고객 도우미는 답 하나가 몫을 다 잡으므로 한 번 더 둔다: 끊기면 한 번 다시 부른다 (결정 대기 52번)
        long total = forAdmin ? output : output + reply;
        int publicModelCalls = "SECURITY_ANALYST".equals(code) ? 10 : 6;
        Caps full = new Caps(publicModelCalls, 10, input, total, input, reply, BigDecimal.ZERO, PRICES);
        Caps caps = new Caps(publicModelCalls, 10, input, total, input, reply, full.fullCost(), PRICES);   // 비용 상한 = 토큰을 끝까지 쓸 때의 금액
        return new AiDefinition(code, name, examples, forAdmin, Lane.REALTIME, budget, AgentTexts.system(code) + (phrases(code) != null ? pickFormat(phrases(code)) : forAdmin ? FORMAT : CUSTOMER_FORMAT), tools, start, forAdmin ? LABELS : CUSTOMER_LABELS, UNITS, drafts, caps, 0,
                vendor, MODEL, new Options("low", false), phrases(code) != null ? pickResult(phrases(code)) : !drafts.isEmpty() ? DRAFT_RESULT : forAdmin ? RESULT : CUSTOMER_RESULT, AiRunLoop.Timing.initial(), PRICE_VERIFIED);
    }

    /** 조회만 하는 도우미는 도구의 메뉴를 하나라도 볼 수 있으면 시작할 수 있다 */
    private static List<String> readMenus(List<AiTool> tools) { return tools.stream().filter(t -> t.menu() != null).map(t -> t.menu() + ":READ").distinct().sorted().toList(); }

    static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties, "required", properties.keySet().stream().sorted().toList(), "additionalProperties", false);
    }

    static Map<String, Object> array(Map<String, Object> items) { return Map.of("type", "array", "items", items); }

    private static final Map<String, Object> TEXT = Map.of("type", "string"), MAYBE = Map.of("type", List.of("string", "null"));

    /** 마지막 답의 모양 (구현 명세 2장) */
    private static final Map<String, Object> RESULT = object(Map.of("text", TEXT,
            "tables", array(object(Map.of("ref", TEXT, "title", TEXT, "columns", array(TEXT), "rows", array(Map.of("type", "integer"))))),
            "links", array(TEXT), "checkPoints", array(TEXT), "drafts", array(object(Map.of("field", TEXT, "value", TEXT))),
            "products", array(object(Map.of("styleNo", TEXT, "why", TEXT))), "sources", array(TEXT)));

    /** 초안을 쓰는 도우미는 초안마다 어느 상품의 것인지 적는다: 여러 상품을 읽어도 근거가 섞이지 않는다 */
    private static final Map<String, Object> DRAFT_RESULT;
    static {
        @SuppressWarnings("unchecked") Map<String, Object> all = new LinkedHashMap<>((Map<String, Object>) RESULT.get("properties"));
        all.put("drafts", array(object(Map.of("field", TEXT, "value", TEXT, "styleNo", TEXT))));
        DRAFT_RESULT = object(all);
    }

    static String pickFormat(com.shop.ai.answer.AiPhrases p) {
        return """
            Public demo assistant. Use only the supplied example data. Keep the documented JSON response schema and permitted tools. If evidence is missing, say it is unknown. Format arguments: %d %s
            """.formatted(com.shop.ai.answer.AiPhrases.MAX, String.join(", ", Arrays.stream(AiScreen.values()).map(Enum::name).toList()))
                + String.join("\n", p.items().stream().map(i -> "- " + i.code() + ": " + i.when() + (i.needsData() ? "" : " (ref는 null)")).toList()) + "\n";
    }

    /** 글을 쓸 칸이 없는 답의 모양. 고를 수 있는 코드도 모양에 넣는다 */
    static Map<String, Object> pickResult(com.shop.ai.answer.AiPhrases p) {
        Map<String, Object> orNull = Map.of("type", List.of("string", "null"));
        return object(Map.of("picks", array(object(Map.of("item", Map.of("type", "string", "enum", p.items().stream().map(com.shop.ai.answer.AiPhrases.Item::code).toList()), "styleNo", orNull, "ref", orNull, "row", Map.of("type", List.of("integer", "null"))))),
                "tables", array(object(Map.of("ref", TEXT, "columns", array(TEXT), "rows", array(Map.of("type", "integer"))))), "links", array(TEXT)));
    }

    /** 고객 도우미는 질문 하나와 단추를 더할 수 있다. 단추의 글자는 서버가 만든다 */
    private static final Map<String, Object> CUSTOMER_RESULT;
    static {
        @SuppressWarnings("unchecked") Map<String, Object> all = new LinkedHashMap<>((Map<String, Object>) RESULT.get("properties"));
        all.put("choices", Map.of("anyOf", List.of(object(Map.of("question", TEXT, "options", array(object(Map.of("kind", TEXT, "value", TEXT))))), Map.of("type", "null"))));
        CUSTOMER_RESULT = object(all);
    }

    /** 가상 고객의 다음 행동 하나 */
    private static final Map<String, Object> STEP = object(Map.of("action", TEXT, "value", Map.of("type", List.of("string", "null")), "reason", TEXT));

    /** 매일 검증 규칙과 재고 예외 유형의 뜻. 원본은 */
    static Map<String, BatchTools.Guide> guides() {
        try (InputStream in = AiCatalog.class.getResourceAsStream("/ai/rule_guide.tsv")) {
            Map<String, BatchTools.Guide> m = new LinkedHashMap<>();
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).filter(l -> !l.isBlank()).map(l -> l.split("\t", -1)).forEach(c ->
                    m.putIfAbsent(c[1], new BatchTools.Guide(c[2], c[3].equals("-") ? null : c[3], c[4])));
            return m;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
