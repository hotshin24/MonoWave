package com.shop.ai.size;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 글로 물은 사이즈 질문에서 옷의 주제만 고른다. AI 업체로 가는 것은 아래의 정해 둔 문장뿐이고 고객이 쓴 글은 한 글자도 가지 않는다.
 * 그래서 문지기(SizeWords)가 몸 이야기를 놓쳐도 그 글은 나가지 않는다. 주제를 모르겠으면 짐작하지 않고 되묻는다
 */
public final class SizeTopics {

    /** 고르는 차례가 우선순위다: "세탁하면 줄어요?"는 세탁, "두꺼운 니트 위에 입을 수 있어요?"는 핏 */
    public enum Topic {
        /** 세탁 기호는 AI에 주는 상품 자료에 없다. 서버가 상품의 기호로 답하고 AI에 묻지 않는다 */
        CARE(null, "washing and care", "세탁과 관리", "wash\\w*|machine|laundr\\w*|dry[- ]?clean\\w*|dry(?:er|ing)?|iron(?:ing|ed)?|press(?:ed|ing)?|steam\\w*|bleach\\w*|tumble|detergent|care|shrink\\w*|fad(?:e|es|ing)|stains?|stor(?:e|es|ed|ing|age)|hang(?:er|ing)?|fold(?:ed|ing)?|bleeds?",
                "세탁|(?<![가-힣])빨(?![강간리])|빨래|세제|얼룩|오염|클리닝|드라이|다림|다리미|다려|스팀|건조|줄어|줄까|옷걸이|물 ?빠|색이 ?빠|색 ?빠|이염|관리|보관|표백"),
        STOCK("Tell which colors and sizes of this product are in stock.", "colors and stock", "색과 재고", "(?:in|out of) stock|stock(?:ed)?|sold out|available|availability|restock\\w*|coming back|come back|colou?rs?", "재고|품절|남아|살 수 있|구매 가능|색상|색깔|컬러|무슨 색|어떤 색|다른 색|색이|색은|색도"),
        STRETCH("Tell whether this product's materials are known to stretch.", "stretch", "신축성", "stretch\\w*|elastic\\w*|spandex|elastane|flexible|flex|expand\\w*|any give|(?:a (?:bit|little)|some|much) give|bag(?:s|gy)? out|bag at|sags?", "신축|늘어|무릎이? ?나오|스판|쭉|탄력|탄성"),
        HOW_TO_MEASURE("Explain which parts are useful to compare for this product and how to measure clothes laid flat.", "how to measure", "재는 법",
                "how (?:do|should|can|would|to)\\b[^.!?]*\\bmeasur\\w*|measured|where [^.!?]*\\bmeasur\\w*|measuring|tape measure|compare first|(?:take|get) (?:the|a|my) [^.!?]*measurements?", "재는|재나|재요|재야|재면|어떻게 잰|치수를? 어떻게|자로 |어디서부터|잰 건|측정"),
        MODEL("Tell the model's height and the size the model wears.", "the model", "모델", "models?|(?:person|one|she|he|woman|man) in the (?:photos?|pictures?)|(?:she|he)(?:'s| is) wearing", "모델|사진 속|착용 ?(?:샷|컷|사이즈)|입은 (?:사람|분)|키가 몇"),
        FIT("Explain how this product is cut and what its garment measurements mean.", "fit", "핏", "fit(?:s|ted|ting)?|cut|loose\\w*|tight\\w*|roomy|roomier|room|space|beneath|tailored|oversized?|slim|relaxed|boxy|baggy|cropped|silhouette|structur\\w*|shape[ds]?|layer\\w*|under(?:neath)?|over (?:a|an|my|the)|move|movement|comfortabl[ey]|comfy|restrict\\w*|snug|true to size|runs? (?:small|large|big)|between sizes|siz(?:e|ing) (?:up|down)|which size|what size|(?:choose|decide|pick) between|drapes?|hug|cling\\w*|bulky",
                "핏|여유|넉넉|헐렁|타이트|오버|슬림|루즈|껴입|껴 입|겹쳐|레이어|안에 (?:뭐|뭘|무엇을?|[가-힣]+(?:을|를)?) ?입|위에 입|위에 걸|받쳐|움직|활동|편한|편해|편하|불편|조이|조여|끼나|끼는|낄까|실루엣|크게 나|작게 나|정사이즈|각이 |어떤 사이즈|무슨 사이즈|몇 사이즈|사이즈 추천|붙나|달라붙|벙벙"),
        WARMTH("Tell what this product's materials say about its warmth, thickness and the weather it suits.", "warmth and thickness", "두께와 계절",
                "warm\\w*|winter|summer|spring|fall|autumn|seasons?|seasonal|year[- ]round|cold|hot|cool|mild|chilly|frost\\w*|freez\\w*|weather|breath\\w*|thick\\w*|thin(?:ner|nish)?|heavy|heavier|weight|lightweight|wind\\w*|rain\\w*|snow\\w*|water\\w*|insulat\\w*|sweaty|humid", "따뜻|따듯|보온|겨울|여름|봄|가을|간절기|환절기|계절|언제까지|추운|추위|추울|춥|더운|더울|더워|덥|날씨|통풍|통기|두께|두꺼|두껍|두툼|도톰|얇|무거|무겁|무게|가벼|가볍|바람|방풍|방수|한파|비 ?맞|젖|비 ?오|눈 오|눈오|영하|시원"),
        MEASUREMENTS("Compare this product's garment measurements across its sizes.", "measurements", "실측", "lengths?|long(?:er)?|short(?:er)?|width|wide|wider|narrow\\w*|measurements?|dimensions?|size (?:chart|guide|table|range)|difference between|compare[sd]?|(?:bigger|larger|smaller) than|how (?:big|large|deep|high|low)|inseam",
                "기장|총장|길이|너비|폭|단면|둘레|실측|사이즈표|사이즈 표|차이|어디까지|끌리|길어|긴가|긴 편|짧|넓|좁"),
        DETAILS("Tell what this product's information says about its lining, pockets and closures, and say so if it does not tell.", "details", "안감과 주머니 같은 세부",
                "lin(?:ed|ing)|unlined|pockets?|buttons?\\w*|zip\\w*|hood\\w*|collars?|necklines?|neck|lapels?|belts?|belted|vent(?:s|ed)?|insides?|finish\\w*|noise|slits?|clos(?:ure|e|es)|snaps?|pad(?:s|ded|ding)?|logos?|patterns?|print(?:s|ed)?|cuffs?|drawstrings?|removable|detachable|reversible|seams?|stitch\\w*|straps?|sole|heels?",
                "안감|안쪽|주머니|포켓|단추|버튼|지퍼|후드|모자|카라|칼라|깃|넥라인|목선|벨트|트임|패드|로고|무늬|패턴|프린트|박음|봉제|마감|여밈|잠그|잠기|끈|굽|밑창"),
        FABRIC("Explain what this product's materials are generally like to wear.", "fabric", "소재",
                "fabrics?|materials?|made (?:of|from|out of|with)|composition|wool|cotton|cashmere|linen|silk|polyester|nylon|leather|suede|denim|real|genuine|vegan|soft\\w*|itch\\w*|scratch\\w*|rough|stiff\\w*|chunky|crisp|fluffy|fuzzy|dense|smooth|textures?|sheer|see[- ]through|transparent|pill(?:s|ing)?|wrinkl\\w*|creas\\w*|lint|shed\\w*|static|quality|durable|shiny|smell\\w*",
                "소재|재질|원단|옷감|혼용률|(?<![가-힣])면(?:이|인)|울이|울인|캐시미어|린넨|실크|가죽|폴리|기모|부드러|부드럽|까슬|까칠|따가|따갑|맨살|피부|뻣뻣|힘 ?있|촉감|감촉|비치|비침|비쳐|보풀|구김|구겨|주름|털|먼지|(?<![가-힣])울(?=[ 이은도을])|정전기|광택|냄새|질감|튼튼|내구|뭘로 만|무엇으로 만|뭐로 만"),
        STYLE("Describe this product's cut and materials for someone deciding where to wear it.", "where to wear it", "어디에 입을지",
                "style[ds]?|styling|occasions?|office|formal|casual|smart|dress(?:y|ier| up| down)|wedding|party|dinner|interview|event|evening|occasion|travel\\w*|trip|commut\\w*|subway|flight|daily|weekend|everyday|go(?:es)? with|match(?:es)?|pair(?:s|ed)?|outfits?|versatile",
                "코디|어울|스타일|출근|회사|오피스|결혼식|하객|격식|정장|캐주얼|데일리|여행|파티|면접|행사|외출|나들이|매치|(?:랑|이랑|하고|와|과)도? 잘 맞"),
        /** 옷을 물었는데 무엇을 물었는지 모를 때. 낱말로 고르지 않고 {@link #orWhole}만 쓴다. 고객에게 옷 전체의 설명이라고 알린다 */
        WHOLE("Describe what this product's information says about its cut, materials and measurements.", "this item as a whole", "이 옷 전체", "(?!)", "(?!)");

