package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleAdminService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static com.shop.ai.agent.ToolKit.won;
import static com.shop.ai.tool.AiTool.row;

/**
 * 표시·광고 점검(#16)의 검사 세 가지 (구현 명세 3-4). 코드가 찾고, 모델은 찾은 것을 설명만 한다.
 * <b>{@link #run}이 찾은 것 전부를 돌려주므로 화면과 저장은 이것을 쓴다.</b> 도구({@link #all})는 모델에 앞의 8개와 전체 개수만 보낸다.
 * 법을 어겼는지 판정하지 않는다.
 */
public class AdReviewChecks {

    static final int FOR_MODEL = 8, BASE_DAYS = 20;

    /** 검사 하나의 결과. findings는 줄이지 않은 전체, note는 검사하지 못한 까닭이나 범위 */
    public record Check(String code, String name, List<Map<String, Object>> findings, String note) {}

    private final StyleTools styles;
    private final ProductQueryService products;
    private final PriceChangeService prices;
    private final Clock clock;

    public AdReviewChecks(StyleAdminService styles, ProductQueryService products, PriceChangeService prices, CodeCache codes, Clock clock) {
        this.styles = new StyleTools(styles, codes);
        this.products = products;
        this.prices = prices;
        this.clock = clock;
    }

    /** 세 검사를 모두. 없거나 담당 브랜드가 아니면 null. 부르는 쪽이 메뉴 권한과 트랜잭션을 맡는다 */
    public List<Check> run(long adminUserId, String styleNo) {
        Map<String, Object> d = styles.detail(adminUserId, styleNo);
        return d == null ? null : List.of(copy(d), notice(d), price(d));
    }

    /**
     * 화면과 저장에 쓸 표: 찾은 것 전부 (줄을 줄이지 않는다). 모델을 부르기 전에 답 칸에 넣어 두면, 모델이 실패하거나 일부만 설명해도 목록이 남는다.
     * 표 제목에 개수를 적어 저장된 줄 수와 맞춰 볼 수 있다
     */
    public static List<Table> tables(List<Check> checks) {
        Map<String, AgentTexts.Label> labels = AgentTexts.labels();
        List<Table> out = new ArrayList<>();
        for (Check c : checks) {
            if (c.findings().isEmpty()) continue;
            List<String> keys = List.copyOf(c.findings().getFirst().keySet());
            out.add(new Table(c.name() + " " + c.findings().size() + "건", keys.stream().map(k -> labels.get(k).name()).toList(),
                    c.findings().stream().map(f -> keys.stream().map(k -> f.get(k) == null ? "-" : f.get(k).toString()).toList()).toList()));
        }
        return out;
    }

    public List<AiTool> all() {
        return List.of(tool("scan_copy", "상품 문구에서 사람이 근거를 확인할 낱말", StyleTools.MENU, Set.of("field", "sentence", "word", "group"), this::copy),
                tool("check_notice", "상품 고시에서 빠진 항목", StyleTools.MENU, Set.of("item"), this::notice),
                tool("check_price_display", "할인으로 보이는 컬러의 비교 기준가가 앞 20일의 최저 판매가와 맞는지", "PRD_PRICE_CHANGE", Set.of("color", "shownPrice", "basePrice", "lowestIn20Days", "ok"), this::price));
    }

    /** 자유 질문에 답할 때의 도구 : 여러 상품의 글을 읽는 것과, 상품 하나의 고시와 할인 표시 */
    public List<AiTool> asks() {
        List<AiTool> l = new ArrayList<>(List.of(sentences()));
        all().stream().filter(t -> !t.name().equals("scan_copy")).forEach(l::add);
        return l;
    }

    private static final int PAGE_STYLES = 6, ALL_STYLES = 3_000, SENTENCES = 60, PLAIN_PAGES = 2;

