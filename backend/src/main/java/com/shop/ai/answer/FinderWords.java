package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Product;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Source;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 고객의 상품 찾기 답을 서버의 문장과 상품 카드로만 만든다. 모델은 찾을 조건과 보일 상품만 고르고, 글은 하나도 나가지 않는다.
 * <p>발표 전 임시 안정화 정책이다 (사용자 2026-12-26 08:42). 끄는 설정은 shop.ai.finder-server-text=false이고, 그러면 {@link ShopTalk}가 거른 모델의 글이 나간다.
 * 발표 뒤에는 확인된 상품 정보와 AI의 의견을 나누어 다시 여는 것이 개선 과제다
 */
final class FinderWords {

    static final String NOT_SOLD = "We don't have a category for that. I can search our products by category, color, size, material and price. What are you looking for?", HELP = "I can search our products by category, color, size, material and price. What are you looking for?",
            NOT_HERE = "I can't answer about orders or delivery here; please check your account. I can search our products by category, color, size, material and price. What are you looking for?", FAILED = "We couldn't load the details. Please try again.";
    private static final Pattern MATERIALS = Pattern.compile("(?i)\\b(?:materials?|fabrics?|made (?:of|from|out of)|composition)\\b|소재|재질|원단|혼용률|무엇으로 만|뭘로 만|뭐로 만"), MEASUREMENTS = Pattern.compile("(?i)\\b(?:measure\\w*|dimensions?|(?:how|too) (?:long|wide)|lengths?|widths?|chest|sleeves?|waist|inseam)\\b|실측|치수|총장|기장|길이|어깨|가슴|소매|허리|밑위|너비"),
            STOCK = Pattern.compile("(?i)\\b(?:in stock|stock|available|availability|sold out)\\b|재고|품절|남았|남아|살 수 있|구매할 수");

    /** 주문을 물은 말. 찾은 것이 없을 때 어떤 안내를 붙일지만 가른다: 주문의 값은 여기서 말하지 않는다 */
    private static final Pattern ORDERS = Pattern.compile("(?i)주문|배송(?!비)|도착|반품|환불|교환|\\b(?:orders?|ordered|deliver(?:y|ed|s)?|refund(?:s|ed)?|returns?|arrive[sd]?)\\b");

    private static String help(String asked, String otherwise) { return asked != null && ORDERS.matcher(asked).find() ? NOT_HERE : otherwise; }

    private FinderWords() {}

    /** @param text 답의 글 @param table 견줌이나 상품 정보의 표. 없으면 null */
    record Said(String text, Table table) {}

    /** @param asked 고객이 이번에 쓴 글 @param compared 마지막으로 성공한 견줌 @param info 마지막으로 성공한 상품 정보. 부르지 않았거나 실패했으면 null */
    static Said say(String asked, Result found, Outcome compared, Outcome info, Map<String, String> labels) { return say(asked, null, found, compared, info, labels); }

    /** @param noFilter 조건 없이 찾은 까닭 (SearchAnswer.Turn) */
    static Said say(String asked, String noFilter, Result found, Outcome compared, Outcome info, Map<String, String> labels) { return say(asked, asked, noFilter, found, compared, info, labels); }

    /** @param tongue 답의 언어를 정할 글 ({@link ShopKo#tongue}). 단추만 누른 답에서는 asked가 비어 있다 */
    static Said say(String asked, String tongue, String noFilter, Result found, Outcome compared, Outcome info, Map<String, String> labels) {
        boolean ko = ShopKo.korean(tongue);
        if (ko) labels = ShopKo.LABELS;
        List<Map<String, Object>> two = compared == null ? List.of() : compared.rows(), one = info == null ? List.of() : info.rows();
        if (found != null) {
            Said c = two.size() < 2 ? new Said("", null) : compare(two, labels, ko);
            String missing = found.notApplied().isEmpty() ? "" : ko ? " 적용하지 못한 조건: " + String.join(", ", found.notApplied().stream().map(n -> ShopKo.note(n, found.categories())).toList()) + "." : " We couldn't apply: " + String.join(", ", found.notApplied()) + ".";
            if (Browsing.unclear(asked, noFilter, found)) return new Said(((!c.text().isEmpty() ? c.text() : ShopKo.say(tongue, help(asked, "NOT_SOLD".equals(noFilter) ? NOT_SOLD : HELP))) + missing).strip(), c.table());
            return new Said((ShopTalk.result(found, ko) + missing + " " + c.text()).strip(), c.table());
        }
        if (two.size() > 1) return compare(two, labels, ko);
        if (two.size() == 1) return new Said(about(name(two.getFirst(), two), ko), table(two, labels, ko));
        if (!one.isEmpty()) return details(ShopKo.asked(asked), one.getFirst(), labels, ko);
        return new Said(ShopKo.say(tongue, compared != null || info != null ? FAILED : help(asked, HELP)), null);
    }

