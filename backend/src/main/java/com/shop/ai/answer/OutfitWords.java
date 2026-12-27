package com.shop.ai.answer;

import com.shop.ai.outfit.OutfitState;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.outfit.OutfitTurn;
import com.shop.ai.search.Materials;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 스타일리스트의 글. text는 서버가 이번 조건과 고른 옷으로 쓰고, note("AI의 말" 칸)는 모델의 글을 문장마다 고른 옷의 자료와 맞대어 맞는 것만 남긴다.
 * 문장 하나가 틀려도 나머지는 남는다. 낱말은 고른 옷의 자료, 고객이 물은 말, 안내하는 말, 입는 법을 말하는 의견의 말 가운데 하나여야 한다: 막을 거짓말을 모으는 방식이 아니다.
 * 우리말 문장은 낱말을 맞댈 수 없어 {@link AiNote}로 본다. 색과 소재는 옷마다 나누어 그 옷의 자료하고만 맞댄다.
 */
final class OutfitWords {

    private OutfitWords() {}

    /** 옷이 어떻다는 사실이 아니라 함께 입은 모습에 대한 의견. 따뜻함, 가벼움, 편함, 방수처럼 옷의 성질을 말하는 낱말은 여기에 두지 않는다 */
    private static final Set<String> STYLING = Arrays.stream(("outfit outfits together pair pairs paired pairing wear wearing worn layer layers layered layering add adds adding keep keeps keeping balance balances balanced contrast contrasts tone tones tonal palette "
            + "neutral accent accents simple clean classic modern casual smart polished relaxed tidy understated quiet bold formal everyday weekend occasion event dinner office work travel trip city evening day night style styling styled mood feel feels piece pieces "
            + "base top bottom outerwear complete completes completed finish finishes finished anchor anchors match matches matching coordinate coordinates suit suits suitable go goes work works easy dress dressed up down color colour shade shades dark light bright muted "
            + "whole overall focus stand stands subtle line lines shape silhouette set same family").split(" ")).map(ShopTalk::stem).collect(Collectors.toUnmodifiableSet());
    /** 옷이 아니라 사람이나 우리가 한 일, 값, 재고, 배송을 말하는 문장은 낱말이 다 맞아도 뺀다. 화면이 값과 재고를 보이고, 담거나 주문하는 일은 하지 않는다 */
    private static final Pattern NEVER = Pattern.compile("(?i)[₩$%]|[0-9]|\\b(?:price|prices|cost|costs|cheap\\w*|expensive|afford\\w*|budget|total|sale|discount\\w*|free|stock|available|sold|deliver\\w*|ship\\w*|arriv\\w*|bag it|cart|basket|checkout|order\\w*|bought|purchas\\w*|reserv\\w*|added|"
            + "your (?:body|figure|shape|height|weight|size|build|skin|frame|legs?|waist|hips?|chest|shoulders?)|flatter\\w*|slim\\w*|taller|younger|thinner|leaner|fits? you|true to size|guarantee\\w*|always|never|everyone|anyone)\\b");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+|\\n"), HANGUL = Pattern.compile("[가-힣]");
    private static final Pattern THAN = Pattern.compile("(?i)\\bthan\\b|\\b(?:most|best|perfect|ideal|only)\\b|\\b(?!(?:interest|west|vest|rest|chest|suggest|request)\\b)[a-z]{3,}est\\b");
    private static final Map<String, String> NOUN = new LinkedHashMap<>();
    static {
        NOUN.put("OUTER", "coats?|jackets?|blazers?|jumpers?|parkas?|trench|puffers?|outerwear");
        NOUN.put("TOP", "tops?|knits?|sweaters?|shirts?|tees?|t-shirts?|cardigans?|blouses?|sweatshirts?|hoodies?|turtlenecks?|pullovers?");
        NOUN.put("BOTTOM", "bottoms?|trousers|pants|jeans|denims?|skirts?|shorts");
        NOUN.put("DRESS", "dress(?:es)?");
        NOUN.put("SHOES", "shoes?|boots?|sneakers?|loafers?|sandals?|mules?|heels?|slides");
        NOUN.put("HAT", "hats?|caps?|beanies?");
        NOUN.put("SCARF", "scarf|scarves");
        NOUN.put("BAG", "bags?|totes?|backpacks?");
    }

