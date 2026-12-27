package com.shop.ai.answer;

import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchState.Kind;

import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 고객의 상품 찾기와 사진 찾기에서 서버가 쓰는 문장의 우리말. 화면의 말은 영어 그대로이고, 답은 고객이 이번에 쓴 언어로 한다.
 * 뜻은 영어 문장과 같다: 우리말에만 있는 사실이나 약속을 더하지 않는다
 */
final class ShopKo {

    private static final Pattern HANGUL = Pattern.compile("[가-힣ㄱ-ㅎㅏ-ㅣ]"), NOTE = Pattern.compile("^\\[[^\\n]*]\\n");
    private static final String NOW = "[지금 ";

    /** 표의 칸 이름 */
    static final Map<String, String> LABELS = Map.of("styleNm", "상품", "price", "가격 (원)", "materials", "소재", "fit", "핏", "size", "사이즈", "measurements", "실측", "sizesInStock", "살 수 있는 사이즈", "category", "분류");

    private static final Map<String, String> CATEGORY = Map.ofEntries(Map.entry("OUTER", "아우터"), Map.entry("OUTER/COAT", "코트"), Map.entry("OUTER/JACKET", "재킷"), Map.entry("OUTER/JUMPER", "점퍼·패딩"), Map.entry("OUTER/VEST", "베스트"),
            Map.entry("TOP", "상의"), Map.entry("TOP/TSHIRT", "티셔츠"), Map.entry("TOP/SHIRT", "셔츠·블라우스"), Map.entry("TOP/KNIT", "니트"), Map.entry("TOP/SWEAT", "스웨트"),
            Map.entry("BOTTOM", "하의"), Map.entry("BOTTOM/PANTS", "팬츠"), Map.entry("BOTTOM/DENIM", "데님"), Map.entry("BOTTOM/SKIRT", "스커트"), Map.entry("DRESS", "원피스·점프슈트"), Map.entry("DRESS/ONEPIECE", "원피스"), Map.entry("DRESS/JUMPSUIT", "점프슈트"),
            Map.entry("SHOES", "신발"), Map.entry("SHOES/SNEAKERS", "스니커즈"), Map.entry("SHOES/FORMAL", "구두·로퍼"), Map.entry("SHOES/BOOTS", "부츠"), Map.entry("SHOES/SANDALS", "샌들·슬리퍼"),
            Map.entry("BAG", "가방"), Map.entry("BAG/SHOULDER", "숄더·크로스"), Map.entry("BAG/TOTE", "토트"), Map.entry("BAG/BACKPACK", "백팩"), Map.entry("ACC", "패션잡화"), Map.entry("ACC/HAT", "모자"), Map.entry("ACC/BELT", "벨트"), Map.entry("ACC/SCARF", "머플러·스카프"), Map.entry("ACC/GLOVES", "장갑"));
    private static final Map<String, String> COLOR = Map.ofEntries(Map.entry("BLACK", "블랙"), Map.entry("WHITE", "화이트"), Map.entry("GRAY", "그레이"), Map.entry("BEIGE", "베이지"), Map.entry("BROWN", "브라운"), Map.entry("NAVY", "네이비"), Map.entry("BLUE", "블루"),
            Map.entry("GREEN", "그린"), Map.entry("KHAKI", "카키"), Map.entry("RED", "레드"), Map.entry("PINK", "핑크"), Map.entry("PURPLE", "퍼플"), Map.entry("YELLOW", "옐로"), Map.entry("ORANGE", "오렌지"), Map.entry("MULTI", "여러 색"), Map.entry("MULTICOLOR", "여러 색"));
    private static final Map<String, String> MATERIAL = Map.ofEntries(Map.entry("COTTON", "면"), Map.entry("SILK", "실크"), Map.entry("CASHMERE", "캐시미어"), Map.entry("LINEN", "린넨"), Map.entry("MOHAIR", "모헤어"), Map.entry("ALPACA", "알파카"), Map.entry("VISCOSE", "비스코스"),
            Map.entry("POLYESTER", "폴리에스터"), Map.entry("ACRYLIC", "아크릴"), Map.entry("CUPRO", "큐프로"), Map.entry("LEATHER", "가죽"), Map.entry("SUEDE", "스웨이드"), Map.entry("ACETATE", "아세테이트"), Map.entry("MODAL", "모달"), Map.entry("LAMBSFUR", "양털"),
            Map.entry("WOOL", "울"), Map.entry("NYLON", "나일론"), Map.entry("ELASTANE", "엘라스테인"), Map.entry("DOWN", "다운"));
    /** 거르지 못한 조건의 이름 (Stated.notes). 여기에 없는 이름은 받은 그대로 보인다 */
    private static final Map<String, String> NOTES = Map.ofEntries(Map.entry("Occasion", "입는 상황"), Map.entry("Fit", "핏"), Map.entry("Pattern", "무늬"), Map.entry("Length", "기장"), Map.entry("Function", "기능"), Map.entry("Material detail", "소재의 종류"),
            Map.entry("Country of origin", "만든 나라"), Map.entry("Details", "세부 디자인"), Map.entry("Season or weight", "계절이나 두께"), Map.entry("Stretch", "신축성"), Map.entry("Unisex", "남녀 공용"), Map.entry("Size", "사이즈"), Map.entry("Men", "남성"), Map.entry("Women", "여성"),
            Map.entry("On sale", "할인 상품"), Map.entry("Lower price (comparison price unknown)", "더 낮은 가격 (견줄 가격을 알 수 없음)"), Map.entry("Price written in words (please use digits)", "말로 쓴 금액 (숫자로 적어 주세요)"));

