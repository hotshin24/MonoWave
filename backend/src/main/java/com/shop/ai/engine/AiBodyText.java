package com.shop.ai.engine;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * 몸 치수나 이름으로 보이는 글 (치수-글 A). 고객이 글로 묻는 도우미가 접수할 때 본다: 가려서 보내지 않고 글 전체를 거절하며, 저장하지 않는다.
 * <p>글자 모양으로만 알아보므로 놓치는 것이 있다(말로 돌려 적은 치수, 소개하는 말 없이 적은 이름). 그래서 이것만으로 외부로 나가지 않는다고 보지 않고,
 * 실제 모델을 고객에게 여는 것은 따로 막아 둔다(shop.ai.customer-open).
 */
public final class AiBodyText {

    private static final String PRICE = " ?(?:만|천|원|won|krw|usd|dollars?|달러|ml|%|개|벌|장|장바구니|years?|살|세|thousand|k(?![a-z]))";
    /** 두세 자리 수. 값, 개수, 나이, 긴 번호의 일부는 아니다 */
    private static final String N = "(?<![0-9.,₩$A-Za-z-])(?<!(?:under|below|over|above|than|within) )(?<!(?:under|below|over|above|than|within) [₩$])[0-9]{2,3}(?:[.,][0-9])?(?![0-9]|[.,][0-9]|" + PRICE + ")";
    private static final String EN = "(?<![a-z-])(?:chest|bust|waist(?!coat)|hips?|heights?|weights?|weigh|tall|shoulders?|inseam|thighs?|neck|arms?|calf|calves|measurements?|bra|body(?! ?(?:lotion|suit|wash|cream|bag)))(?![a-z])";
    private static final String KO = "(?:가슴|둘레|허리|엉덩이|허벅지|종아리|몸무게|체중|신장|어깨|발길이|발볼|치수|신체|(?<![가-힣])(?:키|목|팔|발)(?=[ 은는이가:]|[0-9]))|身高|体重|體重|胸[围圍]|腰[围圍]|臀[围圍]|身長|胸囲";
    private static final String BODY = "(?:" + EN + "|" + KO + ")";
    private static final String UNIT = " ?(?:cm|mm|kg|kgs|kilos?|lbs?|pounds?|inch(?:es)?|in(?![a-z])|ft|feet|foot|[\"'′″’]|센티|센치|킬로|키로|인치)(?![a-z])";
    private static final String SPOKEN = "(?:forty|fifty|sixty|seventy|eighty|ninety|(?:thirty|twenty)[ -](?:one|two|three|four|five|six|seven|eight|nine)|hundred|(?:[일이삼사오육칠팔구]?백)?[이삼사오육칠팔구]?십[일이삼사오육칠팔구]?|아흔|여든|일흔|예순|쉰|마흔)";

    /** 셋을 이어 적은 치수의 하나: 50~139 */
    private static final String ONE = "(?:[5-9][0-9]|1[0-3][0-9])(?:[.][0-9])?";