    /**
     * 상품의 글을 문장으로. 어느 문장이 문제가 될 수 있는지는 모델이 고르고, 여기서는 읽은 그대로와 정해 둔 낱말이 있는지만 준다.
     * 몇 개를 읽었는지를 늘 함께 준다: 읽지 않은 상품을 괜찮다고 말하지 않게
     */
    private AiTool sentences() {
        return ToolKit.tool("copy_sentences", "담당 브랜드 상품의 글을 문장으로. flagged가 Y면 담당 상품 전체에서 확인할 낱말이 든 문장만, words를 주면 그 말이 든 문장만, 둘 다 없으면 최근 등록한 상품 " + PAGE_STYLES + "개의 글을 읽는다. word와 group은 서버의 낱말표가 찾은 것이고, 낱말표에 없는 문제는 문장을 읽고 골라야 한다", List.of(
                        ToolKit.yes("flagged", "담당 상품 전체를 확인할 낱말로 훑으려면 Y"),
                        AiTool.Param.text("words", "글에서 찾을 말. 상품의 글은 대부분 영어다. 같은 뜻의 영어와 우리말을 함께, 여러 개면 쉼표로, 다섯 개까지", false, 2, 80),
                        AiTool.Param.text("keyword", "상품명 일부 또는 품번 앞부분", false, 1, 20),
                        AiTool.Param.code("saleStatus", "판매 상태", false, Set.of("READY", "ON_SALE", "SUSPENDED", "DISCONTINUED")),
                        AiTool.Param.number("page", "다음 상품들을 이어 읽을 때. flagged와 words가 없으면 " + PLAIN_PAGES + "까지", false, 1, 100)),
                StyleTools.MENU, Scope.BRAND, true, Set.of("styleNo", "styleNm", "field", "sentence", "word", "group", "readStyleCnt", "allStyleCnt", "sentenceCnt"), SENTENCES, c -> {
            boolean flagged = "Y".equals(c.code("flagged"));
            String asked = c.text("words");
            List<String> words = asked == null ? List.of() : java.util.Arrays.stream(asked.split(",")).map(w -> w.replaceAll("[%_\\\\]", " ").strip()).filter(w -> w.length() >= 2).limit(5).toList();
            if (asked != null && words.isEmpty()) throw new ToolKit.BadArgument("찾을 말");
            // 찾는 말 없이 쪽을 넘기면 한 번에 만 자씩 쌓여 답하기 전에 글자 한도에 닿는다 (실제 광고-1)
            if (!flagged && words.isEmpty() && c.number("page", 1) > PLAIN_PAGES) throw new ToolKit.BadArgument("찾는 말 없이 넘길 수 있는 쪽");
            int size = flagged ? ALL_STYLES : PAGE_STYLES;
            var p = styles.copies(ToolKit.admin(c), new StyleAdminService.Search(null, null, null, null, c.code("saleStatus"), null, c.text("keyword")), words, c.number("page", 1), size);
            record Line(int at, Map<String, Object> row) {}
            List<Line> found = new ArrayList<>();
            for (Map<String, Object> s : p.items()) {
                int i = 0;
                List<Map<String, Object>> all = CopyCheck.sentences(fields(s.get("STYLE_NM"), s)), hit = flagged || words.isEmpty() ? all : all.stream().filter(m -> has(m, words)).toList();
                for (Map<String, Object> m : hit) {   // 훑을 때 words는 상품만 좁힌다. 찾을 때는 칸 이름처럼 고객이 읽지 않는 곳에만 있는 말을 찾은 것으로 세지 않는다
                    if (flagged && m.get("word") == null) continue;
                    Map<String, Object> r = row("styleNo", s.get("STYLE_NO"), "styleNm", s.get("STYLE_NM"));
                    r.putAll(m);
                    found.add(new Line(i++, r));
                }
            }
            if (flagged) found.sort(java.util.Comparator.comparingInt(Line::at));   // 한 상품의 문장이 앞을 다 차지하지 않게 상품마다 하나씩 돌아가며
            Map<String, Object> cond = row("flagged", flagged ? "확인할 낱말이 든 문장만" : words.isEmpty() ? "모든 문장" : "찾는 말이 든 문장", "page", c.number("page", 1), "saleStatus", c.code("saleStatus") == null ? "전체" : c.code("saleStatus"),
                    "note", "저장된 글만 읽었다. 사진 속 글자는 보지 않았다. 읽지 않은 상품은 알 수 없다." + (flagged || !words.isEmpty() ? "" : " 어떤 말이나 뜻이 적힌 상품을 찾는 질문이면 쪽을 넘기지 말고 그 말을 words에 넣어 다시 읽는다."));
            return new Found(found.stream().map(Line::row).limit(SENTENCES).toList(), found.size(), row("readStyleCnt", p.items().size(), "allStyleCnt", p.totalCnt(), "sentenceCnt", found.size()), cond);
        });
    }