    private static final Map<String, String> KO_NOUN = new LinkedHashMap<>();
    static {
        KO_NOUN.put("OUTER", "코트|재킷|자켓|블레이저|점퍼|패딩|파카|아우터|겉옷|외투");
        KO_NOUN.put("TOP", "티셔츠|니트|스웨터|셔츠|블라우스|맨투맨|후드티|가디건|카디건|상의");
        KO_NOUN.put("BOTTOM", "청바지|반바지|바지|팬츠|슬랙스|데님|쇼츠|레깅스|스커트|치마|하의");
        KO_NOUN.put("DRESS", "원피스|드레스");
        KO_NOUN.put("SHOES", "신발|운동화|부츠|로퍼|스니커즈|구두|샌들|슬라이드|플랫슈즈|플랫");
        KO_NOUN.put("HAT", "모자|비니");
        KO_NOUN.put("SCARF", "스카프|머플러|목도리");
        KO_NOUN.put("BAG", "가방|토트백|숄더백|백팩");
    }
    private static final String KO_END = "(?:은|는|이|가|을|를|의|와|과|로|으로|도|에|에는|까지|이라|라|라서|이라서|이라도|이고|고|이며|며|이지만|지만|예요|이에요|입니다|이네요|네요)?";
    /** 하다로 끝나는 말의 꼴: 단정한, 차분하게, 깔끔해요, 은은해 */
    private static final String KO_HADA = "(?:한|하고|하게|하면서|하면서도|하지만|해|해서|해요|합니다|하네요)";
    /**
     * 우리말 문장에 쓸 수 있는 말. 여기에 없는 말이 하나라도 있으면 그 문장을 뺀다: 하지 않은 일, 모르는 기능, 몸 이야기를 하나씩 모아 막지 않는다.
     * 뒤에 붙는 것까지 모두 정한다. 뒤를 아무 글자나 받으면 "회사"가 "회사제작"을, "추천"이 "추천전했어요"를 연다. 성질을 말하는 낱말(따뜻, 부드)은 {@link AiNote}가 자료와 맞댄다
     */
    private static final Pattern KO_KNOWN = Pattern.compile("(?:" + KO_END.substring(0, KO_END.length() - 1)
            + "|(?:출근|퇴근|회사|사무실|직장|주말|여행|데이트|저녁|점심|모임|행사|결혼식|하객|파티|일상|평일|외출|산책|나들이|자리|가을|겨울|봄|여름)(?:에서|에서도|에도|에는|용|용으로|길|길에|룩|룩으로|날|" + KO_END.substring(3, KO_END.length() - 2) + ")?"
            + "|(?:매치|코디|조합|레이어드|통일감|통일|무채색|모노톤|톤온톤|바탕|배경|시선|깊이감|깊이|색조|소재감|질감|함께|같이|서로|위에|안에|아래|아래로|클래식|모던|캐주얼|포멀|격식|대비|조화|균형|중심|포인트|분위기|느낌|인상|무드|스타일|차림|실루엣|전체|와이드|체크|스트라이프)" + KO_END
            + "|(?:단정|깔끔|차분|세련|클래식|모던|심플|캐주얼|포멀|우아|점잖|정갈|은은|또렷|선명|무난|산뜻|경쾌|따뜻|포근|편안|편)" + KO_HADA + "|슬림한|세련된|세련되고|세련돼|(?:출근|퇴근|여행|외출|산책|나들이|데이트)할|갈|한층|조금|살짝|너무|전체적으로|서로의|그래서|그리고"
            + "|자연(?:스러운|스럽게|스럽고|스러워요|스럽습니다)|부드(?:러운|럽게|럽고|러워요|럽습니다)|여유(?:로운|롭게|롭고|로워요|가|를)?|안정(?:된|적인|적으로|감)|안정감(?:이|을)"
            + "|(?:더|맞)(?:해|해요|하는|했어요|춰|춘|췄어요|추고|춥니다)|밝은|어두운|짙은|진한|연한|비슷한|비슷해|비슷해요|같은|다른|어울(?:려|려서|려요|리는|리고|리며|리게|립니다|려도|릴)|느껴(?:져요|집니다|지는)|돋보(?:여요|이는|이고|이게|입니다|여)|골랐(?:어요|습니다)|고른|추천(?:해요|합니다)"
            + "|(?:완성|마무리|정돈)(?:" + KO_END.substring(3, KO_END.length() - 2) + "|해|해요|하는|하고|합니다|돼요|됩니다|된|되는)?"
            + "|(?:블랙|검정색?|검은색|까만색|화이트|흰색|하얀색|아이보리|그레이|회색|차콜|베이지|크림|카멜|브라운|갈색|초콜릿|네이비|남색|블루|파란색|파랑|그린|초록색?|카키|올리브|레드|빨간색|빨강|버건디|와인|핑크|분홍색?|퍼플|보라색?|옐로|노란색|노랑|오렌지|주황색?|색|색감|컬러|톤|룩|울|면|실크|캐시미어|린넨|리넨|가죽|스웨이드|폴리에스터|나일론|알파카|모헤어|소재)" + KO_END
            + "|검은|까만|흰|하얀|파란|빨간|노란|때(?:에|도|는)?|날(?:에|도)?|잘|더|그|이|수|있는|있어요|있습니다|입(?:기|은|을|으면|어도|고|기에)|신(?:기|으면|고|기에)|걸치(?:기|면|고|기에)|좋(?:은|아요|습니다|고|을|네요|아)|보(?:여요|입니다|이는|이고|여|이네요)|잡(?:아|고|아요|습니다)|살려|살아나요|이어|이어져요|만들어|줘요|줍니다|주는|주고|해요|하고|하는|하기|합니다|돼요|됩니다|되는)");
    /** 낱말은 모두 아는 말이지만 이어지면 다른 뜻이 되는 것: 만들었다(제작), 입고되었다, 신고했다 */
    private static final Pattern KO_TOGETHER = Pattern.compile("(?<!(?:분위기|느낌|인상|조화|균형|대비|실루엣|조합|차림|무드|스타일|포인트|룩)[을를] ?)(?<!하게 ?)만들어|(?:입고|신고) (?:해|하|합|돼|됩|되)|(?:회사|사무실|직장)(?:에서|에) (?:만들|추천)");

