package com.shop.ai.size;

import java.text.Normalizer;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 옷 이야기인데 문지기(SizeWords)가 몸이나 수로 읽는 말을 먼저 옷의 말로 바꾼다: "모델 키", "어깨너비", "허리가 고무줄", "몇 cm", "95 사이즈". 바꾼 글은 문지기가 다시 읽는 데만 쓴다.
 * 바꾸고도 몸을 말하는 낱말이나 수가 남으면 문지기는 전처럼 막는다. AI로 가는 것은 여기를 지나도 SizeTopics의 정해 둔 문장뿐이다: 이 글은 원문도 바꾼 글도 나가지 않는다
 */
final class SizeSaid {

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final String PART = "(?:어깨|가슴|허리|엉덩이|힙|허벅지|팔|목|다리|종아리|발목|손목)";
    private static final String EN_PART = "(?:shoulders?|chest|bust|waist|hips?|thighs?|legs?|knees?|ankles?|elbows?|arms?|neck|back)";
    /** 제 어깨, 우리 엄마 어깨: 앞에 사람이 있으면 그 사람의 것이다 */
    private static final String NOT_MINE = "(?<!제 )(?<!내 )(?<!저의 )(?<!나의 )(?<!제가 )(?<!저는 )(?<!나는 )(?<!저 )(?<!나 )(?<![가-힣])";
    private static final String NOT_MY = "(?<!my )(?<!his )(?<!her )(?<!our )(?<!their )(?<!your )(?<!own )";
    private static final String KO_ADJ = "(?:크|큰|커|작|길|긴|짧|넓|좁|두꺼|두껍|얇|높|낮|타이트|여유|헐렁|넉넉|낙낙)";