    private static final Map<String, String> SENTENCES = Map.ofEntries(
            Map.entry(FinderWords.HELP, "분류, 색상, 사이즈, 소재, 가격으로 상품을 찾아 드릴 수 있습니다. 어떤 상품을 찾으세요?"),
            Map.entry(FinderWords.NOT_HERE, "주문과 배송은 여기서 답해 드릴 수 없으니 내 계정에서 확인해 주세요. 상품은 분류, 색상, 사이즈, 소재, 가격으로 찾아 드릴 수 있습니다. 어떤 상품을 찾으세요?"),
            Map.entry(FinderWords.NOT_SOLD, "그 상품의 분류는 저희에게 없습니다. 분류, 색상, 사이즈, 소재, 가격으로 상품을 찾아 드릴 수 있습니다. 어떤 상품을 찾으세요?"),
            Map.entry(FinderWords.FAILED, "상품 정보를 불러오지 못했습니다. 다시 시도해 주세요."),
            Map.entry(PhotoWords.UNCLEAR, "사진에서 옷을 또렷하게 알아보지 못했습니다. 다른 사진이나 더 가까이 찍은 사진으로 다시 시도해 주세요."),
            Map.entry(PhotoWords.SIMILAR, "저희 상품 가운데 비슷한 것입니다. 사진 속 상품과 같은 상품이 아닐 수 있습니다."),
            Map.entry(PhotoWords.NONE, "비슷한 상품을 찾지 못했습니다. 조건을 바꾸거나 다른 사진으로 찾아 보세요."),
            Map.entry(PhotoWords.FOUND, "조건에 맞는 상품입니다."),
            Map.entry(PhotoWords.TABLE, "저희 상품의 정보입니다."),
            Map.entry(PhotoWords.CLOSEST, "모든 조건에 맞는 상품이 없어 가장 가까운 상품을 보여 드립니다."),
            Map.entry(PhotoWords.DIFFERENT, "조건에 맞는 상품이지만 사진 속 상품과 생김새가 다를 수 있습니다."),
            Map.entry("What would you like to change?", "무엇을 바꿔 볼까요?"),
            Map.entry("Nothing matches all of that. What would you like to change?", "모두 맞는 상품이 없습니다. 무엇을 바꿔 볼까요?"),
            Map.entry("Would you like to change one of these?", "이 가운데 바꾸고 싶은 조건이 있으세요?"));

    private ShopKo() {}

    /** 답을 읽는 곳이 받는 글에서 고객이 이번에 쓴 것만. 앞 대화, 지금 시각, 대화의 조건 줄은 서버가 우리말로 붙인 것이라 언어를 정하는 데 쓰지 않는다 */
    static String asked(String given) {
        if (given == null) return "";
        int at = given.lastIndexOf(NOW), end = at < 0 ? -1 : given.indexOf('\n', at);
        if (end < 0) return given;
        String s = given.substring(end + 1);
        for (var m = NOTE.matcher(s); m.find(); m = NOTE.matcher(s)) s = s.substring(m.end());
        return s;
    }