    /** "니트는 아이보리고..."처럼 앞의 옷을 이어 말하는 토막. 이어 주는 말이 있을 때만 나눈다 */
    private static final Pattern KO_LAST = Pattern.compile("^((?:은|는|이|가|도) .*?(?:고|며|지만|라서|라|서|니|,))(?= )");
    /** 상품 이름이 있던 자리. 이름은 모델의 말이 아니라 낱말로 보지 않는다 */
    private static final char NAME = '\uE010';

    /** @param row 근거로 보는 자료. 색은 화면에 보이는 것 하나만 둔다 */
    private record Piece(String part, String name, String text, Map<String, Object> row) {}

    /** 서버가 쓰는 사실. 모델의 글을 받지 않는다 @param chosen 고른 코디. 못 골랐으면 null @param tongue 답의 언어를 정할 글 ({@link ShopKo#tongue}) */
    static String text(List<Item> chosen, OutfitTurn turn, String tongue, Collection<Outcome> evidence) {
        boolean korean = HANGUL.matcher(tongue).find();
        Map<String, Object> summary = evidence.stream().filter(o -> o.ok() && o.state() == turn).map(Outcome::summary).findFirst().orElse(Map.of());
        if (chosen == null) return none(String.valueOf(summary.getOrDefault("problem", "")), korean);
        return lead(pieces(chosen, evidence, new ArrayList<>()), turn.state(), summary, korean);
    }

    /** "AI의 말" 칸: 모델의 글에서 고른 옷의 자료와 맞는 문장만, 셋까지. 남는 것이 없으면 null */
    static String note(String model, List<Item> chosen, String given, Collection<Outcome> evidence) {
        if (chosen == null || model == null) return null;
        List<String> others = new ArrayList<>();
        List<Piece> pieces = pieces(chosen, evidence, others);
        String kept = Arrays.stream(SENTENCE.split(model)).map(String::strip).filter(s -> !s.isEmpty() && (HANGUL.matcher(s).find() ? saysKo(s, pieces, others) : says(s, pieces, others, given))).limit(3).collect(Collectors.joining(" "));
        return kept.isEmpty() ? null : kept;
    }