        final String sentence, english, korean;
        private final Pattern said;

        Topic(String sentence, String english, String korean, String en, String ko) {
            this.sentence = sentence;
            this.english = english;
            this.korean = korean;
            this.said = Pattern.compile("(?i)(?<![a-z])(?:" + en + ")(?![a-z])|" + ko);
        }

        /** AI에 보내는 문장. 보내지 않는 주제면 null */
        public String sentence() { return sentence; }
    }

    /** 이 말만으로는 무엇을 묻는지 알 수 없는 낱말. "소매에 단추가 있어요?"는 실측이 아니라 세부를 묻는다. 다른 주제가 없을 때만 쓴다 */
    private static final java.util.Map<Topic, Pattern> WEAK = new java.util.LinkedHashMap<>();
    static {
        weak(Topic.STOCK, "come in", "(?!)");
        weak(Topic.MEASUREMENTS, "sizes?|sleeves?|hem|armholes?|shoulders?|chest|waist(?:band)?|rise", "사이즈|소매|밑단|끝단|밑위|어깨|가슴|허리");
        weak(Topic.FABRIC, "feels?|touch", "느낌");
        weak(Topic.WARMTH, "light", "(?!)");
        weak(Topic.STYLE, "wear|look|work", "입기|입을|입어도|입고");
    }
    private static void weak(Topic t, String en, String ko) { WEAK.put(t, Pattern.compile("(?i)(?<![a-z])(?:" + en + ")(?![a-z])|" + ko)); }