    private static final Pattern MEASURE = Pattern.compile("(?i)" + BODY + "[^0-9\\n]{0,20}" + N
            + "|" + N + "[^0-9\\n]{0,8}" + BODY
            + "|(?<![0-9.,/-])1[4-9][0-9](?:[.][0-9])? ?[-/x~] ?[0-9]{2,3}(?:[.][0-9])?(?![0-9]|[-/][0-9]|" + PRICE + ")"
            + "|(?<![0-9.,/-])" + ONE + " ?[-/x~] ?" + ONE + " ?[-/x~] ?" + ONE + "(?![0-9]|[-/][0-9]|" + PRICE + ")"
            + "|(?<![0-9.,])[12][.][0-9]{1,2} ?m(?:et(?:er|re)s?)?(?![a-z])|(?<![0-9])1m ?[0-9]{2}(?![0-9])"
            + "|(?<![0-9.,])[4-7] ?(?:ft|feet|foot|['′’])(?: ?[0-9]{1,2}|(?![a-z]))"
            + "|(?<![0-9A-Za-z.,-])[0-9]{2,3}(?:[.,][0-9])?" + UNIT
            + "|(?<![0-9.,])-[0-9]{2,3}(?:[.,][0-9])?" + UNIT
            + "|(?:\\bi(?:'|’| a)m|\\bi am|저는|나는|제가|내가) (?:about |around |약 )?1[4-9][0-9](?![0-9]|[.,][0-9]{2}|" + PRICE + ")"
            + "|(?<![0-9])1[4-9][0-9](?:에|의|, | ) ?[0-9]{2,3}(?![0-9,.]|" + PRICE + ")"
            + "|(?<![0-9.,])" + ONE + "(?:, ?| and |, and | )" + ONE + "(?:, ?| and |, and | )" + ONE + "(?![0-9]|[.,][0-9]|" + PRICE + ")"
            + "|\\bfor (?:a )?1[4-9][0-9](?![0-9]|[.,][0-9]|" + PRICE + ")|(?<![0-9])[67][05][A-H](?![A-Za-z0-9])"
            + "|" + SPOKEN + "[ -]{1,3}(?:[a-z]+ ){0,2}" + EN
            + "|" + BODY + "[^0-9\\n]{0,12}" + SPOKEN);
    /** 치수가 아닌 수: 값(천 단위 쉼표, 통화 기호), 상품의 크기(굽, 신발, 가방, 스카프). 먼저 지우고 본다 */
    private static final String GOODS = "(?:heels?|shoes?|boots?|sneakers?|loafers?|sandals?|slides|bags?|totes?|backpacks?|laptops?|scarf|scarves|굽|힐|신발|구두|부츠|운동화|스니커즈|로퍼|샌들|가방|백팩|노트북|스카프|목도리|머플러)",
            SIZE = "[0-9]{1,3}(?:[.][0-9]{1,2})? ?(?:cm|mm|m|inch(?:es)?|in|센티|센치|인치)(?![a-z])";
    /** 옷을 잰 말: 단면, 총장처럼 옷에만 쓰는 낱말이 붙은 것과 상품 화면의 모델 키. 둘레와 어깨너비만으로는 사람일 수 있어 지우지 않는다 */
    private static final String LAID = "(?:허리|가슴|엉덩이|허벅지|어깨|소매|종아리)? ?(?:단면|총장|총 ?기장|총 ?길이|기장|밑단|밑위|실측)(?:(?!키|몸|체중|둘레|신장|발|제 |내 |저)[^0-9\\n]){0,10}" + SIZE + "|모델 ?(?:의 )?키[는가:]? ?" + SIZE;
    private static final Pattern NOT_BODY = Pattern.compile("(?i)" + LAID + "|[₩$] ?[0-9][0-9,.]*|(?<![0-9.,])[0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|" + GOODS + "[^0-9\\n]{0,12}" + SIZE + "|" + SIZE + "[^0-9\\n]{0,10}" + GOODS);
    private static final Pattern NAME = Pattern.compile("(?i)\\b(?:my (?:full |real )?name(?:'s| is)|name ?:|this is mr|this is ms) ?\\S|\\b(?-i:[Cc]all me [A-Z][a-z]+)[.!]?(?! [a-z])|(?:제|내|저의|나의) ?이름[은는이] ?\\S|이름 ?: ?\\S|(?:저는|나는) ?(?!학생|직장인|회사원|남자|여자|남성|여성|처음|초보|주부|고객|회원)[가-힣]{2,4}(?:입니다|이에요|예요|라고)");

