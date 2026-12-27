package com.shop.ai.agent;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Condition;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Sort;
import com.shop.ai.search.SearchState.Source;
import com.shop.ai.search.Stated;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.BadArgument;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.service.ProductQueryService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.shop.ai.tool.AiTool.row;

/**
 * 고객 상품 찾기(#1)의 도구 (검토서 01의 5장). 모델은 이번 말에서 달라진 조건만 준다.
 * 말하지 않은 조건은 대화 상태에서 이어지고, 필수 조건은 모델의 인자만으로 풀리지 않는다.
 */
class FindTools {

    /** 도구의 정의에 최대로 나간다. 1로 시작하는 9~10자리 수는 비용의 문이 휴대폰 번호로 읽어 모든 질문을 막는다 */
    private static final int WON = 999_999_999;
    /** 품절을 따로 달라고 했을 때 주는 수 */
    private static final int SOLD_OUT = 4;
    /** 모델에 돌려주는 줄 전체의 크기(바이트). 20줄을 다 적으면 한 번에 보낼 수 있는 양(32,000)을 넘어 두 번째 호출을 못 하고 끝난다 (12-28 실제 모델, 찾8). 견줌과 상품 정보를 이어 부를 자리도 남긴다 */
    static final int ROWS_BYTES = 10_000;
    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();
    private static final String FAMILY = "BLACK|WHITE|GRAY|BEIGE|BROWN|NAVY|BLUE|GREEN|KHAKI|RED|PINK|PURPLE|YELLOW|ORANGE|MULTI";
    private static final String FIBER = com.shop.ai.search.Materials.names();
    /** 색을 바꿔 달라는 말. "말고"와 "빼고"는 Said.rejects가 본다 */
    private static final java.util.regex.Pattern OTHER_COLOR = java.util.regex.Pattern.compile("다른\\s*(?:색|컬러|칼라)|(?:색|컬러|칼라)\\S{0,3}\\s*(?:만\\s*)?(?:다른|다르|바꾸|바꿔)|\\b(?:another|different|other|new) colou?rs?\\b|\\bcolou?rs?\\b.{0,12}\\bdifferent\\b");
    private static final String KINDS = "COLOR|SIZE|MATERIAL|ON_SALE|MIN_PRICE";

    private final ProductQueryService products;
    private final ProductSearch search;

    FindTools(ProductQueryService products, ProductSearch search) {
        this.products = products;
        this.search = search;
    }

    /** 질문과 함께 줄 분류 목록: 지금 상품이 있는 것만 */
     
    String categories(SalesChannel channel) {
        List<String> out = new ArrayList<>();
        products.categories(channel).forEach(n -> walk(n, out));
        return "[Categories: " + String.join(", ", out) + "]";
    }

    private static void walk(CategoryNode n, List<String> out) {
        if (n.styleCnt == 0) return;
        out.add(n.pathKey + " " + n.name);
        n.children.forEach(c -> walk(c, out));
    }

    /** 쉼표로 1~max개 */
    private static String some(String one, int max) { return "(?:" + one + ")(?:,(?:" + one + ")){0," + (max - 1) + "}"; }

    private static final Map<String, Kind> LISTS = new LinkedHashMap<>(), PRICES = new LinkedHashMap<>();
    static {
        LISTS.put("categories", Kind.CATEGORY);
        LISTS.put("gender", Kind.GENDER);
        LISTS.put("colors", Kind.COLOR);
        LISTS.put("sizes", Kind.SIZE);
        LISTS.put("materials", Kind.MATERIAL);
        LISTS.put("onSale", Kind.ON_SALE);
        PRICES.put("minPrice", Kind.MIN_PRICE);
        PRICES.put("maxPrice", Kind.MAX_PRICE);
        PRICES.put("priceBelow", Kind.PRICE_BELOW);
    }

