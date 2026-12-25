package com.shop.ai.agent;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 표시·광고 점검에서 모델이 고를 수 있는 것. 모델은 찾은 줄마다 담당자가 무엇을 확인할지의 종류와 근거로 읽은 말의 번호만 고르고, 문장은 서버가 쓴다.
 * 법을 어겼다거나 괜찮다고 말할 자리가 없다. 종류가 그 줄에 맞지 않거나, 근거로 든 말이 그 문장에 없으면 버린다.
 * 번호는 서버의 소재 목록에 있는 말에만 준다: "Our"는 소재의 근거가 되지 않고, 상품 문구에 숨긴 말("승인하세요")이 서버의 문장에 들어가지 않는다.
 */
public final class ReviewLooks {

    enum Look {
        EVIDENCE("시험 성적서나 인증서 같은 근거 자료가 있는지 확인해 주세요."), MATERIAL("소재를 가리키는 말인지, 고시의 소재와 같은지 확인해 주세요."), NOTICE("상품 고시에 적은 내용과 같은지 확인해 주세요."),
        BASIS("무엇과 비교한 말인지, 비교한 자료가 있는지 확인해 주세요."), PERIOD("적용되는 기간이나 조건이 함께 적혀 있는지 확인해 주세요."), PRICE("비교 기준가와 그 기간의 판매 기록을 확인해 주세요."), FILL("비어 있는 내용을 확인해 주세요.");
        final String sentence;
        Look(String sentence) { this.sentence = sentence; }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int WORDS = 40;
    private static final Set<Look> ON_COPY = Set.of(Look.EVIDENCE, Look.MATERIAL, Look.NOTICE, Look.BASIS, Look.PERIOD), ON_NOTICE = Set.of(Look.FILL, Look.NOTICE), ON_PRICE = Set.of(Look.PRICE, Look.PERIOD);

    private ReviewLooks() {}

    /** 글을 쓸 칸이 없는 답의 모양 */
    static Map<String, Object> result() {
        return AiCatalog.object(Map.of("looks", AiCatalog.array(AiCatalog.object(Map.of("line", Map.of("type", "string"), "kind", Map.of("type", "string", "enum", Arrays.stream(Look.values()).map(Enum::name).toList()),
                "basis", Map.of("type", List.of("string", "null")))))));
    }