    /** 사진 속 모델의 키와 사이즈. 상품 자료에 있다 */
    private static final Pattern MODEL = Pattern.compile("(?:모델|사진 ?속 ?(?:분|사람)|착용 ?모델|입은 ?(?:분|사람|모델))(?:분|님)?(?:이|은|의|가)? ?(?:실제 )?(?:키|신장|몸무게|체중)(?:이?랑|와|과|하고|,)? ?(?:키|신장|몸무게|체중)?(?=[가는이은도를을요 ?,.!]|이?랑|와|과|하고|몇|$)"
            + "|\\b(?:the |your )?models?(?:['’]?s)? (?:height|weight|size|measurements?|stats)\\b|\\b(?:height|size) of the models?\\b|\\bhow (?:tall|big|heavy) (?:is|are) (?:the|this|your) (?:fe)?(?:male )?models?\\b|\\b(?:is|are) the models? (?:tall|short)\\b|\\bthe models? (?:is|are) (?:how )?tall\\b|\\bhow much does the model weigh\\b", CI);
    /** 옷의 무게, 그리고 "보풀 안 나?"의 나: 몸무게나 "나는"이 아니다 */
    private static final Pattern HEAVY = Pattern.compile("\\bhow much (?:does|do|would) (?:it|this|these|the (?:coat|jacket|knit|sweater|bag|item|product|dress|shoes)) weigh\\b|\\b(?:the |its )?weight of (?:it|this|the (?:coat|jacket|knit|sweater|bag|item|product|dress|shoes|fabric))\\b", CI),
            OCCURS = Pattern.compile("(?<=(?:안|못|잘|많이|얼마나|좀|심하게|금방|차이|차이가|얼마|센치|센티) )나(?=[ ?!.]|$)|(?<=(?:얼마나|많이|무게가) )나가(?=[ ?!.]|$)");
    /** 묻는 단위와 옷을 세는 말. 잰 값이 아니다 */
    private static final Pattern UNIT = Pattern.compile("몇 ?(?:cm|센티(?:미터)?|센치|인치|미터|mm)|(?:cm|센티(?:미터)?|센치|인치)(?:로| 단위)(?= ?(?:알려|좀|말|몇|얼마|어떻))|\\bhow many (?:cms?|centimet\\w*|inch(?:es)?)\\b|(?<![0-9] ?)(?<![a-z])in (?:cms?|centimet\\w*|inch(?:es)?)\\b", CI),
            COUNT = Pattern.compile("[0-9]{1,3} ?(?:%|퍼센트|프로(?![가-힣])|percent\\b)|(?<![0-9])-?[0-9]{1,2} ?(?:도(?= ?(?:물|세탁|에서|에|로|이하|까지|날씨|[?]|$))|℃|°C?|degrees?)|\\bhalf(?=[- ](?:zip|lined|lining|sleeves?|buttons?|belt))"
                    + "|\\btwo(?=[- ]way)|\\b(?:one|two|three|four|five|six|double) (?=(?:pockets?|buttons?|colou?rs?|sizes available|vents?|layers? of|types?|kinds?|ways?)\\b)|(?<![가-힣])(?:한|두|세|네|둘|하나|[1-6]) ?(?:가지|벌|군데|겹|개)(?![가-힣]{0,2} ?(?:들|찌|늘))", CI);
    /** 옷에서 잰 자리와 옷의 부속. 둘레는 몸에도 쓰므로 묻는 말이 바로 이어질 때만 */
    private static final Pattern SEAM = Pattern.compile(NOT_MINE + PART + "(?:이|가|은|는|도)? ?(?:부분|쪽)?(?:이|가|은|는|도|에|의)? ?(?:단면|너비|넓이|폭|길이|통(?![통])|선(?=[이가은는도 ?])|라인|실측|패드|밴딩|밴드|고무줄|고무밴드|끈|벨트|스트링|트임|둘레(?=(?:은|는|이|가|도)? ?(?:좀 ?)?(?:몇|얼마|어떻게|어떻|알려|궁금|[?])))"
            + "|" + NOT_MINE + PART + "(?:이|가|은|는|도)? ?(?:부분|쪽|품)?(?:이|가|은|는|도)? ?(?:좀 |많이 |너무 |약간 |조금 |살짝 )?" + KO_ADJ + "[가-힣]{0,2}게 ?(?:나|잡|디자인|재단|만들|떨어)"
            // "어깨가 넓은가요?", "허리가 커?": 까닭이나 조건이 아니라 그 자리에서 묻고 끝난다
            + "|" + NOT_MINE + PART + "(?:이|가|은|는)? ?(?:부분|쪽)?(?:이|가|은|는)? ?(?:좀 |많이 |너무 |약간 |조금 )?" + KO_ADJ + "[가-힣]{0,2} ?(?:편인가요?|편인지|가요|가|나요|니|지|냐|어요?|아요?|요)?(?=[?])"
            + "|" + NOT_MINE + PART + "(?:이|가|은|는|도)? (?:좀 |많이 |너무 )?(?:조이|끼|늘어나|여유|남|붙|파이|파였|파여)[가-힣]{0,5}(?=[?])"
            + "|" + NOT_MINE + PART + "(?:까지|에)(?= ?(?:와|오|내려|닿|덮|단추|지퍼|주머니|밴딩|고무|끈|벨트|뭐|있|들어))"
            + "|" + NOT_MY + "(?<![a-z])" + EN_PART + " (?:pads?|padding|seams?|width|length|line|measurements?|opening|openings|straps?|panels?|area|section|lining|elastic|drawstring|drawcord|ties?|belt|circumference|fit|room|cuffs?|pleats?|vents?|yoke)\\b"
            + "|(?<=\\b(?:is|are|does|do|will|can) )the " + EN_PART + "\\b(?= (?:(?:too |very |quite |a bit |really )?(?:tight|loose|wide|narrow|long|short|roomy|stretchy|elastic\\w*|adjustable|lined|padded|structured|dropped|high|low|fitted|run|fit|sit|stretch|feel|have|come)\\b))"
            + "|(?<=\\b(?:is it|does it (?:run|fit|feel|sit|look)|(?:is|does) (?:this|the) (?:coat|jacket|knit|sweater|dress|shirt|top|item|piece) ?(?:run|fit|feel|sit|look)?) (?:tight|loose|wide|narrow|long|short|roomy|snug|big|small|slim|fitted|boxy)) (?:in|at|across|around|on|through|over) the " + EN_PART + "\\b"
            + "|\\bhow (?:wide|long|big|narrow|tight|loose|roomy) (?:is|are|does|do) (?:it|this|the) (?:run |fit )?(?:(?:in|at|across|around|on|through) the )?" + EN_PART + "\\b", CI);
    private static final Pattern DECOR = Pattern.compile("[\\^*+#=<>|_`★♥♡]|[ㅋㅎㅠㅜ]{1,}|[\\x{1F600}-\\x{1F60F}\\x{1F642}\\x{1F64F}\\x{1F44D}\\x{2764}\\x{FE0F}\\x{2728}]");

    private SizeSaid() {}

