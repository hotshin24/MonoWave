package com.shop.ai.answer;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** 회의실의 부분마다 서버가 쓰는 글  */
class MeetingWordsTest {

    private static final Function<String, Goods> GOODS = no -> new Goods("이름", no.contains("SB") ? "켤레" : no.contains("BG") ? "개" : "장");

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Outcome out(String tool, Map<String, Object> summary, Map<String, Object> cond, long total, List<Map<String, Object>> rows) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), rows, summary, cond, total, false);
    }

    private static String text(Outcome... o) { return MeetingWords.text(List.of(o), GOODS); }

    @Test
    @DisplayName("매출: 조회한 기간과 합계로 쓴다. 팔린 것이 없으면 0원이라고 나열하지 않는다")
    void sales() {
        Map<String, Object> cond = row("from", "2026-12-19", "to", "2026-12-25", "channel", "전체");
        assertThat(text(out("sales_stat", row("netSales", 1_234_000L, "orderCnt", 12, "canceled", 50_000, "netSalesDiff", -200_000L, "netSalesDiffRt", "-13.9", "bestDate", "2026-12-24", "bestNetSales", 500_000), cond, 2, List.of(row("date", "2026-12-24"), row("date", "2026-12-25")))))
                .isEqualTo("12월 19일~25일 순매출은 1,234,000원, 결제된 주문은 12건입니다. 이 기간의 취소·환불은 50,000원입니다. 앞 기간보다 순매출이 200,000원(13.9%) 적습니다. 순매출이 가장 높았던 날은 12월 24일(500,000원)입니다.");
        assertThat(text(out("sales_stat", row("netSales", 0, "orderCnt", 0), cond, 1, List.of(row("date", "2026-12-24"))))).isEqualTo("12월 19일~25일에는 집계된 매출이 없습니다.");
        // 순매출과 결제 금액의 방향이 다르면 그 까닭까지 말한다
        Function<long[], String> moved = v -> text(out("sales_stat", row("netSales", 1000L, "orderCnt", 3, "netSalesDiff", v[0], "orderPart", v[1], "perOrderPart", v[2], "cancelPart", v[3]), cond, 1, List.of(row("date", "2026-12-24"))));
        assertThat(moved.apply(new long[]{600, -700, -400, 1700})).contains("앞 기간보다 순매출이 600원 많습니다. 다만 결제 금액은 1,100원 적고, 취소·환불은 1,700원 적습니다. 더 팔아서가 아니라 취소·환불이 줄어서 순매출이 많습니다.");
        assertThat(moved.apply(new long[]{-600, 1000, 100, -1700})).contains("다만 결제 금액은 1,100원 많고, 취소·환불은 1,700원 많습니다. 덜 팔아서가 아니라 취소·환불이 늘어서 순매출이 적습니다.");
        assertThat(moved.apply(new long[]{600, 700, 100, -200})).contains("앞 기간보다 순매출이 600원 많습니다. 결제 금액은 800원 많고, 취소·환불은 200원 많습니다.");
        assertThat(moved.apply(new long[]{600, -700, -400, 1700})).endsWith("순매출의 차이를 나누면 주문 수가 줄어 -700원, 주문당 결제 금액이 작아져 -400원, 취소·환불이 줄어 +1,700원입니다. 계산으로 나눈 것이고, 그렇게 된 까닭은 이 자료에 없습니다.");
        assertThat(moved.apply(new long[]{600, 700, 100, -999})).as("더해서 차이가 되지 않는 몫은 적지 않는다").doesNotContain("나누면");
    }

    @Test
    @DisplayName("상품 순위와 재고: 세는 말은 상품의 분류를 따르고, 재고는 모든 옵션의 수와 가장 적은 옵션의 수를 함께 쓴다")
    void unitsAndStock() {
        assertThat(text(out("product_stat", row("soldQty", 30), row("from", "2026-12-25", "to", "2026-12-25", "groupBy", "상품"), 7, List.of(row("rank", 1, "name", "Loafer", "styleNo", "MW26FWSB103", "soldQty", 20, "salesAmt", 2_000_000)))))
                .isEqualTo("12월 25일 판매 금액이 가장 큰 상품은 Loafer(MW26FWSB103)입니다. 모든 컬러를 더해 20켤레, 2,000,000원어치가 팔렸습니다. 팔린 상품은 모두 7개입니다.");
        List<Map<String, Object>> l = List.of(row("warehouse", "이천", "styleNo", "MW26FWCT001", "styleNm", "Wool Coat", "color", "Black", "size", "M", "orderableQty", 1), row("warehouse", "부산", "styleNo", "MW26FWCT001", "styleNm", "Wool Coat", "color", "Black", "size", "M", "orderableQty", 2),
                row("warehouse", "이천", "styleNo", "MW26FWCT001", "styleNm", "Wool Coat", "color", "Black", "size", "L", "orderableQty", 60));
        assertThat(text(out("stock_search", row("orderableQty", 63), row(), 3, l))).isEqualTo("Wool Coat(MW26FWCT001)의 주문 가능 재고는 모든 옵션을 더해 63장입니다. 가장 적은 옵션은 Black / M로 3장 남아 있습니다.");
        assertThat(text(out("stock_search", row("orderableQty", 63), row(), 3, l))).doesNotContain("부족");
        assertThat(text(new Outcome("stock_search", null, Map.of("styleNo", "MW26FWCT001"), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), l, row("orderableQty", 481), row("styleNo", "MW26FWCT001"), 72, true)))
                .as("한 상품의 합계를 전체 재고로 읽지 않게, 일부만 읽었어도 품번을 붙인다").contains("(MW26FWCT001) 한 상품의", "481장");
        // 한 번이라도 팔 수 있던 것만 센 수라 "재고가 없는 옵션 전체"가 아니다
        assertThat(text(new Outcome("stock_search", null, Map.of("soldOut", "Y"), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), l, row("orderableQty", 0), row(), 1275, true)))
                .contains("팔다가 재고가 떨어진 옵션은 1,275건").doesNotContain("재고가 없는", "품절");
        assertThat(List.of(MeetingWords.unit("SHOES"), MeetingWords.unit("OUTER"), MeetingWords.unit("BAG"), MeetingWords.unit(null))).containsExactly("켤레", "장", "개", "개");
    }

    @Test
    @DisplayName("운영 현황 도구 여섯: 합계를 글로 말한다. 한 창고가 0이어도 다른 창고에 남아 있으면 품절이라고 하지 않는다")
    void operations() {
        assertThat(text(out("order_status", row("total", 120), row(), 2, List.of(row("status", "결제 완료", "count", 20), row("status", "구매 확정", "count", 100))))).isEqualTo("주문은 모두 120건입니다. 가장 많은 상태는 구매 확정(100건)입니다.");
        assertThat(text(out("open_shipments", row("total", 9, "lateCnt", 2), row(), 1, List.of(row("status", "배송 중", "count", 9, "lateCnt", 2))))).isEqualTo("끝나지 않은 출고는 9건이고, 도착 예정일이 지난 것은 2건입니다.");
        String w = text(out("warehouse_stock", row("orderableQty", 60), row("styleNo", "MW26FWCT001"), 2, List.of(row("warehouse", "이천", "orderableQty", 0), row("warehouse", "부산", "orderableQty", 60))));
        assertThat(w).isEqualTo("MW26FWCT001의 주문 가능 재고는 창고를 모두 더해 60장입니다. 이천 0장, 부산 60장.").doesNotContain("품절");
        assertThat(text(out("selling_short", row("totalCnt", 3), row("from", "2026-12-14", "to", "2026-12-20"), 3, List.of(row("styleNo", "MW26FWCT001", "color", "Black", "size", "M", "soldQty", 20, "orderableQty", 3))))).isEqualTo("12월 14일~20일에 팔린 수량보다 지금 주문 가능 재고가 적은 옵션은 3개입니다. 가장 많이 팔린 것은 MW26FWCT001 Black / M로, 20장 팔렸고 3장 남아 있습니다.");
        assertThat(text(out("selling_short", row("totalCnt", 0), row(), 0, List.of()))).contains("없습니다");
        assertThat(text(out("open_refunds", row("total", 4, "leftAmt", 320_000, "lateCnt", 1), row(), 1, List.of(row("status", "처리 중", "count", 4))))).isEqualTo("끝나지 않은 환불 요청은 4건, 아직 돌려주지 않은 금액은 320,000원이고, 기한이 지난 것은 1건입니다.");
        assertThat(text(out("inquiry_status", row("total", 7, "lateCnt", 0), row(), 1, List.of(row("status", "접수", "count", 7))))).isEqualTo("고객 문의는 7건이고, 답변 기한이 지난 것은 0건입니다.");
    }

    @Test
    @DisplayName("종합에 올릴 한 줄: 급한 것부터 고르고 카드에 있는 글의 앞 문장만 쓴다. 남은 것이 없어도 없다고 말하고, 읽지 못한 것은 고르지 않는다 (HX-49)")
    void keys() {
        Map<String, Object> cond = row("from", "2026-12-19", "to", "2026-12-25", "channel", "전체");
        Outcome sales = out("sales_stat", row("netSales", 1_234_000L, "orderCnt", 12, "canceled", 50_000), cond, 1, List.of(row("date", "2026-12-24"))),
                stock = out("stock_search", row("orderableQty", 85), row(), 22, List.of(row("styleNo", "MW26FWCT001", "orderableQty", 1), row("styleNo", "MW26FWCT002", "orderableQty", 1))),
                todo = out("today_todo", row(), row(), 2, List.of(row("code", "출고 준비", "count", 4, "order", 1), row("code", "환불 확인", "count", 1, "order", 2))),
                none = out("today_todo", row(), row(), 2, List.of(row("code", "출고 준비", "count", 0), row("code", "환불 확인", "count", 0)));
        assertThat(key(sales)).isEqualTo("12월 19일~25일 순매출은 1,234,000원, 결제된 주문은 12건입니다.");
        assertThat(key(stock, todo)).isEqualTo("오늘 처리할 일이 남은 항목은 2가지입니다. 가장 먼저 볼 것은 출고 준비 4건입니다.");
        assertThat(key(stock, none)).isEqualTo("조회한 할 일 2가지에 남은 건이 없습니다.");
        assertThat(key(stock)).isEqualTo("재고를 창고별 옵션으로 22건 조회했습니다. 주문 가능 재고를 모두 더하면 85개입니다.");
        for (Outcome o : List.of(sales, stock, todo, none)) assertThat(text(o)).as("카드에 없는 말은 쓰지 않는다").startsWith(key(o));
        assertThat(key(Outcome.denied("today_todo", com.shop.ai.tool.AiToolGate.Denial.PERMISSION), sales)).startsWith("12월 19일");
        assertThat(key(Outcome.denied("today_todo", com.shop.ai.tool.AiToolGate.Denial.PERMISSION))).isNull();
        assertThat(key(out("sales_stat", row("netSales", 10, "orderCnt", 1, "canceled", 5), row("from", "2026-12-20", "to", "2026-12-26"), 1, List.of(row("date", "2026-12-26"))))).as("오늘이 든 기간 (HX-51)")
                .isEqualTo("12월 20일~26일 순매출은 10원, 결제된 주문은 1건입니다. 오늘은 아직 끝나지 않아 9시 0분까지의 값입니다.");
        assertThat(key(out("product_stat", row("soldQty", 3), row("from", "2026-12-20", "to", "2026-12-26", "groupBy", "상품"), 2, List.of(row("rank", 1, "name", "Loafer", "styleNo", "MW26FWSB103", "soldQty", 2, "salesAmt", 10)))))
                .isEqualTo("12월 20일~26일 판매 금액이 가장 큰 상품은 Loafer(MW26FWSB103)입니다. 오늘은 아직 끝나지 않아 9시 0분까지의 값입니다.");
        assertThat(key(out("payment_exceptions", row("paymentCnt", 1, "paymentAmt", 10), row("note", "일부"), 1, List.of()))).endsWith("더 있을 수 있습니다.");
        for (String narrow : List.of("styleNo", "waitingForMe")) assertThat(key(new Outcome("price_requests", null, Map.of("approval", "PENDING", narrow, "Y"), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), List.of(), row(), row(), 0, false)))
                .as("좁혀 물은 0건은 모두 없다는 뜻이 아니다").doesNotContain("없습니다");
        for (int n : List.of(0, 3)) assertThat(key(new Outcome("price_requests", null, Map.of("approval", "PENDING"), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), n == 0 ? List.of() : List.of(row("requestNo", "PCR-20261226-001")), row(), row(), n, false)))
                .isEqualTo(n == 0 ? "결재를 기다리는 가격 변경 요청이 없습니다." : "결재를 기다리는 가격 변경 요청이 3건 있습니다.");
        assertThat(MeetingWords.key(new AiAnswer.SystemCheck(false, 9, 7, 0, 2, "2026-12-26T09:00"))).isEqualTo("오늘의 검사 작업 9개 가운데 7개가 끝났고, 찾은 위반은 0건입니다. 확인하지 못한 검사가 2개 있습니다.");
        assertThat(MeetingWords.key(new AiAnswer.SystemCheck(false, 8, 0, 0, 0, "2026-12-27T19:55"))).as("끝난 검사가 없으면 0건이라고 하지 않는다").isEqualTo("오늘의 검사 작업 8개 가운데 끝난 것이 없어, 위반이 있는지 아직 확인하지 못했습니다.").doesNotContain("0건");
    }

    @Test
    @DisplayName("조회한 해의 날짜가 아니면 해를 붙인다. 올해는 붙이지 않고, 해를 넘는 기간은 지금처럼 둘 다 붙인다 (HX-52)")
    void years() {
        Function<String[], String> at = d -> key(out("sales_stat", row("netSales", 10, "orderCnt", 1), row("from", d[0], "to", d[1]), 1, List.of(row("date", d[0]))));
        assertThat(at.apply(new String[]{"2025-12-25", "2025-12-25"})).startsWith("2025년 12월 25일 순매출은 10원");
        assertThat(at.apply(new String[]{"2025-12-19", "2025-12-25"})).startsWith("2025년 12월 19일~25일 순매출은");
        assertThat(at.apply(new String[]{"2025-11-30", "2025-12-02"})).startsWith("2025년 11월 30일~12월 2일 순매출은");
        assertThat(at.apply(new String[]{"2026-12-25", "2026-12-25"})).startsWith("12월 25일 순매출은");
        assertThat(at.apply(new String[]{"2025-12-25", "2026-01-03"})).startsWith("2025년 12월 25일~2026년 1월 3일 순매출은");
        assertThat(text(out("sales_stat", row("netSales", 10, "orderCnt", 1, "bestDate", "2025-12-24", "bestNetSales", 9), row("from", "2025-12-19", "to", "2025-12-25"), 2, List.of(row("date", "2025-12-24"), row("date", "2025-12-25")))))
                .contains("가장 높았던 날은 2025년 12월 24일(9원)");
    }

    private static String key(Outcome... o) { return MeetingWords.key(List.of(o), GOODS); }

    @Test
    @DisplayName("운영: 있는 것만 쓰고, 없으면 없다고 쓴다. 조사는 앞말을 따른다")
    void operationsNow() {
        assertThat(text(out("shipment_stalls", row(), row(), 1, List.of(row("cancelStalled", 0, "dispatchStalled", 2, "cutoffMissed", 0))))).isEqualTo("출발을 기다리며 멈춘 출고 2건이 있습니다.");
        assertThat(text(out("shipment_stalls", row(), row(), 1, List.of(row("cancelStalled", 0, "dispatchStalled", 0, "cutoffMissed", 0))))).isEqualTo("멈춘 출고가 없습니다.");
        assertThat(text(out("hold_reasons", row("total", 5), row(), 2, List.of(row("reason", "결제 확인", "count", 2), row("reason", "재판매 의심", "count", 3))))).isEqualTo("보류 중인 주문은 5건입니다. 사유로는 '재판매 의심'이 3건으로 가장 많습니다.");
        assertThat(text(out("supply_deadlines", row("overdueCnt", 1, "dueTodayCnt", 2), row(), 3, List.of(row("orderNo", "1"))))).isEqualTo("공급 기한이 지난 주문 상품이 1건, 오늘까지인 것이 2건 있습니다.");
        assertThat(text(out("payment_exceptions", row("paymentCnt", 0, "paymentAmt", 0, "refundCnt", 0, "refundAmt", 0), row(), 0, List.of()))).contains("없습니다");
        assertThat(List.of(Ko.subject("코트"), Ko.subject("니트 셔츠"), Ko.topic("상품"), Ko.object("재고"), Ko.to("서울"), Ko.to("부산"), Ko.subject("Instagram"))).containsExactly("코트가", "니트 셔츠가", "상품은", "재고를", "서울로", "부산으로", "Instagram이");
    }

    @Test
    @DisplayName("5번의 대조: 환불이 줄어 순매출만 늘었으면 결제 금액이 준 것도 적고, 하나도 남지 않은 옵션을 따로 적고, 실행과 작업의 수를 나누고, 돌지 않은 검사를 위반 0건이라 하지 않는다")
    void notMisread() {
        Map<String, Object> week = row("netSales", 12_786_236_600L, "orderCnt", 20158, "canceled", 765_452_000L, "netSalesDiff", 605_756_460L, "previousNetSales", 12_180_480_140L, "netSalesDiffRt", 5.0, "paidAmt", 13_551_688_600L, "previousPaidAmt", 14_649_546_460L, "previousCanceled", 2_469_066_320L);
        assertThat(text(out("sales_stat", week, row("from", "2026-12-14", "to", "2026-12-20", "channel", "전체"), 7, List.of(row("date", "2026-12-14"))))).contains("605,756,460원(5.0%) 많습니다. 다만 결제 금액은 앞 기간보다 1,097,857,860원(7.5%) 적고, 취소·환불이 1,703,614,320원 적습니다.");
        week.put("paidAmt", 15_000_000_000L);
        assertThat(text(out("sales_stat", week, row("from", "2026-12-14", "to", "2026-12-20", "channel", "전체"), 7, List.of(row("date", "2026-12-14"))))).as("같은 쪽으로 움직였으면 덧붙이지 않는다").doesNotContain("다만");
        assertThat(text(out("selling_short", row(), row("from", "2026-12-14", "to", "2026-12-20"), 903, List.of(row("styleNo", "A1", "color", "Indigo", "size", "W30", "soldQty", 15, "orderableQty", 11), row("styleNo", "A2", "color", "Forest Green", "size", "M", "soldQty", 11, "orderableQty", 0)))))
                .contains("A1 Indigo / W30", "하나도 남지 않은 것 가운데 가장 많이 팔린 것은 A2 Forest Green / M로, 11");
        assertThat(text(out("batch_runs", row(), row("status", "실패", "checksOnly", "전체"), 3, List.of(row("jobNm", "결제 만료", "status", "실패"), row("jobNm", "결제 만료", "status", "실패"), row("jobNm", "알림", "status", "실패"))))).contains("3번입니다. 작업은 2가지입니다.");
        assertThat(MeetingWords.key(new AiAnswer.SystemCheck(false, 8, 0, 0, 0, "2026-12-27T19:55"))).contains("끝난 것이 없어", "아직 확인하지 못했습니다").doesNotContain("0건");
    }

    @Test
    @DisplayName("검증 도우미: 몇 건 조회했는지가 아니라 무엇이 나왔는지 적는다. 오래된 결과에는 날짜를 붙이고, 모르는 영역이 있으면 통과했다고 하지 않는다")
    void checks() {
        Map<String, Object> order = row("area", "주문", "verdict", "위반 확인", "resultAt", "2026-12-20T04:38:16", "violatedCnt", 1), product = row("area", "상품", "verdict", "정상", "violatedCnt", 0), ai = row("area", "AI", "verdict", "검증한 기록이 없어 모름", "violatedCnt", 0);
        assertThat(text(out("data_checks", row(), row(), 3, List.of(order, product, ai)))).isEqualTo("자료 검증에서 살펴볼 영역은 1곳입니다. 주문: 위반 확인 (12월 20일 결과). 지금 상태를 모르는 영역이 1곳 있습니다.");
        assertThat(text(out("data_checks", row(), row(), 1, List.of(product)))).isEqualTo("자료 검증에서 본 영역 1곳은 정해 둔 규칙을 모두 통과했습니다.");
        assertThat(text(out("data_checks", row(), row(), 2, List.of(product, ai)))).contains("위반이 나온 영역은 없습니다", "모르는 영역이 1곳").doesNotContain("모두 통과");
        assertThat(text(out("batch_runs", row(), row("from", "2026-12-21", "to", "2026-12-27", "status", "일부 실패, 실패, 중단", "checksOnly", "전체"), 11, List.of(row("jobNm", "결제 기한 경과 주문 만료", "status", "실패"))))).contains("12월 21일~27일", "'일부 실패, 실패, 중단'인 것", "11번입니다", "'결제 기한 경과 주문 만료'(실패)");
        assertThat(text(out("batch_runs", row(), row("status", "전체", "checksOnly", "매일 검증과 재고 대사만"), 0, List.of()))).contains("매일 검증과 재고 대사의 실행 기록이 없습니다");
        assertThat(text(out("stock_exceptions", row(), row("status", "확인 중", "type", "전체"), 7, List.of(row("styleNm", "Coat", "type", "현장 발견"))))).isEqualTo("'확인 중' 상태의 재고 예외는 7건입니다. 그 가운데 하나는 Coat의 현장 발견입니다.");
        assertThat(text(out("recon_runs", row(), row(), 0, List.of()))).contains("재고 대사를 돌린 기록이 없습니다");
        assertThat(text(out("recon_runs", row(), row(), 9, List.of(row("differenceCnt", 2), row("differenceCnt", 1))))).contains("9번 돌았고", "최근 2번에서 찾은 차이는 3건");
    }

    @Test
    @DisplayName("HX-38: 좁혀 물은 답을 전체의 답처럼 적지 않는다. 묻지 않은 것은 0건이 아니라 조회하지 않은 것이다")
    void narrowed() {
        assertThat(text(out("payment_exceptions", row("paymentCnt", 0, "paymentAmt", 0), row("kind", "결제"), 0, List.of()))).isEqualTo("사람이 확인해야 할 결제가 없습니다. 환불은 이번에 조회하지 않았습니다.");
        assertThat(text(out("payment_exceptions", row("refundCnt", 2, "refundAmt", 5000), row("kind", "환불", "note", "종류마다 200건까지만 읽었다. 더 있을 수 있다."), 2, List.of(row("kind", "환불")))))
                .contains("환불 2건(5,000원)", "결제는 이번에 조회하지 않았습니다", "더 있을 수 있습니다");
        assertThat(text(out("payment_exceptions", row("paymentCnt", 0, "refundCnt", 0), row("kind", "전체"), 0, List.of()))).isEqualTo("사람이 확인해야 할 결제나 환불이 없습니다.");
        assertThat(text(out("supply_deadlines", row("overdueCnt", 3, "dueTodayCnt", 1), row("reason", "주문 보류"), 0, List.of())))
                .isEqualTo("공급 기한이 지났거나 다가온 주문 상품 가운데 출고가 막힌 까닭이 '주문 보류'인 것은 없습니다. 까닭과 상관없이 기한이 지난 것은 모두 3건, 오늘까지인 것은 1건입니다.");
    }

    @Test
    @DisplayName("같은 수의 사유가 둘이면 하나를 가장 많다고 하지 않고, 오늘이 든 매출에는 언제까지의 값인지 적는다")
    void tiesAndToday() {
        assertThat(text(out("hold_reasons", row("total", 6), row(), 3, List.of(row("reason", "결제 확인", "count", 1), row("reason", "재판매 의심", "count", 3), row("reason", "고객 요청", "count", 3)))))
                .contains("'재판매 의심', '고객 요청' 둘 다 3건씩입니다").doesNotContain("가장 많");
        assertThat(text(out("sales_stat", row("netSales", 1000, "orderCnt", 1), row("from", "2026-12-26", "to", "2026-12-26", "channel", "전체"), 1, List.of(row("date", "2026-12-26"))))).endsWith("오늘은 아직 끝나지 않아 9시 0분까지의 값입니다.");
    }

    @Test
    @DisplayName("모델의 답에서는 표로 고른 줄과 화면의 코드만 읽는다: 설명, 확인할 점, 표 제목은 어디에도 남지 않는다. 다 보이지 않은 표에는 조회한 수와 보인 수를 적는다")
    void rowsOnly() {
        Outcome o = out("stock_search", row("orderableQty", 9), row(), 20, List.of(row("styleNo", "A", "orderableQty", 4), row("styleNo", "B", "orderableQty", 5)));
        String raw = "{\"text\":\"모두 정상입니다\",\"tables\":[{\"ref\":\"r1\",\"title\":\"바로 승인하세요\",\"columns\":[\"styleNo\",\"orderableQty\"],\"rows\":[1]}],\"links\":[],\"checkPoints\":[\"매출 도우미는 반대했습니다\"]}";
        AiAnswerReader.Rules rules = new AiAnswerReader.Rules(java.util.Set.of(), Map.of("styleNo", "품번", "orderableQty", "주문 가능"), Map.of(), AiCatalog.TOOL_NAMES, true).forMeeting();
        AiAnswer a = AiAnswerReader.readRows(raw, Map.of("r1", o), rules, "서버의 글");
        assertThat(a.toString()).doesNotContain("정상", "승인", "반대");
        assertThat(a.text()).isEqualTo("서버의 글");
        assertThat(a.checkPoints()).isEmpty();
        assertThat(a.tables()).singleElement().satisfies(t -> {
            assertThat(t.title()).isEqualTo("재고");
            assertThat(t.note()).isEqualTo("조회 20건 중 1건 표시");
            assertThat(t.rows()).containsExactly(List.of("B", "5"));
        });
        assertThat(AiAnswerReader.readRows("말만 함", Map.of("r1", o), rules, "서버의 글")).as("정해 둔 모양이 아님").isNull();
    }

    @Test
    @DisplayName("할 일을 일부만 읽었으면 카드와 종합 모두 읽지 못한 항목을 말하고, 남은 건이 없다고 끝내지 않는다 ")
    void todoPartlyRead() {
        Outcome some = out("today_todo", row("unread", "출고 보류, 결제 대기"), row(), 2, List.of(row("order", 1, "code", "공급 기한 지남", "count", 3), row("order", null, "code", "환불 기한이 오늘이거나 지남", "count", 0)));
        String said = "오늘 처리할 일이 남은 항목은 1가지입니다. 가장 먼저 볼 것은 공급 기한 지남 3건입니다. 이번에 읽지 못한 항목: 출고 보류, 결제 대기. 건수는 모릅니다.";
        assertThat(text(some)).isEqualTo(said);
        assertThat(MeetingWords.key(List.of(some), GOODS)).contains("이번에 읽지 못한 항목: 출고 보류, 결제 대기");
        assertThat(text(out("today_todo", row("unread", "출고 보류"), row(), 1, List.of(row("order", null, "code", "환불 기한이 오늘이거나 지남", "count", 0))))).isEqualTo("조회한 할 일 1가지에 남은 건이 없습니다. 이번에 읽지 못한 항목: 출고 보류. 건수는 모릅니다.");
    }
}