    /** @param others 읽었지만 고르지 않은 상품의 이름을 담아 준다 */
    private static List<Piece> pieces(List<Item> chosen, Collection<Outcome> evidence, List<String> others) {
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
        Set<String> nos = chosen.stream().map(Item::styleNo).collect(Collectors.toSet());
        for (Outcome o : evidence) if (o.ok()) for (Map<String, Object> r : o.rows()) if (r.get("styleNo") instanceof String no) {
            if (nos.contains(no)) rows.merge(no, r, (a, b) -> { Map<String, Object> m = new LinkedHashMap<>(a); m.putAll(b); return m; });
            else if (r.get("styleNm") instanceof String n && n.length() > 3) others.add(n.toLowerCase(Locale.ROOT));
        }
        return chosen.stream().map(i -> {
            Map<String, Object> r = new LinkedHashMap<>(rows.getOrDefault(i.styleNo(), Map.of()));
            // 자료의 색은 살 수 있는 색 모두다. 고른 색이 있으면 그 색(맨 앞), 색을 정하지 않았고 여럿이면 화면에 무엇이 보일지 여기서는 모르므로 색을 말하지 않는다
            if (r.get("colors") instanceof List<?> l) r.put("colors", l.isEmpty() || i.colorCd() == null && l.size() > 1 ? List.of() : List.of(l.getFirst()));
            r.putIfAbsent("category", i.part());
            return new Piece(i.part(), r.get("styleNm") instanceof String n ? n : null, String.valueOf(r), r);
        }).toList();
    }

    /** 우리말 문장 하나. 옷을 말한 자리마다 나누어 그 옷의 자료로만 보고, 문장 끝의 말은 말한 옷 모두에 맞아야 한다. 고르지 않은 부위를 말하면 뺀다 */
    static boolean saysKo(String s, List<Piece> pieces, List<String> others) {
        if (s.endsWith("?") || VoiceClaims.claims(s)) return false;
        String rest = s;
        for (Piece p : pieces.stream().filter(p -> p.name != null).sorted((a, b) -> b.name.length() - a.name.length()).toList())
            rest = rest.replaceAll("(?i)" + Pattern.quote(p.name), String.valueOf((char) (NAME + pieces.indexOf(p))));
        String low = rest.toLowerCase(Locale.ROOT);
        for (String n : others) if (low.contains(n)) return false;
        for (Map.Entry<String, String> n : KO_NOUN.entrySet()) {
            boolean here = pieces.stream().anyMatch(p -> p.part.equals(n.getKey()));
            if (Pattern.compile(here ? "(?:" + n.getValue() + ") ?소재" : n.getValue()).matcher(rest).find()) return false;
        }
        Matcher m = Pattern.compile("[" + NAME + "-" + (char) (NAME + 15) + "]|" + pieces.stream().map(p -> KO_NOUN.get(p.part)).distinct().collect(Collectors.joining("|"))).matcher(rest);
        for (String w : m.replaceAll(" ").split("[\\s,.!~]+")) if (!w.isEmpty() && !KO_KNOWN.matcher(w).matches()) return false;
        if (KO_TOGETHER.matcher(rest).find()) return false;
        m.reset();
        List<Piece> said = new ArrayList<>();
        int start = 0;
        boolean apart = false;
        while (m.find()) {
            char c = m.group().charAt(0);
            Piece p = c >= NAME && c < NAME + pieces.size() ? pieces.get(c - NAME) : pieces.stream().filter(x -> Pattern.matches(KO_NOUN.get(x.part), m.group())).findFirst().orElseThrow();
            String between = rest.substring(start, m.end());
            Matcher of = said.isEmpty() ? null : KO_LAST.matcher(between);
            apart = of != null && of.find();
            if (apart) {
                if (!fine(of.group(1), List.of(said.getLast()))) return false;
                between = between.substring(of.end(1));
            }
            if (!fine(between, List.of(p))) return false;
            said.add(p);
            start = m.end();
        }
        String tail = rest.substring(start);
        // "코트는 검정이고 니트는 아이보리예요": 앞의 옷을 따로 말하고 끝냈으면 끝의 말은 마지막 옷의 것이다. "코트와 니트는 검정"은 둘 다의 것이다
        boolean own = apart && tail.matches("(?s)(?:은|는|이|가) .*") && !tail.matches("(?s).*(?:모두|둘 ?다|전부|다 같이|같은).*");
        return fine(tail, said.isEmpty() ? pieces : own ? List.of(said.getLast()) : said);
    }

    private static final Pattern FEELING = Pattern.compile("(통일감|안정감|깊이감)이 (?:있어요|있습니다)");

