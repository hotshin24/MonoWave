package com.shop.ai.size;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 글로 물은 것에 서버가 먼저 하는 답. 고객이 쓴 낱말(소매, 단추, 두꺼운 니트를 안에)에 이어지는 실측, 소재, 상품 화면의 문장을 고른다.
 * AI를 부르지 않고 AI에 보내지도 저장하지도 않는다. 상품 자료를 그대로 옮기고, 맞는 사이즈나 권하는 말은 하지 않는다. 고객의 글을 되적지 않는다
 */
public final class SizeDirect {

    /**
     * @param asks 이 낱말이 있으면 이것을 물은 것이다
     * @param parts 보일 실측 부위
     * @param value FIT, MATERIALS, STRETCH, MODEL, COLORS. 없으면 null
     * @param page 상품 화면의 문장에서 찾을 낱말. 없으면 null
     */
    private record Facet(Pattern asks, List<String> parts, String value, Pattern page, String english, String korean) {}

    private static final List<Facet> FACETS = new ArrayList<>();
    private static void facet(String en, String ko, String parts, String value, String page, String english, String korean) {
        FACETS.add(new Facet(Pattern.compile("(?i)(?<![a-z])(?:" + en + ")(?![a-z])" + (ko.isEmpty() ? "" : "|" + ko)), parts.isEmpty() ? List.of() : List.of(parts.split(",")), value, page == null ? null : Pattern.compile("(?i)\\b(?:" + page + ")\\b"), english, korean));
    }
    static {
        // 이름을 부른 것이 먼저다
        facet("buttons?|unbutton\\w*|buttoned", "단추|버튼|똑딱|잠그|잠기|잠글|여며|여밈", "", null, "buttons?|buttoned|snaps?|double-breasted|single-breasted", "Buttons", "단추");
        facet("zip\\w*", "지퍼", "", null, "zip\\w*", "Zip", "지퍼");
        facet("pockets?", "주머니|포켓", "", null, "pockets?|pocketed", "Pockets", "주머니");
        facet("lin(?:ed|ing)|unlined|insides?", "안감|안쪽|속감", "", "MATERIALS", "lin(?:ed|ing)|unlined", "Lining", "안감");
        facet("hood\\w*", "후드|모자", "", null, "hood\\w*", "Hood", "후드");
        facet("collars?|lapels?|necklines?|neck", "카라|칼라|깃|넥라인|목선|목 ?부분|목이", "", null, "collars?|lapels?|necklines?|neck|v.neck|crew.neck|turtleneck|roll.neck", "Collar and neckline", "깃과 넥라인");
        facet("belts?|belted|tie", "벨트|허리 ?(?:끈|띠)|끈", "", null, "belts?|belted|sash|waist ties?", "Belt", "벨트");
        facet("vent(?:s|ed)?|slits?", "트임", "", null, "vents?|vented|slits?", "Vent", "트임");
        facet("cuffs?", "소매 ?끝|소맷|커프스|손목", "SLEEVE_LENGTH", null, "cuffs?", "Cuffs", "소매 끝");
        facet("logos?|patterns?|print(?:s|ed)?|stripes?|checks?|embroider\\w*", "로고|무늬|패턴|프린트|체크|줄무늬|자수", "", null, "logos?|patterns?|print(?:s|ed)?|strip(?:e|es|ed)|check(?:s|ed)?|plaid|embroider\\w*", "Pattern and logo", "무늬와 로고");
        facet("pad(?:s|ded|ding)?|structur\\w*", "패드|각이|각진", "SHOULDER_WIDTH", null, "pad(?:s|ded|ding)?|structured|tailored", "Shoulder shape", "어깨 모양");
        facet("sleeves?|arms?|wrists?", "소매|팔|손등|손목", "SLEEVE_LENGTH", null, "sleeves?|sleeveless", "Sleeves", "소매");
        facet("shoulders?|armholes?", "어깨|겨드랑이", "SHOULDER_WIDTH", null, "shoulders?", "Shoulders", "어깨");
        facet("chest|bust|armpit|across the (?:front|back)", "가슴|품이|품 ", "CHEST_WIDTH", null, null, "Chest", "가슴");
        facet("waist\\w*", "허리(?! ?(?:끈|벨트|띠))", "WAIST_WIDTH", null, "waist\\w*", "Waist", "허리");
        facet("hips?|seat", "엉덩이|힙", "HIP_WIDTH", null, null, "Hips", "엉덩이");
        facet("thighs?|legs?|knees?", "허벅지|다리|무릎", "THIGH_WIDTH,TOTAL_LENGTH", null, "legs?|knees?", "Legs", "다리");
        facet("rise", "밑위", "RISE", null, "rise|waisted", "Rise", "밑위");
        facet("hem|bottom", "밑단|끝단|밑통", "HEM_WIDTH,TOTAL_LENGTH", null, "hems?", "Hem", "밑단");
        facet("lengths?|how long|long(?:er)?|short(?:er)?|how far down|cropped|land|drag", "기장|총장|총길이|길이|어디까지|롱|미디|끌리|끌릴|길어|긴가|긴 편|짧", "TOTAL_LENGTH", null, null, "Length", "기장");
        // 하려는 일
        facet("layer\\w*|under(?:neath)?|beneath|over (?:a|an|my|the)|jumpers?|hoodies?|sweaters?|cardigans?|tee|shirt", "껴입|껴 입|겹쳐|레이어|안에|속에|위에 입|위에 걸|받쳐|이너|경량", "CHEST_WIDTH,SHOULDER_WIDTH", "FIT", "layer\\w*|underneath|over(?:wear)?|outerwear|room", "Layering", "겹쳐 입기");
        facet("move|movement|sit(?:ting)?|driv\\w*|comfort\\w*|comfy|restrict\\w*|space|room|roomy|tight\\w*|snug|cling\\w*|hug", "움직|활동|앉|운전|편한|편해|편하|불편|조이|조여|끼나|끼는|끼진|낄까|답답|여유|넉넉|헐렁|타이트|달라붙|붙나", "CHEST_WIDTH,WAIST_WIDTH,HIP_WIDTH", "FIT", "room|ease|easy|relaxed|mov(?:e|es|ement)|comfort\\w*", "Room to move", "여유");
        facet("fit(?:s|ted|ting)?|cut|oversized?|slim|relaxed|boxy|baggy|silhouette|shape\\w*|tailored|loose\\w*|unisex", "핏|실루엣|오버|슬림|루즈|벙벙|모양|공용", "CHEST_WIDTH,TOTAL_LENGTH", "FIT", "cut|fit|silhouette|shape|tailored|relaxed|oversized|slim|boxy", "Fit", "핏");
        facet("models?|photos?|pictures?|she's wearing|he's wearing", "모델|사진 속|착용 ?(?:샷|컷|사이즈)|입으신", "", "MODEL", null, "Model", "모델");
        facet("stretch\\w*|elastic\\w*|spandex|elastane|flex\\w*|give|expand\\w*|sag\\w*|bag(?:s|gy)? out", "신축|늘어|늘어나|스판|쭉|탄력|무릎이? ?나오", "", "STRETCH", "stretch\\w*|elastic\\w*|springy", "Stretch", "신축성");
        facet("warm\\w*|winter|cold|chilly|mild|cool|hot|summer|spring|autumn|fall|season\\w*|weather|thick\\w*|thin(?:ner)?|heavy|heavier|weigh\\w*|light\\w*|breath\\w*|sweat\\w*|wind\\w*|(?:january|february|march|april|june|july|august|september|october|november|december)", "따뜻|따듯|보온|겨울|여름|봄|가을|간절기|환절기|추운|추위|추울|춥|한파|더운|더울|더워|덥|땀|통풍|통기|두께|두꺼|두껍|두툼|도톰|얇|무거|무겁|무게|가벼|가볍|바람|시원", "", "MATERIALS", "warm\\w*|winter|cold|cool|light(?:weight)?|heavy(?:weight)?|weight|thick|thin|bulk|season\\w*|insulat\\w*|breath\\w*|down.filled|padded", "Warmth and weight", "두께와 계절");
        facet("rain\\w*|wet|water\\w*|snow\\w*", "비 ?맞|젖|방수|비 ?오|눈 ?오|물에", "", "MATERIALS", "water\\w*|rain\\w*|coated|waxed", "Rain", "비와 물");
        facet("colou?rs?|shades?|tones?|navy|black|white|grey|gray|beige|brown|green|blue|red|(?:in|out of) stock|available|sold out|restock\\w*|coming back|come back|come in", "색|컬러|검정|검은|흰|네이비|베이지|재고|품절|남아|살 수 있|톤", "", "COLORS", "colou?rs? may|screen", "Colors and sizes", "색과 사이즈");
        facet("pill\\w*|shed\\w*|lint|dust|hair|fluff\\w*", "보풀|털|먼지", "", "MATERIALS", "pill\\w*|shed\\w*|lint", "Pilling and shedding", "보풀과 털");
        facet("creas\\w*|wrinkl\\w*|fold\\w*|suitcase|pack(?:s|ed|ing)?", "구김|구겨|주름|접어|접으|캐리어", "", "MATERIALS", "creas\\w*|wrinkl\\w*|fold(?:ed)?", "Creasing", "구김");
        facet("fabrics?|materials?|made (?:of|from|out of|with)|composition|content|wool|cotton|cashmere|linen|silk|polyester|nylon|leather|suede|denim|soft\\w*|itch\\w*|scratch\\w*|rough|smooth|stiff\\w*|textures?|feels?|touch|sheer|see[- ]through|quality|smell\\w*|noise|swish|shiny", "소재|재질|원단|옷감|혼용률|(?<![가-힣])울(?=[ 이은도을])|(?<![가-힣])면(?:이|인)|캐시미어|린넨|리넨|실크|가죽|부드러|부드럽|까슬|까칠|까끌|따가|따갑|맨살|피부|촉감|감촉|느낌|뻣뻣|힘 ?있|바스락|비치|비침|비쳐|냄새|질감|광택|번들|튼튼|내구|겉이랑", "", "MATERIALS", "soft\\w*|smooth|handle|hand|texture\\w*|surface|crisp|matte|shin\\w+|knit(?:ted)?|woven|leather|wool\\w*|cotton|cashmere", "Fabric", "소재");
        facet("work|office|formal|casual|smart|dress(?:y|ier| up)|wedding|party|dinner|interview|events?|evening|occasions?|travel\\w*|trip|commut\\w*|weekend|everyday|every day|jeans|trousers|skirt|boots|sneakers|style[ds]?|styling|go(?:es)? with|match\\w*|pair\\w*|look", "코디|어울|스타일|출근|회사|사무실|결혼식|하객|격식|정장|캐주얼|데일리|여행|파티|면접|외출|카페|청바지|치마|신발|예쁠|예쁜|예뻐|맞나요", "", "FIT", "wear|worn|pair\\w*|everyday|office|evening|dinner|weekend|occasion\\w*|jeans|trousers|over|smart|casual", "Wearing it", "입는 자리");
    }

