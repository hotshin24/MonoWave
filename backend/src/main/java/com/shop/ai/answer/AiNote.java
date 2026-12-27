package com.shop.ai.answer;

import com.shop.ai.search.Materials;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 서버의 사실과 나누어 보이는 "AI의 말"에 남겨도 되는 문장. 값, 재고, 개수, 조건은 서버의 문장과 카드가 말하므로 여기서는 입에 올리지 못한다.
 * 남는 것은 왜 어울린다고 보는지의 의견뿐이다. 애매하면 뺀다: 빠진 의견은 고객을 속이지 않는다. 모두 빠지면 빈 글이고 그 칸을 보이지 않는다.
 * <p>(상품 찾기는 서버의 문장과 카드만)가 바뀌기 전에는 부르는 곳이 없다
 */
public final class AiNote {

    private static final int I = Pattern.CASE_INSENSITIVE;
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?。])\\s+|(?<=[가-힣][.!?])|\\R+"), HIDDEN = Pattern.compile("[\\p{Cf}\\p{Cc}&&[^\\n\\r]]");

    /** 어느 상품이든 말하지 못하는 것 */
    private static final List<Pattern> NEVER = List.of(
            // 수. 낱말로 쓴 수도 본다. "one"은 물건을 가리키는 말이라 두고, "this one"은 남는다
            Pattern.compile("[\\p{N}%₩$€£]|\\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundreds?|thousands?|millions?|dozens?|half|twice|double|percent|several|many|plenty|numerous|countless|a (?:few|couple|handful|range|variety|selection) of)\\b"
                    + "|(?<![가-힣])(?:한|두|세|네|다섯|여섯|일곱|여덟|아홉|열|스무|몇|여러) ?(?:가지|종류|종|개|벌|장|켤레|번째|색상|색|사이즈|만|천|백|배)|절반|퍼센트|프로(?= |로|나|$)|[일이삼사오육칠팔구십백천]+만 ?원", I),
            // 값과 할인
            Pattern.compile("\\b(?:pric\\w*|costs?|costing|cheap\\w*|expensive|inexpensive|affordab\\w*|budget\\w*|sales?|discount\\w*|deals?|bargains?|sav(?:e|es|ings?)|markdowns?|marked down|clearance|coupons?|promo\\w*|points|free|won(?!')|krw|money|worth|good value|value for)\\b"
                    + "|가격|(?<![가-힣])값|할인|세일|저렴|(?<![가-힣])(?:싸|싼|쌉|비싸|비싼|비쌉)|가성비|무료|공짜|쿠폰|특가|예산|혜택|적립|(?<![가-힣])돈|만 ?원", I),
            // 재고, 인기, 다시 들어옴
            Pattern.compile("\\b(?:stock\\w*|in-stock|availab\\w*|unavailable|sold|sells?|selling|restock\\w*|inventory|left in|(?:only|just|last|few) (?:\\w+ )?(?:left|remaining)|last (?:one|chance|pieces?)|limited|hurry|running (?:low|out)|popular\\w*|trending|best[- ]?sell\\w*|favou?rites?|every size|all sizes|your size|customers?|shoppers|reviews?|rated)\\b"
                    + "|재고|품절|매진|남았|남아 ?있|남은|재입고|입고(?=되|됐|예정|일)|한정|서두르|인기|베스트|잘 ?(?:팔|나가)|팔리|팔렸|(?:구할|구매할|구입할|살|주문할) ?수|후기|평점|많은 ?분|다들", I),
            // 있다, 없다는 단정. "입을 수 있다"와 "멋있다"는 남긴다
            Pattern.compile("\\b(?:we|they|it|store|shop|brand)(?:'ve| have| has| had| don't have| do not have| doesn't have| does not have| carry| carries| don't carry| do not carry| offer| offers| sell| sells)\\b|\\bthere(?:'s| is| are|'re| isn't| aren't| was| were)\\b|\\b(?:nothing|none|no (?:other|such|\\w+ (?:match\\w*|options?|styles?|products?|items?)))\\b|\\b(?:comes?|came) in\\b|\\b(?:couldn't|could not|can't|cannot|didn't|did not) find\\b"
                    + "|(?<!수 )(?<!수는 )(?<!수도 )(?<!수가 )(?<!멋)(?<!재미)(?<!재미가 )(?<!고 )(?:있(?=습|어|다|는|고|으|네|지|답|죠|던|음)|없(?=습|어|다|는|고|으|네|지|이|죠|던|음))|취급|판매(?:하|합|중|되|돼|됩)", I),
            // 최상급과 장담
            Pattern.compile("\\b(?!(?:west|vest|rest|chest|test|request|suggest|interest|harvest|forest|honest|modest|guest|quest|nest|protest)\\b)[a-z]{3,}(?:est)\\b|\\b(?:best|most|perfect\\w*|ideal\\w*|unique\\w*|unmatched|unbeatable|exclusive\\w*|ultimate|must-have|guarantee\\w*|flawless|number one|top[- ](?:rated|quality|notch|pick|choice)|only|never|always|definitely|certainly|every occasion|any occasion|goes with everything)\\b"
                    + "|가장|제일|최고|최상|최저|최대|최신|완벽|유일|독보|압도|단연|무조건|반드시|보장|틀림없|언제나|항상|절대|어디에나|모든 ?(?:자리|옷|상황)", I),
            // 하지 않은 일, 할 수 없는 일
            Pattern.compile("\\b(?:add(?:ed|ing)?|order(?:s|ed|ing)?|purchas\\w*|buy(?:ing)?|bought|reserv\\w*|book(?:ed|ing)?|plac(?:e|ed|ing)|paid|pay(?:ing|ment)?|check(?:ed)? ?out|your (?:bag|cart|basket|account|wishlist)|(?:to|in) (?:the|a) (?:cart|basket)|sav(?:ed|ing) (?:it|them|this)|appl(?:y|ied)|refund\\w*|returns?|exchang\\w*|cancel\\w*|deliver\\w*|shipp?(?:ed|ing|s)?|arriv\\w*|sent|notif\\w*|i(?:'ll| will|'ve| have)|we(?:'ll| will))\\b|배송|배달|택배|도착|반품|교환|환불|취소|발송|예약|알려 ?드리겠", I),
            // 사람의 몸
            Pattern.compile("\\b(?:body|bodies|physique|your (?:\\w+ )?(?:figure|frame|build|shape|height|weight|size|proportions?|curves?|features)|figure-?\\w*|hips?|thighs?|belly|stomach|tummy|bust|breasts?|buttocks|bottom half|calves|legs|arms|neck and|slimming|slim(?!(?:[- ](?:fit|cut|leg|silhouette|line)))|slimmer|slender|skinny|thin(?:ner)?|petite|tall(?:er)?|curvy|chubby|fat|overweight|plus-size|flatter\\w*|elongat\\w*|complexion|skin(?: ?tone)?|face|true to size|siz(?:e|ing) (?:up|down)|runs? (?:small|large)|fits? (?:you|him|her|them)|age|years? old|younger|older|women over|men over|(?:you|he|she|they)(?:'ll| will)? looks?)\\b"
                    + "|몸매|체형|체격|(?<![가-힣])몸(?!판)|(?<![가-힣])키(?=가|를|도|에|는|와|[ .,]|$)|(?<![가-힣])다리|허벅지|종아리|엉덩이|골반|뱃살|(?<![가-힣])배(?=를|가 ?나)|허리|어깨|가슴|팔뚝|(?<![가-힣])팔(?=이|을|과)|얼굴|피부|날씬|뚱뚱|통통|마른|왜소|군살|(?<![가-힣])살(?=이|을 )|비율|(?:길|커|작|어려|젊|말라|날렵해) ?보[이여]|길어 ?보|웜톤|쿨톤|(?<![가-힣])나이|동안(?= ?(?:이|처|얼))|정사이즈|한 ?치수|크게 ?나오|작게 ?나오", I),
            // 주소와 꾸밈 글자. 글로만 보인다
            Pattern.compile("https?:|www\\.|[<>{}\\[\\]`@|\\\\]|\\bMW\\w{5,}", I));

    /** @param said 글이 이렇게 말하면 @param known 그 상품의 이름, 설명, 소재에 이 말이 있어야 한다 */
    private record Trait(Pattern said, Pattern known) {}

    private static Trait trait(String said, String known) { return new Trait(Pattern.compile(said, I), Pattern.compile(known, I)); }

    /** 상품의 사실인 성질. 그 상품의 글이 받쳐 줄 때만 남는다. 고객이 물은 쓰임새(여행, 출근)는 사실이 아니라 되받는 말이라 보지 않는다 */
    private static final List<Trait> TRAITS = List.of(
            trait("\\bwarm\\w*|\\bcoz(?:y|ier)\\b|\\bcosy\\b|\\binsulat\\w*|\\bthermal\\b|따뜻|따듯|포근|보온|방한", "warm|coz|cosy|insulat|thermal|따뜻|따듯|포근|보온|방한"),
            trait("\\bcool(?:ing)?\\b|\\bbreath\\w*|\\bairy\\b|시원|통기|통풍", "cool|breath|airy|시원|통기|통풍"),
            trait("\\blight-?weight\\b|\\blight(?:er)?\\b(?! (?:col|blue|gr|pink|brown|beige|tone|shade))|가벼운|가볍", "light|가벼|가볍"),
            trait("\\bheavy\\w*|\\bthick\\w*|\\bchunky\\b|두꺼|두껍|도톰|두툼", "heavy|thick|chunky|두꺼|두껍|도톰|두툼"),
            trait("\\bsoft\\w*|\\bsmooth\\w*|\\bplush\\b|부드러|부드럽|보들|촉감", "soft|smooth|plush|brushed|부드|보들|촉감"),
            trait("\\bcomf(?:y|ort\\w*)|\\brelaxed\\b|\\beasy to (?:wear|move)|편한|편하|편안", "comf|relaxed|easy|loose|oversized|편한|편하|편안|여유|오버"),
            trait("\\bstretch\\w*|\\bflexib\\w*|\\belastic\\w*|신축|스판|늘어나", "stretch|flexib|elast|spandex|신축|스판"),
            trait("\\bdurab\\w*|\\bsturdy\\b|\\blong-?lasting\\b|\\bhard-?wearing\\b|튼튼|내구|견고|오래 ?입", "durab|sturdy|long.?lasting|hard.?wearing|튼튼|내구|견고"),
            trait("\\bwater\\w*|\\brain\\w*|\\bwind\\w*|\\bsnow\\w*|\\bweather\\w*|방수|방풍|발수|(?<![가-힣])비(?=가|를|에|  ?오)|생활 ?방수", "water|rain|wind|weather|방수|방풍|발수"),
            trait("\\bwash\\w*|\\bwrinkle\\w*|\\bcrease\\w*|\\biron\\w*|\\bcare\\b|세탁|구김|다림", "wash|wrinkle|crease|iron|세탁|구김|다림"),
            trait("\\borganic\\w*|\\brecycl\\w*|\\bsustainab\\w*|\\beco\\w*|\\bvegan\\b|\\bhypoallergenic\\b|\\bcertifi\\w*|친환경|유기농|오가닉|재활용|비건|인증|알레르기", "organic|recycl|sustainab|eco|vegan|hypoallergenic|certifi|친환경|유기농|오가닉|재활용|비건|인증"),
            trait("\\bhand-?(?:made|crafted|stitched|sewn|woven)\\b|\\bcraft\\w*|\\bartisan\\w*|\\bmade in\\b|\\bimported\\b|\\b(?:italian|french|british|japanese|korean|american|scottish)\\b|수제|수작업|장인|수입|(?:이탈리아|프랑스|영국|일본|미국|중국|한국|스코틀랜드|유럽|국내)", "hand|craft|artisan|made in|import|ital|fren|brit|japan|korea|americ|scot|수제|수작업|장인|수입|이탈리아|프랑스|영국|일본|미국|중국|한국|스코틀랜드|유럽|국내"),
            trait("\\bstrip(?:e|es|ed)\\b|줄무늬|스트라이프", "strip|줄무늬|스트라이프"), trait("\\b(?:plaid|tartan|checked|check(?:ered)?|gingham|houndstooth)\\b|체크(?!아웃)", "plaid|tartan|check|gingham|houndstooth|체크"), trait("\\b(?:floral|flowers?)\\b|꽃무늬|플로럴", "floral|flower|꽃|플로럴"),
            trait("\\bpockets?\\b|주머니|포켓", "pocket|주머니|포켓"), trait("\\bhood\\w*|후드|모자가", "hood|후드|모자"), trait("\\bbelt\\w*|벨트", "belt|벨트"), trait("\\bbuttons?\\b|\\bbuttoned\\b|단추|버튼", "button|단추|버튼"),
            trait("\\bzip\\w*|지퍼", "zip|지퍼"), trait("\\blin(?:ing|ed)\\b|안감", "lin(?:ing|ed)|안감"), trait("\\breversible\\b|양면", "reversible|양면"), trait("\\bdetachable\\b|\\bremovable\\b|\\badjustable\\b|탈착|분리(?:되|할|가)|조절", "detach|remov|adjust|탈착|분리|조절"),
            trait("\\boversized?\\b|오버 ?핏|오버 ?사이즈", "oversize|오버"), trait("\\b(?:slim|tailored|fitted)\\b|슬림", "slim|tailor|fitted|슬림"), trait("\\bcropped\\b|크롭", "crop|크롭"), trait("\\bwide[- ]leg\\b|와이드", "wide|와이드"));

    /** 소재의 조건 목록과 천 이름에 없는 우리말과 영어. 앞의 것이 글의 말, 뒤의 것이 상품의 글에 있어야 하는 말 */
    private static final List<Trait> CLOTHS = List.of(
            trait("캔버스", "canvas|캔버스"), trait("데님|청바지", "denim|jean|데님|청바지"), trait("벨벳|벨로아", "velvet|velour|벨벳|벨로아"), trait("코듀로이|골덴", "corduroy|코듀로이|골덴"), trait("트위드", "tweed|트위드"), trait("새틴|공단", "satin|새틴|공단"), trait("플리스|뽀글이", "fleece|플리스|뽀글이"),
            trait("플란넬", "flannel|플란넬"), trait("시어링|무스탕", "shearling|시어링|무스탕"), trait("(?<![가-힣])(?:모피|퍼|밍크|양털)(?=$|[^가-힣]|로|가|와|의|를|소재)|\\bmink\\b", "\\bfur|mink|lambsfur|모피|밍크|양털"), trait("레이온", "rayon|레이온"), trait("비스코스", "viscose|비스코스"), trait("아크릴", "acrylic|아크릴"), trait("폴리(?:에스테르|우레탄)?", "poly|폴리"),
            trait("(?<![가-힣])(?:다운|구스|덕다운|오리털|거위털|충전재|솜)(?![가-힣]*되)|\\b(?:goose|duck|feathers?)\\b|\\bdown[- ](?:jacket|coat|filled|fill|filling|padding|padded|parka|insulat\\w*)|\\b(?:padded|puffer|quilted)\\b|패딩|퀼팅|누빔", "down|goose|duck|feather|pad|puff|quilt|다운|구스|오리털|거위털|충전|패딩|퀼팅|누빔"),
            trait("모달", "modal|모달"), trait("레더", "leather|레더|가죽"), trait("앙고라|\\bangora\\b", "angora|앙고라"), trait("저지", "jersey|저지"), trait("큐프로|아세테이트", "cupro|acetate|큐프로|아세테이트"), trait("\\bsynthetic\\w*|합성 ?섬유|합섬", "synthetic|polyester|nylon|acrylic|합성|폴리|나일론"),
            trait("\\bnatural (?:fib\\w*|fabrics?|materials?)|천연", "wool|cotton|silk|linen|cashmere|alpaca|mohair|천연|울|면|실크|린넨"), trait("\\bblend\\w*|혼방", "blend|[;|,]|혼방"), trait("\\bpure\\b|\\ball[- ](?:wool|cotton|silk|linen)|순(?:면|모)|100", "100"));

    /** 색의 말 → 같은 계열의 색 이름. 상품의 색 이름은 자료의 것(영어)이다 */
    private static final List<Trait> COLORS = List.of(
            trait("\\bblack\\b|블랙|검정|검은|까만", "black|monochrome"), trait("\\b(?:white|ivory)\\b|화이트|(?<![가-힣])흰|하얀|아이보리", "white|ivory|ecru|cream|monochrome"), trait("\\b(?:gr[ae]y|charcoal|silver)\\b|그레이|회색|차콜|실버|은색", "gr[ae]y|charcoal|silver|melange"),
            trait("\\b(?:beige|cream|ecru|oatmeal|sand|camel)\\b|베이지|크림|오트밀|카멜", "beige|cream|ecru|oatmeal|sand|camel|natural|biscuit|tan\\b|taupe"), trait("\\b(?:brown|chocolate|tan|taupe|chestnut)\\b|브라운|갈색|밤색|초콜릿", "brown|chocolate|\\btan\\b|taupe|chestnut|camel|tobacco"),
            trait("\\bnavy\\b|네이비|남색|곤색", "navy"), trait("\\b(?:blue|cobalt|indigo)\\b|블루(?!종)|파란|파랑|하늘색|(?<![가-힣])청색", "blue|cobalt|indigo|navy"), trait("\\b(?:green|emerald|mint|sage|teal)\\b|그린|초록|녹색|민트", "green|emerald|mint|sage|teal|lime|khaki|olive|moss"),
            trait("\\b(?:khaki|olive|moss)\\b|카키|올리브", "khaki|olive|moss"), trait("\\b(?:red|burgundy|wine|maroon)\\b|레드|빨간|빨강|버건디|와인", "\\bred\\b|burgundy|wine|maroon"), trait("\\bpink\\b|핑크|분홍", "pink|bubblegum"), trait("\\b(?:purple|violet|lavender)\\b|퍼플|보라(?!고|는|면|니)|라벤더", "purple|violet|lavender"),
            trait("\\b(?:yellow|mustard|gold(?:en)?)\\b|옐로|노란|노랑|머스터드|골드|금색", "yellow|mustard|gold|citrine|marigold|lime"), trait("\\borange\\b|오렌지|주황", "orange|marigold"), trait("\\b(?:multi-?colou?r\\w*|colou?rful)\\b|알록달록|여러 ?색|멀티", "multi| and "),
            trait("\\b(?:neutral|muted|subtle|quiet|understated|calm|low-key) (?:colou?rs?|tones?|shades?|palette)\\b|\\bneutrals?\\b|(?:차분한|은은한|튀지 ?않는|무난한) ?(?:색|톤|컬러)|뉴트럴|무채색", "black|white|ivory|gr[ae]y|charcoal|beige|cream|ecru|brown|\\btan\\b|taupe|navy|khaki|natural|biscuit|melange|camel"),
            trait("\\b(?:bright|bold|vivid|vibrant) (?:colou?rs?|tones?|shades?)\\b|(?:선명한|화사한|밝은|또렷한|강렬한) ?(?:색|톤|컬러)|비비드", "bright|neon|\\bred\\b|pink|yellow|orange|green|blue|purple|gold|lime|citrine|marigold|multi|white|ivory|cream|bubblegum"),
            trait("\\bdark(?:er)? (?:colou?rs?|tones?|shades?)\\b|(?:어두운|짙은|진한) ?(?:색|톤|컬러)", "black|navy|dark|charcoal|brown|burgundy|forest|bottle|indigo"),
            trait("\\b(?:light|pale|soft) (?:colou?rs?|tones?|shades?)\\b|\\bpastels?\\b|(?:옅은|연한) ?(?:색|톤|컬러)|파스텔", "white|ivory|cream|ecru|beige|natural|biscuit|soft|powder|light|pink|mint"));

    /** 종류의 말 → 상품의 분류와 이름에 있어야 하는 말. 우리 분류의 OUTER/JUMPER는 점퍼·패딩이고, 이름의 Jumper는 니트다. 분류의 경로(OUTER/COAT)와 영어 이름을 모두 받는다 */
    private static final List<Trait> KINDS = List.of(
            trait("\\b(?:coats?|overcoats?|trench(?:es)?|parkas?)\\b|코트|파카", "coat|trench|parka"), trait("\\b(?:jackets?|blazers?|bombers?)\\b|재킷|자켓|블레이저|블루종", "jacket|blazer|bomber|padding|outer/jumper"), trait("\\b(?:vests?|waistcoats?|gilets?)\\b|조끼|베스트", "vest|waistcoat|gilet"),
            trait("\\b(?:t-?shirts?|tees?)\\b|티셔츠", "t-?shirt|\\btee"), trait("(?<!t-)(?<!t )\\bshirts?\\b|\\bblouses?\\b|(?<!티)셔츠|블라우스", "(?<!t)(?<!t-)(?<!sweat)shirt|blouse"), trait("\\b(?:knits?|knitwear|sweaters?|jumpers?|cardigans?|pullovers?)\\b|니트|스웨터|[가카]디건|풀오버", "knit|sweater|(?<!outer/)jumper(?! ?&)|cardigan|pullover"),
            trait("\\b(?:sweatshirts?|hoodies?)\\b|맨투맨|스웨트", "sweat|hood"), trait("\\b(?:pants|trousers|slacks|chinos|shorts|leggings)\\b|바지|팬츠|슬랙스", "pants|trouser|slack|chino|shorts|legging|jean|denim"), trait("\\bjeans\\b|청바지", "jean|denim"), trait("\\bskirts?\\b|스커트|치마", "skirt"),
            trait("(?<!to )\\bdress(?:es)?\\b(?! (?:it|up|down|code|for|shoes?|pants|shirts?))|원피스|드레스", "dress|onepiece"), trait("\\bjumpsuits?\\b|점프슈트", "jumpsuit"),
            trait("\\b(?:sneakers?|trainers?)\\b|스니커즈|운동화", "sneaker|trainer"), trait("\\b(?:loafers?|mules?|pumps?|oxfords?|derbys?|derbies|heels?)\\b|로퍼|구두|뮬", "loafer|mule|pump|oxford|derb|heel|formal|dress shoes"), trait("\\bboots?\\b|부츠", "boot"), trait("\\b(?:sandals?|slippers?)\\b|샌들|슬리퍼", "sandal|slipper|slide|mule"),
            trait("\\b(?:shoes?|footwear)\\b|신발", "shoe|sneaker|trainer|loafer|mule|pump|oxford|derb|heel|boot|sandal|slipper"), trait("\\b(?:bags?|totes?|backpacks?|clutch(?:es)?|purses?|handbags?)\\b|가방|백팩|토트|클러치|숄더백", "bag|tote|backpack|clutch|purse"),
            trait("\\b(?:hats?|caps?|beanies?|berets?)\\b|(?<!후드)모자(?!라)|비니|볼캡", "\\bhat|\\bcap\\b|beanie|beret|/hat"), trait("\\b(?:scarf|scarves|mufflers?|shawls?)\\b|머플러|스카프|목도리|숄(?!더)", "scarf|muffler|shawl"), trait("\\bgloves?\\b|장갑", "glove"),
            trait("\\b(?:outerwear|outer layer)\\b|아우터|겉옷", "outer|coat|jacket|blazer|parka|vest|padding"), trait("(?<![가-힣])하의|\\bbottoms\\b", "bottom|pants|trouser|jean|denim|skirt|shorts"), trait("(?<![가-힣])상의", "\\btop|shirt|knit|sweat|blouse|(?<!outer/)jumper(?! ?&)|cardigan"));

    /** 함께 입을 다른 것을 말하는 자리. 여기의 색과 종류는 이 상품의 것이 아니다. "this", "the"가 붙으면 이 상품일 수 있어 지우지 않는다 */
    private static final String WEAR_EN = "(?:coats?|jackets?|blazers?|vests?|t-?shirts?|tees?|shirts?|blouses?|knits?|knitwear|sweaters?|jumpers?|cardigans?|sweatshirts?|hoodies?|pants|trousers|slacks|chinos|shorts|jeans|denim|skirts?|dress(?:es)?|sneakers?|trainers?|loafers?|mules?|boots?|sandals?|shoes?|bags?|totes?|hats?|scarf|scarves|gloves|bottoms|tops?|layers?|pieces?|colou?rs?|tones?|shades?|neutrals?|accessories|basics)";
    private static final String WEAR_KO = "(?:코트|재킷|자켓|블레이저|조끼|베스트|티셔츠|셔츠|블라우스|니트|스웨터|가디건|카디건|맨투맨|바지|팬츠|슬랙스|데님|스커트|치마|원피스|스니커즈|운동화|로퍼|구두|부츠|샌들|신발|가방|모자|머플러|스카프|장갑|하의|상의|아우터|이너|색상|색|컬러|톤|아이템|옷|블랙|화이트|그레이|베이지|브라운|네이비|블루|카키|아이보리)";
    // 함께 입을 것을 말하다가 "and is red"처럼 이 상품의 이야기로 돌아오면 거기부터는 본다
    private static final List<Pattern> OTHERS = List.of(
            Pattern.compile("\\b(?:with|over|under|underneath|beneath|alongside|on top of)\\b (?!(?:this|these|that|the|our|its?)\\b)(?:[\\w'-]+ ){0,4}?" + WEAR_EN + "\\b(?:(?:,| and| or|, and|, or) (?:[\\w'-]+ ){0,3}?" + WEAR_EN + "\\b)*", I),
            Pattern.compile("\\b(?:pairs?|goes|go|works?|matches|match) (?:\\w+ )?with (?!(?:this|these|that|the|our|its?)\\b)(?:(?! (?:and|but|while|though|because|since|so|which|yet) (?:(?:it|this|that|they|these) )?(?:is|are|it|its|this|they|comes?|has|have|looks?|feels?|stays?|keeps?)\\b)[^.,;!?])*", I),
            Pattern.compile("(?<![가-힣])(?<!(?:이|그|저|두) )(?:(?:검은|흰|짙은|밝은|옅은|어두운|진한|연한|[가-힣A-Za-z]*[^은는이가을를 ]) )?[가-힣]{0,6}?" + WEAR_KO + " ?(?:이?랑|와|과|하고|에도|에|위에|안에|밑에|아래)(?: ?(?:위에|안에|밑에|아래))? ?(?:(?:잘|같이|함께|도|편하게|가볍게|살짝|두루|모두) ?)*(?=어울|매치|코디|받쳐|입|걸치|걸쳐|신|레이어|겹쳐|맞춰)"));

    private AiNote() {}

    /** 답 전체의 말. 문장이 상품의 이름을 대면 그 상품의 글만 근거로 본다 @param evidence 이번에 조회한 결과 */
    public static String kept(String text, Collection<Outcome> evidence) { return kept(text, evidence, null); }

    /** 상품 하나의 까닭. 그 상품의 이름, 설명, 소재만 근거로 본다: 옆 상품의 울을 이 상품의 울이라고 하지 않는다 @param styleNo null이면 조회한 상품 모두 */
    public static String kept(String text, Collection<Outcome> evidence, String styleNo) {
        if (text == null || text.isBlank()) return "";
        List<Goods> goods = goods(evidence, styleNo);
        List<String> out = new ArrayList<>();
        for (String s : SENTENCE.split(HIDDEN.matcher(text).replaceAll(""))) if (!s.isBlank() && fine(s.strip(), goods)) out.add(s.strip());
        return String.join(" ", out);
    }

    private static boolean fine(String sentence, List<Goods> all) {
        String s = Normalizer.normalize(sentence, Normalizer.Form.NFKC).replaceAll("[’‘`´]", "'").replaceAll("[\\u2010-\\u2015]", "-");
        String low = s.toLowerCase(Locale.ROOT);
        List<Goods> named = all.stream().filter(g -> !g.name.isBlank() && low.contains(g.name.toLowerCase(Locale.ROOT))).toList();
        String rest = s;
        for (Goods g : named) rest = rest.replaceAll("(?i)" + Pattern.quote(g.name), " ");   // 상품의 이름은 AI의 말이 아니다
        String said = rest;
        if (NEVER.stream().anyMatch(p -> p.matcher(said).find()) || VoiceClaims.claims(said.replace('?', '.'))) return false;
        List<Goods> about = named.isEmpty() ? all : named;
        boolean lining = Pattern.compile("(?i)\\blin(?:ing|ed)\\b|안감").matcher(said).find();
        // 이름을 대지 않은 문장은 보인 상품 모두를 말하는 것으로 들린다: 하나라도 아니면 뺀다. 이름을 여럿 대면 그 가운데 어느 것인지 가를 수 없어 하나만 맞으면 남긴다
        java.util.function.Predicate<java.util.function.Predicate<String>> holds = t -> !about.isEmpty() && (named.size() > 1 ? about.stream().anyMatch(g -> t.test(g.text(lining))) : about.stream().allMatch(g -> t.test(g.text(lining))));
        for (Trait t : TRAITS) if (t.said.matcher(said).find() && !holds.test(x -> t.known.matcher(x).find())) return false;
        for (Trait t : CLOTHS) if (t.said.matcher(said).find() && !holds.test(x -> t.known.matcher(x).find())) return false;
        if (!Materials.supported(said, "") && !holds.test(x -> Materials.supported(said, x))) return false;
        // 색과 종류: 함께 입을 것을 말한 자리는 떼고 본다. "네이비를 찾으세요?"처럼 상품을 가리키지 않는 물음은 사실을 말한 것이 아니다
        String own = said;
        for (Pattern p : OTHERS) own = p.matcher(own).replaceAll(" ");
        String its = own;
        boolean asks = s.endsWith("?") && named.isEmpty() && !Pattern.compile("(?i)\\b(?:this|these|that|it|they)\\b|(?<![가-힣])(?:이|그|저)(?:것|거|건| )|상품").matcher(said).find();
        if (!asks) {
            for (Trait t : COLORS) if (t.said.matcher(its).find() && !any(about, named.size() > 1, g -> t.known.matcher(g.colors).find())) return false;
            for (Trait t : KINDS) if (t.said.matcher(its).find() && !any(about, named.size() > 1, g -> t.known.matcher(g.kind).find())) return false;
        }
        return !Promises.claim(said) || holds.test(Promises::claim);
    }

    /** 이름을 여럿 댔으면 그 가운데 하나, 아니면 모두 */
    private static boolean any(List<Goods> about, boolean one, java.util.function.Predicate<Goods> p) { return !about.isEmpty() && (one ? about.stream().anyMatch(p) : about.stream().allMatch(p)); }

    /** @param outer 이름, 설명, 겉감의 소재 @param inner 안감까지 @param colors 이름과 색 @param kind 이름과 분류. 분류를 받지 못했으면 이름뿐이다 */
    private record Goods(String name, String outer, String inner, String colors, String kind) {
        String text(boolean lining) { return lining ? inner : outer; }
    }

    /** 근거로 보는 칸은 이름, 설명, 소재뿐이다. 도구가 적은 조건과 표시(note)는 상품의 사실이 아니다 */
    private static List<Goods> goods(Collection<Outcome> evidence, String styleNo) {
        java.util.LinkedHashMap<String, List<String>> by = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> names = new java.util.HashMap<>(), colors = new java.util.HashMap<>(), kinds = new java.util.HashMap<>();
        for (Outcome o : evidence) {
            if (!o.ok()) continue;
            for (Map<String, Object> r : o.rows()) {
                String no = Objects.toString(r.get("styleNo"), "");
                if (no.isEmpty() || styleNo != null && !styleNo.equals(no)) continue;
                names.merge(no, Objects.toString(r.get("styleNm"), ""), (a, b) -> a.isBlank() ? b : a);
                for (String k : List.of("styleNm", "colors", "color")) if (r.get(k) != null) colors.merge(no, shades(r.get(k)), (a, b) -> a + " ; " + b);
                for (String k : List.of("styleNm", "category")) if (r.get(k) != null) kinds.merge(no, r.get(k).toString(), (a, b) -> a + " ; " + b);
                List<String> l = by.computeIfAbsent(no, k -> new ArrayList<>());
                for (String k : List.of("styleNm", "summary", "materials")) if (r.get(k) != null) l.add(r.get(k).toString());
            }
        }
        return by.entrySet().stream().map(e -> {
            String all = String.join(" ; ", e.getValue());
            return new Goods(names.get(e.getKey()), all.replaceAll("(?i)\\blining[^:;]*:[^;]*|안감[^:;]*:[^;]*", " "), all, colors.getOrDefault(e.getKey(), ""), kinds.getOrDefault(e.getKey(), ""));
        }).toList();
    }

    /** 색의 이름만. 상품 정보의 색에는 사이즈와 재고도 붙어 있다 */
    private static String shades(Object v) {
        if (v instanceof Collection<?> c) return String.join(" ; ", c.stream().map(x -> x instanceof Map<?, ?> m ? Objects.toString(m.get("color"), "") : Objects.toString(x, "")).toList());
        return v.toString();
    }
}