    private static boolean fine(String part, List<Piece> about) {
        String t = part.replaceAll("[" + NAME + "-" + (char) (NAME + 15) + "]", " ").strip();
        // AiNote는 "있어요"를 재고가 있다는 단정으로 뺀다. 코디의 느낌이 있다는 말은 재고가 아니므로 같은 뜻의 다른 꼴로 바꾸어 맞댄다
        t = FEELING.matcher(t).replaceAll("$1이에요");
        if (t.isEmpty() || !HANGUL.matcher(t).find() && t.matches("[\\p{Punct}\\s]*")) return true;
        String seen = t;
        return about.stream().allMatch(p -> AiNote.kept(seen, List.of(new Outcome("outfit_sets", null, Map.of(), null, null, null, java.time.LocalDateTime.MIN, List.of(p.row), Map.of(), Map.of(), 1, false))).equals(seen));
    }

    static boolean says(String s, List<Piece> pieces, List<String> others, String given) {
        if (s.endsWith("?")) return false;   // 되묻는 말은 단추가 있을 때 서버가 한다
        String low = s.toLowerCase(Locale.ROOT), rest = low;
        for (Piece p : pieces.stream().filter(p -> p.name != null).sorted((a, b) -> b.name.length() - a.name.length()).toList()) rest = rest.replace(p.name.toLowerCase(Locale.ROOT), " " + p.part.toLowerCase(Locale.ROOT) + "_ ");
        for (String n : others) if (rest.contains(n)) return false;
        if (NEVER.matcher(rest).find() || THAN.matcher(rest).find()) return false;
        String data = pieces.stream().map(Piece::text).collect(Collectors.joining(" "));
        Set<String> known = new HashSet<>(ShopTalk.stems(data));
        known.addAll(STYLING);
        NOUN.values().forEach(v -> Arrays.stream(v.replaceAll("\\(\\?:es\\)\\?|\\?", "").split("\\|")).forEach(w -> known.add(ShopTalk.stem(w))));
        for (String w : given.split("[^\\p{L}'-]+")) if (!w.isEmpty() && !Promises.claim(w) && !FACT.matcher(w).find()) known.addAll(ShopTalk.stems(w));
        if (!known.containsAll(ShopTalk.stems(rest.replaceAll("\\b[a-z]+_ ", " ")))) return false;
        return attached(rest, pieces, data);
    }

    /** 고객이 물었다고 해서 사실이 되지 않는 말. "Is it waterproof?"에 "It is waterproof."라고 답하지 않게 */
    private static final Pattern FACT = Pattern.compile("(?i)^(?:warm\\w*|cozy|cosy|light(?:weight)?|heavy|breathab\\w*|comfort\\w*|comfy|stretch\\w*|soft\\w*|durab\\w*|insulat\\w*|water\\w*|rain\\w*|wind\\w*|snow\\w*|wash\\w*|wrinkle\\w*|thick\\w*|thin\\w*|cool\\w*|dry|quality|luxur\\w*|real|genuine|new|popular|best\\w*)$");

    /** 앞의 옷을 이어 말하는 토막. 어디서 끝나는지 뚜렷할 때만 나눈다. "is black and ivory, so"의 둘은 모두 앞의 옷이다 */
    private static final Pattern OF_LAST = Pattern.compile("^(\\s*(?:is|are|comes in|in) [^,;]*?)(?:[,;]| (?:so|while|but) | and (?:the|its|an?) )");

    /** 색과 소재는 바로 이어 말한 옷의 것이어야 한다. "the black coat"의 검정은 그 코트의 자료에 있어야 하고, 어느 옷인지 모르면 고른 옷 모두에 있어야 한다 */
    private static boolean attached(String s, List<Piece> pieces, String all) {
        record At(int from, int to, Piece piece) {}
        List<At> at = new ArrayList<>();
        for (Piece p : pieces) {
            Matcher m = Pattern.compile("\\b(?:" + p.part.toLowerCase(Locale.ROOT) + "_|(?:" + NOUN.get(p.part) + ")\\b)").matcher(s);
            while (m.find()) at.add(new At(m.start(), m.end(), p));
        }
        at.sort((a, b) -> a.from - b.from);
        // 고르지 않은 부위를 있는 것처럼 말하지 않는다
        for (Map.Entry<String, String> n : NOUN.entrySet()) if (pieces.stream().noneMatch(p -> p.part.equals(n.getKey())) && Pattern.compile("\\b(?:" + n.getValue() + ")\\b").matcher(s).results().anyMatch(m -> at.stream().noneMatch(x -> x.from == m.start()))) return false;
        int start = 0;
        List<Piece> last = List.of();
        for (At x : at) {
            if (x.from < start) continue;
            String between = s.substring(start, x.to);
            Matcher of = last.isEmpty() ? null : OF_LAST.matcher(between);
            if (of != null && of.find()) {   // "the coat is black, so the ivory knit": 검정은 앞의 코트, 아이보리는 뒤의 니트
                if (!holds(of.group(1), last)) return false;
                between = between.substring(of.end(1));
            }
            if (!holds(between, List.of(x.piece))) return false;
            start = x.to;
            last = List.of(x.piece);
        }
        String tail = s.substring(start);
        // "the coat is navy", "the coat in navy"는 앞의 옷, 아무 옷도 말하지 않았으면 모두
        return holds(tail, last.isEmpty() ? pieces : last);
    }