    static final int MOST = 4;
    /**
     * 상품 화면의 글이라도 읽는 사람에게 하는 말은 옮기지 않는다. 권하는 말을 하나씩 모으지 않고 사이즈를 말하거나, "you"라고 하거나, 하라고 시키거나, 누구에게 맞는다고 하는 문장을 모두 뺀다.
     * 옷을 그대로 설명한 문장만 남는다. 그래서 괜찮은 문장이 빠지기도 하고, 여기에 없는 말로 돌려 권하는 문장은 남을 수 있다
     */
    private static final Pattern TO_READER = Pattern.compile("(?i)\\b(?:you\\w*|yours?|we|our|siz(?:e|es|ed|ing)|recommend\\w*|suggest\\w*|advis\\w*|should|must|best|ideal\\w*|perfect\\w*|flatter\\w*|suit(?:s|ed|able)?|fits|everyone|anyone|people|wearers?|tall|petite|curvy|medium|frame|build|body|bodies|choose|select|pick|opt|go|try|consider|order|buy|get|take)\\b|(?-i:\\b(?:XXS|XS|S|M|L|XL|XXL|XXXL)\\b)");
    private static final Map<String, String[]> PARTS = new LinkedHashMap<>();
    static {
        PARTS.put("CHEST_WIDTH", new String[]{"Chest width", "가슴 단면"});
        PARTS.put("SHOULDER_WIDTH", new String[]{"Shoulder width", "어깨너비"});
        PARTS.put("SLEEVE_LENGTH", new String[]{"Sleeve length", "소매 길이"});
        PARTS.put("TOTAL_LENGTH", new String[]{"Total length", "총장"});
        PARTS.put("WAIST_WIDTH", new String[]{"Waist width", "허리 단면"});
        PARTS.put("HIP_WIDTH", new String[]{"Hip width", "엉덩이 단면"});
        PARTS.put("THIGH_WIDTH", new String[]{"Thigh width", "허벅지 단면"});
        PARTS.put("RISE", new String[]{"Rise", "밑위"});
        PARTS.put("HEM_WIDTH", new String[]{"Hem width", "밑단 단면"});
    }