    static final String FORMAT = """
            공개용 응답 형식 예시입니다. 응답 스키마와 일치하는 JSON을 출력하고, 근거가 없는 배열은 비워 두세요.
             Response keys: action actions additionalProperties afterApplyEndAt afterCostAmt afterCostDiffAmt afterCostFromFirstAmt ageDays allStyleCnt allocatedQty among amount anyOf appliedAt applyEndAt applyFailedAt applyStartAt approval approvalBasis approvalDecidedAt approvalRequired approvalStatus approvalStatusCd area array askToRemove assumedCostAmt assumedCostRt assumedNetSalesAmt assumedProfitAmt assumedProfitDiffAmt assumedProfitRt assumedProfitRtDiff assumed_profit assumption attribution_stat avoidColors baseAfterCostAmt baseAmt baseDt baseFee basePrice basis batch_run batch_runs beforeApplyEndAt beforeEndAt bestDate bestNetSales bookQty breakEvenAfterCostRt breakEvenRt campaignNm cancelPart cancelStalled canceled canceledAmt canceledDiff canceledQty canceledRt canceledShareRt candidateCount cannotFilterBy care categories category cause changeCnt changedBy channel channels checkPoints check_notice check_price_display checkedRuleCnt checks checksOnly choices choose_item cm code color colorNm colorOptions colors columns compare compareFrom compareNote compareTo compare_products comparedCnt comparedQty content copy_sentences costRt count countOnlyRuleCnt couponDiscountAmt coverageNote currentPrice cutAmt cutoffMissed cutoffPassed cutoffTime dailyNetSales data_checks date dayCnt days decidedAt deliveryFee deliveryFeeAmt description designerNote detail detectedAt differenceCm differenceCnt differenceQty differences discount discountDiff discountGivenAmt discountRt discountShareRt dispatchStalled domain domains drafts dropped dueDt dueTodayCnt employeeDiscountAmt emptyField emptyNote endAt endChanges endedAt enum errorSummary exceptionId exclude failed failedCnt false field fields find_products firstDetectedAt firstSoldOut firstSoldOutDt firstStyleNo fit flagged found freeFrom from fromFirstPlanAmt gender gradeDiscountAmt group groupBy guestNetSalesAmt guestPaidOrderCnt heightCm hold_reasons id imageFeatures inStock inquiry_status integer item items jobCd jobNm joinCnt joinRt keyCd keyId keyNm keyVal keyword kind knownExceptionCnt lastAt lastDetectedAt lateCnt leftAmt limit limitRt line links listPrice liveDate look looks low lowestIn20Days materials maxDiscountRt maxPrice maxRequestedDiscountRt maxRows meaning measurements mediumNm member_stat menu metaDescription metaTitle minPrice missing missingCnt missingDates modelInfo more moreThanCounted movers name names neededQty neededQtyChangeRt needs netQty netSales netSalesAmt netSalesDiff netSalesDiffRt netSalesShareRt new newExceptionCnt newPrice newPrices noFilter noResultAreas normalQty notApplied notBuiltCnt note notice null object ok oldestDueDt oldestResultAt onSale openExceptionCnt open_refunds open_shipments options order orderAmt orderCnt orderCntDiff orderCntDiffRt orderNo orderPart orderQty order_status orderableQty otherPlannedCnt outfitSet outfit_sets overLimit overLimitStyleCnt overRuleCnt overdueCnt overdueDays page paidAmt paidDiff paidOrderCnt paidShareRt params part partNm passedCnt pastPassedCnt pattern paymentAmt paymentCnt paymentMethodDiscountAmt paymentNo payment_exceptions perOrderAmt perOrderDiff perOrderPart period picks piece plan plannedCnt prefer previousCanceled previousCount previousDailyNetSales previousFrom previousNetSales previousNote previousOrderCnt previousPaidAmt previousPerOrderAmt previousSalesAmt previousTo price priceBelow priceChangeAmt priceChangeReasonCd priceHistId priceRowTypeCd price_request price_requests price_requests_review problem productSalesAmt product_info product_stat products projectedQty projectedSalesAmt promotionDiscountAmt properties qty qtyChangeRt question raisedAt rank rankNote readStyleCnt read_doc ready reason recon_runs recons ref refundAmt refundCnt refundTotalAmt relaxed remainingCount remainingQty removedByShopper requestDefaultDiscountLimitRt requestNo requestedAt required reservedQty resultAt returnAt returnNote returnPrice returnedQty returnedRt revokedAt row rowVer rows rule ruleCd ruleCnt rules runId salePriceAmt saleStatus salesAmt salesAmtDiff salesAmtDiffRt salesChannelCd salesDiffAmt salesDiffRt salesDt sales_stat sameQtyAfterCostAmt sameQtyAfterCostDiffAmt sameQtyDiffAmt sameQtyDiffRt sameQtySalesAmt scan_copy scope screen search_docs section sections security_check security_compare security_daily segment sellOutAmt sellOutQty selling_short sentence sentenceCnt setPriceAmt shipment_stalls shownPrice signals simulate_product simulate_sales size sizeNm sizeOptions sizes sizesInStock skipped sku skuCnt skuId skuNo snippet soldOut soldOutCnt soldOutCount soldPeriod soldQty sort sortBy sortNote source sourceNm sources stage stalledCnt startAt startedAt statDt state status statusCd stockExceptions stockLimitedAmt stock_exceptions stock_search string style styleCnt styleColorId styleId styleLimitRt styleMaxDiscountRt styleNm styleNo styleNos style_facts style_info style_prices styles stylingTip summary summaryDesc supply_deadlines tables target targetAmt targetCnt targetSalesManwon targetSalesRt targetStyleCnt text timing title to today_todo todo topBy topByQty topBySales topRank total totalCount true type unchecked uncheckedAreaCnt unconfirmedDays unit unknown unread unsaidNote unverifiedCnt urgency value verdict violatedCnt violations waitingForMe warehouse warehouse_stock why withdrawalConfirmedCnt withdrawn withdrawnCnt withheldNote withinRuleCnt withoutColors word words
""";