    private static boolean holds(String s, List<Piece> about) {
        for (String w : s.split("[^a-z]+")) if (CardFacts.color(w)) for (Piece p : about) {
            String t = p.text.toLowerCase(Locale.ROOT).replace("grey", "gray");
            if (!Pattern.compile("(?<![a-z])" + w.replace("grey", "gray") + "(?![a-z])").matcher(t).find()) return false;
        }
        for (Piece p : about) if (!Materials.unsupported(s, p.text).isEmpty()) return false;
        return true;
    }

    /** 이번 조건과 고른 옷. 질문이 바뀌면 이 문장도 바뀐다 */
    private static String lead(List<Piece> pieces, OutfitState s, Map<String, Object> summary, boolean korean) {
        List<String> names = pieces.stream().map(p -> p.name != null ? p.name : p.part.toLowerCase(Locale.ROOT)).toList();
        String won = s.maxTotal() == null ? null : "₩" + NumberFormat.getIntegerInstance(Locale.US).format(s.below() ? s.maxTotal() + 1 : s.maxTotal());
        List<String> asked = s.wants().stream().filter(w -> w.must()).map(w -> (korean ? ShopKo.spoken(w.kind(), w.value(), Map.of()) : word(w.value(), w.kind())) + " " + part(w.part(), korean)).distinct().toList();
        List<String> no = s.refused().stream().map(r -> r.substring(r.indexOf('=') + 1)).map(v -> korean ? ShopKo.note(v, Map.of()) : v.toLowerCase(Locale.ROOT)).distinct().toList();
        boolean relaxed = summary.get("relaxed") instanceof List<?> l && !l.isEmpty(), gone = summary.get("soldOutParts") instanceof List<?> g && !g.isEmpty();
        // 도구가 묶음을 준 답에만: 부위를 모두 넣었고, 묶음은 그때 살 수 있던 것으로만 만든다
        boolean made = summary.get("sets") instanceof List<?> all && !all.isEmpty();
        Object season = summary.get("offSeason");
        List<String> kinds = pieces.stream().map(p -> part(p.part, korean)).toList();
        String why = !made ? "" : korean ? " " + String.join(", ", kinds) + (kinds.size() > 1 ? " 모두 " : " ") + "고를 때 살 수 있던 상품이에요." + ("LEFT_OUT".equals(season) ? " 추운 때라 반바지, 샌들, 민소매는 빼고 골랐어요." : "NOT_POSSIBLE".equals(season) ? " 이 조건으로는 반바지, 샌들, 민소매를 빼면 맞출 수 있는 코디가 없었어요." : "")
                : " It covers " + join(kinds) + ", all available when we chose them." + ("LEFT_OUT".equals(season) ? " We left out shorts, sandals and sleeveless tops for the cold months." : "NOT_POSSIBLE".equals(season) ? " We couldn't leave out shorts, sandals and sleeveless tops with these conditions." : "");
        if (korean) {
            return (s.gender() == null ? "" : s.gender().equals("MALE") ? "남성 " : "여성 ") + "코디를 " + (won == null ? "" : won + (s.below() ? " 미만으로 " : " 이하로 ")) + "골랐어요: " + String.join(", ", names) + "." + why
                    + (asked.isEmpty() ? "" : " 말씀하신 조건을 지켰어요: " + String.join(", ", asked) + ".") + (no.isEmpty() ? "" : " 원하지 않는다고 하신 것은 뺐어요: " + String.join(", ", no) + ".")
                    + (relaxed ? " 처음 생각한 색이나 소재로는 살 수 있는 상품이 없어 다른 것으로 골랐어요." : "") + (gone ? " 그대로 두려던 상품 가운데 지금 살 수 없는 것이 있어 바꿨어요." : "");
        }
        return "Here is " + (s.gender() == null ? "an" : s.gender().equals("MALE") ? "a men's" : "a women's") + " outfit" + (won == null ? "" : (s.below() ? " under " : " up to ") + won) + ": " + join(names) + "." + why
                + (asked.isEmpty() ? "" : " It keeps what you asked for: " + join(asked) + ".") + (no.isEmpty() ? "" : " It leaves out " + join(no) + ", as you asked.")
                + (relaxed ? " We couldn't keep every color or material we had in mind, so we chose another." : "") + (gone ? " A piece you wanted to keep can't be bought now, so we changed it." : "");
    }