    static final int MOST = 3;

    private SizeTopics() {}

    /** 보이는 주제를 셋까지. 하나를 잘못 고르는 것보다 함께 묻는 쪽이 물은 것을 덜 놓친다. 모르겠으면 빈 것 */
    public static List<Topic> of(String question) {
        String s = Normalizer.normalize(question, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200D\\u2060\\uFEFF\\u00AD]", "").replaceAll("\\s+", " ");
        List<Topic> out = new ArrayList<>();
        List<List<Topic>> found = new ArrayList<>();
        for (String one : s.split("[.!?;]+|,? and (?=(?:how|what|which|is|are|does|do|can|will)\\b)|(?<=[가-힣]고),? ")) {
            List<Topic> mine = new ArrayList<>(java.util.Arrays.stream(Topic.values()).filter(t -> t.said.matcher(one).find()).limit(MOST).toList());
            if (mine.isEmpty()) WEAK.entrySet().stream().filter(e -> e.getValue().matcher(one).find()).map(java.util.Map.Entry::getKey).limit(1).forEach(mine::add);
            found.add(mine);
        }
        // 문장이 여럿이면 문장마다 첫 주제를 먼저
        for (int i = 0; i < MOST; i++) for (List<Topic> mine : found) if (i < mine.size() && out.size() < MOST && !out.contains(mine.get(i))) out.add(mine.get(i));
        return List.copyOf(out);
    }

    private static final Pattern NOT_THE_GARMENT = Pattern.compile("(?i)\\b(?:orders?|refunds?|returns?|exchange|shipping|deliver\\w*|coupons?|points|pay\\w*|price|cost|discount|sale|joke)\\b|주문|환불|반품|교환|배송|쿠폰|적립|결제|가격|얼마예|얼마인|할인|농담");

    /** 주제를 찾지 못했어도 묻는 글이면 옷 전체의 설명을 묻는다. 상품 화면의 "이 상품에 대해" 칸이라 옷을 가리키는 말이 없어도 그렇게 본다. 주문이나 배송 이야기, 묻지 않는 글은 되묻는다 */
    static List<Topic> orWhole(String question) {
        List<Topic> t = of(question);
        return !t.isEmpty() ? t : SizeWords.isQuestion(question) && !NOT_THE_GARMENT.matcher(question).find() ? List.of(Topic.WHOLE) : t;
    }

    /** AI에 보낼 글. 이름만 받으므로 고객의 글이 들어올 자리가 없다 */
    public static String sentences(List<Topic> topics) { return topics.stream().map(Topic::sentence).filter(java.util.Objects::nonNull).distinct().collect(java.util.stream.Collectors.joining(" ")); }

    /** 이 글이 정해 둔 문장으로만 되어 있는가. 보내기 바로 앞에서 본다 */
    public static boolean fixed(String text) {
        String rest = text;
        for (Topic t : Topic.values()) if (t.sentence != null) rest = rest.replace(t.sentence, "");
        return !text.isBlank() && rest.isBlank();
    }

    /** 모델에 준 글의 마지막 줄에 든 주제. 서버가 물은 것을 먼저 말하는 데 쓴다 */
    public static List<Topic> asked(String given) {
        String last = given.strip().substring(given.strip().lastIndexOf('\n') + 1);
        return java.util.Arrays.stream(Topic.values()).filter(t -> t.sentence != null && last.contains(t.sentence)).sorted(java.util.Comparator.comparingInt(t -> last.indexOf(t.sentence))).toList();
    }
}
