package com.shop.ai.size;

import com.shop.ai.engine.AiBodyText;
import com.shop.product.service.SizeCheckService;
import com.shop.product.service.SizeCheckService.MeasuredOn;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;






public final class SizeWords {

    /** SEND는 아는 옷 낱말로만 된 글이다. COMPARE는 셈할 것을 모두 읽었고, MEASURE는 무엇을 쟀는지 모자라며, BODY는 수 없이 몸을 말했고, UNSURE는 옷 이야기라고 확신하지 못해 보내지 않는다 */
    public enum Kind { SEND, COMPARE, MEASURE, BODY, UNSURE }

    public record Read(Kind kind, List<SizeCheckService.Request> asks) {
        @Override public String toString() { return "SizeWords." + kind; }   // 치수가 로그에 남지 않게
    }

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final String ADJ = "(?:short|shorter|long|longer|slim|thin|thinner|thick|thicker|wide|wider|narrow|heavy|heavier|light|lighter|small|smaller|large|larger|big|bigger|flat)";
    private static final String PLACE = "(?:shoulders?|waist|chest|hips?|thighs?|legs?|knees?|ankles?|elbows?|arms?|neck|back)";
    private static final String KOREAN_ADJ = "(?:크|큰|커|클|작|길|긴|짧|넓|좁|두꺼|두껍|두툼|얇|높|낮|나온|나와|나오|둥글|둥근)";
    /** 숫자는 어느 글자의 것이든. 낱말로 쓴 수도 */
    private static final Pattern NUMBER = Pattern.compile("[\\p{N}一二三四五六七八九十百]|\\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|dozen|half|inch(?:es)?|cms?|centimet\\w*|foot|feet|kgs?|kilos?\\w*|pounds?|lbs?|stone)\\b"
            + "|[일이삼사오육칠팔구]?백 ?[일이삼사오육칠팔구십]|[일이삼사오육칠팔구]십|(?<![가-힣])십[일이삼사오육칠팔구]|(?<![가-힣])(?:하나(?!요)|둘|셋|넷|두|세|네|다섯|여섯|일곱|여덟|아홉|열)(?= ?(?:겹|벌|장|개|번|뼘|살|단|치수|사이즈|달|[은는이가을를도요]?(?![가-힣])))|스물|서른|마흔|쉰|예순|일흔|여든|아흔|센티|센치|인치|킬로|키로|미터", CI);
    /** 몸, 건강, 나이를 말하는 낱말. 옷의 허리나 어깨를 묻는 것은 옷 이야기지만 "my waist"는 몸이다 */
    private static final Pattern BODY = Pattern.compile("\\b(?:my|his|her|their|our|own|son['’]?s|daughter['’]?s|wife['’]?s|husband['’]?s|mom['’]?s|dad['’]?s|friend['’]?s) (?:\\w+ ){0,2}(?:body|figure|build|frame|shape|chest|bust|breasts?|waist|hips?|butt|thighs?|legs?|calves|calf|arms?|shoulders?|neck|torso|belly|stomach|tummy|back|feet|foot|height|weight|size|measurements?)\\b"
            + "|\\b(?:body|figure|physique|bmi|weigh\\w*|height|tall(?:er)?|petite|plus[- ]?size\\w*|curvy|curves|skinny|slender|chubby|overweight|obese|fat|muscular|stocky|bulky build|busty|flat[- ]chested|broad[- ]?shoulder\\w*|pregnan\\w*|maternity|postpartum|nursing|breastfeed\\w*|disab\\w*|wheelchair|surgery|scoliosis|implants?|mastectomy|eczema|allerg\\w*|diet\\w*|gained|lost weight|pear[- ]shaped?|apple[- ]shaped?|hourglass|years? old|teen\\w*|elderly|kid|child\\w*|toddler)\\b"
            // "I'm short", "she is wide in the hips": 옷에 쓰는 낱말도 사람에게 쓰면 몸이다. "I wear M"은 그 사람의 사이즈다
            + "|\\b(?:i['’]?m|i am|i['’]?ve always been|he['’]?s|he is|she['’]?s|she is|we['’]?re|people who are|someone) (?:[\\w'-]+ ){0,3}(?:short|shorter|long|slim|thin|thinner|thick|thicker|wide|wider|narrow|heavy|heavier|light|lighter|small|smaller|large|larger|medium|big|bigger|regular|soft|flat)\\b"
            + "|(?<!should |can |could |do |would )\\b(?:i|he|she|we)(?:['’]?m| am|['’]s| is| wear| wears| take| need| usually)? (?:[\\w'-]+ ){0,3}(?-i:XXS|XS|S|M|L|XL|XXL|XXXL)\\b"
            // 사람 없이 돌려 말한 몸: "wide shoulders, ok?", "shoulders are wide", "it's tight on me", "작은 편인데", "커서"
            + "|\\b" + ADJ + " " + PLACE + "\\b|(?:^|[,.;!?] ?|\\b(?:with|have|has|having|got) )" + PLACE + "\\b|(?:^|[.;!?] ?)(?:quite |very |too |so |bit |a bit |really )?" + ADJ + "\\b"
            + "|(?<!tell |show |give |let |help |to )\\bme\\b|\\b(?:i|we) (?:look|feel|seem|get|run|measure) (?:[\\w'-]+ ){0,3}" + ADJ + "\\b|\\b(?:mine|myself)\\b"
            // 자기를 말하는 문장은 옷을 찾는 말로 시작할 때만 지나간다: "I run hot", "I'm between sizes", "small below"
            + "|\\bi(?:['’]?m| am) (?!looking|going|planning|thinking|wondering|asking|trying|buying|choosing|not sure|unsure)|\\bi(?:['’]ve| have| run| get| tend| carry| always| usually| never)\\b|\\b" + ADJ + " (?:up top|on top|below|down below|at the (?:top|bottom)|in the middle)\\b"
            + "|(?<!should |do |can |could )\\b(?:i|we)\\b[^.!?]*\\b" + PLACE + "\\b|\\b" + PLACE + "\\b[^.!?]*\\b(?:i|we)\\b"
            + "|편(?:이라|인데|이고|이어|이거|입니다|이다|이(?:에요|야)(?! ?[?]))|(?:커|크|큰|작아|작은|작고|길어|길|긴|짧아|짧은|짧고|넓어|넓은|넓고|좁아|좁은|좁고)(?:서|데|데요|니까|고|다보니)(?![가-힣]*[?])"
            + "|(?<![가-힣])(?:저|나|제|내)(?:는|도|가)? (?:[^.!?]* )?(?-i:XXS|XS|S|M|L|XL|XXL|XXXL)(?![A-Za-z])|(?-i:XXS|XS|S|M|L|XL|XXL|XXXL)(?:을|를|사이즈|사이즈를)? ?입(?:어요|는데|습니다|고 있|어 왔|거든|으니)"
            + "|\\b(?:everything|nothing|anything|all|most things) (?:is|are|feels|fits|looks|gets)\\b"
            // 어디가 크다고만 하고 옷을 말하지 않은 것: "앞이 많이 나오면", "if wide in front"
            + "|(?<![가-힣])(?:위|아래|앞|뒤|옆|위쪽|아래쪽|앞쪽|뒤쪽|옆쪽|윗부분|아랫부분)(?:이|가|은|는|도)? ?(?:많이 |좀 |더 |꽤 |조금 |너무 )?(?:크|큰|커|클|작|넓|좁|두꺼|두껍|두툼|나온|나와|나오|둥글|둥근)|(?:크|작으|넓으|길|짧으|좁으|두꺼우|두툼하|나오)면(?! 어떻)"
            // 옷의 부위인 척 조건이나 까닭으로 몸을 말한 것: "if the chest is big", "since the waist is wide", "good on big", "covers the waist"
            + "|\\b(?:if|when|since|because|as|with|for|over|while|although|though|given|and|but) [^.!?]*\\b" + PLACE + "\\b(?! pockets?)|\\b(?:cover|covers|hide|hides|reach|reaches|touch|touches|suit|suits|flatter|flatters) [^.!?]*\\b" + PLACE + "\\b(?! pockets?)"
            + "|\\b(?:for|on|over|suit|suits|with) (?:the |a |an |very |really |quite )*" + ADJ + "\\b(?! (?:coats?|jackets?|knits?|sweaters?|layers?|boots|shoes|walks?|flights?|days?|rain|snow|trips?|sleeves?|skirts?|trousers|pants|jeans|wear))"
            + "|(?:^|[,;.?!] ?)(?:so |and |but )?the " + PLACE + " (?:is|are|was|feels?)\\b|\\blooks?\\b[^.!?]*\\b" + PLACE + "\\b|\\b" + PLACE + "\\b[^.!?]*\\blooks?\\b"
            + "|" + KOREAN_ADJ + "[가-힣]* (?:허리|어깨|가슴|엉덩이|허벅지|다리|팔|목|배|발|몸|(?:앞|위|뒤|옆|아래)에)|가릴|가려|가리|(?:크게|작게|넓게|짧게|길게|커|작아|넓어|짧아|길어) ?보(?:이|일|여)"
            + "|\\bif (?:[\\w'-]+ )?" + ADJ + "\\b|\\b(?:in|up) front\\b"
            + "|(?:안|못) (?:잠기|잠겨|맞|들어가)(?:는데|서|아서|던데)|끼는데|껴서|끼어서|조여서|조이는데|살집|비만|상체|하체|체구|풍채|근육|왜소|뼈대|체형|체격|몸매|몸무게|체중|신장|덩치|뚱뚱|통통|날씬|마른|말랐|말라|말랑한 배|배가 (?:나|많)|뱃살|살이|살찐|살쪄|다이어트|임신|임산부|출산|수유|장애|휠체어|수술|아토피|알레르기|가슴이|가슴둘레|허벅지가|종아리가|엉덩이가|어깨가|팔이|다리가|허리가|허리는|허리도|목이|키가|키는|키도|키 ?(?:큰|작은)|작은 키|큰 키|(?<![가-힣])(?:제|내|저의|나의) ?(?:몸|키|가슴|허리|어깨|엉덩이|허벅지|팔|다리|목|발|사이즈|치수)|평소 ?사이즈|usual size|normal size", CI);
    /** 모델에 보내도 되는 영어 낱말. 여기에 없는 낱말이 하나라도 있으면 보내지 않는다. 몸, 사람, 병, 나이를 말하는 낱말을 넣지 않는다 */
    private static final Set<String> KNOWN = Set.copyOf(Arrays.asList(("i i'm i've i'd i'll me my we us our it its this that these those the a an is are was were be been am do does did can could will would should may might must have has had having what which when where why how who if or and but so "
            + "then than as at by for from in into of off on onto over to up down out under below above with without about too very really quite bit little more less most much many any some no not don't doesn't isn't aren't won't can't just "
            + "only also still even here there today like want wants need needs wear wearing worn put layer layers layering underneath inside outside knit sweater shirt tee top tops coat jacket blazer hoodie trousers pants jeans skirt dress "
            + "shoes boots sneakers scarf hat bag suit socks belt item product piece one ones thing model fit fits fitted fitting loose looser tight tighter tightly slim regular oversized relaxed boxy cropped long longer short shorter wide "
            + "wider narrow length sleeve sleeves cuff collar hem pocket pockets button buttons zip zipper lining lined unlined fabric fabrics material materials wool cotton cashmere linen silk polyester nylon leather denim warm warmer cool "
            + "thick thicker thin thinner heavy light lightweight soft stretch stretchy scratchy itchy see-through sheer wrinkle wrinkles shrink pill wash washing washable dry clean cleaning iron machine hand care size sizes sizing measure "
            + "measured measuring measurement measurements lay laid flat compare compares comparing check chart tell explain show know think mean means look looks feel feels feeling move moving sit sitting drive driving walk walking work office "
            + "commute travel trip winter spring summer fall autumn weekend dinner wedding interview party weather rain snow cold hot indoors outdoors all day every days easily comfortable comfortably comfy enough room same different between "
            + "difference better good okay ok fine please thanks thank you your hi hello something anything everything get buy choose pick stock available color colors black white navy made type kind style casual formal structured drape drapes "
            + "start before after first instead again sure possible own return exchange buying bought carry bend raise lift stretchable roomy roomier boxier falls sits stay stays keep keeps cover covers shows close closes open opens fully plane "
            + "flight train commuting going go pack folded next week well tomorrow tonight month long-sleeved short-sleeved xxs xs s m l xl xxl xxxl shoulder shoulders waist waistband waistline chest hip hips thigh thighs leg legs neck neckline "
            + "back front side sides seam seams strap straps vent slit hood drawstring drawstrings elastic elasticated elasticised band pad pads padded padding snap snaps closure hook velcro lapel lapels rise inseam opening ankle ankles knee knees elbow elbows arms itch raw finished bag shrinking shrinks sag sags bunch rub rubs chafe leave leaves remove removes removable detachable come comes "
            + "coming run runs true big bigger large larger small smaller medium extra number labels label tag tags order ordering returns refund worth works working suitable good-looking appropriate smart dressy everyday special occasion "
            + "occasions breathable breathe breathes insulated insulating insulation windproof waterproof water-resistant water rainproof wet damp humid breezy chilly freezing mild temperature temperatures degrees season seasons seasonal "
            + "transitional fleece velvet corduroy tweed viscose rayon acrylic mohair alpaca merino feather feathers fur faux suede canvas jersey satin lace mesh blend blended percent pure recycled natural synthetic quality texture textured "
            + "smooth rough bulky stiff rigid sturdy durable delicate crisp fluffy fuzzy cozy cosy snug airy fade fades faded bleed bleeds stain stains crease creases creased steam steamer steaming tumble dryer detergent hang hanging hanger "
            + "store storing storage lint static odor smell shed sheds shedding loosen loosens lose loses hold holds holding form maintain maintains last lasts lasting time times wears often year-round hoody cardigan cardigans vest vests "
            + "turtleneck blouse bra shorts leggings tights heels loafers sandals outerwear innerwear undershirt thermal thermals gloves what's it's that's how's where's there's here's let's rainy snowy sunny windy cloudy against skin shape shapes chunky fine-knit few couple several floor noisy squeaky slippery slip slips slide slides easy easier difficult hard pull pulls lined-up drop dropped raglan set-in batwing puff puffed pleat pleats pleated darts vented double-breasted single-breasted breasted notched stand-up mandarin funnel ribbed cable gauge weave woven knitted brushed lined-through overlay underlayer undershirts "
            + "suited complement complements pair pairs pairing goes match matches matching combine style-wise trend trendy timeless classic modern elegant sporty feminine masculine neutral versatile swap wondering looking planning thinking asking trying choosing unsure tend considering prefer preference ideal finish finishes care-label instructions cycle gentle bleach softener spin low-heat line wring soak spot stain-resistant odour perfume moth moths cedar box dust-bag cover-up able cuffs collars hems fabric's sun sunlight dig digs phone keys wallet horn metal plastic wooden shell brass gold silver logo logos print prints printed embroidery embroidered embossed stitching stitched sewn thread threads loosely firm firmly secure securely sticky stick sticks catch catches snag snags scratch scratches melt burn iron-on temperature-controlled circle square neckline's shoulder-line armhole armholes underarm underarms knee-length floor-length ankle-length hip-length waist-length mid-length full full-length mini midi maxi "
            + "similar opposite true-to-size beneath beyond top's underneath-layer inner outer both-ways reversible inside-pocket removable-lining foldable packable crushproof lightweight-ish weigh-down water-repellent treatment coated coating glossy matte shiny shine dull bright vivid colour colours coloured shade shade-wise tone tones undertone match-up bright-coloured "
            + "autumn-winter year round early late mid indoor outdoor bus car subway cinema theatre theater concert festival beach-day ceremony graduation funeral ski skiing camping golf tennis "
            + "need needed require required requires necessary avoid careful carefully properly correctly right wrong problem problems issue issues happen happens cause causes prevent reduce increase improve affect affects change changes changed stop stops allow allows contain contains include includes included consist consists depend depends vary varies lie lies "
            + "high-waisted low-rise mid-rise high-rise drop-shoulder oversize baggy skinny-cut bootcut wide-leg a-line shift wrap wrapped belted buttoned zipped pullover jumper jumpers trench trenchcoat parka puffer bomber anorak peacoat overcoat duffle poncho cape kimono polo tank camisole slip-dress jumpsuit romper overalls culottes joggers chinos cargo denim-like corduroys suits tuxedo tie-front bow ruffle ruffles fringe tassel studs beads sequins stored normal way version versions best wear-over open worn-open t-shirt t-shirts polo-neck take takes took using use used regular-length unisex garment garments clothes clothing outfit outfits actually usually-worn generally normally typically "
            + "basically roughly around exactly mainly mostly almost nearly else other another part parts area areas section detail details information info description picture photo photos image pictured shown listed list page question "
            + "questions answer advice help helps recommend suggestion suggest tips tip end ends hit hits touch touches reach reaches low high higher lower top-stitching dressier bottom hems wear-in looks-like hugs hug cling "
            + "clings clingy flowy flare flared tapered straight cinched adjustable adjust adjusts adjusted tie ties roll rolled fold folds tuck tucked sleeve-length length-wise lengths widths width depth deep v-neck crew crewneck round "
            + "collared collarless hotel airport beach city home meeting meetings church date night evening morning outing hiking hike cycling bike biking running jogging gym yoga dancing standing stand kneel squat grey gray brown beige cream "
            + "ivory camel blue red green pink dark pale color-block pattern patterned plain solid striped stripes checked plaid real genuine animal vegan mulesing-free sustainable origin country place made-in brand hey sorry yes maybe perhaps "
            + "whether while during both either neither each such already yet soon later once-worn since until through across along near inside-out").split(" ")));
    private static final String JOSA = "(?:은|는|이|가|을|를|의|도|만|에|에서|로|으로|와|과|랑|이랑|하고|까지|부터|보다|처럼|이나|나|요|이요|인가요|이에요|예요|인데|일까요|인지|에는|에도|에서는|에서도|으로도|로도|에선|이면|면|같은|용|용으로)?";
    /** 우리말은 어절마다 아는 옷 말로 시작하고 토씨나 씨끝으로 끝나야 한다 */
    private static final Pattern KOREAN = Pattern.compile("(?:옷|코트|자켓|재킷|블레이저|니트|스웨터|가디건|카디건|셔츠|블라우스|티|티셔츠|맨투맨|반팔|긴팔|반바지|긴바지|후드|후드티|후디|바지|팬츠|청바지|데님|치마|스커트|원피스|드레스|패딩|신발|구두|부츠|운동화|양말|벨트|가방|모자|스카프|목도리|장갑|이너|아우터|상의|하의|내의|내복|히트텍|제품|상품|이거|그거|이것|그것|소재|원단|재질|옷감|통|안감|겉감|울|면|캐시미어|린넨|리넨|실크|가죽|폴리|폴리에스터|나일론|모직|기모"
            + "|소매|소매통|소매단|소맷단|기장|총장|밑단|끝단|밑위|허리밴드|허리단|밴딩|고무줄|지퍼|단추|버튼|주머니|포켓|칼라|카라|깃|넥라인|트임|어깨선|어깨패드|패드|심지|끈|후크|핏|실루엣|라인|여유|여유감|신축성|두께|두께감|무게|몸판|물세탁|가능|불가|벨트고리|고리|자수|로고|프린트|무늬|패턴|체크|스트라이프|광택감|탄력|탄성|염색|워싱|무게감|기온|온도|영하|구성|함량|혼방|혼용률|색|색상|컬러|사이즈|사이즈표|실측|실측표|실측값|표|단위|차이|모델|세탁|세탁기|드라이|드라이클리닝|다림질|다리미|스팀|손빨래|물빨래|빨래|건조기|보풀|구김|주름|비침|보온|보온성|통풍|통기성|방수|방풍|정전기|냄새|털|털빠짐|물빠짐|이염|촉감|착용감|느낌|재봉|마감|품질"
            + "|계절|사계절|봄|여름|가을|겨울|한겨울|한여름|초겨울|간절기|환절기|날씨|비|눈|바람|추위|더위|실내|실외|회사|출근|출근용|사무실|결혼식|하객룩|여행|비행기|운전|산책|데일리|캐주얼|정장|오버핏|정핏|슬림핏|레귤러핏|세미오버핏|교환|반품|환불|재고|품절|배송|스타일|코디|레이어드|겉|안|안쪽|바깥쪽|밖|속|위|아래|앞|뒤|옆|끝|중|중간|날|낮|밤|아침|저녁|부분|부위|어디|언제|뭐|무엇|얼마나|정도|때|것|거|건|게|수|방법|관리|보관|설명|정보|질문|추천|집|평면|바닥|줄자|원산지|제조국|편)" + JOSA
            + "|(?:허리|어깨|가슴|엉덩이|허벅지)(?= (?:부분에|단면은|밴딩|둘레는 어|너비는 어|길이는 어|실측))|허리에|허리(?= (?:조절|벨트|끈))|무릎까지|발목까지|몸에(?= (?:붙|달라붙|딱))|(?:xxs|xs|s|m|l|xl|xxl|xxxl)" + JOSA + "|(?:단면|길이|너비|둘레)" + JOSA + "|어디서부터|어디부터|이|그|이건|그건|이게|그게|뭘|무슨|어떤|어느|좀|조금|많이|너무|아주|매우|더|덜|제일|가장|잘|못|안|그냥|혹시|그리고|그럼|그러면|그런데|근데|또|다시|같이|함께|보통|금방|빨리|천천히|따로|혼자|살짝|훨씬|거의|완전|완전히|진짜|정말|실제|실제로|평상시에|요즘|약간|꼭|먼저|바로|자주|계속|오래|쉽게|아니면|아니라|왜|비오는|눈오는|덜|꽤|제법|얼마|몇|네|넵|안녕하세요|감사합니다|고맙습니다|제가|저는|제게|나는|내가|저도|나도"
            + "|(?:입|신|껴입|겹쳐|겹치|받쳐|걸치|걸쳐|벗|잠그|잠가|잠기|여며|열|닫|들어가|들어갈|들어간|넣|출근|조절|세탁|드라이|다림질|교환|반품|환불|운전|레이어드|코디|관리|보관|여행|배송|가|않|까슬까슬|줄어드|답답|캐주얼하|어두|밝|환하|보면|보니|없이|세워|세우|펴|가능|불가능|예쁘|예쁠|예뻐|예쁜|이쁘|이뻐|멋|깊|얕|붙|달라붙|와요|옵니|높|낮|두르|둘둘|걸|박음|뜨|들뜨|벌어|벌려|갈라|찢|해지|해져|닳|색빠|지워|묻|튀|티나|드러|단단|쫀쫀|폭신|푹신|매끈|매끄|보드라|보들|찰랑|하늘하늘|톡톡|빳빳|흐물|처지|처져|무난|세련|깔끔|심플|고급|자연스|여리|차려|꾸미|돌려|돌리|돌릴|오는|올|와도|충분|미끄러|미끄럽|반짝|광택|드롭|나가|챙겨|건조|널|넣|두꺼|두껍|두툼|얇|도톰|따뜻|따듯|포근|덥|더울|더워|춥|추울|추워|시원|가볍|가벼|무겁|무거|부드러|부드럽|까슬|까끌|거칠|따가|따갑|뻣뻣|탄탄|튼튼|편하|편한|편할|편해|불편|넉넉|헐렁|낙낙|루즈|타이트|딱|맞|끼|조이|조여|쪼이|크|큰|커|클|작|길|긴|짧|넓|좁|늘어|줄어|줄|구겨|비치|비쳐|비칠|변형|빨|말리|말려|다려|재|잴|비교|알려|말해|설명|궁금|알|싶|되|돼|될|된|있|없|해|하|할|한|괜찮|좋|나쁘|어울|어때|어떻|어떨|다르|다른|달라|다를|같|비슷|나오|나와|나올|떨어지|떨어져|흘러|잡히|잡혀|달려|달린|보이|보여|보일|덮|움직|앉|걷|구부|숙이|빠지|빠져|생기|생겨|유지|오르|올라|내려|접|묶|조절|바꾸|바꿀|바꿔|고르|골라|추천|나|싸|따라|통하|스며|상하|뜯|풀|쓰|써|두|둘러)"
            + "[어아은는을를고기나니네던지면서야도요까게든거건걸수있없될되돼된데인죠져려라래랑로만큼때해하할한함었았였겠습니다입가세셔실주줘볼봐보싶운웠워울갈간져졌진질짐치혀올온와내낼린릴리여주신음임죠므로엔선으]{0,9}");
    /** 묻는 말이어야 한다. 옷을 가리키지 않는 토막("round in front, ok?", "좀 커요")은 누구 이야기인지 알 수 없다 */
    private static final Pattern ASKS = Pattern.compile("(?:(?:hi|hello|hey|and|but|also|so|or|ok|okay|please|thanks|thank you|sorry|then|if|for|in|on|with|after|when) )*(?:is|isn't|are|aren't|was|were|does|doesn't|do|don't|did|can|can't|could|will|won't|would|should|may|might|has|have|how|how's|what|what's|which|when|when's|where|where's|why|who|tell|explain|show|compare|describe|help|recommend|suggest|the|this|that|it|it's|these|those|a|an|i|i'm|i'd|we|any|hi|hello|hey|thanks|thank|please|ok|okay)\\b.*"
            + "|.*[가-힣].*(?:[?]|나요|까요|가요|주세요|줘요?|지요|죠|어때요|예요|인지|하세요|합니다)[ ~.!]*", Pattern.CASE_INSENSITIVE);
    /** 무엇을 묻는가. 아는 낱말로만 되어도 자기를 묻는 글이면 몸 이야기다. 그래서 문장마다 옷을 가리켜야 하고, "I"가 있으면 옷에 하는 일을 물어야 한다 */
    private static final Pattern ABOUT = Pattern.compile("\\b(?:it|its|it's|this|that|that's|these|those|there|there's|the|any|sizes?|sizing|fit|fits|fabrics?|materials?|sleeves?|pockets?|lining|buttons?|zip|zipper|collar|hem|coats?|jackets?|knit|sweaters?|shirts?|trousers|pants|jeans|skirts?|dress|shoes|boots|bag|model|wash|washing|care|xxs|xs|s|m|l|xl|xxl|xxxl|parts?|dryer|iron|steamer|seams?|cuffs?|belt|hood|colou?rs?|patterns?|layers?|layering)\\b|^ *(?:hi|hello|hey|thanks|thank you)[ ,.!]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SELF = Pattern.compile("\\b(?:i|we|i'm|i'd|i'll|i've|my|our|us)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOES = Pattern.compile("\\b(?:can|could|should|may|will|would|must|do|how|where|when|if)(?: (?:it|this|be able|also|still|really))? (?:i|we)(?: (?:be able to|need to|have to|still|also|safely|easily|just|ever|not))? (?:wear|wash|machine wash|hand wash|dry|tumble dry|dry clean|iron|steam|clean|care|store|fold|hang|layer|put|measure|choose|pick|size|order|buy|return|exchange|button|zip|roll|tuck|bend|raise|lift|sit|drive|walk|move|combine|match|pair|style|dress|compare|check|use|keep|want|prefer|remove|adjust|tie|pack|protect|avoid)\\b"
            + "|\\bi'?m (?:looking|going|planning|thinking|wondering|asking|trying|buying|choosing|not sure|unsure) |\\bi(?:'d| would) (?:like|love|prefer|wear|want) |\\bi (?:want|like|prefer|need) (?:to|it|this|a|the) ", Pattern.CASE_INSENSITIVE);
    private static final Pattern KOREAN_DOES = Pattern.compile("입|신어|신을|신으|신고|걸치|세탁|빨|고르|골라|교환|반품|재면|재야|재나|관리|보관");
    private static final Pattern KOREAN_MINE = Pattern.compile("(?<![가-힣])(?:저|나|제|내|우리)(?:는|은|가|이|를|을|도|게|에게|한테|랑|하고|처럼|보다|만|같이)?(?![가-힣])");

    private static final Pattern KOREAN_ABOUT = Pattern.compile("이거|그거|이것|그것|이건|그건|이게|그게|옷|코트|자켓|재킷|블레이저|니트|스웨터|디건|셔츠|블라우스|티|맨투맨|반팔|긴팔|후드|후디|바지|팬츠|데님|치마|스커트|원피스|드레스|패딩|신발|구두|부츠|운동화|이너|아우터|상의|하의|내의|제품|상품|소재|원단|재질|안감|겉감|울|면|캐시미어|린넨|리넨|실크|가죽|기모|소매|기장|총장|밑단|끝단|밑위|밴딩|허리|어깨|지퍼|단추|버튼|주머니|포켓|칼라|카라|깃|넥라인|트임|벨트|핏|여유|신축성|두께|무게|색|컬러|사이즈|실측|모델|세탁|드라이|다림질|빨래|건조기|보풀|구김|주름|비침|비치|보온|통풍|방수|털|촉감|입|두꺼|두껍|얇|따뜻|더울|시원|까슬|늘어|봄|여름|가을|겨울|교환|반품|재고|품절|코디|어울|보관|차이|바람");

    /** 두 말의 검사를 모두 지난다. 하나를 골라 보면 다른 말로 쓴 자기 이야기가 지나간다 */
    private static boolean about(String one) {
        boolean korean = HANGUL.matcher(one).find();
        if (SELF.matcher(one).find() && !DOES.matcher(one).find()) return false;
        if (KOREAN_MINE.matcher(one).find() && !(KOREAN_DOES.matcher(one).find() && !SHAPED.matcher(one).find())) return false;
        // 우리말에 섞을 수 있는 영어는 사이즈 이름과 옷 낱말뿐이다. 영어 문장에 우리말을 붙인 것은 어느 쪽인지 알 수 없다
        if (korean && Arrays.stream(one.split("[^A-Za-z']+")).filter(w -> !w.isEmpty()).anyMatch(w -> !MIXED.contains(w.toLowerCase(Locale.ROOT)))) return false;
        return (korean ? KOREAN_ABOUT : ABOUT).matcher(one).find();
    }

    private static final Pattern HANGUL = Pattern.compile("[가-힣]");
    private static final Pattern SHAPED = Pattern.compile("(?<![가-힣])" + KOREAN_ADJ);
    private static final Set<String> MIXED = Set.of("xxs", "xs", "s", "m", "l", "xl", "xxl", "xxxl", "size", "fit", "slim", "regular", "oversized", "wool", "cotton", "linen", "silk", "cashmere", "leather", "denim", "knit", "coat", "jacket", "shirt", "jeans");

    /** 글자와 보통 문장 부호만. 그림 글자로 말한 것도 모르는 말이다 */
    private static final Pattern PLAIN = Pattern.compile("[\\p{L}\\s.,!?'’\"“”()/:;&~…-]*");

    /** 부위를 말하는 낱말 → 실측 부위. 몸은 둘레와 발길이만 견줄 수 있고 나머지는 계산이 되묻는다 */
    private static final Map<String, Pattern> PART = new LinkedHashMap<>();
    static {
        part("CHEST_WIDTH", "chest|bust|pit[- ]to[- ]pit|가슴(?:둘레|단면)?");
        part("WAIST_WIDTH", "waist|허리(?:둘레|단면)?");
        part("HIP_WIDTH", "hips?|엉덩이(?:둘레|단면)?|힙");
        part("THIGH_WIDTH", "thighs?|허벅지(?:둘레|단면)?");
        part("SHOULDER_WIDTH", "shoulders?|어깨(?:너비)?");
        part("SLEEVE_LENGTH", "sleeves?|소매(?:길이)?");
        part("TOTAL_LENGTH", "(?:total |overall )?length|총장|기장");
        part("FOOT_LENGTH", "foot length|feet are|foot is|발 ?길이|발이");
    }
    private static void part(String code, String words) { PART.put(code, Pattern.compile("(?<![A-Za-z])(?:" + words + ")(?![A-Za-z])", CI)); }

    private static final Pattern VALUE = Pattern.compile("(?<![0-9.,])([0-9]{1,3}(?:[.][0-9])?)(?![0-9]|[.,][0-9]) ?(cm|센티|센치|inch(?:es)?|in(?![a-z])|\"|”|인치)?", CI);
    private static final Pattern GARMENT = Pattern.compile("laid flat|lay(?:ing)? (?:it |them )?flat|\\bflat\\b|i own|already have|\\bmy (?:\\w+ ){0,3}(?:coat|jacket|blazer|knit|sweater|shirt|tee|t-shirt|hoodie|trousers|pants|jeans|skirt|dress|top)\\b|단면|펴서|펼쳐|가진 옷|가지고 있는|갖고 있는|입던|입는 옷", CI);

    private SizeWords() {}

    public static Read read(String question) {
        String s = plain(question);
        if (NUMBER.matcher(s).find() || AiBodyText.measured(s)) {   // 상품의 사이즈를 부른 수도 같다. 재고는 서버가 답한다
            List<SizeCheckService.Request> asks = asks(s);
            return new Read(asks.isEmpty() ? Kind.MEASURE : Kind.COMPARE, asks);
        }
        if (BODY.matcher(s).find() || AiBodyText.named(s)) return new Read(Kind.BODY, List.of());
        return new Read(garment(s) ? Kind.SEND : Kind.UNSURE, List.of());
    }

    /** 문지기가 옷 이야기라고 확신하지 못한 글(UNSURE) 가운데 사람을 말하는 것. 글은 어차피 나가지 않지만 주제도 고르지 않고 몸 이야기로 답한다 */
    private static final Pattern PERSON = Pattern.compile("\\b(?:persons?|people|someone|somebody|guys?|mom|mum|mother|dad|father|sons?|daughters?|husband|wife|brother|sister|friends?|boyfriend|girlfriend|grand(?:ma|pa|mother|father)|baby|build|belly|tummy|hurts?|pain\\w*|hospital|cast|injur\\w*|post-?op|operation|recover\\w*|older|ages?|hide|always|never|forgiving|flattering|around the middle|(?:bigger|smaller|larger) (?:ok|okay)|hard now)\\b|사람|남편|아내|엄마|아빠|어머니|아버지|아들|딸(?!기)|친구|남친|여친|할머니|할아버지|아이가|아담|(?:많은|있는|드신) 분|아기|동생|언니|오빠|누나|(?<![가-힣])(?:배|몸|나이|키)(?:가|이|는|만| ?부분)|거동|재활|병원|예민|굽어|굽은|(?<![가-힣])(?:항상|늘|언제나) |생활하는데|어려운데|불편한데|불편해요$|껴요$|튼실|살쪘|살쪄|살 ?찐|당뇨|혈압|디스크|질환|환자|아프|아파|아픈|통증|골절|깁스|부었|붓는|부어", CI);
    private static final Pattern MAY = Pattern.compile("\\b(?:can|could|should|may|do|will) (?:i|we) (?!(?:be|look|fit|fall|feel|seem|have|weigh|need|always|usually)\\b)[a-z]+", CI);

    static boolean personal(String question) {
        String s = plain(question).replace('’', '\'');
        for (Matcher one = Pattern.compile("[^.!?\\n]+[.!?]*").matcher(s); one.find(); ) {
            String o = one.group();
            if (SELF.matcher(o).find() && !DOES.matcher(o).find() && !MAY.matcher(o).find() || KOREAN_MINE.matcher(o).find() && !(KOREAN_DOES.matcher(o).find() && !SHAPED.matcher(o).find())) return true;
        }
        return !PLAIN.matcher(s.replaceAll("\\p{N}", "")).matches() || PERSON.matcher(s).find() || !isQuestion(question);
    }

    /** 묻는 글인가 */
    static boolean isQuestion(String question) { return question.contains("?") || ASKS.matcher(plain(question).strip()).matches() || SizeSaid.asks(plain(question).strip()); }

    private static boolean garment(String s) {
        if (!PLAIN.matcher(s).matches()) return false;
        for (Matcher one = Pattern.compile("[^.!?\\n]+[.!?]*").matcher(s.replace('’', '\'')); one.find(); ) if (!one.group().isBlank() && !(ASKS.matcher(one.group().strip()).matches() && about(one.group()))) return false;
        List<String> words = Arrays.stream(s.toLowerCase(Locale.ROOT).replace('’', '\'').split("[^\\p{L}'-]+")).map(w -> w.replaceAll("^['-]+|['-]+$", "")).filter(w -> !w.isEmpty()).toList();
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            boolean known = w.matches("[a-z'-]+") ? KNOWN.contains(w) : (i + 1 < words.size() ? w + " " + words.get(i + 1) : w).matches("(?:" + KOREAN.pattern() + ")(?: .*)?");
            if (!known) return false;
        }
        return !words.isEmpty();
    }

