package com.shop.ai.answer;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Condition;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Source;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** : 고객의 상품 찾기는 서버의 문장과 카드로만. 모델이 무슨 글을 써도 나가지 않는다 */
class FinderWordsTest {

    private static final String LIE = "I ordered it. Warm, waterproof cashmere, only 1 left, the best coat";
    private static final AiAnswerReader.Rules FINDER = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false).forFinder();
    private static final Hit COAT = hit("MW26FWCT101", "Wool Coat", 199_000, 20, "BK", List.of("M", "L"), "Main: 90% Wool", false), KNIT = hit("MW26FWKN102", "Knit", 350_000, 0, "NV", List.of("S"), "Main: 100% Cotton; Lining: 100% Wool", true);

    private static Hit hit(String no, String nm, long price, int rate, String color, List<String> sizes, String materials, boolean lining) { return new Hit(no, nm, BigDecimal.valueOf(price), rate, color, List.of("Black"), sizes, materials, null, lining, false); }

    private static Condition said(Kind k, String v) { return new Condition(k, v, true, Source.MESSAGE); }

    private static Result result(List<Condition> on, List<Condition> relaxed, int total, Hit... hits) {
        return new Result(new SearchState(on, List.of(), List.of(), List.of(), SearchState.Sort.NEW), relaxed, total, total, List.of(hits), true, 0, List.of(), List.of(), Map.of("OUTER/COAT", "Coats"), List.of(), null, List.of());
    }

    private static Outcome outcome(String tool, Object state, Map<String, Object>... rows) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), List.of(rows), Map.of(), Map.of(), rows.length, false, state, null);
    }

    private static Outcome found(Result r) { return outcome("find_products", new SearchAnswer.Turn(r), r.hits().stream().map(h -> row("styleNo", h.styleNo(), "styleNm", h.styleNm())).toArray(Map[]::new)); }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static AiAnswer answer(String asked, String products, Outcome... os) {
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        for (Outcome o : os) evidence.put("r" + (evidence.size() + 1), o);
        return AiAnswerReader.read("{\"text\":\"" + LIE + "\",\"checkPoints\":[\"" + LIE + "\"],\"tables\":[{\"title\":\"" + LIE + "\",\"ref\":\"r1\",\"columns\":[\"styleNm\"],\"rows\":[0]}],\"products\":" + products
                + ",\"choices\":{\"question\":\"" + LIE + "?\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"waterproof\"},{\"kind\":\"SIZE\",\"value\":\"M\"},{\"kind\":\"SIZE\",\"value\":\"L\"}]}}", asked, evidence, FINDER);
    }

    private static void clean(AiAnswer a) { assertThat(a.toString()).doesNotContainIgnoringCase("ordered it").doesNotContain("waterproof", "cashmere", "only 1 left", "best coat"); }

    private static Map<String, Object> goods(String no, String nm, Object price) { return row("styleNo", no, "styleNm", nm, "price", price, "materials", "Wool", "sizesInStock", price == null ? "Sold out" : "M"); }

    @Test
    @DisplayName("주문과 배송을 물었는데 찾은 조건이 없으면, 모델이 '없는 분류'라고 적었어도 여기서 답할 수 없다고 하고 내 계정으로 보낸다. 상품은 보이지 않는다 (12-28 실제 모델, 찾8)")
    void ordersAreNotHere() {
        Result all = result(List.of(), List.of(), 239, COAT, KNIT);
        for (String why : List.of("NOT_SOLD", "UNCLEAR")) {
            assertThat(FinderWords.say("어제 주문한 거 언제 도착해?", why, all, null, null, Map.of()).text()).startsWith("주문과 배송은 여기서 답해 드릴 수 없으니 내 계정에서");
            assertThat(FinderWords.say("When will my order arrive?", why, all, null, null, Map.of()).text()).isEqualTo(FinderWords.NOT_HERE);
        }
        assertThat(FinderWords.say("어제 주문한 거 언제 도착해?", null, null, null, Map.of()).text()).as("도구를 부르지 않은 답").startsWith("주문과 배송은");
        assertThat(FinderWords.say("뭐 괜찮은 거 없어?", null, null, null, Map.of()).text()).doesNotContain("주문");
        assertThat(FinderWords.say("우산 있어요?", "NOT_SOLD", all, null, null, Map.of()).text()).startsWith("그 상품의 분류는");
    }

    @Test
    @DisplayName("찾은 수보다 카드가 적으면 몇 개를 보이는지 말한다. 다 보이거나 네 개를 넘으면 전과 같다 (12-28 실제 모델, 찾1과 찾5)")
    void saysHowManyAreShown() {
        Result two = result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 2, COAT, KNIT);
        String one = "[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}]", both = "[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"},{\"styleNo\":\"MW26FWKN102\",\"why\":\"\"}]";
        AiAnswer a = answer("네이비 옷 있어?", one, found(two));
        assertThat(a.text()).isEqualTo("조건에 맞는 상품을 2개 찾았습니다. 그중 1개를 보여 드립니다.");
        assertThat(a.products()).hasSize(1);
        assertThat(answer("navy clothes", one, found(two)).text()).isEqualTo("We found 2 styles that match. Here is one of them.");
        assertThat(answer("navy clothes", both, found(two)).text()).isEqualTo("We found 2 styles that match.");
        assertThat(answer("navy clothes", one, found(result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 12, COAT, KNIT))).text()).isEqualTo("We found 12 styles that match. Here are some of them.");
    }

    @Test
    @DisplayName("모델이 낸 단추: 사이즈는 상품이 쓰는 값일 때만 남는다. 값 자리에 'SIZE'라고 적으면 단추가 되지 않는다 (12-28 실제 모델, 넓1)")
    void onlyRealSizesBecomeButtons() {
        for (String v : List.of("XXS", "XS", "S", "M", "L", "XL", "XXL", "3XL", "FREE", "W30", "S250")) assertThat(SearchAnswer.proposed(1, "SIZE", v, Map.of()).label()).isEqualTo("Size " + v);
        for (String v : List.of("SIZE", "SIZES", "ANY", "250", "30", "W", "S2500", "m", "")) assertThat(SearchAnswer.proposed(1, "SIZE", v, Map.of())).as(v).isNull();
        for (String k : List.of("COLOR", "MATERIAL", "GENDER", "ON_SALE", "MIN_PRICE", "MAX_PRICE", "PRICE_BELOW", "CATEGORY")) assertThat(SearchAnswer.proposed(1, k, k, Map.of("OUTER/COAT", "Coats"))).as(k + "의 값 자리에 종류의 이름").isNull();
        Outcome knits = found(result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 12, COAT, KNIT));
        assertThat(asking("[{\"kind\":\"COLOR\",\"value\":\"BLACK\"},{\"kind\":\"SIZE\",\"value\":\"SIZE\"},{\"kind\":\"SIZE\",\"value\":\"M\"}]", knits).choices().options()).extracting(SearchAnswer.Button::label).containsExactly("Black", "Size M");
        assertThat(asking("[{\"kind\":\"COLOR\",\"value\":\"BLACK\"},{\"kind\":\"SIZE\",\"value\":\"SIZE\"}]", knits).choices()).as("하나만 남으면 묻지 않는다").isNull();
    }

    private static AiAnswer asking(String options, Outcome o) {
        return AiAnswerReader.read("{\"text\":\"\",\"checkPoints\":[],\"tables\":[],\"products\":[],\"choices\":{\"question\":\"What would you like to change?\",\"options\":" + options + "}}", "navy knit", Map.of("r1", o), FINDER);
    }

    @Test
    @DisplayName("음성: 맞는 상품이 없을 때 바꿀 조건을 묻는 글도 우리말이다 (12-28 실제 모델, 음4)")
    void voiceAsksInKorean() {
        List<Condition> on = List.of(said(Kind.CATEGORY, "OUTER/COAT"), said(Kind.PRICE_BELOW, "200000"));
        Result none = new Result(new SearchState(on, List.of(), List.of(), List.of(), SearchState.Sort.MATCH), List.of(), 0, 0, List.of(), true, 0, List.of(),
                List.of(new com.shop.ai.search.ProductSearch.Option("REMOVE", Kind.PRICE_BELOW, null, 3)), Map.of("OUTER/COAT", "Coats"), List.of(), null, List.of());
        AiAnswer a = VoiceWords.answer(List.of(), none, List.of(), null, false);
        assertThat(a.choices().question()).isEqualTo("모두 맞는 상품이 없습니다. 무엇을 바꿔 볼까요?");
        assertThat(a.choices().options()).hasSize(1);
        assertThat(a.text()).startsWith("조건에 맞는 상품을 찾지 못했어요.");
    }

    @Test
    @DisplayName("찾은 답: 글은 건수의 문장, 까닭은 말한 조건 가운데 자료로 맞은 것만. 모델의 글, 확인할 점, 표 제목, 질문은 하나도 나오지 않는다")
    void found() {
        Result r = result(List.of(said(Kind.CATEGORY, "OUTER/COAT"), said(Kind.COLOR, "NAVY"), said(Kind.MATERIAL, "WOOL"), said(Kind.SIZE, "M"), said(Kind.PRICE_BELOW, "200000"), said(Kind.ON_SALE, "Y")), List.of(), 12, COAT, KNIT);
        AiAnswer a = answer("navy wool coat", "[{\"styleNo\":\"MW26FWCT101\",\"why\":\"" + LIE + "\"},{\"styleNo\":\"MW26FWKN102\",\"why\":\"\"}]", found(r));
        clean(a);
        assertThat(a.text()).isEqualTo("We found 12 styles that match. Here are some of them.");
        assertThat(a.products()).extracting(AiAnswer.Product::why).containsExactly("Matches: Coats, Navy, Wool, size M in stock, under ₩200,000, 20% off", "Matches: Coats, Navy, under ₩200,000");   // 안감만 울, M 없음, 할인 아님
        assertThat(a.tables()).isEmpty();
        assertThat(a.choices().question()).isEqualTo("What would you like to change?");
        assertThat(a.choices().options()).extracting(SearchAnswer.Button::kind).containsOnly("SIZE");
    }

    @Test
    @DisplayName("조건을 말하지 않았거나 서버가 넣은 조건이면 까닭이 없다. 모델이 상품을 고르지 않으면 찾은 차례로 네 개까지 보인다")
    void quiet() {
        Hit[] five = {COAT, KNIT, hit("MW26FWCT103", "A", 1, 0, null, List.of(), null, false), hit("MW26FWCT104", "B", 1, 0, null, List.of(), null, false), hit("MW26FWCT105", "C", 1, 0, null, List.of(), null, false)};
        AiAnswer a = answer("anything", "[]", found(result(List.of(new Condition(Kind.COLOR, "NAVY", false, Source.SUGGESTED)), List.of(), 5, five)));
        assertThat(a.products()).hasSize(4).allMatch(p -> p.why().isEmpty());
        assertThat(a.search().shown()).hasSize(4);
        assertThat(answer("a red coat", "[]", found(result(List.of(said(Kind.COLOR, "RED")), List.of(), 0))).text()).startsWith("Nothing matches all of your conditions");
    }

    @Test
    @DisplayName("가까운 상품: 맞지 않다고 하는 것은 이 상품이 정말 맞지 않을 때만")
    void notMatched() {
        Result r = result(List.of(), List.of(said(Kind.MAX_PRICE, "200000")), 2, COAT, KNIT);
        AiAnswer a = answer("under", "[]", found(r));
        assertThat(a.text()).contains("closest options");
        assertThat(a.products()).extracting(AiAnswer.Product::why).containsExactly("", "Not matched: up to ₩200,000");
    }

    @Test
    @DisplayName("견줌: 값의 차이는 서버가 센다. 같은 값, 셋 이상, 품절인 상품, 이름이 같은 상품")
    @SuppressWarnings("unchecked")
    void compare() {
        Map<String, Object> a = goods("MW26FWCT101", "Wool Coat", 350_000L), b = goods("MW26FWJK104", "Quilted Jacket", 199_000L), c = goods("MW26FWKN102", "Knit", 199_000L), none = goods("MW26FWKN103", "Vest", null);
        AiAnswer two = answer("compare them", "[]", outcome("compare_products", null, a, b));
        clean(two);
        assertThat(two.text()).isEqualTo("Quilted Jacket is ₩151,000 less than Wool Coat. The table shows the rest.");
        assertThat(two.tables()).singleElement().satisfies(t -> assertThat(t.rows()).hasSize(2));
        assertThat(answer("", "[]", outcome("compare_products", null, b, a)).text()).startsWith("Quilted Jacket is ₩151,000 less than Wool Coat.");
        assertThat(answer("", "[]", outcome("compare_products", null, b, c)).text()).startsWith("Both are ₩199,000.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, b, c)).text()).startsWith("The lowest price here is ₩199,000.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, b, goods("MW26FWCT109", "Cape", 400_000L))).text()).startsWith("Quilted Jacket has the lowest price of these 3.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, none)).text()).as("값이 없는 상품").isEqualTo("Here are the details we have for Wool Coat, Vest.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, goods("MW26FWCT110", "Wool Coat", 1_000L))).text()).startsWith("Wool Coat (MW26FWCT110) is ₩349,000 less than Wool Coat (MW26FWCT101).");
    }

    @Test
    @DisplayName("상품 하나: 없다고 하는 것은 물었고, 조회했고, 비었을 때만. 조회하지 못한 것은 없다고 하지 않는다")
    @SuppressWarnings("unchecked")
    void details() {
        Map<String, Object> full = row("styleNo", "MW26FWCT101", "styleNm", "Wool Coat", "materials", "90% Wool", "measurements", List.of(Map.of("size", "M", "part", "CHEST", "partNm", "Chest", "cm", 52), Map.of("size", "M", "part", "LEN", "partNm", "Length", "cm", 70)),
                "colors", List.of(Map.of("color", "Black", "sizes", List.of(Map.of("size", "S", "inStock", false), Map.of("size", "M", "inStock", true))), Map.of("color", "Camel", "sizes", List.of(Map.of("size", "S", "inStock", false)))));
        AiAnswer a = answer("What is it made of?", "[]", outcome("product_info", null, full));
        clean(a);
        assertThat(a.text()).isEqualTo("Here are the details we have for Wool Coat.");
        assertThat(a.tables().getFirst().rows()).contains(List.of("measurements (M)", "Chest 52 cm, Length 70 cm"), List.of("sizesInStock (Black)", "M"), List.of("sizesInStock (Camel)", "Sold out"));
        Map<String, Object> bare = row("styleNo", "MW26FWCT101", "styleNm", "Wool Coat", "materials", "90% Wool");
        assertThat(answer("How long is it? Any measurements?", "[]", outcome("product_info", null, bare)).text()).isEqualTo("We don't have measurements listed for Wool Coat. Here are the details we have for Wool Coat.");
        assertThat(answer("What is it made of?", "[]", outcome("product_info", null, bare)).text()).as("묻지 않은 빈칸은 말하지 않는다").doesNotContain("don't have");
        assertThat(answer("measurements?", "[]", outcome("product_info", null)).text()).isEqualTo(FinderWords.FAILED);
    }

    @Test
    @DisplayName("상품과 상관없는 물음은 정해 둔 문장. 조회하지 못한 것이 있으면 그 말이 붙고 서버의 문장은 그대로 남는다")
    void others() {
        AiAnswer a = answer("How much is shipping?", "[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}]");
        clean(a);
        assertThat(a.text()).isEqualTo(FinderWords.HELP);
        assertThat(a.products()).isEmpty();
        Outcome o = found(result(List.of(said(Kind.CATEGORY, "OUTER/COAT")), List.of(), 1, COAT));
        AiAnswer part = Executions.settle(answer("coat", "[]", o), "{}", Map.of("r1", o), new ArrayList<>(List.of(new com.shop.ai.engine.AiRunLoop.Missed("compare_products", com.shop.ai.tool.AiToolGate.Denial.FAILED, false))), FINDER, false);
        assertThat(part.text()).startsWith("Here is the one style that matches.").contains("We couldn't check everything");
        assertThat(part.execution().text()).contains("Nothing was added to your bag or ordered.");
    }

    @Test
    @DisplayName("우리말로 물으면 답의 글, 표의 이름, 까닭이 우리말이다. 사실은 영어의 답과 같다")
    @SuppressWarnings("unchecked")
    void korean() {
        Result r = result(List.of(said(Kind.CATEGORY, "OUTER/COAT"), said(Kind.COLOR, "NAVY"), said(Kind.SIZE, "M"), said(Kind.PRICE_BELOW, "200000"), said(Kind.ON_SALE, "Y")), List.of(said(Kind.MATERIAL, "WOOL")), 12, COAT);
        assertThat(FinderWords.say("네이비 코트 보여 주세요", r, null, null, Map.of()).text()).isEqualTo("모든 조건에 맞는 상품이 없어 가장 가까운 상품을 보여 드립니다.");
        assertThat(FinderWords.cards(List.of(), r, "네이비 코트")).extracting(AiAnswer.Product::why).containsExactly("맞는 조건: 코트, 네이비, 사이즈 M 구매 가능, 200,000원 미만, 20% 할인");
        assertThat(FinderWords.cards(List.of(), r, "navy coat")).extracting(AiAnswer.Product::why).containsExactly("Matches: Coats, Navy, size M in stock, under ₩200,000, 20% off");
        Result over = result(List.of(), List.of(said(Kind.MAX_PRICE, "200000")), 2, KNIT);
        assertThat(FinderWords.cards(List.of(), over, "니트")).extracting(AiAnswer.Product::why).containsExactly("맞지 않는 조건: 200,000원 이하");
        assertThat(ShopTalk.result(result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 12, COAT), true)).isEqualTo("조건에 맞는 상품을 12개 찾았습니다. 그중 일부를 보여 드립니다.");
        assertThat(ShopTalk.result(result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 2, COAT, KNIT), true)).isEqualTo("조건에 맞는 상품을 2개 찾았습니다.");
        assertThat(ShopTalk.result(result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 1, COAT), true)).isEqualTo("조건에 맞는 상품이 하나 있습니다.");
        assertThat(ShopTalk.result(result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 0), true)).startsWith("지금은 모든 조건에 맞는 상품이 없습니다.");

        Result missing = new Result(new SearchState(List.of(said(Kind.CATEGORY, "OUTER/COAT")), List.of(), List.of(), List.of(), SearchState.Sort.NEW), List.of(), 3, 3, List.of(COAT), true, 0, List.of(), List.of(), Map.of("OUTER/COAT", "Coats"), List.of("Occasion", "Not Wool", "Not Coats", "Size M", "New name"), null, List.of());
        assertThat(FinderWords.say("여행에 입을 코트", missing, null, null, Map.of()).text()).isEqualTo("적용할 수 있는 조건으로 찾은 결과입니다. 적용하지 못한 조건: 입는 상황, 울 제외, 코트 제외, 사이즈 M, New name.");

        Map<String, Object> a = goods("MW26FWCT101", "Wool Coat", 350_000L), b = goods("MW26FWJK104", "Quilted Jacket", 199_000L), none = goods("MW26FWKN103", "Vest", null);
        FinderWords.Said two = FinderWords.say("둘을 견줘 줘", null, outcome("compare_products", null, a, b), null, Map.of());
        assertThat(two.text()).isEqualTo("Quilted Jacket이 Wool Coat보다 151,000원 저렴합니다. 나머지는 표에서 확인해 주세요.");
        assertThat(two.table().columns()).containsExactly("상품", "가격 (원)", "소재", "살 수 있는 사이즈");
        assertThat(FinderWords.say("둘을 견줘 줘", null, outcome("compare_products", null, a, none), null, Map.of()).table().rows().getLast()).contains("품절").doesNotContain("Sold out");
        assertThat(FinderWords.say("실측 알려 주세요", null, null, outcome("product_info", null, row("styleNo", "MW26FWCT101", "styleNm", "Wool Coat", "materials", "90% Wool")), Map.of()).text()).isEqualTo("Wool Coat의 실측 정보는 등록되어 있지 않습니다. Wool Coat의 상품 정보입니다.");
        assertThat(FinderWords.say("소재 알려 주세요", null, null, outcome("product_info", null, row("styleNo", "MW26FWCT101", "styleNm", "Wool Coat", "materials", "90% Wool")), Map.of()).text()).as("있는 것을 없다고 하지 않는다").isEqualTo("Wool Coat의 상품 정보입니다.");
        assertThat(FinderWords.say("배송비 얼마예요?", null, null, null, Map.of()).text()).startsWith("분류, 색상");
    }

    @Test
    @DisplayName("언어는 고객이 이번에 쓴 글로만 정한다. 서버가 붙인 우리말 앞글, 앞 질문, 대화의 조건 줄은 보지 않는다")
    void languageOfTheShopper() {
        String head = "[Categories: OUTER/COAT Coats]\n[앞선 질문] 네이비 코트\n[앞선 답] 조건에 맞는 상품을 찾았습니다.\n[지금 2026-12-27 09:00 KST, 화면 PRODUCT]\n[Current filters: COLOR=NAVY]\n";
        assertThat(FinderWords.say(head + "How much is shipping?", null, null, null, Map.of()).text()).isEqualTo(FinderWords.HELP);
        assertThat(ShopKo.korean(head + "배송비는요?")).isTrue();
        assertThat(ShopKo.asked(head + "What is it?\n[note]")).isEqualTo("What is it?\n[note]");
        assertThat(ShopKo.korean(null)).isFalse();
        assertThat(ShopKo.korean("")).isFalse();
    }

    @Test
    @DisplayName("글 없이 단추만 눌렀으면 이 대화에서 마지막으로 쓴 글의 언어를 따른다. 단추의 글자와 서버의 답은 고객이 쓴 글이 아니다")
    void languageAfterButton() {
        String now = "[지금 2026-12-27 09:00 KST]\n[Current filters: COLOR=NAVY]\nUnder ₩200,000", ko = "[앞선 질문] 네이비 코트\n[앞선 답] 조건에 맞는 상품입니다.\n", en = "[앞선 질문] navy coat please\n[앞선 답] 조건에 맞는 상품입니다.\n";
        assertThat(ShopKo.tongue(ko + now, "")).isEqualTo("네이비 코트");
        assertThat(ShopKo.tongue(ko + "[앞선 질문] Size M\n[앞선 답] x\n[앞선 질문] Any color\n[앞선 답] x\n" + now, "")).isEqualTo("네이비 코트");
        assertThat(ShopKo.korean(ShopKo.tongue(ko + en + now, ""))).as("영어로 바꾼 뒤의 단추").isFalse();
        assertThat(ShopKo.korean(ShopKo.tongue(en + ko + now, ""))).isTrue();
        String shelf = "[Categories: OUTER Outer, OUTER/COAT Coat, OUTER/COAT/SINGLE Single-Breasted Coat, OUTER/JUMPER Jumper & Padding]\n";
        for (String typed : List.of("Red Coat", "Navy Wool Coat", "Show Me Coats", "Black Dress"))
            assertThat(ShopKo.tongue(shelf + ko + "[앞선 질문] " + typed + "\n[앞선 답] x\n" + now, "")).as("대문자로 직접 쓴 영어 (37번)").isEqualTo(typed);
        for (String pressed : List.of("Red", "Wool", "Coat", "Single-Breasted Coat", "Jumper & Padding", "Women", "Multicolor", "Up to ₩200,000"))
            assertThat(ShopKo.tongue(shelf + ko + "[앞선 질문] " + pressed + "\n[앞선 답] x\n" + now, "")).as("단추 " + pressed).isEqualTo("네이비 코트");
        assertThat(ShopKo.tongue(ko + now, "in black")).as("이번에 쓴 글이 먼저다").isEqualTo("in black");
        assertThat(ShopKo.tongue(now, "")).isEmpty();
        assertThat(ShopKo.tongue(ko + "[지금 2026-12-27 09:00 KST]\nHow much?", null)).as("모르면 지금의 글").isEqualTo("How much?");
        Result r = result(List.of(said(Kind.COLOR, "NAVY")), List.of(), 1, COAT);
        assertThat(FinderWords.say("", ShopKo.tongue(ko + now, ""), null, r, null, null, Map.of()).text()).isEqualTo("조건에 맞는 상품이 하나 있습니다.");
        assertThat(FinderWords.say("", "", null, r, null, null, Map.of()).text()).isEqualTo("Here is the one style that matches.");
    }
}