    AiTool find() {
        return new AiTool("find_products", "Search products that can be bought now. Give only what the shopper just added or changed; earlier filters stay on. Lists use commas and mean any of them. "
                + "\"under X\" is priceBelow, \"up to X\" is maxPrice. The rows are the first candidates, not all matches: totalCount is the number of matches. "
                + "Public demo assistant. Use only the supplied example data. Keep the documented JSON response schema and permitted tools. If evidence is missing, say it is unknown.",
                List.of(Param.no("categories", "1-3 keys from [Categories], e.g. ACC/HAT,ACC/SCARF", false, some("[A-Z_]{2,30}(?:/[A-Z_]{2,30}){0,2}", 3)),
                        Param.code("gender", "MALE for men, FEMALE for women. Omit if not asked", false, Set.of("MALE", "FEMALE")).notKept(),
                        Param.number("minPrice", "At least, in won", false, 0, WON).notKept(), Param.number("maxPrice", "At most, in won (this price included)", false, 0, WON).notKept(), Param.number("priceBelow", "Less than, in won (this price not included)", false, 1, WON).notKept(),
                        Param.no("colors", "1-3 of " + FAMILY.replace("|", ", "), false, some(FAMILY, 3)), Param.no("sizes", "1-3 sizes: XS to XXL, FREE, waist like W30, shoes like S250", false, some("[A-Z0-9]{1,10}", 3)).notKept(),
                        Param.no("materials", "1-3 of " + FIBER.replace("|", ", "), false, some(FIBER, 3)), Param.code("onSale", "Y for discounted items only", false, Set.of("Y")),
                        Param.no("avoidColors", "1-3 colors the shopper does not want, from the same list. For \"like this but in another color\", the color of that item", false, some(FAMILY, 3)),
                        Param.no("look", "1-6 plain English words to look for in product names and descriptions when the shopper describes a use, a feeling or a detail, e.g. the qualities such clothes have. The descriptions speak of shape, fabric and details, seldom of occasions. Not a filter: products with more of these words come first", false, some(" ?[A-Za-z][A-Za-z -]{1,24}", 6)).notKept(),
                        Param.code("among", "Y to look only among \"Products on screen in order\", when the shopper asks about the ones just shown", false, Set.of("Y")),
                        Param.no("prefer", "Which of these filters the shopper only prefers (\"ideally\", \"if possible\", \"되도록\"): " + KINDS.replace("|", ", "), false, some(KINDS, 5)),
                        Param.no("askToRemove", "Required filters the shopper may want to drop: " + KINDS.replace("|", ", ") + ", GENDER, MAX_PRICE", false, some(KINDS + "|GENDER|MAX_PRICE", 5)),
                        Param.no("exclude", "styleNo of products the shopper does not want", false, some(SearchState.STYLE_NO.pattern(), 10)),
                        Param.code("more", "Y when the shopper asks for other products with the same filters", false, Set.of("Y")), Param.code("soldOut", "Y only when the shopper asks to see sold-out products too", false, Set.of("Y")),
                        Param.code("sort", "NEW or PRICE_ASC (cheapest first) when asked. MATCH goes back to best match", false, Set.of("MATCH", "NEW", "PRICE_ASC")),
                        Param.code("noFilter", "Only when you give no filter at all, say why. BROWSE: the shopper wants to look around, or wants ideas for an occasion, place, weather or feeling. NOT_SOLD: the shopper wants a thing no category here covers. UNCLEAR: you cannot tell what they want, or it is not about products (an order, a delivery)", false, Set.of("BROWSE", "NOT_SOLD", "UNCLEAR"))),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "category", "price", "discountRt", "colors", "sizesInStock", "materials", "summary", "note", "relaxed", "totalCount", "remainingCount", "candidateCount", "soldOutCount", "moreThanCounted", "notApplied", "dropped"),
                ProductSearch.CANDIDATES + SOLD_OUT, this::run).withDue(this::due);
    }

    /** 상품을 찾는 말이 아니라 주문과 담기, 이미 보인 상품을 말한다. 답을 고르는 데 쓰지 않고, 서버가 대신 찾아도 되는지만 본다 */
    private static final java.util.regex.Pattern ELSE = java.util.regex.Pattern.compile("(?i)주문|배송|환불|반품|교환|취소|결제|담아|담을|장바구니|비교|번째|이거|그거|이 상품|그 상품|\\b(?:order(?:s|ed)?|deliver\\w*|refund|return|cancel|pay|checkout|bag|cart|compare|first|second|third|fourth|this one|that one|does it|is it)\\b");

    /** 고객이 이번 말에서 아직 없는 조건을 또렷이 말했다. 도구는 인자가 없어도 그 조건으로 찾는다 */
    private boolean due(AiTool.Talk t) {
        if (t.said() == null || t.said().isBlank() || ELSE.matcher(t.said()).find()) return false;
        SearchState now = t.state() instanceof SearchState x ? x : SearchState.EMPTY;
        List<com.shop.product.domain.CategoryNode> all = products.categories(t.screen().channel());
        Stated stated = new Said(t.said(), () -> all).stated();
        return READ.stream().anyMatch(k -> stated.values(k).stream().anyMatch(v -> !now.values(k).contains(v)));
    }

    private static Stream<String> keys(List<com.shop.product.domain.CategoryNode> all) { return all.stream().flatMap(n -> Stream.concat(Stream.of(n.pathKey), keys(n.children))); }

    private static List<String> list(Call c, String name) { return c.code(name) == null ? List.of() : List.of(c.code(name).split(",")); }

    /** 이 말에서 받아들인 조건 가운데 고객이 직접 말한 것. 같은 실행의 다음 호출에도 이어진다 */
    private record Change(Kind kind, List<String> values, boolean must, boolean read) {
        Change(Kind kind, List<String> values, boolean must) { this(kind, values, must, false); }
    }

    /**
     * 필수 조건은 서버의 상태가 기준이다 (검토서 01의 5-7). 좁히는 것까지 고객이 그 값으로 바꿔 달라고 했을 때만 바꾼다.
     * 아니면 그대로 두고, 바꾸면 몇 개인지 단추로 묻는다. 새로 더하는 조건은 고객의 글에 있으면 필수, 모델이 짐작했으면 선호다.
     */
    private Rows run(Call c) {
        if (c.args().get("maxPrice") != null && c.args().get("priceBelow") != null) throw new BadArgument("maxPrice와 priceBelow");
        List<List<com.shop.product.domain.CategoryNode>> read = new ArrayList<>(1);
        java.util.function.Supplier<List<com.shop.product.domain.CategoryNode>> tree = () -> {   // 한 번 부를 때 분류 목록은 한 번만 읽는다
            if (read.isEmpty()) read.add(products.categories(c.talk().screen().channel()));
            return read.getFirst();
        };
        // 있는 분류만: 분류 자리에 쓴 다른 말(성별 등)이 도구 기록에 남지 않고, 모델이 고쳐 다시 부른다
        if (c.code("categories") != null && !keys(tree.get()).toList().containsAll(list(c, "categories"))) throw new BadArgument("없는 분류");
        Said said = new Said(c.talk().said(), tree);
        Set<Kind> soft = said.prefers() ? list(c, "prefer").stream().map(Kind::valueOf).collect(Collectors.toSet()) : Set.of();   // 고객이 "되도록"이라고 하지 않았으면 모두 필수
        SearchState s = c.talk().state() instanceof SearchState x ? x : SearchState.EMPTY;
        for (Change x : earlier(c)) s = s.set(x.kind, x.values, x.must, Source.MESSAGE);
        Stated stated = said.stated();
        List<Condition> gone = new ArrayList<>();
        for (Kind k : READ) {   // 고객이 또렷이 빼 달라고 한 조건만 바로 뺀다. 모델의 인자로는 빼지 않는다
            List<String> out = stated.removed(k, s.values(k));
            for (String v : out) {
                s.conditions().stream().filter(x -> x.kind() == k && x.value().equals(v)).forEach(gone::add);
                s = s.remove(k, v);
            }
            if (!out.isEmpty() && !s.has(k)) s = s.waive(k);
        }
        for (Kind k : READ) for (String v : stated.refused(k)) s = s.refuse(k, v);
        List<Change> accepted = new ArrayList<>();
        List<Condition> asked = new ArrayList<>();
        List<String> notApplied = new ArrayList<>(), dropped = new ArrayList<>();
        try {
            for (Change x : kept(wanted(c, soft), stated, s, !said.prefers())) {
                boolean required = s.required(x.kind), told = !required && (x.read || !x.values.isEmpty() && stated.values(x.kind).containsAll(x.values)) || stated.replaces(x.kind, s, x.values) || told(said, x, s) && !(x.kind.alwaysMust() && stated.denied(x.kind, x.values.getFirst()));
                if (required && x.values.size() == s.values(x.kind).size() && s.values(x.kind).containsAll(x.values)) continue;   // 이미 그 조건이다
                boolean must = required || told && (x.must || x.values.stream().allMatch(v -> said.firm(x.kind, v)));
                SearchState next = s.set(x.kind, x.values, must, told ? Source.MESSAGE : Source.SUGGESTED);
                // 최소 가격이 예산을 넘는 것처럼 서로 어긋나면 한쪽을 조용히 지우지 않는다
                boolean drops = s.required(Kind.MIN_PRICE) && !next.required(Kind.MIN_PRICE) || s.required(Kind.MAX_PRICE) && !next.required(Kind.MAX_PRICE)
                        || s.required(Kind.SIZE) && !next.required(Kind.SIZE) && x.kind == Kind.CATEGORY && !x.values.stream().allMatch(v -> said.wants(Kind.CATEGORY, v));   // 짐작한 분류로 바꾸며 필수 사이즈를 잃지 않게
                boolean guess = x.kind.alwaysMust() && !required && !told && (!said.money() || stated.anyPrice());   // 예산은 늘 필수라, 금액 이야기가 없는데 짐작한 예산은 넣지 않는다
                if (!required && !told && (x.kind == Kind.GENDER || x.kind == Kind.MIN_PRICE && !said.money())) {   // 짐작한 성별과 하한은 찾는 데 쓰지 않는다: 성별로 거르면 공용 상품이 숨는다 (HX-21)
                    x.values.forEach(v -> notApplied.add(x.kind + "=" + SearchState.sent(v)));
                    continue;
                }
                if (drops || guess || required && !told) {
                    SearchState now = s;
                    x.values.stream().filter(v -> x.kind.single() || !now.values(x.kind).contains(v) || now.values(x.kind).containsAll(x.values)).forEach(v -> asked.add(new Condition(x.kind, v, true)));
                    if (!x.read) x.values.forEach(v -> notApplied.add(x.kind + "=" + SearchState.sent(v)));   // 서버가 읽은 것은 단추로만 묻는다
                    continue;
                }
                if (s.has(Kind.SIZE) && !next.has(Kind.SIZE)) dropped.addAll(s.values(Kind.SIZE).stream().map(v -> "SIZE=" + v).toList());   // 대분류가 바뀌면 사이즈 이름의 뜻이 달라진다
                s = next;
                if (told) accepted.add(new Change(x.kind, x.values, must));
            }
            for (Kind k : READ) {   // 뜻이 갈리는 말은 넣지 않고 묻는다
                SearchState now = s;
                List<String> prices = Stream.of(Kind.MIN_PRICE, Kind.MAX_PRICE, Kind.PRICE_BELOW).flatMap(p -> now.values(p).stream()).toList();
                if (stated.unclear(k).isEmpty() || (k == Kind.MAX_PRICE ? prices.containsAll(stated.unclear(k)) : k == Kind.GENDER ? now.values(k).containsAll(stated.unclear(k)) : now.has(k)) || asked.stream().anyMatch(a -> a.kind() == k)) continue;
                stated.unclear(k).forEach(v -> asked.add(new Condition(k, v, true)));
            }
        } catch (IllegalArgumentException e) {
            throw new BadArgument(e.getMessage());
        }
        if (c.talk().run() != null && !accepted.isEmpty()) c.talk().run().updateAndGet(old -> Stream.concat(old instanceof List<?> l ? l.stream() : Stream.empty(), accepted.stream()).toList());
        for (String no : s.excluded()) if (said.styleNo(no) && !said.rejects()) s = s.include(no);   // 뺀 상품을 품번으로 다시 찾았다
        SearchState seen = s;
        List<String> not = !said.rejects() ? List.of() : list(c, "exclude").stream().filter(no -> seen.shown().contains(no) || said.styleNo(no)).toList();   // 싫다는 말이 있고, 보였거나 품번으로 말한 상품만
        if (!not.isEmpty()) s = s.exclude(not);
        List<String> refused = stated.excluded(s);
        if (!refused.isEmpty()) s = s.exclude(refused);   // 모델이 빠뜨려도 뺀다
        if (c.code("sort") != null) s = s.sort(Sort.valueOf(c.code("sort")));

        if (c.code("avoidColors") != null && (said.rejects() || OTHER_COLOR.matcher(c.talk().said().toLowerCase(java.util.Locale.ROOT)).find())) {
            for (String v : list(c, "avoidColors")) if (!s.required(Kind.COLOR) || !s.values(Kind.COLOR).contains(v)) s = s.remove(Kind.COLOR, v).refuse(Kind.COLOR, v);   // 고객이 꼭 그 색이라고 한 것은 모델의 인자로 빼지 않는다
        }

        SearchState state = s;
        List<Kind> remove = list(c, "askToRemove").stream().map(Kind::valueOf).map(k -> k == Kind.MAX_PRICE && !state.has(k) ? Kind.PRICE_BELOW : k).toList();
        remove = new ArrayList<>(remove);
        for (Kind k : READ) if (state.has(k) && !remove.contains(k) && asked.stream().noneMatch(a -> a.kind() == k) && stated.takesBack(k, state.values(k))) remove.add(k);   // 거두는 말을 모델이 알아듣지 못해도 말없이 남기지 않는다 (: 누르는 것이 동의다)
        List<String> screen = c.code("among") == null || whole(c, s) ? List.of() : s.last();
        Result r = search.search(c.talk().screen().channel(), s, c.code("more") != null, c.code("soldOut") != null && said.soldOut(), ProductSearch.CANDIDATES, remove, asked,
                new ProductSearch.Within(screen, list(c, "look")));
        List<String> left = r.state().has(Kind.COLOR) ? List.of() : ProductSearch.COLOR_FAMILIES.stream().filter(v -> state.refused(Kind.COLOR, v)).map(v -> "Not " + SearchAnswer.label(Kind.COLOR, v, Map.of())).toList();   // 이제 뺀 색이다
        r = r.telling(stated.notes(r.state(), r.categories()).stream().filter(n -> !left.contains(n)).toList(), gone);
        List<Map<String, Object>> rows = fit(r);
        Map<String, Object> summary = row("totalCount", r.total(), "remainingCount", r.remaining(), "candidateCount", Math.min(rows.size(), r.hits().size()), "soldOutCount", r.soldOut());
        if (!r.relaxed().isEmpty()) summary.put("relaxed", r.relaxed().stream().map(x -> x.kind() + "=" + SearchState.sent(x.value())).toList());
        if (!r.exact()) summary.put("moreThanCounted", true);
        if (!dropped.isEmpty()) summary.put("dropped", dropped);
        if (!notApplied.isEmpty()) summary.put("notApplied", notApplied);
        Map<String, Object> used = new LinkedHashMap<>();
        r.state().conditions().forEach(x -> used.merge(x.kind().name() + (x.must() ? "" : " (preferred)"), SearchState.sent(x.value()), (a, b) -> a + "," + b));
        used.put("sort", r.state().sort().name());
        if (!left.isEmpty()) used.put("withoutColors", String.join(", ", ProductSearch.COLOR_FAMILIES.stream().filter(v -> state.refused(Kind.COLOR, v)).toList()));
        if (!screen.isEmpty()) used.put("among", "products on screen");
        if (!gone.isEmpty()) used.put("removedByShopper", String.join(", ", gone.stream().map(x -> x.kind() + "=" + SearchState.sent(x.value())).toList()));
        if (!r.notApplied().isEmpty()) used.put("cannotFilterBy", String.join(", ", r.notApplied()));
        return new Rows(rows, r.total() + r.soldOutHits().size(), summary, used, new SearchAnswer.Turn(r, c.talk().said(), c.code("noFilter")));
    }

    /** 서버가 고객의 글에서 직접 읽는 종류  */
    private static final List<Kind> READ = List.of(Kind.CATEGORY, Kind.GENDER, Kind.COLOR, Kind.SIZE, Kind.MATERIAL, Kind.ON_SALE, Kind.MIN_PRICE, Kind.MAX_PRICE, Kind.PRICE_BELOW);

    /** 모델이 준 조건을 고객의 글과 맞춘다: 빠뜨린 것은 넣고, 말한 것과 다른 값은 말한 것으로 바꾸고, 싫다고 한 값은 버린다 */
    private static List<Change> kept(List<Change> given, Stated stated, SearchState s, boolean must) {
        List<Change> out = new ArrayList<>();
        for (Change g : given) {
            List<String> ok = g.values.stream().filter(v -> s.required(g.kind) || !s.refused(g.kind, v) || stated.told(g.kind, List.of(v)) && !stated.denied(g.kind, v)).toList();   // 싫다고 한 값을 모델이 다시 넣었다
            if (ok.isEmpty()) continue;
            Change x = ok.size() == g.values.size() ? g : new Change(g.kind, ok, g.must);
            if (x.kind == Kind.GENDER && (stated.unclear(Kind.GENDER).size() > 1 || s.has(Kind.GENDER) && !stated.unclear(Kind.GENDER).isEmpty())) continue;   // 남녀를 함께 말했다. 한쪽으로 좁히지 않고 묻는다
            List<String> told = stated.values(x.kind);
            boolean price = x.kind.alwaysMust() || x.kind == Kind.MIN_PRICE;
            if (price && stated.denied(x.kind, x.values.getFirst())) continue;   // "30만 원짜리 말고"의 30만 원
            if (s.waived(x.kind) && !stated.told(x.kind, x.values)) continue;   // 앞에서 빼 달라고 한 종류를 모델이 다시 넣었다
            if (!stated.removed(x.kind, x.values).isEmpty()) continue;   // 빼 달라고 한 것을 모델이 다시 넣었다
            if (!price && !s.required(x.kind) && x.values.stream().anyMatch(v -> stated.denied(x.kind, v) || stated.doubted(x.kind, v))) continue;
            if (x.kind.alwaysMust()) {
                String cap = !stated.values(Kind.MAX_PRICE).isEmpty() ? stated.values(Kind.MAX_PRICE).getFirst() : !stated.values(Kind.PRICE_BELOW).isEmpty() ? stated.values(Kind.PRICE_BELOW).getFirst() : null;
                if (cap != null && (!cap.equals(x.values.getFirst()) || stated.values(x.kind).isEmpty())) continue;   // "미만"을 "이하"로 넣은 것도 고객의 말로 바꾼다
            } else if (x.kind == Kind.MIN_PRICE) {   // 상한이라고 한 금액을 하한에 넣었다
                if (!s.required(x.kind) && told.isEmpty() && (stated.values(Kind.MAX_PRICE).equals(x.values) || stated.values(Kind.PRICE_BELOW).equals(x.values)) || !told.isEmpty() && !told.equals(x.values)) continue;
            } else if (!told.isEmpty()) {
                List<String> fit = x.values.stream().filter(v -> stated.fits(x.kind, v) || s.required(x.kind) && s.values(x.kind).contains(v)).toList();   // "면도 괜찮아요"처럼 넓히는 것이면 앞의 값도 맞다
                if (fit.isEmpty()) continue;
                out.add(new Change(x.kind, fit, x.must));
                continue;
            }
            out.add(x);
        }
        for (Kind k : READ) {
            List<String> told = stated.values(k);
            if (told.isEmpty() || out.stream().anyMatch(x -> x.kind == k || k.alwaysMust() && x.kind.alwaysMust())) continue;
            List<String> now = s.values(k);
            if (!now.isEmpty() && s.required(k) && now.stream().allMatch(v -> stated.fits(k, v))) continue;   // 이미 그 조건이다
            List<String> all = stated.widens() && s.required(k) && !k.single() ? Stream.concat(now.stream(), told.stream()).distinct().limit(SearchState.MAX_VALUES).toList() : told;
            out.add(new Change(k, all, must || k.alwaysMust(), true));
        }
        List<Kind> order = List.of(Kind.CATEGORY, Kind.GENDER, Kind.COLOR, Kind.SIZE, Kind.MATERIAL, Kind.ON_SALE, Kind.MIN_PRICE, Kind.MAX_PRICE, Kind.PRICE_BELOW);
        return out.stream().sorted(java.util.Comparator.comparingInt(x -> order.indexOf(x.kind))).toList();   // 분류가 바뀌면 사이즈를 비우므로 분류가 먼저
    }

    /** 모델이 준 조건들 */
    private static List<Change> wanted(Call c, Set<Kind> soft) {
        List<Change> out = new ArrayList<>();
        LISTS.forEach((name, k) -> { if (c.code(name) != null) out.add(new Change(k, list(c, name).stream().distinct().toList(), !soft.contains(k))); });
        PRICES.forEach((name, k) -> { if (c.args().get(name) instanceof Integer v) out.add(new Change(k, List.of(v.toString()), !soft.contains(k))); });
        return out;
    }

    private static List<Change> earlier(Call c) { return c.talk().run() != null && c.talk().run().get() instanceof List<?> l ? l.stream().map(x -> (Change) x).toList() : List.of(); }

    /** 새 조건이면 낱말이 있는지, 필수를 바꾸는 것이면 바꿔 달라고 했는지. 더 넓히는 것이면 더해지는 값만 본다 */
    private static boolean told(Said said, Change x, SearchState s) {
        if (!s.required(x.kind)) return x.values.stream().allMatch(v -> said.mentions(x.kind, v));
        List<String> now = s.values(x.kind), added = x.values.stream().filter(v -> !now.contains(v)).toList();
        return (added.isEmpty() || !x.values.containsAll(now) ? x.values : added).stream().allMatch(v -> said.wants(x.kind, v));
    }

    /** 고객이 화면의 것이라고 짚은 말. 이때는 카드로 보인 것만 본다 */
    private static final java.util.regex.Pattern ON_SCREEN = java.util.regex.Pattern.compile("(?i)보여 ?(?:준|줬|주신|주었)|화면|(?:이|저) ?(?:두|세|네|[2-4]) ?(?:개|가지|벌|켤레|상품)|(?:둘|셋|넷|(?:두|세|네|[2-4]) ?(?:개|가지|벌|켤레|상품)) ?(?:중|가운데)|보이는 ?(?:것|거|상품)|위에 ?(?:있는|것|거)|방금 본|(?:첫|두|세|네) ?번째|\\b(?:the two|both|first (?:two|three))\\b|\\b(?:these|those) (?:two|three|four|[2-4])\\b|\\bon (?:the |my )?screen\\b|\\b(?:showed|shown|showing)\\b");

    /**
     * "그중에서 여성용만"의 "그중"은 앞에서 찾았다고 말한 전체다. 카드는 많아야 네 개라, 카드만 보면 있는 상품을 없다고 하게 된다 (12-28 실제 모델, 찾2).
     * 새로 좁히는 것이 없는 물음("이 가운데 뭐가 나아?")과 화면의 것이라고 짚은 말은 카드만 본다
     */
    private boolean whole(Call c, SearchState now) {
        if (!(c.talk().state() instanceof SearchState before) || before.last().isEmpty() || before.conditions().isEmpty()) return false;
        if (now.conditions().equals(before.conditions()) && now.sort() == before.sort() && list(c, "look").isEmpty() && c.code("avoidColors") == null || ON_SCREEN.matcher(c.talk().said()).find()) return false;
        return search.search(c.talk().screen().channel(), before, false, false, 1).total() > before.last().size();
    }

    /** 정한 크기 안에 들게 설명을 줄이고, 그래도 넘으면 뒤의 줄을 뺀다. 건수는 summary의 totalCount가 그대로 말한다 */
    private static List<Map<String, Object>> fit(Result r) {
        List<Map<String, Object>> rows = List.of();
        for (int length : new int[]{200, 120, 60, 0}) {
            rows = Stream.concat(r.hits().stream().map(h -> line(h, h.liningOnly() ? "the material is only in the lining" : h.seen() ? "already shown" : null, length)),
                    r.soldOutHits().stream().limit(SOLD_OUT).map(h -> line(h, "sold out", length))).toList();
            if (bytes(rows) <= ROWS_BYTES) return rows;
        }
        while (rows.size() > 1 && bytes(rows) > ROWS_BYTES) rows = rows.subList(0, rows.size() - 1);
        return List.copyOf(rows);
    }

    /** 도구 결과는 글 한 칸에 담겨 따옴표마다 한 글자가 더 붙는다 */
    private static int bytes(List<Map<String, Object>> rows) { return JSON.writeValueAsBytes(JSON.writeValueAsString(rows)).length; }

    /** @param length 설명의 길이. 0이면 뺀다 */
    private static Map<String, Object> line(Hit h, String note, int length) {
        String text = length == 0 || h.summary() == null ? null : h.summary().length() <= length ? h.summary() : h.summary().substring(0, length);
        Map<String, Object> m = row("styleNo", h.styleNo(), "styleNm", h.styleNm(), "category", h.category(), "price", h.price(), "discountRt", h.discountRt(), "colors", h.colors(), "sizesInStock", h.sizesInStock(), "materials", h.materials(), "summary", text);
        if (length == 0) m.remove("summary");
        if (note != null) m.put("note", note);
        return m;
    }
}