    private SizeDirect() {}

    /**
     * @param info product_info와 같은 상품 자료 (SizeTools.facts)
     * @param page 상품 화면에 보이는 글의 문장 ({@link #page})
     */
    public static List<String> lines(String question, Map<String, Object> info, List<String> page, boolean korean) {
        String q = Normalizer.normalize(question, Normalizer.Form.NFKC);
        List<Facet> all = FACETS.stream().filter(f -> f.asks.matcher(q).find()).toList();
        // "How long are the sleeves?"는 소매를 물은 것이지 총장이 아니다
        List<Facet> asked = all.stream().filter(f -> !f.english.equals("Length") || all.stream().noneMatch(x -> x != f && x.value == null && !x.parts.isEmpty())).limit(3).toList();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        List<String> sizes = named(q, info);
        for (Facet f : asked) {
            String cm = measured(f.parts, info, sizes, korean), value = value(f.value, info, korean), said = f.page == null ? null : page.stream().filter(s -> f.page.matcher(s).find() && !TO_READER.matcher(s).find()).findFirst().orElse(null);
            if (cm != null) out.add(cm);
            if (value != null) out.add(value);
            if (said != null) out.add((korean ? "상품 설명: " : "Product page: ") + "“" + said + "”");
            else if (f.page != null && cm == null && (value == null || f.value.equals("MATERIALS") && f.english.equals("Lining"))) out.add(korean ? f.korean + "에 대한 설명은 상품 자료에 없어요." : f.english + ": not mentioned in the product details.");
        }
        return out.stream().limit(MOST).toList();
    }

