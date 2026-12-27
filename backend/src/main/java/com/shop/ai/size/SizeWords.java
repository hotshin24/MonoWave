package com.shop.ai.size;

import com.shop.ai.engine.AiBodyText;
import com.shop.product.service.SizeCheckService;
import com.shop.product.service.SizeCheckService.MeasuredOn;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;






public final class SizeWords {

    /** SEND만 모델로 간다. COMPARE는 셈할 것을 모두 읽었고, MEASURE는 무엇을 쟀는지 모자라며, BODY는 수 없이 몸을 말했고, UNSURE는 사람 이야기에 모르는 낱말이 있어 보내지 않는다 */
    public enum Kind { SEND, COMPARE, MEASURE, BODY, UNSURE }

    public record Read(Kind kind, List<SizeCheckService.Request> asks) {
        @Override public String toString() { return "SizeWords." + kind; }   // 치수가 로그에 남지 않게
    }

    private static final int CI = Pattern.CASE_INSENSITIVE;
    /** 숫자는 어느 글자의 것이든. 낱말로 쓴 수도 */
    private static final Pattern NUMBER = Pattern.compile("[\\p{N}一二三四五六七八九十百]|\\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|dozen|half|inch(?:es)?|cms?|centimet\\w*|foot|feet|kgs?|kilos?\\w*|pounds?|lbs?|stone)\\b"
            + "|[일이삼사오육칠팔구]?백 ?[일이삼사오육칠팔구십]|[일이삼사오육칠팔구]십|(?<![가-힣])십[일이삼사오육칠팔구]|스물|서른|마흔|쉰|예순|일흔|여든|아흔|센티|센치|인치|킬로|키로|미터", CI);
    /** 몸, 건강, 나이를 말하는 낱말. 옷의 허리나 어깨를 묻는 것은 옷 이야기지만 "my waist"는 몸이다 */
    private static final Pattern BODY = Pattern.compile("\\b(?:my|his|her|their|our|own|son['’]?s|daughter['’]?s|wife['’]?s|husband['’]?s|mom['’]?s|dad['’]?s|friend['’]?s) (?:\\w+ ){0,2}(?:body|figure|build|frame|shape|chest|bust|breasts?|waist|hips?|butt|thighs?|legs?|calves|calf|arms?|shoulders?|neck|torso|belly|stomach|tummy|back|feet|foot|height|weight|size|measurements?)\\b"
            + "|\\b(?:body|figure|physique|bmi|weigh\\w*|height|tall(?:er)?|petite|plus[- ]?size\\w*|curvy|curves|skinny|slender|chubby|overweight|obese|fat|muscular|stocky|bulky build|busty|flat[- ]chested|broad[- ]?shoulder\\w*|pregnan\\w*|maternity|postpartum|nursing|breastfeed\\w*|disab\\w*|wheelchair|surgery|scoliosis|implants?|mastectomy|eczema|allerg\\w*|diet\\w*|gained|lost weight|pear[- ]shaped?|apple[- ]shaped?|hourglass|years? old|teen\\w*|elderly|kid|child\\w*|toddler)\\b"
            // "I'm short", "she is wide in the hips": 옷에 쓰는 낱말도 사람에게 쓰면 몸이다. "I wear M"은 그 사람의 사이즈다
            + "|\\b(?:i['’]?m|i am|i['’]?ve always been|he['’]?s|he is|she['’]?s|she is|we['’]?re|people who are|someone) (?:[\\w'-]+ ){0,3}(?:short|shorter|long|slim|thin|thinner|thick|thicker|wide|wider|narrow|heavy|heavier|light|lighter|small|smaller|large|larger|medium|big|bigger|regular|soft|flat)\\b"
            + "|\\b(?:i|he|she|we)(?:['’]?m| am|['’]s| is| wear| wears| take| need| usually)? (?:[\\w'-]+ ){0,3}(?-i:XXS|XS|S|M|L|XL|XXL|XXXL)\\b"
            + "|살집|비만|상체|하체|체구|풍채|근육|왜소|뼈대|체형|체격|몸매|몸무게|체중|신장|덩치|뚱뚱|통통|날씬|마른|말랐|말라|말랑한 배|배가 (?:나|많)|뱃살|살이|살찐|살쪄|다이어트|임신|임산부|출산|수유|장애|휠체어|수술|아토피|알레르기|가슴이|가슴둘레|허벅지가|종아리가|엉덩이가|어깨가|팔이|다리가|허리가|목이|키가|키는|키도|키 ?(?:큰|작은)|작은 키|큰 키|(?<![가-힣])(?:제|내|저의|나의) ?(?:몸|키|가슴|허리|어깨|엉덩이|허벅지|팔|다리|목|발|사이즈|치수)|평소 ?사이즈|usual size|normal size", CI);
    /** 사람을 가리키는 말. 이 말이 든 문장은 아래의 아는 낱말로만 되어 있어야 보낸다 */
    private static final Pattern PERSON = Pattern.compile("\\b(?:i|i['’]?m|i['’]?ve|i['’]?d|i['’]?ll|me|my|mine|myself|he|she|him|her|his|hers|we|us|our|they|them|their|someone|somebody|people|person|guy|guys|girl|girls|man|men|woman|women|wife|husband|son|daughter|mom|mother|dad|father|friend|boyfriend|girlfriend|sister|brother)\\b"
            + "|(?<![가-힣])(?:저|나|제|내|우리|아내|남편|아들|딸|엄마|아빠|어머니|아버지|친구|여자친구|남자친구|언니|오빠|누나|형|동생|아이|애기)(?:는|은|가|이|를|을|한테|에게|의|도|랑|하고|께)?(?![가-힣])", CI);
    private static final Set<String> KNOWN = Set.copyOf(Arrays.asList(("i i'm i've i'd i'll me my mine myself we us our they them their it its this that these those the a an is are was were be been am do does did can could will would should may might must have has had having what which when where why how who if or and but so then than as at by for from in into of off on onto over to up down out under below above with without "
            + "about too very really quite bit little more less most much many any some no not don't doesn't isn't aren't won't can't just only also still even here there now today like want wants need needs wear wearing worn put layer layers layering underneath inside outside knit sweater shirt tee top tops coat jacket blazer hoodie trousers pants jeans skirt dress shoes boots sneakers scarf hat bag suit socks belt "
            + "this item product piece one ones thing model fit fits fitted fitting loose looser tight tighter tightly slim regular oversized relaxed boxy cropped long longer short shorter wide wider narrow length sleeve sleeves cuff collar hem pocket pockets button buttons zip zipper lining lined unlined fabric fabrics material materials wool cotton cashmere linen silk polyester nylon leather denim "
            + "warm warmer cool thick thicker thin thinner heavy light lightweight soft stretch stretchy scratchy itchy see-through sheer wrinkle wrinkles shrink pill wash washing washable dry clean cleaning iron machine hand care size sizes sizing measure measured measuring measurement measurements lay laid flat compare compares comparing check chart tell explain show know think mean means look looks feel feels feeling move moving sit sitting "
            + "drive driving walk walking work office commute travel trip winter spring summer fall autumn weekend dinner wedding interview party weather rain snow cold hot indoors outdoors all day every days easily comfortable comfortably comfy enough room same different between difference better good okay ok fine please thanks thank you your hi hello something anything everything get buy choose pick stock available color colors black white navy "
            + "made type kind style casual formal structured drape drapes start before after first instead again sure possible own return exchange buying bought carry bend raise lift stretchable roomy roomier boxier fall falls sit sits stay stays keep keeps cover covers show shows close closes open opens button zip up fully plane flight train commuting going go pack folded next week well too much tomorrow tonight month long-sleeved short-sleeved xxs xs s m l xl xxl xxxl").split(" ")));
    private static final Pattern KOREAN_SELF = Pattern.compile("(?<![가-힣])(?:저|나|제|내|우리)(?:는|은|가|이|를|을|도)?(?![가-힣])");
    /** 우리말에서 사람을 가리키는 문장은 이 말들이 함께 있을 때만 옷 이야기로 본다 */
    private static final Pattern KOREAN_CLOTHES = Pattern.compile("입|안에|겹쳐|세탁|소재|원단|두께|두꺼|얇|따뜻|안감|재는|재면|재야|실측|비교|핏|신축|늘어|구김|비치|관리|모델");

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