    /** 부위 하나에 수 하나씩 짝이 맞을 때만 셈한다. 수가 남거나 모자라면 짐작하지 않고 칸으로 받는다. 단위를 말하지 않았으면 셈하지 않는다 */
    private static List<SizeCheckService.Request> asks(String s) {
        List<int[]> parts = new ArrayList<>();
        List<String> codes = List.copyOf(PART.keySet());
        for (int i = 0; i < codes.size(); i++) for (Matcher m = PART.get(codes.get(i)).matcher(s); m.find(); ) parts.add(new int[]{m.start(), m.end(), i});
        parts.sort((a, b) -> a[0] - b[0]);
        List<String[]> values = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        for (Matcher m = VALUE.matcher(s); m.find(); ) {
            values.add(new String[]{m.group(1), m.group(2)});
            at.add(m.start());
        }
        String unit = values.stream().map(v -> v[1]).filter(u -> u != null).findFirst().orElse(null);
        if (parts.isEmpty() || parts.size() != values.size() || parts.size() > 3 || unit == null || parts.stream().map(p -> p[2]).distinct().count() != parts.size()) return List.of();
        String on = (GARMENT.matcher(s).find() ? MeasuredOn.GARMENT : MeasuredOn.BODY).name();
        List<SizeCheckService.Request> out = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            if (Math.abs(parts.get(i)[0] - at.get(i)) > 30) return List.of();
            String u = values.get(i)[1] == null ? unit : values.get(i)[1];
            out.add(new SizeCheckService.Request(on, codes.get(parts.get(i)[2]), values.get(i)[0], u.toLowerCase(Locale.ROOT).matches("in.*|\"|”|인치") ? "INCH" : "CM", null));
        }
        return out;
    }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200D\\u2060\\uFEFF\\u00AD]", "").replaceAll("\\s+", " "); }
}