    /** @param labels 이 상품의 사이즈 이름. "95 사이즈", "size 27"의 수는 상품의 이름이다 */
    static String garment(String question, Collection<String> labels) {
        String s = DECOR.matcher(question).replaceAll(" ");
        s = Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200D\\u2060\\uFEFF\\u00AD]", "").replaceAll("\\s+", " ").strip();
        boolean korean = s.codePoints().anyMatch(c -> c >= 0xAC00 && c <= 0xD7A3);
        s = MODEL.matcher(s).replaceAll(korean ? "모델" : "the model");
        s = OCCURS.matcher(HEAVY.matcher(s).replaceAll("how heavy is it")).replaceAll("나요").replaceAll("(?i)\\bhem\\b", "bottom edge");
        s = UNIT.matcher(s).replaceAll(korean ? "얼마" : "");
        s = COUNT.matcher(s).replaceAll("");
        for (String z : labels) {
            String n = z.replaceAll("[^0-9]", "");
            if (n.isEmpty()) continue;
            s = Pattern.compile("(?<!" + PART + " ?)(?<![0-9])" + n + " ?(?:사이즈|size\\b)(?! ?(?:인데|입|를 입|이에요|예요|waist|chest|hips?))", CI).matcher(s).replaceAll(korean ? "사이즈" : "this size");
            s = Pattern.compile("(?<!wear )(?<!wearing )(?<!my )(?<!a )\\bsizes? [a-z]{0,2}" + n + "(?![0-9.])(?! (?:waist|chest|hips?|person|body))|사이즈 ?" + n + "(?![0-9.])(?! ?(?:인데|입|을 입|를 입|이에요|예요))", CI).matcher(s).replaceAll(korean ? "사이즈" : "this size");
        }
        s = SEAM.matcher(s).replaceAll(korean ? "실측 " : " the seam");
        return s.replaceAll("\\s+", " ").strip();
    }

    private static final Pattern HANGUL = Pattern.compile("[가-힣]"),
            ASKING = Pattern.compile("뭐|뭘|뭔|무엇|무슨|어때|어떤|어떻|어디|어느|언제|얼마|몇|왜|알려|궁금|설명|말해|보여|가능|(?:나|니|냐|까|지|돼|되|있어|없어|있음|없음|되나|인가|은가|는가)[ ~.!]*$|^(?:이거|그거|이 옷|이 코트) .*야[ ~.!]*$", CI),
            /** 옷에만 쓰는 이름. 몸에도 쓰는 부위 이름은 넣지 않는다: 토막글 "허리"는 누구의 것인지 알 수 없다 */
            NOUN = Pattern.compile("실측|단면|총장|총길이|기장|밑단|밑위|소매|안감|겉감|소재|원단|재질|옷감|혼용률|세탁|드라이|재고|품절|핏|두께|주머니|포켓|단추|지퍼|사이즈표|신축|모델|색상|컬러|깃|카라|칼라|넥라인|후드|벨트|비침|보풀|구김|무게감|촉감"
                    + "|\\b(?:lining|fabrics?|materials?|composition|care|wash(?:ing)?|dry clean(?:ing)?|sleeves?|hem|length|measurements?|size (?:chart|guide)|stock|availability|fit|pockets?|buttons?|zip(?:per)?|collar|stretch|thickness|model|colou?rs?|weight|cuffs?|hood|belt|seams?|edge)\\b", CI),
            BARE = Pattern.compile("^(?:pls|plz|(?:what|how|where|when|who)s?) (?!about me)", CI),
            SHAPED = Pattern.compile("(?<![가-힣])(?:크|큰|커|클|작|길(?!이)|긴|짧|넓(?!이)|좁|두꺼|두껍|높(?!이)|낮)|\\b(?:too|very|always|never|short|shorter|long|longer|wide|wider|tight|tighter|loose|big|bigger|small|smaller|large|larger|narrow|heavy)\\b", CI);

    /**
     * 물음표 없이 물은 글인가: "안감이 뭐야", "총장 알려줘", "소매 길이", "sleeve length". 크다거나 길다고만 한 토막("소매가 길어")은 누구 이야기인지 알 수 없어 묻는 글로 보지 않는다
     * @param garment {@link #garment}를 지난 글
     */
    static boolean asks(String garment) {
        if (HANGUL.matcher(garment).find() ? ASKING.matcher(garment).find() : BARE.matcher(garment).find()) return true;
        return NOUN.matcher(garment).find() && !SHAPED.matcher(garment).find() && garment.length() <= 40;
    }

    /** 무엇을 물었는지 모를 때 고르게 하는 물음. 고르면 그대로 다시 묻는다. 모두 서버가 아는 주제다 ({@code SizeSaidTest}) */
    static List<String> choices(boolean korean, boolean measured) {
        List<String> all = korean ? List.of("핏이 어때요?", "소재가 뭐예요?", "안감이 있어요?", "세탁은 어떻게 해요?", "모델 키와 사이즈가 어떻게 돼요?", "지금 살 수 있는 사이즈가 뭐예요?")
                : List.of("How does it fit?", "What is it made of?", "Is it lined?", "How do I wash it?", "How tall is the model?", "Which sizes are in stock?");
        return measured ? java.util.stream.Stream.concat(java.util.stream.Stream.of(korean ? "실측을 알려 주세요" : "What are the measurements?"), all.stream()).toList() : all;
    }
}