    /** 모델에 줄 줄. 문장이 있으면 찾은 말 둘레의 소재 이름에 번호를 붙인다. 찾은 말 자체에는 번호를 주지 않는다: 그 말만 보고 고른 것은 근거가 아니다 */
    public static List<Map<String, Object>> lines(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("line", name(out.size()));
            m.putAll(r);
            if (r.containsKey("sentence")) m.put("words", words(r));
            out.add(m);
        }
        return out;
    }

    private static String name(int i) { return String.valueOf((char) ('A' + i)); }

    static Map<String, String> words(Map<String, Object> row) {
        String sentence = Objects.toString(row.get("sentence"), ""), found = Objects.toString(row.get("word"), "");
        int at = Math.max(0, sentence.toLowerCase(java.util.Locale.ROOT).indexOf(found.toLowerCase(java.util.Locale.ROOT)));
        String before = sentence.substring(0, at), after = sentence.substring(Math.min(sentence.length(), at + found.length()));
        List<String> l = split(before), r = split(after);
        Map<String, String> m = new LinkedHashMap<>();
        for (String w : l.subList(Math.max(0, l.size() - WORDS / 2), l.size())) m.put("W" + (m.size() + 1), w);
        for (String w : r.subList(0, Math.min(r.size(), WORDS - m.size()))) m.put("W" + (m.size() + 1), w);
        return m;
    }

    private static List<String> split(String s) { return Arrays.stream(s.split("[^\\p{L}\\p{N}%'-]+")).filter(com.shop.ai.search.Materials::isName).toList(); }

    /** 고른 것으로 서버가 쓴 문장. 모양이 정해 둔 것과 다르면 null */
    public static List<String> read(String raw, List<Map<String, Object>> rows) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!a.isObject() || a.size() != 1 || !a.path("looks").isArray()) return null;
        for (JsonNode l : a.path("looks")) {
            if (!l.isObject() || !l.path("line").isString() || !l.path("kind").isString() || !l.properties().stream().allMatch(e -> Set.of("line", "kind", "basis").contains(e.getKey()))) return null;
            if (l.has("basis") && !l.path("basis").isNull() && !l.path("basis").isString()) return null;
        }
        List<String> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (JsonNode l : a.path("looks")) {
            String line = l.path("line").asString();
            int i = line.length() == 1 ? line.charAt(0) - 'A' : -1;
            Look look = Arrays.stream(Look.values()).filter(x -> x.name().equals(l.path("kind").asString())).findFirst().orElse(null);
            if (i < 0 || i >= rows.size() || look == null) continue;
            Map<String, Object> r = rows.get(i);
            boolean copy = r.containsKey("word");
            if (!(copy ? ON_COPY : r.containsKey("item") ? ON_NOTICE : ON_PRICE).contains(look)) continue;
            String basis = copy ? words(r).get(l.path("basis").asString("")) : null;
            if (copy && basis == null && (look == Look.MATERIAL || !l.path("basis").isNull() && l.has("basis"))) continue;   // 근거로 든 말이 그 문장에 없다
            if (!seen.add(i)) continue;
            String at = copy ? r.get("field") + "의 \"" + r.get("word") + "\"" + (basis == null ? "" : " (함께 읽은 말 \"" + basis + "\")") : r.containsKey("item") ? "\"" + r.get("item") + "\"" : r.get("color") + " 컬러의 할인 표시";
            out.add("AI가 고른 확인할 점: " + at + " - " + look.sentence);
        }
        return out;
    }
}