    /** 상품 화면에 보이는 영어 글을 문장으로. 다른 핏을 견주어 보이는 안내(fitGuide)와 함께 입은 상품은 뺀다 */
    public static List<String> page(String... texts) {
        List<String> out = new ArrayList<>();
        for (String t : texts) if (t != null) for (String s : t.strip().split("(?<=[.!?])\\s+|\\n+")) if (!s.isBlank() && s.length() <= 220) out.add(s.strip());
        return out;
    }

    public static List<String> story(String json) {
        if (json == null) return List.of();
        JsonNode s = JsonMapper.shared().readTree(json);
        List<String> out = new ArrayList<>();
        for (String k : List.of("keyPoints", "detailPoints")) for (JsonNode p : s.path(k)) out.addAll(page(p.path("text").asString("")));
        out.addAll(page(s.path("intro").path("body").asString(""), s.path("production").path("body").asString("")));
        for (JsonNode n : s.path("notices")) out.addAll(page(n.asString("")));
        return out;
    }

    /** 글에서 부른 이 상품의 사이즈 이름. "M이랑 L" */
    private static List<String> named(String q, Map<String, Object> info) {
        return rows(info.get("measurements")).stream().map(m -> String.valueOf(m.get("size"))).distinct().filter(z -> Pattern.compile("(?<![A-Za-z0-9'’])" + Pattern.quote(z) + "(?![A-Za-z0-9'’])").matcher(q).find()).toList();
    }