    /** AI가 고르지 않아 서버가 첫 묶음을 보일 때. AI가 고른 것처럼 보이지 않게 앞에 적는다 */
    static String serverChose(String tongue) { return HANGUL.matcher(tongue).find() ? "AI가 하나를 고르지 않아, 조건에 맞는 코디 가운데 첫 번째를 보여 드려요." : "The AI did not pick one, so here is the first outfit that meets your conditions."; }

    /** 없는 묶음 번호를 골랐을 때 */
    static String unknown(String tongue) { return HANGUL.matcher(tongue).find() ? "그 코디를 만들지 못했어요. 다시 물어봐 주세요." : "We couldn't put that outfit together. Please try again."; }

    private static final Pattern LOWEST = Pattern.compile("The lowest total for these pieces is (₩[0-9,]+)\\..*");

    /** 도구가 만든 되묻는 말을 고객의 언어로. 단추의 글자는 화면의 말이라 그대로 둔다 */
    static Choices offer(Choices c, String tongue) {
        if (c == null || !HANGUL.matcher(tongue).find()) return c;
        Matcher low = LOWEST.matcher(c.question());
        return new Choices(low.matches() ? "이 부위들로 만들 수 있는 가장 낮은 합계는 " + low.group(1) + "이에요. 무엇을 바꿔 볼까요?" : c.question().startsWith("Is this for") ? "남성용인가요, 여성용인가요?" : "무엇을 바꿔 볼까요?", c.options(), c.conditionHash());
    }

    static String none(String problem, boolean korean) {
        String part = problem.startsWith("NOTHING_FOR_") ? part(problem.substring(12), korean) : "";
        return switch (part.isEmpty() ? problem : "NOTHING") {
            case "ASK_GENDER" -> korean ? "남성용인지 여성용인지 알려 주시면 골라 드릴게요." : "Tell us who it is for, and we will put an outfit together.";
            case "OVER_BUDGET" -> korean ? "말씀하신 금액 안에서는 이 부위들을 모두 고를 수 없어요. 금액이나 부위를 바꿔 주세요." : "We can't put all of these pieces together within that amount. Try changing the amount or the pieces.";
            case "NO_MORE_SETS" -> korean ? "이 조건으로 고를 수 있는 다른 코디가 더 없어요. 조건을 바꿔 주세요." : "There are no other outfits with these conditions. Try changing one of them.";
            case "NOTHING" -> korean ? "조건에 맞는 " + part + " 가운데 지금 살 수 있는 것이 없어요." : "There is nothing to buy for " + part + " with these conditions right now.";
            default -> korean ? "코디를 만들지 못했어요. 누구의 옷인지, 어떤 부위와 금액을 원하는지 알려 주세요." : "We couldn't put an outfit together. Tell us who it is for, which pieces you want and how much to spend.";
        };
    }

    private static String word(String v, Kind k) { return k == Kind.SIZE ? "size " + v : v.toLowerCase(Locale.ROOT); }

    private static String part(String p, boolean korean) {
        return switch (p) {
            case "OUTER" -> korean ? "겉옷" : "outerwear";
            case "TOP" -> korean ? "상의" : "tops";
            case "BOTTOM" -> korean ? "하의" : "bottoms";
            case "DRESS" -> korean ? "원피스" : "dresses";
            case "SHOES" -> korean ? "신발" : "shoes";
            case "HAT" -> korean ? "모자" : "hats";
            case "SCARF" -> korean ? "스카프" : "scarves";
            default -> korean ? "가방" : "bags";
        };
    }

    private static String join(List<String> l) { return l.size() < 2 ? String.join("", l) : String.join(", ", l.subList(0, l.size() - 1)) + " and " + l.getLast(); }
}