    private static String about(String names, boolean ko) { return ko ? names + "의 상품 정보입니다." : "Here are the details we have for " + names + "."; }

    private static Said compare(List<Map<String, Object>> rows, Map<String, String> labels, boolean ko) {
        List<BigDecimal> prices = rows.stream().map(r -> number(r.get("price"))).toList();
        Table t = table(rows, labels, ko);
        if (prices.contains(null)) return new Said(about(rows.stream().map(r -> name(r, rows)).collect(Collectors.joining(", ")), ko), t);   // 품절이라 값이 없는 것이 있으면 값을 견주지 않는다
        BigDecimal low = prices.stream().min(BigDecimal::compareTo).orElseThrow();
        List<Map<String, Object>> cheapest = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) if (prices.get(i).compareTo(low) == 0) cheapest.add(rows.get(i));
        String text;
        if (rows.size() == 2 && cheapest.size() == 2) text = ko ? "두 상품 모두 " + ShopKo.won(low) + "입니다." : "Both are " + won(low) + ".";
        else if (rows.size() == 2) {
            Map<String, Object> other = rows.get(cheapest.getFirst() == rows.getFirst() ? 1 : 0);
            BigDecimal gap = number(other.get("price")).subtract(low);
            text = ko ? Ko.subject(name(cheapest.getFirst(), rows)) + " " + name(other, rows) + "보다 " + ShopKo.won(gap) + " 저렴합니다." : name(cheapest.getFirst(), rows) + " is " + won(gap) + " less than " + name(other, rows) + ".";
        } else if (ko) text = cheapest.size() == 1 ? "이 " + rows.size() + "개 가운데 " + Ko.subject(name(cheapest.getFirst(), rows)) + " 가장 저렴합니다." : "이 가운데 가장 낮은 가격은 " + ShopKo.won(low) + "입니다.";
        else text = cheapest.size() == 1 ? name(cheapest.getFirst(), rows) + " has the lowest price of these " + rows.size() + "." : "The lowest price here is " + won(low) + ".";
        return new Said(text + (ko ? " 나머지는 표에서 확인해 주세요." : " The table shows the rest."), t);
    }

    /** 없다고 하는 것은 고객이 물었고, 조회가 성공했고, 그 칸이 비었을 때뿐이다 */
    private static Said details(String asked, Map<String, Object> r, Map<String, String> labels, boolean ko) {
        List<String> none = new ArrayList<>();
        if (MATERIALS.matcher(asked).find() && empty(r.get("materials"))) none.add(ko ? "소재" : "materials");
        if (MEASUREMENTS.matcher(asked).find() && empty(r.get("measurements"))) none.add(ko ? "실측" : "measurements");
        if (STOCK.matcher(asked).find() && empty(r.get("colors"))) none.add(ko ? "재고" : "stock");
        String nm = name(r, List.of(r)), missing = none.isEmpty() ? "" : ko ? nm + "의 " + String.join(", ", none) + " 정보는 등록되어 있지 않습니다." : "We don't have " + String.join(" or ", none) + " listed for " + nm + ".";
        List<List<String>> rows = new ArrayList<>();
        for (String k : List.of("category", "fit", "materials")) if (!empty(r.get(k))) rows.add(List.of(labels.getOrDefault(k, k), r.get(k).toString()));
        Map<String, List<String>> sizes = new LinkedHashMap<>();
        for (Map<?, ?> m : maps(r.get("measurements"))) sizes.computeIfAbsent(m.get("size") + (m.get("piece") == null ? "" : ", " + m.get("piece")), k -> new ArrayList<>()).add(m.get("partNm") + " " + m.get("cm") + " cm");
        sizes.forEach((z, l) -> rows.add(List.of(labels.getOrDefault("measurements", "measurements") + " (" + z + ")", String.join(", ", l))));
        for (Map<?, ?> c : maps(r.get("colors"))) {
            String in = maps(c.get("sizes")).stream().filter(z -> Boolean.TRUE.equals(z.get("inStock"))).map(z -> z.get("size").toString()).collect(Collectors.joining(", "));
            rows.add(List.of(labels.getOrDefault("sizesInStock", "sizesInStock") + " (" + c.get("color") + ")", in.isEmpty() ? ko ? "품절" : "Sold out" : in));
        }
        if (rows.isEmpty()) return new Said(missing.isEmpty() ? ShopKo.say(ko ? "가" : "", FAILED) : missing, null);
        return new Said((missing + " " + about(nm, ko)).strip(), new Table("", List.of(labels.getOrDefault("styleNm", "styleNm"), nm), rows));
    }

    private static Table table(List<Map<String, Object>> rows, Map<String, String> labels, boolean ko) {
        List<String> cols = List.of("styleNm", "price", "materials", "fit", "size", "measurements", "sizesInStock").stream().filter(k -> rows.stream().anyMatch(r -> !empty(r.get(k)))).toList();
        return new Table("", cols.stream().map(k -> labels.getOrDefault(k, k)).toList(), rows.stream().map(r -> cols.stream().map(k -> empty(r.get(k)) ? "-" : ko && r.get(k).equals("Sold out") ? "품절" : r.get(k).toString()).toList()).toList());
    }

    /** 모델이 고른 상품. 고르지 않았으면 찾은 차례로 앞의 것: "몇 개를 보인다"고 하고 카드가 없으면 안 된다 */
    static List<Product> cards(List<Product> picked, Result found) { return cards(picked, found, ""); }

    /** @param asked 고객이 이번에 쓴 글. 까닭을 그 언어로 쓴다 */
    static List<Product> cards(List<Product> picked, Result found, String asked) {
        boolean ko = ShopKo.korean(asked);
        List<Product> l = !picked.isEmpty() || found == null ? picked : found.hits().stream().limit(ProductSearch.SHOWN).map(h -> new Product(h.styleNo(), "", h.colorCd())).toList();
        // 찾은 것이 카드에 다 들어가는 수면 모두 보인다: "2개를 찾았습니다"라고 하고 하나만 보이지 않게 (12-28 실제 모델, 찾5). 고른 것이 앞에 온다
        if (!picked.isEmpty() && found != null && found.total() <= ProductSearch.SHOWN && picked.stream().allMatch(p -> found.hits().stream().anyMatch(h -> h.styleNo().equals(p.styleNo()))))
            l = java.util.stream.Stream.concat(picked.stream(), found.hits().stream().filter(h -> picked.stream().noneMatch(p -> p.styleNo().equals(h.styleNo()))).map(h -> new Product(h.styleNo(), "", h.colorCd()))).toList();
        return l.stream().map(p -> new Product(p.styleNo(), why(found == null ? null : SearchAnswer.hit(found, p.styleNo()), found, ko), p.colorCd())).toList();
    }

    /** 고객이 말한 조건 가운데 이 상품의 자료로 맞거나 맞지 않다고 확인한 것만. 확인할 자료가 없는 조건은 말하지 않는다 */
    static String why(Hit h, Result found, boolean ko) {
        if (h == null || found.soldOutHits().contains(h)) return "";
        List<String> yes = new ArrayList<>(), no = new ArrayList<>();
        Map<Kind, List<String>> said = new LinkedHashMap<>(), dropped = new LinkedHashMap<>();
        found.state().conditions().stream().filter(c -> c.source() != Source.SUGGESTED).forEach(c -> said.computeIfAbsent(c.kind(), k -> new ArrayList<>()).add(c.value()));
        found.relaxed().stream().filter(c -> c.source() != Source.SUGGESTED).forEach(c -> dropped.computeIfAbsent(c.kind(), k -> new ArrayList<>()).add(c.value()));
        said.forEach((k, vs) -> {
            String s = match(k, vs, h, found, ko);
            if (s != null) yes.add(s);
        });
        dropped.forEach((k, vs) -> {
            if (said.containsKey(k)) return;
            boolean off = switch (k) {
                case SIZE -> vs.stream().noneMatch(h.sizesInStock()::contains);
                case MAX_PRICE -> h.price().compareTo(new BigDecimal(vs.getFirst())) > 0;
                case PRICE_BELOW -> h.price().compareTo(new BigDecimal(vs.getFirst())) >= 0;
                case MIN_PRICE -> h.price().compareTo(new BigDecimal(vs.getFirst())) < 0;
                case ON_SALE -> h.discountRt() == 0;
                default -> false;   // 찾은 상품에 색 계열, 소재, 분류의 답이 다 있지는 않다
            };
            if (off) no.add(spoken(k, vs.getFirst(), found, ko));
        });
        String a = yes.isEmpty() ? "" : (ko ? "맞는 조건: " : "Matches: ") + String.join(", ", yes), b = no.isEmpty() ? "" : (ko ? "맞지 않는 조건: " : "Not matched: ") + String.join(", ", no);
        return a.isEmpty() ? b : b.isEmpty() ? a : a + ". " + b;
    }

    private static String spoken(Kind k, String v, Result found, boolean ko) { return ko ? ShopKo.spoken(k, v, found.categories()) : SearchAnswer.spoken(k, v, found.categories()); }

    private static String match(Kind k, List<String> vs, Hit h, Result found, boolean ko) {
        return switch (k) {
            case COLOR -> h.colorCd() == null || vs.size() > 1 ? null : spoken(k, vs.getFirst(), found, ko);   // 여럿 가운데 어느 색이 맞았는지는 카드의 컬러가 보인다
            case SIZE -> {
                List<String> in = vs.stream().filter(h.sizesInStock()::contains).toList();
                yield in.isEmpty() ? null : ko ? "사이즈 " + String.join(", ", in) + " 구매 가능" : "size " + String.join(", ", in) + " in stock";
            }
            case MATERIAL -> h.liningOnly() || vs.size() > 1 || h.materials() == null ? null : spoken(k, vs.getFirst(), found, ko);   // 안감에만 있는 소재는 그 소재의 옷이라고 하지 않는다
            case ON_SALE -> h.discountRt() > 0 ? h.discountRt() + (ko ? "% 할인" : "% off") : null;
            case MAX_PRICE, PRICE_BELOW, MIN_PRICE, CATEGORY -> vs.size() > 1 ? null : spoken(k, vs.getFirst(), found, ko);
            case GENDER -> null;   // 공용 상품이 섞일 수 있어 말하지 않는다
        };
    }

    private static String name(Map<String, Object> r, List<Map<String, Object>> all) {
        String nm = Objects.toString(r.get("styleNm"), ""), no = Objects.toString(r.get("styleNo"), "");
        return nm.isBlank() ? no : all.stream().filter(x -> nm.equals(x.get("styleNm"))).count() > 1 ? nm + " (" + no + ")" : nm;
    }

    private static boolean empty(Object v) { return v == null || v instanceof Collection<?> c && c.isEmpty() || v.toString().isBlank(); }

    private static List<Map<?, ?>> maps(Object v) {
        List<Map<?, ?>> out = new ArrayList<>();
        if (v instanceof Collection<?> c) for (Object o : c) if (o instanceof Map<?, ?> m) out.add(m);
        return out;
    }

    private static BigDecimal number(Object v) {
        try {
            return v == null ? null : new BigDecimal(v.toString().replaceAll("[₩,\\s]", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String won(BigDecimal v) { return "₩" + NumberFormat.getIntegerInstance(Locale.US).format(v); }
}