    private static String measured(List<String> parts, Map<String, Object> info, List<String> sizes, boolean korean) {
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            Map<String, List<Map<?, ?>>> pieces = rows(info.get("measurements")).stream().filter(m -> p.equals(m.get("part"))).collect(Collectors.groupingBy(m -> m.get("piece") == null ? "" : m.get("piece") + " ", LinkedHashMap::new, Collectors.toList()));
            pieces.forEach((piece, all) -> {
                List<Map<?, ?>> by = all.stream().sorted(Comparator.comparing(m -> new BigDecimal(m.get("cm").toString()))).toList();
                List<Map<?, ?>> show = sizes.isEmpty() ? by.size() == 1 ? by : List.of(by.getFirst(), by.getLast()) : by.stream().filter(m -> sizes.contains(String.valueOf(m.get("size")))).toList();
                if (!show.isEmpty()) out.add(piece + PARTS.get(p)[korean ? 1 : 0] + " " + show.stream().map(m -> new BigDecimal(m.get("cm").toString()).stripTrailingZeros().toPlainString() + " cm (" + m.get("size") + ")").collect(Collectors.joining(sizes.isEmpty() ? korean ? " ~ " : " to " : ", ")));
            });
        }
        return out.isEmpty() ? null : (korean ? "실측(펴서 잰 값): " : "Laid flat: ") + String.join("; ", out) + ".";
    }

    private static String value(String kind, Map<String, Object> info, boolean korean) {
        if (kind == null) return null;
        String materials = blank(info.get("materials")) ? null : info.get("materials").toString().strip().replaceAll("[.]+$", "");
        return switch (kind) {
            case "FIT" -> blank(info.get("fit")) ? null : (korean ? "핏: " : "Fit: ") + info.get("fit") + ".";
            case "MATERIALS" -> materials == null ? null : (korean ? "소재: " : "Materials: ") + materials + ".";
            case "STRETCH" -> materials == null ? null : (korean ? "소재: " : "Materials: ") + materials + ". " + (Pattern.compile("(?i)elastan|spandex|lycra|스판|폴리우레탄|polyurethane").matcher(materials).find()
                    ? korean ? "늘어나는 섬유가 들어 있어요." : "This includes a stretch fibre." : korean ? "늘어나는 섬유(스판)는 적혀 있지 않아요." : "No stretch fibre is listed.");
            case "MODEL" -> {
                List<String> all = rows(info.get("modelInfo")).stream().map(m -> (korean ? "키 " : "") + m.get("heightCm") + " cm" + (blank(m.get("size")) ? "" : (korean ? ", " : ", wearing ") + m.get("size")) + (blank(m.get("color")) ? "" : " (" + m.get("color") + ")")).distinct().toList();
                yield all.isEmpty() ? korean ? "모델 정보가 없어요." : "No model information is listed." : (korean ? "모델: " : "Model: ") + String.join("; ", all) + (korean ? ". 참고용이에요." : ". For reference only.");
            }
            case "COLORS" -> {
                List<String> all = rows(info.get("colors")).stream().map(c -> {
                    List<String> in = rows(c.get("sizes")).stream().filter(s -> Boolean.TRUE.equals(s.get("inStock"))).map(s -> String.valueOf(s.get("size"))).toList();
                    return c.get("color") + ": " + (in.isEmpty() ? korean ? "품절" : "sold out" : String.join(", ", in));
                }).toList();
                yield all.isEmpty() ? null : (korean ? "지금 살 수 있는 색과 사이즈: " : "In stock now: ") + String.join("; ", all) + ".";
            }
            default -> throw new IllegalArgumentException(kind);
        };
    }

    private static boolean blank(Object o) { return o == null || o.toString().isBlank(); }

    private static List<Map<?, ?>> rows(Object o) {
        List<Map<?, ?>> all = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) if (x instanceof Map<?, ?> m) all.add(m);
        return all;
    }
}