    private static final Pattern EARLIER = Pattern.compile("(?m)^\\[앞선 질문] ((?:(?!^\\[)[^\\n]*\\n?)*)");
    /** 단추의 글자 (SearchAnswer.label) 가운데 모양으로 아는 것. 색, 소재, 분류의 단추는 이름이 똑같을 때만 단추로 본다: "Red Coat"는 고객이 쓴 글이다 */
    private static final Pattern BUTTON = Pattern.compile("(?:Any (?:category|price|color|size|material)|Men, women and unisex|Men|Women|Multicolor|Include full price|On sale|(?:From|Up to|Under) ₩[0-9,]+|Size \\S+)"),
            LISTED = Pattern.compile("(?:\\[Categories: |, )[A-Z][A-Z0-9_/]* ([^,\\]\\n]+)");

    private static boolean button(String q, String given) {
        if (BUTTON.matcher(q).matches()) return true;
        if (java.util.stream.Stream.concat(COLOR.keySet().stream(), MATERIAL.keySet().stream()).anyMatch(v -> q.equals(v.charAt(0) + v.substring(1).toLowerCase(java.util.Locale.ROOT)))) return true;
        int end = given.indexOf('\n');   // 분류의 이름은 첫 줄에 온다
        for (var m = LISTED.matcher(end < 0 ? given : given.substring(0, end)); m.find(); ) if (q.equals(m.group(1).strip())) return true;
        return false;
    }

    /**
     * 답의 언어를 정할 글. 이번에 쓴 글이 있으면 그것이고, 단추만 눌렀으면 이 대화에서 마지막으로 쓴 글이다. 앞선 질문은 서버가 붙인 것(최근 셋)만 본다
     * @param said 고객이 이번에 직접 쓴 글. 단추면 빈 글, 모르면 null
     */
    static String tongue(String given, String said) {
        if (said == null) return asked(given);
        if (!said.isBlank() || given == null) return said;
        int at = given.lastIndexOf(NOW);
        String last = "";
        for (var m = EARLIER.matcher(at < 0 ? "" : given.substring(0, at)); m.find(); ) {
            String q = m.group(1).strip();
            if (!q.isEmpty() && !button(q, given)) last = q;
        }
        return last;
    }

    /** 고객이 우리말로 물었는가 */
    static boolean korean(String given) { return HANGUL.matcher(asked(given)).find(); }

    /** 서버의 영어 문장을 고객의 언어로. 우리말로 옮긴 것이 없으면 그대로 */
    static String say(String given, String english) { return korean(given) ? SENTENCES.getOrDefault(english, english) : english; }

    /** 되묻는 글만 고객의 언어로. 단추의 글자는 화면의 말이라 그대로 둔다 */
    static Choices say(String given, Choices c) { return c == null ? null : new Choices(say(given, c.question()), c.options(), c.conditionHash()); }

    static String color(String v) { return COLOR.getOrDefault(v, v); }

    /** 문장 안에 쓰는 조건의 말. {@link com.shop.ai.search.SearchAnswer#spoken}과 같은 뜻이다 */
    static String spoken(Kind k, String v, Map<String, String> categories) {
        return switch (k) {
            case CATEGORY -> CATEGORY.getOrDefault(v, categories.getOrDefault(v, v.substring(v.lastIndexOf('/') + 1)));
            case GENDER -> v.equals("MALE") ? "남성" : "여성";
            case MIN_PRICE -> won(v) + " 이상";
            case MAX_PRICE -> won(v) + " 이하";
            case PRICE_BELOW -> won(v) + " 미만";
            case COLOR -> color(v);
            case SIZE -> "사이즈 " + v;
            case MATERIAL -> MATERIAL.getOrDefault(v, v);
            case ON_SALE -> "할인 상품";
        };
    }

    /** 거르지 못한 조건의 이름 하나 */
    static String note(String n, Map<String, String> categories) {
        if (n.startsWith("Not ")) return note(n.substring(4), categories) + " 제외";
        if (NOTES.containsKey(n)) return NOTES.get(n);
        if (n.startsWith("Size ")) return "사이즈 " + n.substring(5);
        String key = n.toUpperCase(Locale.ROOT);
        if (COLOR.containsKey(key)) return COLOR.get(key);
        if (MATERIAL.containsKey(key)) return MATERIAL.get(key);
        return categories.entrySet().stream().filter(e -> e.getValue().equals(n) && CATEGORY.containsKey(e.getKey())).map(e -> CATEGORY.get(e.getKey())).findFirst().orElse(n);
    }

    static String won(Object v) { return NumberFormat.getIntegerInstance(Locale.US).format(new java.math.BigDecimal(v.toString())) + "원"; }
}