    /** 옷의 길이나 모양을 부르는 말. 먼저 지우고 본다: "무릎 길이 스커트", "skinny jeans". "임산부용"은 상품의 말이지만 임신을 짐작하게 해 지우지 않는다: 막지 않고 서버가 찾는다 */
    private static final Pattern GOODS_WORDS = Pattern.compile("(?i)무릎 ?(?:길이|까지|위|아래|기장|덮는|선)|\\bknee[- ](?:length|high)\\b|어깨가 ?(?:넓|좁)[은게] ?(?:코트|재킷|자켓|셔츠|니트|블레이저|옷)|\\b(?:skinny|slim|petite) (?:fit |cut )?(?:jeans?|pants|trousers|ties?|fit|cut)\\b");
    /** 병, 통증, 임신, 장애. 치수보다 더 민감하다 */
    private static final String HEALTH = "(?<![가-힣])(?:임부|산후|산모|의족|의수|입원|퇴원|재활(?!용)|환자|목발|건선|결리)|임신|임산부|출산|수유|장애|휠체어|깁스|수술|투병|항암|(?<![가-힣])암(?= ?(?:환자|치료|투병|수술|에 걸))|당뇨|고혈압|저혈압|아토피|알레르기|알러지|습진|피부염|피부병|여드름|두드러기|탈모|관절|디스크|척추|측만|류마티|류머티|통풍(?!이? ?(?:잘|되|좋))|골절|부러(?:졌|져|진)|삐었|삐끗|염증|무지외반|족저|평발|하지정맥|부종|부었|부어서|아프(?!리)|아픈|아파(?!트)|아팠|통증|쑤시|쑤셔|저려|저린|우울증|공황|자폐|치매|갱년기|생리통|생리 ?중|천식|뇌졸중|마비|흉터|보청기|보조기"
            + "|\\b(?:pregnan\\w*|maternity|expecting (?:a )?baby|postpartum|nursing|breast-?feed\\w*|disab(?:led|ility|ilities)|handicap\\w*|wheelchair|crutch(?:es)?|prosthe\\w*|surger(?:y|ies)|injur\\w*|sprain\\w*|fractur\\w*|broken (?:leg|arm|ankle|foot|toe|wrist|hip|back)|hurts?|aches?|aching|sore|pains?|painful|arthritis|diabet\\w*|cancer|chemo\\w*|eczema|psoriasis|allerg\\w*|scoliosis|bunions?|plantar|flat feet|swollen|swelling|asthma|autis\\w*|adhd|mastectomy|scars?|illness|disease|patients)\\b";
    /** 수 없이 말한 체형. 옷에 쓰는 낱말은 사람에게 쓴 모양일 때만 본다 */
    private static final String SHAPE = "체형|체격|체구|몸매|덩치|살집|(?<![가-힣])비만|다이어트|뚱뚱|통통|날씬|왜소|뱃살|마른 ?(?:편|체형|몸|사람|남자|여자)|말랐|말라서|배가 ?(?:나오|나와|나온|많이)|살이 ?(?:쪘|쪄|찐|찌|빠)|살쪄|살찐|근육|상체가|하체가|(?:어깨|가슴|엉덩이|허벅지|종아리|허리|다리|팔|목|발|발볼|키)(?:이|가) ?(?:좀 |많이 |아주 |너무 |꽤 )?(?:넓|좁|크|커|큰|작|굵|두꺼|두껍|가늘|짧|길)(?!어? ?보이)|(?<![가-힣])키 ?(?:큰|작은)|(?:큰|작은) 키(?![가-힣])"
            + "|\\b(?:overweight|obese|chubby|curvy|petite|plus[- ]?size[ds]?|muscular|stocky|busty|flat[- ]chested|(?:pear|apple)[- ]shaped?|hourglass|broad[- ]shoulder(?:s|ed)|(?:wide|broad|big|large|narrow) (?:hips|feet|shoulders|belly|bust|thighs|calves))\\b"
            + "|\\b(?:i['’]?m|i am|he['’]?s|he is|she['’]?s|she is|they are) (?:(?:a|an|very|quite|pretty|really|so|too|kind of|rather|on the) ){0,2}(?:tall|short|skinny|slim|thin|fat|heavy|slender|big|large|small)\\b(?! (?:on|of|fan))"
            + "|\\b(?:my|his|her) (?:[a-z]+ )?(?:belly|stomach|tummy|hips?|thighs?|waist|chest|bust|shoulders?|legs?|arms?|knees?|feet|foot|ankles?|back|neck|body|figure|build|height|weight)\\b";
    private static final Pattern SENSITIVE = Pattern.compile("(?i)" + HEALTH + "|" + SHAPE);

    /** 물건의 이름을 말한 것 */
    private static final Pattern THING_NAME = Pattern.compile("(?i)(?:상품|제품|품목|브랜드|스타일|색상?|컬러)(?:의)? ?이름|\\b(?:product|brand|item|style|colou?r)(?:'s)? name\\b");

    private AiBodyText() {}

     
    public static boolean sensitive(String text) { return SENSITIVE.matcher(GOODS_WORDS.matcher(plain(text)).replaceAll(" # ")).find(); }

    /** 업체로 보내지 않을 몸의 말: 치수, 건강, 체형 */
    public static boolean body(String text) { return measured(text) || sensitive(text); }

    public static boolean measured(String text) { return MEASURE.matcher(NOT_BODY.matcher(plain(text)).replaceAll(" # ")).find(); }

    public static boolean named(String text) { return NAME.matcher(THING_NAME.matcher(plain(text)).replaceAll(" # ")).find(); }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200D\\u2060\\uFEFF]", "").replaceAll("[ \\t]+", " "); }
}