    /** @param sizes 이 상품의 사이즈 이름. "size 27"처럼 상품의 사이즈를 부른 것은 치수가 아니다 */
    public static Read read(String question, Collection<String> sizes) {
        String s = plain(question), left = s;
        for (String z : sizes) if (z.matches("[A-Z]{0,2}[0-9]{2,3}")) {
            String n = Pattern.quote(z), d = z.replaceAll("[A-Z]", "");
            left = left.replaceAll("(?i)\\bsizes? (?:" + n + "|" + d + ")(?![0-9.])(?! ?(?:cm|mm|kg|in(?! stock)|inch|\"))|(?<![0-9])" + d + " ?사이즈(?![가-힣]*(?:입|신))", "size");
        }
        boolean number = NUMBER.matcher(left).find(), measured = AiBodyText.measured(s);
        if (number || measured) {
            List<SizeCheckService.Request> asks = asks(s);
            return new Read(asks.isEmpty() ? Kind.MEASURE : Kind.COMPARE, asks);
        }
        if (BODY.matcher(left).find() || AiBodyText.named(s)) return new Read(Kind.BODY, List.of());
        for (String one : left.split("[.!?。\\n]+")) if (PERSON.matcher(one).find() && !clothes(one)) return new Read(Kind.UNSURE, List.of());
        return new Read(Kind.SEND, List.of());
    }

    private static boolean clothes(String s) {
        boolean korean = s.matches(".*[가-힣].*");
        if (korean && (!KOREAN_SELF.matcher(s).find() || !KOREAN_CLOTHES.matcher(s).find())) return false;
        return Arrays.stream(s.toLowerCase(Locale.ROOT).replace('’', '\'').split("[^\\p{L}'-]+")).filter(w -> !w.isEmpty() && !w.matches("[가-힣]+")).allMatch(KNOWN::contains);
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