    private static boolean has(Map<String, Object> m, List<String> words) {
        String t = String.valueOf(m.get("sentence")).toLowerCase(java.util.Locale.ROOT);
        return words.stream().anyMatch(w -> t.contains(w.toLowerCase(java.util.Locale.ROOT)));
    }

    /** 가격 점검만 가격 조회 권한이 필요하다 (구현 명세 4장 #16) */
    private AiTool tool(String name, String description, String menu, Set<String> fields, java.util.function.Function<Map<String, Object>, Check> check) {
        return ToolKit.tool(name, description, List.of(ToolKit.styleNo(true)), menu, Scope.BRAND, true, fields, FOR_MODEL, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            Map<String, Object> d = styles.detail(ToolKit.admin(c), c.code("styleNo"));
            if (d == null) return Found.none(cond);
            Check k = check.apply(d);
            cond.put("note", k.note());
            return new Found(k.findings().stream().limit(FOR_MODEL).toList(), k.findings().size(), Map.of(), cond);
        });
    }

    /** 점검할 상품. 담당 브랜드 밖이거나 없으면 null */
    public Long styleId(long adminUserId, String styleNo) { return styles.id(adminUserId, styleNo); }

    private Check copy(Map<String, Object> d) {
        return new Check("scan_copy", "문구", CopyCheck.scan(fields(StyleTools.map(d.get("style")).get("STYLE_NM"), StyleTools.map(d.get("content")))), "저장된 문구에서 정해 둔 낱말만 찾았다. 사진 속 글자는 보지 않았다.");
    }

    /** 고객이 읽는 글의 칸 이름 → 글 */
    private static Map<String, Object> fields(Object styleNm, Map<String, Object> t) {
        Map<String, Object> copy = new LinkedHashMap<>();
        copy.put("상품명", styleNm);
        copy.put("요약 설명", t.get("SUMMARY_DESC"));
        copy.put("디자이너 노트", t.get("DESIGNER_NOTE_CN"));
        copy.put("스타일링 팁", t.get("STYLING_TIP_CN"));
        copy.put("검색 노출 제목", t.get("META_TITLE_NM"));
        copy.put("검색 노출 설명", t.get("META_DESC"));
        copy.put("상세 이야기", StyleTools.json(t.get("STORY_JSON")));
        return copy;
    }

    private Check notice(Map<String, Object> d) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String m : StyleTools.missing(d)) if (m.startsWith("제조자") || m.startsWith("제조국") || m.startsWith("수입자") || m.startsWith("고시 항목")) out.add(row("item", m));
        return new Check("check_notice", "상품 고시", out, "제조자, 제조국, 수입자와 고시 항목이 비었는지만 보았다. 적힌 내용이 맞는지는 보지 않았다.");
    }

    /** 고객 화면이 쓰는 비교 기준가를, 가격 이력에서 따로 구한 앞 20일 최저가와 맞춰 본다. 어긋난 것만이 아니라 할인으로 보이는 컬러 전부 */
    private Check price(Map<String, Object> d) {
        String name = "할인 표시", styleNo = (String) StyleTools.map(d.get("style")).get("STYLE_NO");
        ProductDetail p = null;
        for (SalesChannel ch : SalesChannel.values()) if ((p = ToolKit.visible(products, ch, styleNo)) != null) break;
        if (p == null) return new Check("check_price_display", name, List.of(), "고객에게 보이지 않는 상품이라 할인 표시를 보지 않았다.");
        LocalDateTime now = LocalDateTime.now(clock);
        List<Map<String, Object>> rows = prices.stylePrices(p.styleId), out = new ArrayList<>();
        for (ProductDetail.Color c : p.colors) {
            if (c.comparisonBasePriceAmt == null || c.salePriceAmt == null || c.comparisonBasePriceAmt.compareTo(c.salePriceAmt) <= 0) continue;
            BigDecimal low = lowestBefore(rows, c.styleColorId, now);
            out.add(row("color", c.colorDisplayNm, "shownPrice", won(c.salePriceAmt), "basePrice", won(c.comparisonBasePriceAmt), "lowestIn20Days", won(low),
                    "ok", low != null && low.compareTo(c.comparisonBasePriceAmt) == 0 ? "맞음" : "다름"));
        }
        out.sort(java.util.Comparator.comparing(m -> "맞음".equals(m.get("ok"))));   // 다른 것 먼저
        return new Check("check_price_display", name, out, out.isEmpty() ? "지금 할인으로 보이는 컬러가 없다." : "지금 가격이 시작되기 전 20일의 최저 판매가와 비교했다.");
    }

    /** 지금 보이는 가격이 시작된 때를 찾고, 그 앞 20일에 보였던 가장 낮은 판매가. 그 전에 보인 가격이 없으면 null */
    static BigDecimal lowestBefore(List<Map<String, Object>> rows, long colorId, LocalDateTime now) {
        TreeSet<LocalDateTime> points = new TreeSet<>();
        for (Map<String, Object> r : rows) for (String k : List.of("appliedAt", "endedAt")) if (time(r.get(k)) != null && !time(r.get(k)).isAfter(now)) points.add(time(r.get(k)));
        Map<String, Object> cur = shownAt(rows, colorId, now);
        if (cur == null) return null;
        LocalDateTime start = now;
        for (LocalDateTime t : points.descendingSet()) {
            if (shownAt(rows, colorId, t) != cur) break;
            start = t;
        }
        LocalDateTime from = start.minusDays(BASE_DAYS);
        BigDecimal low = null;
        points.add(from);   // 20일 구간이 시작하는 때 보이던 가격도 넣는다
        for (LocalDateTime t : points.subSet(from, true, start, false)) {
            Map<String, Object> r = shownAt(rows, colorId, t);
            if (r != null && (low == null || ToolKit.dec(r.get("amount")).compareTo(low) < 0)) low = ToolKit.dec(r.get("amount"));
        }
        return low;
    }

    /** 그 시각에 보이던 판매가 줄: 컬러에 정한 것이 먼저, 없으면 상품 전체 */
    private static Map<String, Object> shownAt(List<Map<String, Object>> rows, long colorId, LocalDateTime t) {
        Map<String, Object> best = null;
        for (Map<String, Object> r : rows) {
            LocalDateTime a = time(r.get("appliedAt")), e = time(r.get("endedAt"));
            Object color = r.get("styleColorId");
            if (!"SALE_PRICE".equals(r.get("priceRowTypeCd")) || a == null || a.isAfter(t) || e != null && !e.isAfter(t) || color != null && ((Number) color).longValue() != colorId) continue;
            if (best == null || best.get("styleColorId") == null && color != null || (best.get("styleColorId") == null) == (color == null) && a.isAfter(time(best.get("appliedAt")))) best = r;
        }
        return best;
    }

    private static LocalDateTime time(Object v) { return v == null ? null : v instanceof java.sql.Timestamp s ? s.toLocalDateTime() : (LocalDateTime) v; }
}
