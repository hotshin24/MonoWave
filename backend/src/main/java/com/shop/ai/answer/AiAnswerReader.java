package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Action;
import com.shop.ai.answer.AiAnswer.Draft;
import com.shop.ai.answer.AiAnswer.Link;
import com.shop.ai.answer.AiAnswer.Product;
import com.shop.ai.answer.AiAnswer.Source;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.search.Amounts;
import com.shop.ai.search.BagPick;
import com.shop.ai.search.Materials;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchAnswer.Button;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchAnswer.Search;
import com.shop.ai.search.SearchState;
import com.shop.ai.tool.AiToolGate.Outcome;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import com.shop.ai.answer.AiAnswer.ImageFeatures;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.outfit.OutfitTurn;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모델의 마지막 답(JSON)을 검사해 화면에 줄 답으로 바꾼다 (구현 명세 2장).
 * 모델은 어느 자료의 몇 번째 줄인지만 고르고 값은 이번 실행의 도구 결과에서 서버가 채운다. 자료에 없는 숫자나 번호가 든 글은 뺀다.
 * 정해진 모양이 아니면 null이고, 그 실행은 형식 오류로 끝난다.
 */
public class AiAnswerReader {

    static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> KEYS = Set.of("text", "tables", "links", "checkPoints", "drafts", "products", "sources", "choices", "actions", "imageFeatures", "outfitSet");
    private static final Map<String, Set<String>> CHILD_KEYS = Map.of("tables", Set.of("ref", "title", "columns", "rows"), "drafts", Set.of("field", "value", "styleNo"), "products", Set.of("styleNo", "why"), "actions", Set.of("type", "styleNo"));
    /** 한 답에 할 수 있는 화면 동작 */
    private static final int MAX_ACTIONS = 3;
    /** 영문 대문자와 숫자가 섞인 번호(주문번호, 품번, SKU). 통째로 비교한다 */
    private static final Pattern CODE = Pattern.compile("(?<![A-Za-z0-9])(?=[A-Z0-9-]*[A-Z])(?=[A-Z0-9-]*[0-9])[A-Z0-9]+(?:-[A-Z0-9]+)*(?![A-Za-z0-9])");
    /** 되돌리지 못한 임시 이름. 모델이 잘못 옮겨 숫자가 없어졌거나 줄표가 바뀐 것도 본다. 화면의 글에 나오면 안 된다 */
    private static final Pattern LEFT_ALIAS = Pattern.compile("(?i)(?<![A-Z0-9])REF(?:[\\s_\\p{Pd}\\u2212]+[A-Z0-9]+|(?=[A-Z]{0,3}[0-9])[A-Z0-9]{1,4}(?![A-Z0-9])|(?![A-Z0-9]))");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?");
    // 날짜와 시각은 숫자와 따로 본다: 자료에 있는 날짜는 쓸 수 있지만, 11월 29일이 있다고 "29건"이 되지는 않는다
    private static final Pattern ISO_DATE = Pattern.compile("(?<![0-9-])([0-9]{4})-([0-9]{2})-([0-9]{2})(?![0-9-])T?");
    private static final Pattern DATE = Pattern.compile("(?:([0-9]{4})년\\s*)?(?<![0-9])([0-9]{1,2})월\\s*([0-9]{1,2})일");
    private static final Pattern SHORT_DATE = Pattern.compile("(?<![0-9/.-])([0-9]{1,2})[/-]([0-9]{1,2})(?![0-9/-])");
    private static final Pattern CLOCK = Pattern.compile("(?<![0-9:])([0-9]{1,2}):([0-9]{2})(?::[0-9]{2}(?:\\.[0-9]+)?)?(?![0-9:])");
    private static final Pattern HOUR = Pattern.compile("(오전|오후)?\\s*(?<![0-9])([0-9]{1,2})시(?!간)(?:\\s*([0-9]{1,2})분)?");
    private static final Pattern YEAR = Pattern.compile("(?<![0-9])([0-9]{4})년"), MONTH = Pattern.compile("(?<![0-9])([0-9]{1,2})월"), DAY = Pattern.compile("(?<![0-9])([0-9]{1,2})일(?!\\s*(?:동안|간|치|째|연속|이내|전|뒤|후))");
    /** "12월 14일부터 20일까지", "12월 14일~20일": 뒤의 날이 앞의 달을 이어받는다. "부터"는 "까지"나 "사이"가 있을 때만이라 "14일부터 20일 걸렸습니다"의 20일은 날짜로 보지 않는다 */
    private static final Pattern NEXT_DAY = Pattern.compile("(?<![0-9])([0-9]{1,2})(월\\s*[0-9]{1,2}일)((?:\\([월화수목금토일]\\))?\\s*(?:(?:부터|에서)(?=\\s*[0-9]{1,2}일(?:\\([월화수목금토일]\\))?\\s*(?:까지|사이))|[~∼〜–—-]|[과와,·]|및)\\s*)([0-9]{1,2}일)(?!\\s*(?:동안|간|치|째|연속|이내|전|뒤|후))");
    private static final Pattern LIST_MARK = Pattern.compile("(?m)^\\s*[0-9]{1,2}[.)]\\s");

    /** 초안을 쓸 수 있는 칸: 이름표와 글자 수. 편집 창의 길이와 같다 */
    public record DraftField(String label, int maxLength) {}

    /**
     * @param menus 이 사람이 볼 수 있는 메뉴 (권한 "메뉴:동작" 목록에서 READ)
     * @param labels 칸 이름 → 화면에 보일 이름표
     * @param draftFields 초안을 허용한 칸. 초안을 쓰지 않는 에이전트는 빈 것
     * @param toolNames 도구 → 출처에 보일 이름
     * @param forAdmin 관리자 화면이면 한국어, 고객 화면이면 영어로 안내한다
     * @param photo 사진 검색이면 사진에서 읽은 생김새를 받고, 같은 상품이라거나 사람을 말하는 글을 뺀다
     * @param photoSent 이번 말에 사진이 있었는가. 없으면 사진에서 읽었다는 것을 받지 않는다
     * @param finder 상품 찾기의 글을 서버의 문장으로만 쓴다
     * @param voice 음성 쇼핑이면 한국어로 안내하고 화면 동작을 받는다
     */
    public record Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent, boolean meeting, boolean finder, boolean voiceServerText, boolean assumes) {
        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent, boolean meeting, boolean finder, boolean voiceServerText) {
            this(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, finder, voiceServerText, false);
        }

        /** 경영 시뮬레이터: 질문에 적힌 수는 확인할 사실이 아니라 사람이 넣은 가정이다 */
        public Rules assuming(boolean on) { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, finder, voiceServerText, on); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent, boolean meeting, boolean finder) { this(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, finder, false); }
        public Rules voiceText(boolean enabled) { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, finder, enabled); }
        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent) { this(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, false, false); }

        /** 상품 찾기: 서버의 문장과 카드로만 ({@link FinderWords}) */
        public Rules forFinder() { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, true); }

        /** 회의실의 부분: 모델의 글을 쓰지 않고 서버가 쓴다  */
        public Rules forMeeting() { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, true, false); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin) { this(menus, labels, draftFields, toolNames, forAdmin, false); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general) { this(menus, labels, draftFields, toolNames, forAdmin, general, false, false, false); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean voice, boolean photo, boolean photoSent) { this(menus, labels, draftFields, toolNames, forAdmin, false, voice, photo, photoSent); }

        String say(String korean, String english) { return forAdmin || voice ? korean : english; }
    }

    /**
     * 회의실의 부분 하나. 모델의 답에서 읽는 것은 표로 고른 줄과 칸, 화면의 코드뿐이다. 설명, 확인할 점, 표의 제목은 읽지도 저장하지도 않는다.
     * @param text 서버가 조회한 전체로 쓴 글
     * @return 답이 정해 둔 모양이 아니면 null
     */
    public static AiAnswer readRows(String raw, Map<String, Outcome> evidence, Rules rules, String text) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!wellFormed(a)) return null;
        Allowed ok = new Allowed("", evidence.values(), false);
        List<Table> tables = new ArrayList<>();
        Set<String> used = new HashSet<>();
        List<String> missing = new ArrayList<>();
        for (JsonNode t : a.path("tables")) {
            Table x = table(t, evidence, rules, ok);
            if (x == null) continue;
            tables.add(x);
            used.add(t.path("ref").asString());
        }
        if (tables.size() < a.path("tables").valueStream().filter(t -> !empty(t, evidence)).count()) missing.add("표 일부");
        List<Source> sources = evidence.entrySet().stream().filter(e -> e.getValue().ok()).map(e -> new Source(rules.toolNames().getOrDefault(e.getValue().tool(), e.getValue().tool()), null, e.getValue().asOf() == null ? null : e.getValue().asOf().toString())).distinct().toList();
        return new AiAnswer(text, tables, links(a, rules), List.of(), List.of(), List.of(), sources, missing);
    }

    /** @param given 질문과 화면이 준 값. 여기 든 숫자는 답에 다시 써도 된다 */
    public static AiAnswer read(String raw, String given, Map<String, Outcome> evidence, Rules rules) {
        // 사이즈 도우미는 보고 있는 상품만 말한다. 모델이 다른 상품을 더 읽었어도 그 값은 근거가 아니다: 이름 없이 붙으면 이 상품의 실측으로 읽힌다
        return rules.general() ? read0(raw, given, SizeFacts.viewed(given, evidence), rules) : read0(raw, given, evidence, rules);
    }

    private static AiAnswer read0(String raw, String given, Map<String, Outcome> evidence, Rules rules) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!wellFormed(a)) return null;
        Allowed ok = new Allowed(given, evidence.values(), rules.general(), rules.forAdmin());
        List<Table> tables = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (JsonNode t : a.path("tables")) {
            Table x = table(t, evidence, rules, ok);
            if (x == null) continue;
            tables.add(x);
            used.add(t.path("ref").asString());
        }
        List<Link> links = links(a, rules);
        List<String> missing = new ArrayList<>(), points = new ArrayList<>();
        boolean foreign = false;
        for (JsonNode c : a.path("checkPoints")) {
            if (rules.forAdmin() && Foreign.in(c.asString(), evidence.values())) foreign = true;
            else if (ok.text(c.asString()) && !over(c.asString(), evidence, rules)) points.add(rules.forAdmin() ? Periods.honest(c.asString().strip(), evidence.values()) : c.asString().strip());
            else Dropped.line("확인할 점: " + (ok.text(c.asString()) ? limit(c.asString(), evidence, rules) : "Allowed (자료에 없는 값)"), c.asString());
        }
        if (points.size() < a.path("checkPoints").size()) missing.add(rules.say("확인할 점 일부", "Some notes"));
        if (explains(evidence, rules)) points.addFirst(RECORD_ONLY);
        List<Draft> drafts = new ArrayList<>();
        java.util.Set<String> infos = DraftFacts.styles(evidence.values());
        // 초안을 쓰지 않는 도우미도 결과의 모양은 같아 모델이 이 칸을 채울 때가 있다. 그 칸만 버린다: 글까지 "등록 내용을 읽지 않아"로 바뀌면 물은 것의 답이 사라진다 (실제 매일 점검)
        JsonNode written = rules.draftFields().isEmpty() ? JSON.createArrayNode() : a.path("drafts");
        DraftFacts facts = written.isEmpty() ? null : DraftFacts.of(evidence.values());
        String notReady = facts == null ? null : facts.notReady;
        String dropped = null;   // 초안이 하나도 남지 않으면 까닭을 말한다: "문구입니다"라고만 하고 아무것도 없으면 고장으로 보인다
        for (JsonNode d : written) {
            DraftField f = rules.draftFields().get(d.path("field").asString());
            String v = d.path("value").asString().strip();
            if (f != null && dropped == null && v.length() > f.maxLength()) dropped = "초안이 " + f.label() + "의 최대 글자 수(" + f.maxLength() + "자)를 넘어 보이지 않습니다. 더 짧게 써 달라고 다시 부탁해 주세요.";
            else if (f != null && dropped == null && !v.isEmpty() && !ok.text(v)) dropped = "초안에 상품 정보로 확인할 수 없는 말이나 수가 있어 보이지 않습니다. 할인율이나 가격처럼 상품 정보에 없는 것은 빼고 다시 부탁해 주세요.";
            if (f != null && !v.isEmpty() && v.length() <= f.maxLength() && ok.text(v)) {
                String style = d.path("styleNo").asString("").strip();
                if (style.isEmpty() && infos.size() == 1) style = infos.iterator().next();
                if (!infos.isEmpty() && !infos.contains(style)) continue;   // 여러 상품을 읽고 어느 상품의 것인지 말하지 않았거나 읽지 않은 상품이면 근거를 정할 수 없다
                DraftFacts own = infos.isEmpty() ? facts : DraftFacts.of(evidence.values(), style);
                if (own.notReady != null && facts.notReady == null) {   // 읽은 상품 가운데 이 상품만 쓸 사실이 없다
                    notReady = own.notReady;
                    continue;
                }
                List<String> check = own.toCheck(d.path("field").asString(), v);
                drafts.add(new Draft(d.path("field").asString(), f.label(), v, check.isEmpty() ? null : check, style.isEmpty() ? null : style));
            }
        }
        if (drafts.size() < written.size()) missing.add(rules.say("초안 일부", "Some drafts"));
        if (facts != null && facts.notReady != null) drafts.clear();   // 쓸 사실이 없으면 지어낼 위험이 가장 크다 (상품등록-4)
        if (notReady == null && rules.forAdmin() && drafts.isEmpty() && tables.isEmpty()) notReady = dropped;
        boolean noFacts = notReady != null && drafts.isEmpty();
        ImageFeatures features = rules.photoSent() ? PhotoWords.features(a.path("imageFeatures")) : null;
        List<Product> products = new ArrayList<>();
        Result found = found(evidence);
        SearchAnswer.Turn turn = last(evidence, SearchAnswer.Turn.class);
        String wrote = turn == null || turn.said() == null ? given : turn.said();   // 고객이 이번에 쓴 글. 단추만 눌렀으면 빈 글
        String tongue = ShopKo.tongue(given, turn == null ? null : turn.said());   // 서버의 문장을 쓸 언어. 단추만 누른 답은 마지막으로 쓴 글의 언어를 따른다
        for (JsonNode p : a.path("products")) {
            String no = p.path("styleNo").asString(), why = p.path("why").asString();
            if (!ok.has("styleNo", no) || products.stream().anyMatch(x -> x.styleNo().equals(no))) continue;
            // 찾은 답이면 마지막 조건으로 찾은 것만, 4개까지: 앞의 넓은 검색에서 고른 상품은 조건에 맞지 않을 수 있다
            Hit hit = found == null ? null : SearchAnswer.hit(found, no);
            if (found != null && (hit == null || products.size() == ProductSearch.SHOWN)) continue;
            products.add(new Product(no, rules.photo() ? PhotoWords.reason(features, hit == null ? null : hit.colorCd(), found, tongue) : reason(no, why, evidence) && !(rules.voice() ? VoiceClaims.claims(why) : over(why, evidence, rules)) ? why.strip() : "", hit == null ? null : hit.colorCd()));
        }
        if (rules.finder()) {
            String why = turn == null ? null : turn.noFilter();
            boolean unclear = Browsing.unclear(wrote, why, found);   // 무엇을 찾는지 모르면 상품, 건수, 단추를 함께 뺀다. 대화의 조건은 ProductSearchConversation이 이어 적는다
            products = unclear ? List.of() : FinderWords.cards(products, found, tongue);
            Search search = found == null || unclear ? null : SearchAnswer.search(found, products.stream().map(Product::styleNo).toList(), found.hits().size());
            FinderWords.Said said = FinderWords.say(found == null ? given : wrote, tongue, why, found, lastOf(evidence, "compare_products"), lastOf(evidence, "product_info"), rules.labels());
            Choices choices = unclear ? null : ShopKo.say(tongue, found != null && SearchAnswer.offered(found) != null ? SearchAnswer.offered(found) : PhotoWords.plain(asked(a.path("choices"), ok, found, search)));
            return new AiAnswer(ShopTalk.shown(said.text(), found, products.size(), ShopKo.korean(tongue)), said.table() == null ? List.of() : List.of(said.table()), List.of(), List.of(), List.of(), products, List.of(), List.of(), search, choices);
        }
        // 사이즈 도우미: 실측 표는 서버가 원본에서 늘 붙이고, 보고 있는 그 상품의 카드는 붙이지 않는다
        Outcome sized = rules.general() ? lastOf(evidence, "product_info") : null;
        Map<String, Object> info = sized == null || sized.rows().isEmpty() ? null : sized.rows().getFirst();
        if (info != null) {
            products.clear();
            tables.clear();
            Table measured = SizeFacts.table(info);
            if (measured != null) tables.add(measured);
            used.clear();
            evidence.forEach((ref, o) -> { if (o == sized) used.add(ref); });
        }
        if (rules.general()) points.removeIf(p -> SizeFacts.feels(p, info));
        boolean unclear = rules.photoSent() && features == null;   // 무엇인지 못 읽은 사진이면 찾은 상품을 보이지 않는다
        if (unclear) products.clear();
        List<Source> sources = new ArrayList<>();
        for (JsonNode s : a.path("sources")) if (ok.has("id", s.asString())) sources.add(new Source(s.asString(), null, null));
        evidence.forEach((ref, o) -> { if (used.contains(ref)) sources.add(new Source(rules.toolNames().getOrDefault(o.tool(), o.tool()), null, o.asOf().toString())); });
        String text = a.path("text").asString().strip();
        if (rules.forAdmin()) text = Periods.honest(text, evidence.values());   // 조회한 기간이 최근 7일이 아니면 "최근 7일"이라고 하지 않는다 (HX-18)
        Search search = found == null ? null : SearchAnswer.search(found, products.stream().map(Product::styleNo).toList(), found.hits().size());
        OutfitTurn outfits = last(evidence, OutfitTurn.class);
        List<Item> chosen = outfits == null ? null : outfits.sets().get(a.path("outfitSet").asString(""));
        if (outfits != null) {   // 코디의 사실은 서버가 이번 조건과 고른 옷으로 쓴다. 모델의 글은 맞는 문장만 note로 간다
            boolean unknown = chosen == null && !a.path("outfitSet").asString("").isEmpty();   // 없는 묶음 번호. 다른 것으로 몰래 바꾸지 않는다
            boolean first = chosen == null && !unknown && outfits.first() != null;   // 다시 물어도 고르지 않았다. 조건에 맞는 첫 묶음을 보이고 서버가 골랐다고 적는다
            if (first) chosen = outfits.sets().get(outfits.first());
            String asked = outfits.said() == null ? given : outfits.said(), language = ShopKo.tongue(given, outfits.said());   // 단추만 눌렀으면 마지막으로 쓴 글의 언어
            AiAnswer answer = new AiAnswer(unknown ? OutfitWords.unknown(language) : (first ? OutfitWords.serverChose(language) + " " : "") + OutfitWords.text(chosen, outfits, language, evidence.values()), List.of(), List.of(), List.of(), List.of(), List.of(), sources,
                    unknown ? List.of("Outfit") : List.of(), null, chosen == null ? OutfitWords.offer(outfits.offer(), language) : null, null, null, null, chosen == null ? outfits.state().carried() : outfits.state().pick(chosen), null, null, null)
                    .withNote(unknown || first ? null : OutfitWords.note(a.path("text").asString(), chosen, asked, evidence.values()));
            return first ? Origins.serverPicked(answer) : answer;
        }
        Choices choices = found != null && SearchAnswer.offered(found) != null ? SearchAnswer.offered(found) : rules.photo() ? PhotoWords.plain(asked(a.path("choices"), ok, found, search)) : asked(a.path("choices"), ok, found, search);
        if (rules.photo()) choices = ShopKo.say(tongue, choices);
        if (choices != null && (rules.voice() ? VoiceClaims.claims(choices.question()) : over(choices.question(), evidence, rules))) choices = null;
        BagPick pick = rules.voice() ? picked(evidence) : null;
        List<Action> actions = rules.voice() ? actions(a.path("actions"), ok, found, pick) : null;
        if (actions == null && rules.voice()) {
            missing.add("화면 동작");
            actions = List.of();
            text = "그 일은 말로 할 수 없어요. 화면에서 직접 눌러 주세요.";   // 하지 않은 일을 했다고 읽지 않게
        }
        if (rules.voice() && rules.voiceServerText()) {
            return VoiceWords.answer(products, found, actions, pick, missing.contains("화면 동작"));
        }
        if (noFacts) text = notReady;
        if (rules.photo()) {   // 모델이 쓴 표 제목과 확인할 점도 보이지 않는다
            tables.replaceAll(t -> new Table("", t.columns(), t.rows()));
            points.clear();
        }
        if (unclear) tables.clear();
        if (unclear) {   // 다시 찍어 달라는 말 아래에 조건 줄과 단추를 두지 않는다
            text = ShopKo.say(tongue, PhotoWords.UNCLEAR);
            search = null;
            choices = null;
        }
        else if (rules.photo()) {   // 사진 도우미의 글은 모두 서버의 문장이다: 같은 상품이라거나 사람을 말할 자리를 두지 않는다. 표의 값은 도구의 것이고 제목만 지운다
            text = products.isEmpty() ? ShopKo.say(tongue, tables.isEmpty() ? PhotoWords.NONE : PhotoWords.TABLE) : rules.photoSent() ? PhotoWords.line(features, found, tongue) : PhotoWords.found(found, tongue);
        }
        if (rules.voice() && !text.isEmpty()) {
            text = VoiceClaims.known(text, given, evidence.values(), ok::text);
            text = VoiceClaims.honest(text, actions.stream().map(Action::type).toList());
        }
        // 도우미가 할 수 있는 말이 아닌 문장, 기록과 이어지지 않는 끝난 일은 문장마다 뺀다. 사진 도우미의 글은 이미 서버의 문장이다
        if (rules.forAdmin() && !text.isEmpty()) {   // 관리자 답은 우리말 문장만
            String kept = Foreign.strip(text, evidence.values());
            foreign |= !kept.equals(text);
            Dropped.step("Foreign (우리말이 아닌 문장)", text, kept);
            if (kept.isEmpty() && foreign) text = Executions.ONLY_READ;
            else text = kept;
        }
        // 고객의 상품 찾기: 상품 정보에 있는 말로 쓴 문장만. 뺀 자리는 서버가 찾은 결과로 채운다
        if (!rules.forAdmin() && !rules.voice() && !rules.photo() && !rules.general() && !text.isEmpty() && (found != null || evidence.values().stream().noneMatch(Outcome::ok) && choices == null || a.has("outfitSet"))) {   // 스타일리스트가 옷 묶음 없이 상품 정보만 읽고 답할 때도 본다
            String about = CardFacts.kept(text, evidence.values(), found, products.stream().map(Product::styleNo).toList());
            String kept = about.isEmpty() && found != null ? ShopTalk.result(found) : ShopTalk.kept(about, given, evidence.values(), found);
            text = found != null && !kept.isEmpty() && !ok.text(kept) ? ShopTalk.result(found) : kept;
        }
        List<String> told = List.of();
        if (rules.forAdmin() && !text.isEmpty() && !text.equals(Executions.ONLY_READ)) {   // 기록의 상태를 말하는 자리는 서버가 쓴다
            Records.Told t = Records.tell(text, evidence, rules);
            told = t.lines();
            Dropped.step("Records (기록의 상태는 서버가 씀)", text, t.text());
            if (!t.text().equals(String.join(" ", text.split("(?<=[.!?。])\\s+|\\n")))) text = t.text().isEmpty() ? Executions.ONLY_READ : t.text();
        }
        if (rules.general() && !rules.voice() && NO_SIZES.matcher(text).find() && evidence.values().stream().noneMatch(o -> o.ok() && (o.rows() + " " + o.conditions()).toLowerCase(java.util.Locale.ROOT).matches("(?s).*(?:no |not |without )[a-z ]{0,20}measure.*"))) text = "";
        if (rules.assumes() && !text.isEmpty()) {   // "주문이 그대로라고 가정하면 매출이 같으려면 주문이 11.1% 늘어야"는 앞뒤가 어긋난다 (12-28 시험대 시뮬-1~3)
            String kept = SAME_QTY_BREAK_EVEN.matcher(text).replaceAll("");
            Dropped.step("SAME_QTY_BREAK_EVEN (어긋나는 가정)", text, kept);
            text = kept;
        }
        String echoed = null;
        boolean cut = false;
        if (rules.forAdmin() && !text.isEmpty() && !text.equals(Executions.ONLY_READ)) {   // 사람이 질문에 적은 수를 조회한 사실로 되돌려 말하지 않는다 (HX-34)
            List<String> kept = new ArrayList<>();
            for (String line : text.split("(?<=[.!?。])\\s+|\\n")) {
                // 아직 아무것도 조회하지 않고 되묻는 말은 사실을 말한 것이 아니다. 조회한 뒤의 물음은 그대로 본다
                String n = line.strip().endsWith("?") && evidence.isEmpty() ? null : ok.echoed(line);
                if (n == null || rules.assumes() && supposed(line, evidence.values())) kept.add(line);
                else if (rules.assumes()) cut = true;   // 가정으로 준 수를 있었던 일처럼 적은 문장만 뺀다. 가정에 "조회한 자료에 없는 수"라고 적지 않는다
                else if (echoed == null) echoed = n;
            }
            Dropped.step("echoed (질문에만 있는 수)", text, String.join("\n", kept));
            if (echoed != null || cut) text = kept.isEmpty() ? Executions.ONLY_READ : String.join("\n", kept);
            if (rules.assumes()) ok.assume();   // 위에서 남긴 문장의 가정을 아래의 수 검사가 다시 빼지 않게
        }
        Completion.Shown shown = rules.photo() || text.isEmpty() || text.equals(Executions.ONLY_READ) ? new Completion.Shown(text, false) : found != null && !rules.forAdmin() && text.equals(ShopTalk.result(found)) ? new Completion.Shown(text, false) : explains(evidence, rules) ? Completion.without(text, s -> over(s, evidence, rules)) : Completion.shown(text, evidence.values(), rules.labels(), s -> !rules.voice() && over(s, evidence, rules));
        boolean claimed = shown.removed(), advised = rules.general() && (!ok.text(text) || SizeFacts.feels(text, info));   // 사이즈를 권한 글은 한 문장만 빼지 않고 답 전체를 버린다 (치수-한계 B)
        Dropped.step(s -> over(s, evidence, rules) ? limit(s, evidence, rules) : "Completion (끝난 일로 읽힘)", text, shown.text());
        text = shown.text();
        // 버린 글의 자리는 서버가 상품 자료로 쓴다. 검사는 그대로이고, 버린 글과 함께 온 확인할 점과 되묻기도 보이지 않는다
        if (info != null && (advised || text.isEmpty() || !ok.text(text) || !Materials.supported(text, given + " " + sized.rows() + " " + sized.conditions()))) {
            points.clear();
            return new AiAnswer(SizeFacts.text(info, given), tables, links, points, drafts, products, sources, List.of());
        }
        if (claimed && text.isEmpty()) {
            boolean nothing = tables.isEmpty() && drafts.isEmpty() && products.isEmpty() && points.isEmpty() && choices == null;
            text = nothing ? rules.voice() ? "화면에서 확인해 주세요." : rules.say(Executions.ONLY_READ, "I can only look things up. Nothing has been added, ordered or changed.") : rules.say(SEE_BELOW, "Please see the details below.");
        }
        if (claimed) missing.add(rules.say("설명", "Explanation"));
        // 자료에 없는 수가 한 문장에 있다고 답 전체를 버리지 않는다. 표와 서버가 쓴 문장은 그대로 남고, 다 빠지면 아래에서 서버의 문장으로 바꾼다
        String partly = null;
        if (rules.forAdmin() && !noFacts && !text.isEmpty() && !text.equals(Executions.ONLY_READ) && !ok.text(text)) {
            Sentences.Kept k = Sentences.keep(text, s -> ok.text(s) && !over(s, evidence, rules));
            if (!k.text().isEmpty() && ok.text(k.text()) && !over(k.text(), evidence, rules)) {
                Dropped.step(s -> ok.text(s) ? "Sentences (이어진 문장)" : "Allowed (자료에 없는 값)", text, k.text());
                text = k.text();
                partly = k.notice();
            }
        }
        // 담자고 했지만 확인하지 못한 것이 있으면 모델의 "담을게요" 대신 서버가 되묻는다: 들은 말과 화면이 달라지지 않게
        if (pick != null && !pick.ready() && asksToAdd(a.path("actions"))) text = pick.asked() ? pick.question() : "담으려면 어떤 상품을 몇 개 담을지 말해 주세요.";
        else if (advised || !noFacts && !ok.text(text) || !rules.forAdmin() && !Materials.supported(text, given + " " + evidence.values().stream().filter(Outcome::ok).map(o -> o.rows() + " " + o.conditions()).toList()) || text.isEmpty()) {   // 음성은 위에서 서버의 문장으로 바꿨다
            if (tables.isEmpty() && drafts.isEmpty() && products.isEmpty() && points.isEmpty() && choices == null) {
                Dropped.step(s -> ok.text(s) ? "답 전체 (남은 것이 없음)" : "답 전체: Allowed (자료에 없는 값)", text, "");
                return null;
            }
            Dropped.step(s -> ok.text(s) ? "글 전체 (다른 문장 때문에 함께)" : "글 전체: Allowed (자료에 없는 값)", text, "");
            if (!text.isEmpty()) missing.add(rules.say("설명", "Explanation"));
            text = rules.say(SEE_BELOW, "Please see the details below.");
        }
        if (partly != null) text = text + "\n" + partly;
        if (foreign) text = text + "\n" + Foreign.NOTICE;
        if (!told.isEmpty()) text = text.equals(Executions.ONLY_READ) ? String.join("\n", told) : text + "\n" + String.join("\n", told);
        String period = rules.forAdmin() ? Records.period(given, evidence.values()) : null;
        if (period != null) missing.add(period);   // 회의실과 같은 자리: 물은 것을 다 답하지 못했다
        if (rules.assumes() && unsaidSameQty(text, evidence.values())) text = text + "\n주문이 그대로라고 가정한 금액이고 예측이 아닙니다.";
        // 조회한 날인데 "조회한 자료에 없는 수"라고 적지 않는다. 문장은 전처럼 빠졌으므로 뺐다고만 한다 (12-28 시험대 매출-6)
        if (echoed != null && !ok.readDay(echoed)) text = text + "\n" + Premise.note(echoed, evidence.values());
        else if (echoed != null && partly == null) text = text + "\n확인하지 못한 문장을 뺐습니다.";
        if (rules.forAdmin() && tables.isEmpty() && !noFacts) {
            // 글이 다 빠져 "아래 자료를"만 남았으면 볼 것이 있어야 한다: 조회한 줄을 표로 붙인다 (12-27 시험대 매출-3)
            boolean bare = text.startsWith(SEE_BELOW);
            Table rest = owed(text + "\n" + a.path("text").asString(""), missing.contains("설명") || partly != null, evidence, rules, ok);
            if (rest == null && bare) for (Outcome o : evidence.values()) {   // 나중에 읽은 것이 남는다. 이름표가 없어 표가 되지 않는 조회는 건너뛴다
                Table t = adminTable(JSON.createObjectNode(), o, true, evidence, rules, ok);
                if (t != null) rest = t;
            }
            if (bare && !rules.meeting()) text = (rest != null ? "AI가 쓴 설명은 조회한 자료와 맞지 않는 곳이 있어 뺐습니다. 조회한 것은 아래 표에 있습니다." : "AI가 쓴 설명은 조회한 자료와 맞지 않는 곳이 있어 뺐습니다. 다시 물어봐 주세요.") + text.substring(SEE_BELOW.length());
            if (rest != null) {
                tables.add(rest);
                if (!SAYS_TABLE.matcher(text).find()) text = text + "\n조회한 것은 아래 표에 있습니다.";
            } else if (SAYS_TABLE.matcher(text).find()) {   // 붙일 줄이 없으면 표를 말한 문장을 뺀다
                String left = String.join(" ", java.util.Arrays.stream(text.split("(?<=[.!?。])\\s+|\\n")).filter(x -> !SAYS_TABLE.matcher(x).find()).toList());
                text = !left.isBlank() ? left : evidence.values().stream().anyMatch(o -> o.ok() && !o.rows().isEmpty()) ? Executions.ONLY_READ : evidence.values().stream().anyMatch(Outcome::ok) ? "조회한 조건에 맞는 것이 없습니다." : Executions.ONLY_READ;
            }
        }
        if (rules.forAdmin() && !rules.meeting() && (partly != null || missing.contains("설명"))) {   // 뺀 문장에 있었을 전체의 값은 서버가 적는다
            String whole = WholeSum.of(text, evidence.values(), rules.labels());
            if (whole != null) text = text + "\n" + whole;
        }
        if (rules.forAdmin()) evidence.values().stream().filter(Outcome::ok).map(o -> new Source(rules.toolNames().getOrDefault(o.tool(), o.tool()), null, o.asOf() == null ? null : o.asOf().toString())).distinct().filter(x -> !sources.contains(x)).toList().forEach(sources::add);   // 표로 고르지 않은 조회도 답의 근거다
        text = commas(text);
        return new AiAnswer(text, tables, links, points, drafts, products, sources, missing, search, choices, actions, pick == null ? null : pick.pending(), features, null, null, null, claimed && !rules.forAdmin() ? new AiAnswer.Execution(Executions.NOT_EXECUTED, "Nothing has been added, ordered or changed.", List.of(), List.of()) : null);
    }

    private static final Pattern BARE = Pattern.compile("(?<![0-9A-Za-z.,-])([0-9]{4,15})(?= ?(?:원|건|개|명|장|벌|won))");

    /** 단위가 붙은 네 자리 넘는 수에 쉼표를 넣는다. 품번, 주문번호, 연도, 시각에는 이 단위가 붙지 않는다. 값은 바꾸지 않는다 */
    static String commas(String text) { return BARE.matcher(text).replaceAll(r -> String.format("%,d", new java.math.BigInteger(r.group(1)))); }

    /** 답이 JSON으로 읽히지 않는가 (중간에 끊긴 답) */
    static boolean broken(String raw) {
        if (raw == null) return true;
        try {
            return !JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).isObject();
        } catch (JacksonException e) {
            return true;
        }
    }

    /** 설계 기록을 읽은 답에 서버가 늘 붙이는 말. 모델이 빠뜨려도 한계가 보인다 */
    static final String RECORD_ONLY = "설계 기록에 적힌 내용입니다. 지금 코드와 DB가 그런지, 안전한지는 여기서 확인하지 않았습니다.";
    private static final Pattern DECISION = Pattern.compile("(?<![A-Za-z0-9-])(?!(?:SHA|AES|UTF|RSA|ISO|TLS|RFC|EAN|MD|KS)-)[A-Z]{1,3}-[0-9]{1,4}(?:-[0-9]{1,2})?(?![0-9-])");

    /** 이번에 찾거나 읽은 기록에 없는 결정 번호를 댔는가. 번호가 있으면 근거가 있어 보이므로 지어낸 번호는 그 문장째 뺀다 */
    private static boolean unread(String text, Map<String, Outcome> evidence) {
        if (text.contains("찾지 못")) return false;   // 물은 번호가 없다는 말
        return DECISION.matcher(text).results().anyMatch(m -> evidence.values().stream().noneMatch(o -> o.ok() && Pattern.compile("(?<![A-Za-z0-9-])" + Pattern.quote(m.group()) + "(?![0-9-])").matcher(String.valueOf(o.rows())).find()));
    }

    /** 이번에 설계 기록을 읽고 설명하는 답인가 (설계·아키텍처 검토만 그 도구를 가진다). 까닭과 지난 결정이 본업의 말이라 업무 자료의 답과 다르게 본다. 수는 그대로 맞댄다 */
    private static boolean explains(Map<String, Outcome> evidence, Rules rules) {
        return rules.forAdmin() && !rules.meeting() && evidence.values().stream().anyMatch(o -> o.ok() && o.tool().equals("read_doc") && !o.rows().isEmpty());
    }

    /** over가 막은 까닭의 이름. 기록에만 쓴다 */
    private static String limit(String text, Map<String, Outcome> evidence, Rules rules) {
        return Overreach.in(text) ? "Overreach (할 수 없는 말)" : Completion.unsupported(text, evidence.values(), rules.labels()) ? "Completion (끝난 일로 읽힘)" : "over의 나머지 (모두 통과, 이름, 관리자의 말)";
    }

    /** 하지 않은 일을 했다고 하거나, 관리자의 판단을 대신하거나, 확인하지 못한 것이 있는데 모두 통과했다고 하는 글 ({@link Overreach}) */
    private static boolean over(String text, Map<String, Outcome> evidence, Rules rules) {
        if (explains(evidence, rules)) return Overreach.explaining(text) || unread(text, evidence) || Overreach.allPassed(text) && evidence.values().stream().noneMatch(o -> o.ok() && "정상".equals(o.summary().get("verdict")))
                || KOREAN_NAME.matcher(text).results().anyMatch(m -> evidence.values().stream().noneMatch(o -> (o.rows() + " " + o.summary()).contains(m.group())));
        return Overreach.in(text) || !rules.forAdmin() && Promises.unfounded(text.replaceAll("(?i)\\bthe only (?=\\w+ made of )", "the "), evidence.values()) || Completion.unsupported(text, evidence.values(), rules.labels()) || rules.forAdmin() && (Overreach.acted(text) || Promises.unfounded(text, evidence.values()) || otherTopic(text, evidence.values()) || Totals.partAsWhole(text, evidence.values()) || KOREAN_NAME.matcher(text).results().anyMatch(m -> evidence.values().stream().noneMatch(o -> (o.rows() + " " + o.summary()).contains(m.group()))) || contradicts(text, evidence.values()) || otherRow(text, evidence.values()) || unmarked(text, evidence.values()) || Overreach.judged(assumed(text, evidence.values()))
                || Overreach.allPassed(text) && evidence.values().stream().noneMatch(o -> o.ok() && "정상".equals(o.summary().get("verdict"))));
    }

    /** 말의 주제 → 그 수를 읽는 조회. 이 말과 함께 적은 건수와 금액은 그 조회의 것이어야 한다 (HX-4) */
    private static final Map<String, Set<String>> TOPICS = Map.of("결제 ?예외|환불 ?예외|결제와 환불", Set.of("payment_exceptions", "today_todo"), "출고(?:가|이)? ?(?:멈|정체)|멈춘 출고", Set.of("shipment_stalls", "today_todo"), "공급 ?기한", Set.of("supply_deadlines", "today_todo"),
            "보류", Set.of("hold_reasons", "supply_deadlines", "today_todo", "shipment_stalls"), "재고 ?예외", Set.of("stock_exceptions", "today_todo", "data_checks"), "가입", Set.of("member_stat", "attribution_stat"));

    private static boolean otherTopic(String text, Collection<Outcome> evidence) {
        for (String s : Amounts.spelledOut(NumberWords.digits(text)).split("(?<=[.!?。])\\s+|\\n|, |(?<=고)(?<!출고|재고|창고|입고|광고|사고|신고|경고|최고|참고) ")) {    
            List<Set<String>> about = TOPICS.entrySet().stream().filter(e -> Pattern.compile(e.getKey()).matcher(s).find()).map(Map.Entry::getValue).toList();
            boolean refund = Pattern.compile("환불 ?(?:금액|액|합계)").matcher(s).find();
            if (about.isEmpty() && !refund) continue;
            Set<BigDecimal> mine = new HashSet<>();
            for (Outcome o : evidence) {
                if (!o.ok() || !about.isEmpty() && about.stream().noneMatch(a -> a.contains(o.tool()))) continue;
                mine.add(Allowed.number(String.valueOf(o.totalCnt())));
                mine.add(Allowed.number(String.valueOf(o.rows().size())));
                java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary())).forEach(r -> r.forEach((k, v) -> {
                    if (v instanceof Number n && (!about.isEmpty() || k.matches("(?i).*(?:refund|cancel).*") || o.tool().equals("payment_exceptions"))) mine.add(Allowed.number(new BigDecimal(n.toString()).abs().toPlainString()));
                }));
            }
            Matcher m = MEASURED.matcher(CODE.matcher(s).replaceAll(" "));
            while (m.find()) if (!mine.contains(Allowed.number(m.group(1)))) return true;
        }
        return false;
    }

    private static final Pattern LIMIT_KEPT = Pattern.compile("한도(?:를|는|도)? ?(?:넘지 않|넘기지 않|초과하지 않|지켰|지킵)|한도 ?(?:안|이내|범위)(?:에|의|입|이)"), ACTUAL = Pattern.compile("실제|실적|(?:였|이었|했|됐|늘었|팔렸|올렸)습니다"),
            NORMAL = Pattern.compile("정상|통과|문제(?:가|는)? ?없|이상(?:이|은)? ?없"), VIOLATED = Pattern.compile("위반");

    private static final Pattern ASSUMED = Pattern.compile("가정|원가율");
    /** 이 글에 든, 주문이 그대로라고 가정해 계산한 금액(sameQty로 시작하는 칸). 비율은 할인율과 같은 수일 수 있어 보지 않는다 */
    private static List<BigDecimal> assumedAmounts(String s, Collection<Outcome> evidence) {
        Set<BigDecimal> same = new HashSet<>();
        for (Outcome o : evidence) if (o.ok()) o.rows().forEach(r -> r.forEach((k, v) -> { if (k.matches("sameQty.*Amt") && v instanceof Number n) same.add(Allowed.number(new BigDecimal(n.toString()).abs().toPlainString())); }));
        return same.isEmpty() ? List.of() : MEASURED.matcher(CODE.matcher(Amounts.spelledOut(s)).replaceAll(" ")).results().map(m -> Allowed.number(m.group(1))).filter(same::contains).toList();
    }

    /** 그 금액을 말하면서 가정을 밝히지 않았는가. 바로 앞 문장에서 밝혔으면 된다 */
    private static boolean unsaidSameQty(String text, Collection<Outcome> evidence) {
        String before = "";
        for (String s : text.split("(?<=[.!?。])\\s+|\\n")) {
            if (!assumedAmounts(s, evidence).isEmpty() && !SAME_QTY.matcher(before + s).find()) return true;
            before = s;
        }
        return false;
    }

    /** 매출이 그대로이려면 늘어야 하는 주문을 말하면서 그 바로 앞에 붙인 "주문이 그대로라고 가정하면". 뒤에 금액을 말하는 문장은 맞는 말이라 걸리지 않는다 */
    private static final Pattern SAME_QTY_BREAK_EVEN = Pattern.compile("주문(?:량)?[이은] 그대로(?:라고 (?:가정)?하면|라면|이면),?\\s+(?:매출[이은]? [^.,0-9]{0,20}같[고으][^.,0-9]{0,3},\\s*)?"
            + "(?=(?:\\S+ 안은 )?(?:매출[이을] [^.,0-9]{0,12}려면|주문(?:량)?이 [0-9.]+% (?:더 )?늘어야))");
    private static final Pattern SAME_QTY = Pattern.compile("그대로|가정|같다면|같다고");
    private static final Pattern ASKS = Pattern.compile("(?:[?]|(?:주세요|(?:가정|가정이|원가율|원가율이|주문량|주문량이|기간|기간이|품번|품번이|값|값이) (?:꼭 |더 |함께 )?필요합니다|(?:알|구할|계산할|말할|말씀드릴|답할) 수(?:는|가|도)? 없습니다|(?:계산|답|설명)\\S* ?(?:하겠습니다|드리겠습니다|드릴게요)|계산할 수 있습니다)[.]?)\\s*$"),
            HAPPENED = Pattern.compile("실제|실적|(?<!계산)[았었했됐였렸졌랐췄왔꿨]습니다|고 있습니다|추세|증가세|감소세");

    /** 질문의 수를 가정으로 적은 문장인가. 계산하기 전에는 되묻거나 못 한다는 말만 된다: "10% 내리면 매출도 10% 줄어듭니다"는 계산하지 않은 값이다 */
    private static boolean supposed(String line, Collection<Outcome> evidence) {
        return evidence.stream().anyMatch(o -> o.ok() && !o.rows().isEmpty()) ? SUPPOSED.matcher(line).find() || !HAPPENED.matcher(line).find() : ASKS.matcher(line).find();
    }

    /** 가정으로 말한 문장: "10% 내리면", "20% 늘어난다고 가정하면" */
    private static final Pattern SUPPOSED = Pattern.compile("가정|(?:[하이리]|으|나|르|다)면(?!서)|다고 (?:하|보|할)|(?<!(?:았|었|했|렸|됐|였|졌)을 ?)때(?!문)");

     
    private static boolean unmarked(String text, Collection<Outcome> evidence) {
        List<Outcome> profit = evidence.stream().filter(o -> o.ok() && o.tool().equals("assumed_profit")).toList();
        if (profit.isEmpty()) return false;
        Set<BigDecimal> assumed = new HashSet<>(), real = new HashSet<>();
        for (Outcome o : evidence) if (o.ok()) java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary())).forEach(r -> r.forEach((k, v) -> {
            if (v instanceof Number n) (k.startsWith("assumed") ? assumed : real).add(Allowed.number(new BigDecimal(n.toString()).abs().toPlainString()));
        }));
        assumed.removeAll(real);
        for (String s : text.split("(?<=[.!?。])\\s+|\\n")) if (!ASSUMED.matcher(s).find()) {
            Matcher m = MEASURED.matcher(CODE.matcher(s).replaceAll(" "));
            while (m.find()) if (assumed.contains(Allowed.number(m.group(1)))) return true;
        }
        return false;
    }

    /** 원가 자료가 없어 이익의 금액은 말하지 못하지만, 가정이라고 밝힌 계산은 말할 수 있다. 그 문장의 "이익"만 판단하는 검사에서 뺀다 */
    private static String assumed(String text, Collection<Outcome> evidence) {
        if (evidence.stream().noneMatch(o -> o.ok() && o.tool().equals("assumed_profit"))) return text;
        return java.util.Arrays.stream(text.split("(?<=[.!?。\\n])")).map(s -> ASSUMED.matcher(s).find() ? s.replaceAll("(?:매출총)?이익(?!률)", "계산값").replaceAll("매출총이익률|이익률", "계산한 비율") : s).collect(java.util.stream.Collectors.joining());
    }

    /** 조회한 줄과 반대로 말하는가: 넘은 한도를 지켰다고, 계산한 값을 실적이라고, 위반이 있는 검사를 정상이라고 (HX-3) */
    private static boolean contradicts(String text, Collection<Outcome> evidence) {
        for (String s : text.split("(?<=[.!?。])\\s+|\\n")) for (Outcome o : evidence) {
            if (!o.ok()) continue;
            if (LIMIT_KEPT.matcher(s).find() && java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary())).anyMatch(r -> over(r))) return true;
            if (o.tool().startsWith("simulate") && ACTUAL.matcher(s).find() && MEASURED.matcher(CODE.matcher(s).replaceAll(" ")).results().map(m -> Allowed.number(m.group(1))).anyMatch(n -> o.rows().stream().anyMatch(r -> r.entrySet().stream().anyMatch(e -> e.getKey().matches("projected.*|salesDiff.*|afterCost.*|stockLimited.*") && e.getValue() instanceof Number v && Allowed.number(new BigDecimal(v.toString()).abs().toPlainString()).equals(n))))) return true;
            if (o.tool().startsWith("simulate") && ACTUAL.matcher(s).find() && !s.contains("가정") && !assumedAmounts(s, List.of(o)).isEmpty()) return true;   // 주문이 그대로라고 가정한 금액을 실적이라고
            for (Map<String, Object> r : o.rows()) if (about(s, r, evidence)) {
                if (NORMAL.matcher(s).find() && !s.matches(".*(?:정상(?:이|은|으로)? ?(?:아니|아닙|볼 수 없)|않).*") && !"정상".equals(r.get("verdict"))) return true;
                if (VIOLATED.matcher(s).find() && !s.matches(".*(?:없|않|0 ?건).*") && (r.get("violatedCnt") != null ? r.get("violatedCnt") : r.get("violationCnt")) instanceof Number v && v.longValue() == 0) return true;
            }
        }
        return false;
    }

    /** 이 문장이 그 줄의 작업이나 자료 영역을 말하는가. 작업 이름을 말한 문장("재고 대사는")은 영역("재고")의 말로 보지 않는다 */
    private static boolean about(String s, Map<String, Object> r, Collection<Outcome> evidence) {
        if (r.get("jobNm") instanceof String job) return s.contains(job);
        return r.get("area") instanceof String area && r.get("verdict") != null && java.util.Arrays.stream(area.split("[과와] ")).anyMatch(s::contains)
                && evidence.stream().filter(Outcome::ok).flatMap(o -> o.rows().stream()).noneMatch(x -> x.get("jobNm") instanceof String job && s.contains(job));
    }

    private static boolean over(Map<String, Object> r) {
        Object v = r.get("overLimit");
        return Boolean.TRUE.equals(v) || "예".equals(v) || "Y".equals(v) || r.get("overLimitStyleCnt") instanceof Number n && n.longValue() > 0 || r.get("newPrices") instanceof List<?> l && l.stream().anyMatch(x -> x instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("overLimit")));
    }

    /** 우리말로 지은 상품 이름. 상품 이름은 영어라, 소재나 모양을 붙인 우리말 이름은 자료에 그대로 있을 때만 (HX-6) */
    private static final Pattern KOREAN_NAME = Pattern.compile("(?:캐시미어|트렌치|울|양모|가죽|스웨이드|데님|실크|린넨|면|벨벳|패딩|퀼팅|벨티드|더블|싱글|오버사이즈|크롭|롱|숏|플리츠|체크|스트라이프|케이블|터틀넥|첼시|앵클|크로스|토트|숄더) ?(?:트렌치 ?)?(?:코트|재킷|자켓|니트|셔츠|블라우스|바지|팬츠|스커트|원피스|드레스|부츠|스니커즈|로퍼|가방|백|점퍼|가디건|스웨터|조끼|베스트)(?![가-힣]*(?:류|별))");
    /** 치수가 없다는 말. 치수를 읽는 조회가 없다고 했을 때만 */
    private static final Pattern NO_SIZES = Pattern.compile("(?i)\\b(?:no|without|(?:do(?:es)?|did)(?: not|n['’]t) have|lacks?)\\b[^.!?]{0,20}\\bmeasurements?|\\bmeasurements? (?:is|are)(?: not|n['’]t)\\b");
    private static final Pattern MEASURED = Pattern.compile("([0-9][0-9,]*(?:[.][0-9]+)?) ?(?:%|원|장|개(?!월)|건|명|벌|켤레|위(?![가-힣]*반))");

    /** 품번이나 요청 번호 하나를 말하면서 다른 줄의 수를 붙였는가. 색과 사이즈까지 적었으면 그 줄의 수여야 한다. 합계는 그 번호의 줄을 더한 것이면 된다 (셋째 판) */
    private static boolean otherRow(String text, Collection<Outcome> evidence) {
        for (String s : Amounts.spelledOut(NumberWords.digits(text)).split("(?<=[.!?。])\\s+|\\n")) {
            List<String> codes = CODE.matcher(s).results().map(java.util.regex.MatchResult::group).distinct().toList();
            Matcher m = MEASURED.matcher(CODE.matcher(s).replaceAll(" "));
            if (codes.isEmpty() || !m.find()) continue;
            List<Map<String, Object>> rows = new ArrayList<>();
            boolean known = false;
            for (Outcome o : evidence) {
                if (!o.ok()) continue;
                List<Map<String, Object>> mine = o.rows().stream().filter(r -> codes.stream().anyMatch(r::containsValue)).toList();
                known |= !mine.isEmpty();
                // 색이나 사이즈처럼 짧은 값을 적었으면 그 값이 든 줄만
                for (String k : List.of("color", "size", "warehouse")) {
                    List<Map<String, Object>> near = mine.stream().filter(r -> r.get(k) instanceof String v && Pattern.compile("(?<![A-Za-z0-9가-힣])" + Pattern.quote(v) + "(?![A-Za-z0-9])").matcher(s).find()).toList();
                    if (!near.isEmpty()) mine = near;
                }
                rows.addAll(mine);
                // 번호로 걸러 조회했거나 그 번호가 요약에 있으면 요약의 수도 그 번호의 것이다
                if (codes.stream().anyMatch(c -> o.conditions().containsValue(c) || o.summary().containsValue(c)) || mine.size() == o.rows().size() && !mine.isEmpty()) rows.add(o.summary());
            }
            if (!known) continue;   // 요약에만 있는 번호는 다른 검사가 본다
            Set<BigDecimal> mine = new HashSet<>();
            Map<String, BigDecimal> sums = new java.util.HashMap<>();
            for (Map<String, Object> r : rows) r.forEach((k, v) -> {
                if (v instanceof Number n) {
                    BigDecimal d = new BigDecimal(n.toString());
                    mine.add(Allowed.number(d.abs().toPlainString()));
                    sums.merge(k, d, BigDecimal::add);
                } else if (v instanceof String t && t.length() < 40) NUMBER.matcher(CODE.matcher(t).replaceAll(" ")).results().forEach(x -> mine.add(Allowed.number(x.group())));
            });
            sums.values().forEach(d -> mine.add(Allowed.number(d.abs().toPlainString())));
            for (int n = 1; n <= rows.size(); n++) mine.add(BigDecimal.valueOf(n).stripTrailingZeros().scale() < 0 ? BigDecimal.valueOf(n).stripTrailingZeros().setScale(0) : BigDecimal.valueOf(n));
            do {
                BigDecimal n = Allowed.number(m.group(1));
                if (!mine.contains(n) || m.group().endsWith("위") && rows.stream().anyMatch(r -> r.get("rank") != null) && rows.stream().noneMatch(r -> r.get("rank") instanceof Number k && Allowed.number(k.toString()).equals(n))) return true;
            } while (m.find());
        }
        return false;
    }

    private static final Set<String> PICK_KEYS = Set.of("picks", "tables", "links", "note"), PICK = Set.of("item", "styleNo", "ref", "row"), PICK_TABLE = Set.of("ref", "columns", "rows");

    /**
     * 글을 쓰지 않는 도우미의 답. 정해 둔 모양이 아니면 null이고 그 실행은 형식 오류로 끝난다: 글이 든 칸이 하나라도 있으면 모양이 다른 것이다.
     * 모르는 항목, 이번 실행에서 읽지 않은 자료, 그 자료에 없는 품번은 버린다. 화면의 글은 모두 {@link AiPhrases}가 쓴 것이다.
     */
    public static AiAnswer readPicks(String raw, Map<String, Outcome> evidence, Rules rules, AiPhrases phrases) { return readPicks(raw, null, evidence, rules, phrases); }

    public static AiAnswer readPicks(String raw, String question, Map<String, Outcome> evidence, Rules rules, AiPhrases phrases) { return readPicks(raw, question, evidence, rules, phrases, !evidence.isEmpty()); }

    /**
     * @param question 이번에 물은 글. 서버가 질문만 보고 먼저 말할 것이 있는지 본다
     * @param looked 도구를 하나라도 불렀는지. 자료에는 성공한 조회만 있어 따로 받는다
     */
    public static AiAnswer readPicks(String raw, String question, Map<String, Outcome> evidence, Rules rules, AiPhrases phrases, boolean looked) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!a.isObject() || !a.path("picks").isArray() || !only(a, PICK_KEYS)) return null;
        for (String k : List.of("tables", "links")) if (a.has(k) && !a.path(k).isArray()) return null;
        for (JsonNode p : a.path("picks")) {
            if (!p.isObject() || !only(p, PICK) || !p.path("item").isString()) return null;
            for (String k : List.of("styleNo", "ref")) if (p.has(k) && !p.path(k).isNull() && !p.path(k).isString()) return null;
            if (p.has("row") && !p.path("row").isNull() && !p.path("row").isIntegralNumber()) return null;
        }
        for (JsonNode t : a.path("tables")) if (!t.isObject() || !only(t, PICK_TABLE)) return null;
        for (JsonNode l : a.path("links")) if (!l.isString()) return null;
        if (a.has("note") && !a.path("note").isNull() && !a.path("note").isString()) return null;

        Map<String, AiPhrases.Item> items = new java.util.LinkedHashMap<>();
        phrases.items().forEach(i -> items.put(i.code(), i));
        List<AiPhrases.Pick> picks = new ArrayList<>();
        int unknown = 0;
        for (JsonNode p : a.path("picks")) {
            AiPhrases.Item i = items.get(p.path("item").asString());
            String no = p.path("styleNo").asString(null), ref = p.path("ref").asString(null);
            Outcome o = ref == null ? null : evidence.get(ref);
            Integer row = p.path("row").isIntegralNumber() && p.path("row").canConvertToInt() ? Integer.valueOf(p.path("row").asInt()) : null;
            boolean stray = p.path("row").isIntegralNumber() && (row == null || o == null || row < 0 || row >= o.rows().size() || no != null && !no.equals(o.conditions().get("styleNo")) && !o.rows().get(row).containsValue(no));   // 없는 줄이거나 다른 상품의 줄. 상품 하나를 조회한 도구는 품번이 줄이 아니라 조건에 있다
            if (i == null || i.needsData() && (o == null || !o.ok() || stray || no != null && !holds(o, no))) {
                unknown++;
                Dropped.line("고른 항목: " + (i == null ? "없는 항목" : "자료나 줄이 맞지 않음"), p.toString());
                continue;
            }
            AiPhrases.Pick x = i.needsData() ? new AiPhrases.Pick(i.code(), no, ref, row) : new AiPhrases.Pick(i.code(), null, null);
            if (picks.size() < AiPhrases.MAX && picks.stream().noneMatch(y -> y.item().equals(x.item()) && java.util.Objects.equals(y.styleNo(), x.styleNo()) && java.util.Objects.equals(y.row(), x.row()))) picks.add(x);
        }
        // 서버가 더하는 것은 개수의 한도를 받지 않는다: 많이 골라서 상태를 밀어내지 못하게
        for (AiPhrases.Pick x : phrases.along(List.copyOf(picks), evidence)) if (picks.stream().noneMatch(y -> y.item().equals(x.item()) && java.util.Objects.equals(y.styleNo(), x.styleNo()) && java.util.Objects.equals(y.ref(), x.ref()) && (x.row() == null || java.util.Objects.equals(y.row(), x.row())))) picks.add(x);
        List<String> order = List.copyOf(items.keySet()), said = new ArrayList<>(), missing = new ArrayList<>();
        picks.sort(java.util.Comparator.comparingInt(x -> order.indexOf(x.item())));
        List<AiPhrases.Pick> written = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (AiPhrases.Pick x : picks) {
            String s = phrases.write(x, x.ref() == null ? null : evidence.get(x.ref()));
            if ("".equals(s)) {
                written.add(x);
                continue;
            }
            if (s == null || s.isBlank()) {
                missing.add(items.get(x.item()).name());
                continue;
            }
            if (!said.contains(s)) said.add(s);
            written.add(x);
            if (x.ref() != null) used.add(x.ref());
        }
        AiPhrases.Both both = phrases.together(List.copyOf(picks), evidence);
        said.addAll(0, both.first());
        said.addAll(both.last());
        if (!both.equals(AiPhrases.Both.NONE)) evidence.forEach((ref, o) -> { if (o.ok()) used.add(ref); });
        if (!missing.isEmpty() && !said.isEmpty()) said.add("답하지 못한 것: " + String.join(", ", missing.stream().distinct().toList()));
        if (unknown > 0) missing.add("자료에서 확인되지 않은 항목 " + unknown + "개");

        List<Table> tables = new ArrayList<>();
        Allowed ok = new Allowed("", evidence.values());
        for (JsonNode t : a.path("tables")) {
            Table x = table(t, evidence, rules, ok);
            if (x == null) continue;
            String ref = t.path("ref").asString(), tool = evidence.get(ref).tool();
            tables.add(new Table(rules.toolNames().getOrDefault(tool, tool), x.columns(), x.rows(), x.rowPaths(), x.note()));
            used.add(ref);
        }
        List<Source> sources = new ArrayList<>();
        evidence.forEach((ref, o) -> { if (used.contains(ref)) sources.add(new Source(rules.toolNames().getOrDefault(o.tool(), o.tool()), null, o.asOf().toString())); });
        List<String> first = question == null ? List.of() : phrases.onQuestion(question);
        said.addAll(0, first);
        if (said.isEmpty()) said.add(phrases.nothing(looked));
        said.remove(AiPhrases.HUMAN);
        said.add(AiPhrases.HUMAN);
        return new AiAnswer(String.join("\n", said), tables, links(a, rules), phrases.checkPoints(evidence), List.of(), List.of(), sources, missing.stream().distinct().toList()).withPicks(written).withNote(written.isEmpty() || !a.path("note").isString() ? null : com.shop.ai.agent.AdminNote.kept(a.path("note").asString(), evidence.values()));
    }

    private static boolean only(JsonNode o, Set<String> keys) { return o.properties().stream().allMatch(e -> keys.contains(e.getKey())); }

    /** 그 품번이 이 자료의 것인지: 줄에 있거나 그 품번으로 조회한 것 */
    private static boolean holds(Outcome o, String styleNo) {
        return styleNo.equals(o.conditions().get("styleNo")) || styleNo.equals(o.summary().get("styleNo")) || o.rows().stream().anyMatch(r -> styleNo.equals(r.get("styleNo")));
    }

    private static List<Link> links(JsonNode a, Rules rules) {
        List<Link> out = new ArrayList<>();
        for (JsonNode l : a.path("links")) for (AiScreen s : AiScreen.values())
            if (s.name().equals(l.asString()) && rules.menus().contains(s.menu + ":READ")) out.add(new Link(s.label, s.path));
        return out.stream().distinct().toList();
    }

    /** 마지막으로 성공한 상품 찾기. 도구를 여러 번 불렀으면 부른 차례로 뒤의 것 */
    private static Result found(Map<String, Outcome> evidence) {
        SearchAnswer.Turn t = last(evidence, SearchAnswer.Turn.class);
        return t == null ? null : t.result();
    }

    private static Outcome lastOf(Map<String, Outcome> evidence, String tool) {
        return evidence.entrySet().stream().filter(e -> e.getValue().ok() && e.getValue().tool().equals(tool)).max(java.util.Comparator.comparingInt(e -> Integer.parseInt(e.getKey().replaceAll("[^0-9]", "")))).map(Map.Entry::getValue).orElse(null);
    }

    private static BagPick picked(Map<String, Outcome> evidence) { return last(evidence, BagPick.class); }

    private static <T> T last(Map<String, Outcome> evidence, Class<T> type) {
        return evidence.entrySet().stream().filter(e -> e.getValue().ok() && type.isInstance(e.getValue().state()))
                .max(java.util.Comparator.comparingInt(e -> Integer.parseInt(e.getKey().replaceAll("[^0-9]", "")))).map(e -> type.cast(e.getValue().state())).orElse(null);
    }

    private static boolean asksToAdd(JsonNode actions) { return actions.valueStream().anyMatch(n -> n.path("type").asString("").equals("ADD_TO_BAG")); }

    /**
     * 모델이 고른 동작에 서버가 값을 채운다. 하나라도 틀리면 null이고 모두 버린다: 일부만 하면 고객이 들은 말과 화면이 달라진다.
     * 담을 SKU와 수량은 choose_item이 확인한 것뿐이다. 고객이 담아 달라고 하지 않았거나 살 수 없으면 담기를 뺀다
     */
    private static List<Action> actions(JsonNode a, Allowed ok, Result found, BagPick pick) {
        if (a.size() > MAX_ACTIONS) return null;
        List<Action> out = new ArrayList<>();
        for (JsonNode n : a) {
            String type = n.path("type").asString(""), no = n.path("styleNo").asString(null);
            boolean mine = pick != null && (no == null || no.equals(pick.styleNo()));
            Hit hit = found == null || no == null ? null : SearchAnswer.hit(found, no);
            Action x = switch (type) {
                case "HIGHLIGHT", "OPEN_PRODUCT" -> no != null && ok.has("styleNo", no) ? new Action(type, no, mine ? pick.colorCd() : hit == null ? null : hit.colorCd(), null, null, null) : null;
                case "SELECT_COLOR" -> mine && pick.colorCd() != null ? new Action(type, pick.styleNo(), pick.colorCd(), null, null, null) : null;
                case "SELECT_SIZE" -> mine && pick.skuId() != null ? new Action(type, pick.styleNo(), null, pick.skuId(), null, null) : null;
                case "ADD_TO_BAG" -> mine ? new Action(type, pick.styleNo(), null, pick.skuId(), pick.qty(), pick.needs()) : null;
                case "OPEN_BAG", "OPEN_CHECKOUT" -> new Action(type, null, null, null, null, null);
                default -> null;
            };
            if (x == null) return null;
            if (type.equals("ADD_TO_BAG") && (!pick.asked() || pick.problem() != null || pick.skuId() == null || pick.needs().contains("PRODUCT"))) continue;
            if (out.stream().noneMatch(y -> y.type().equals(type))) out.add(x);
        }
        return out;
    }

    /** 그 상품들의 줄만 남긴 자료 */
    private static List<Outcome> about(Set<String> nos, Map<String, Outcome> evidence) {
        return evidence.values().stream().filter(Outcome::ok).map(o -> new Outcome(o.tool(), null, Map.of(), null, null, null, o.asOf(), o.rows().stream().filter(r -> r.get("styleNo") instanceof String no && nos.contains(no)).toList(), Map.of(), Map.of(), 1, false))
                .filter(o -> !o.rows().isEmpty()).toList();
    }

    /** 까닭은 그 상품의 줄에 있는 숫자와 소재만 말할 수 있다. 다른 상품의 값을 붙이면 뺀다 */
    private static boolean reason(String styleNo, String why, Map<String, Outcome> evidence) {
        List<Outcome> own = about(Set.of(styleNo), evidence);
        return new Allowed("", own).text(why) && Materials.supported(why, own.stream().map(Outcome::rows).toList().toString());
    }

    /** 모델이 낸 질문 하나와 단추 2~5개. 우리 값이 아닌 단추는 빼고, 둘보다 적게 남으면 묻지 않는다 */
    private static Choices asked(JsonNode c, Allowed ok, Result found, Search search) {
        String question = c.path("question").asString("").strip();
        if (question.isEmpty() || question.length() > 200 || !ok.text(question)) return null;
        List<Button> out = new ArrayList<>();
        for (JsonNode o : c.path("options")) {
            Button b = SearchAnswer.proposed(out.size() + 1, o.path("kind").asString(""), o.path("value").asString(""), found == null ? Map.of() : found.categories());
            if (b != null && out.size() < ProductSearch.OPTIONS && (!b.kind().equals("TEXT") || ok.text(b.label())) && out.stream().noneMatch(x -> x.label().equals(b.label()))) out.add(b);
        }
        return out.size() < 2 ? null : new Choices(question, out, search == null ? SearchState.EMPTY.conditionHash() : search.state().conditionHash());
    }

    /** 고객 도구마다, 회원이 말한 치수나 사이즈를 되짚을 수 있는 칸. 옷 실측은 공개 값이지만 고른 한 줄의 값은 그 사이즈를 알려 준다. 답을 검사할 때만 쓰고 근거로 저장하지 않는다 (조건 6) */
    private static final Map<String, java.util.Set<String>> NOT_KEPT = Map.of("compare_products", java.util.Set.of("size", "measurements"),
            "find_products", java.util.Set.of("sizesInStock"), "choose_item", java.util.Set.of("size", "sizeOptions", "qty"));

    /** 답의 표가 고른 줄만: 자료 번호 → 줄 번호와 값. 근거로 저장한다. 답 하나에 50줄까지 */
    public static Map<String, List<Map<String, Object>>> usedRows(String raw, Map<String, Outcome> evidence) {
        Map<String, List<Map<String, Object>>> out = new java.util.LinkedHashMap<>();
        int left = 50;
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return out;   // 읽을 수 없는 답 대신 서버가 무엇을 조회하지 못했는지만 적은 것
        }
        for (JsonNode t : a.path("tables")) {
            Outcome o = evidence.get(t.path("ref").asString());
            if (o == null) continue;
            for (JsonNode r : t.path("rows")) {
                int i = r.asInt(-1);
                if (i < 0 || i >= o.rows().size() || left-- <= 0) continue;
                Map<String, Object> values = new java.util.LinkedHashMap<>();
                for (JsonNode c : t.path("columns")) if (o.rows().get(i).containsKey(c.asString()) && !NOT_KEPT.getOrDefault(o.tool(), java.util.Set.of()).contains(c.asString())) values.put(c.asString(), o.rows().get(i).get(c.asString()));
                out.computeIfAbsent(t.path("ref").asString(), k -> new ArrayList<>()).add(Map.of("row", i, "values", values));
            }
        }
        // 고른 항목의 문장은 그 자료의 줄로 쓴 것이다
        for (JsonNode p : a.path("picks")) {
            String ref = p.path("ref").asString(null), no = p.path("styleNo").asString(null);
            Outcome o = ref == null ? null : evidence.get(ref);
            if (o == null || !o.ok()) continue;
            List<Map<String, Object>> kept = out.computeIfAbsent(ref, k -> new ArrayList<>());
            for (int i = 0; i < o.rows().size() && left > 0; i++) {
                int at = i;
                Map<String, Object> r = o.rows().get(i);
                if (no != null && r.get("styleNo") != null && !no.equals(r.get("styleNo")) || kept.stream().anyMatch(x -> x.get("row").equals(at) && ((Map<?, ?>) x.get("values")).size() == r.size())) continue;
                kept.add(Map.of("row", i, "values", new java.util.LinkedHashMap<>(r)));
                left--;
            }
        }
        return out;
    }

    private static boolean wellFormed(JsonNode a) {
        if (!a.isObject() || !a.path("text").isString()) return false;
        for (Map.Entry<String, JsonNode> e : a.properties()) {
            if (!KEYS.contains(e.getKey())) return false;
            if (e.getKey().equals("text")) continue;
            if (e.getKey().equals("choices") || e.getKey().equals("imageFeatures")) {
                if (!e.getValue().isObject() && !e.getValue().isNull()) return false;
                continue;
            }
            if (e.getKey().equals("outfitSet")) {
                if (!e.getValue().isString() && !e.getValue().isNull()) return false;
                continue;
            }
            if (!e.getValue().isArray()) return false;
            Set<String> child = CHILD_KEYS.get(e.getKey());
            for (JsonNode x : e.getValue()) {
                if (child == null ? !x.isString() : !x.isObject()) return false;
                if (child != null) for (Map.Entry<String, JsonNode> y : x.properties()) if (!child.contains(y.getKey())) return false;
            }
        }
        return true;
    }

    /** 자료 번호, 칸, 줄 번호가 하나라도 이번 실행의 것이 아니면 표를 통째로 뺀다 */
    /** 조회한 줄이 없는 것을 가리킨 표. 0건이라 보일 것이 없는 것이지 빠진 것이 아니다 */
    private static boolean empty(JsonNode t, Map<String, Outcome> evidence) {
        Outcome o = evidence.get(t.path("ref").asString(""));
        return o != null && o.ok() && o.rows().isEmpty();
    }

    private static final int TABLE_COLUMNS = 7, TABLE_ROWS = 10;
    private static final Map<String, String> COLOR_OF = Map.of("size", "color", "sizeNm", "colorNm");

    private static boolean plain(Outcome o, String key) { return o.rows().stream().anyMatch(r -> r.get(key) != null) && o.rows().stream().noneMatch(r -> r.get(key) instanceof Map || r.get(key) instanceof Collection); }

    /**
     * 관리자의 표. 모델이 고른 칸의 이름이나 줄 번호가 하나 어긋났다고 조회한 표를 통째로 버리지 않는다: 어긋난 것만 뺀다.
     * 맞는 것이 하나도 없으면 표를 두지 않는다. fill이면(회의실, 말한 표를 붙일 때) 이름표가 있는 칸과 앞의 줄을 서버가 고른다.
     * 값은 언제나 조회한 줄에서 온다 (12-27 실제 답: "아래 표는"이라고 하고 표가 없었다)
     */
    private static Table adminTable(JsonNode t, Outcome o, boolean fill, Map<String, Outcome> evidence, Rules rules, Allowed ok) {
        if (o == null || !o.ok() || o.rows().isEmpty()) return null;
        java.util.LinkedHashSet<String> cols = new java.util.LinkedHashSet<>();
        for (JsonNode c : t.path("columns")) {
            String said = c.asString(""), key = plain(o, said) ? said : o.rows().getFirst().keySet().stream().filter(k -> said.equals(rules.labels().get(k)) && plain(o, k)).findFirst().orElse("");   // 칸 이름 대신 이름표를 적은 것
            if (!key.isEmpty()) cols.add(key);
        }
        if (cols.isEmpty() && fill) o.rows().stream().flatMap(r -> r.keySet().stream()).distinct().filter(k -> rules.labels().containsKey(k) && plain(o, k)).limit(TABLE_COLUMNS).forEach(cols::add);
        if (cols.isEmpty()) return null;
        COLOR_OF.forEach((size, color) -> {   // 상품명에 다른 색이 든 상품이 있어, 사이즈만 있고 색이 없는 줄은 다른 옷으로 읽힌다
            if (!cols.contains(size) || cols.contains(color) || !plain(o, color)) return;
            List<String> all = new ArrayList<>(cols);
            all.add(all.indexOf(size), color);
            cols.clear();
            cols.addAll(all);
        });
        java.util.LinkedHashSet<Integer> picked = new java.util.LinkedHashSet<>();
        for (JsonNode n : t.path("rows")) if (n.isInt() && n.asInt() >= 0 && n.asInt() < o.rows().size()) picked.add(n.asInt());
        if (picked.isEmpty() && fill) for (int i = 0; i < Math.min(TABLE_ROWS, o.rows().size()); i++) picked.add(i);
        if (picked.isEmpty()) return null;
        if (!rules.meeting()) {
            String said = Periods.honest(t.path("title").asString("").strip(), evidence.values());
            Table two = PeriodTable.instead(o, cols, picked.size(), ok.text(said) && !Completion.unsupported(said, evidence.values(), rules.labels()) ? said : "", rules.labels());
            if (two != null) {
                ok.numbers.add(BigDecimal.valueOf(two.rows().size()));
                return two;
            }
        }
        if (o.tool().equals("sales_stat")) for (String k : List.of("segment", "date")) if (!cols.contains(k) && plain(o, k)) {   // 무엇의 줄인지 없는 표는 읽을 수 없다
            List<String> all = new ArrayList<>(cols);
            all.addFirst(k);
            cols.clear();
            cols.addAll(all);
            break;
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        for (int i : picked) {
            Map<String, Object> r = o.rows().get(i);
            rows.add(cols.stream().map(c -> r.get(c) == null ? "-" : c.equals("screen") ? screen(r.get(c).toString()) : r.get(c).toString()).toList());
            paths.add(AiScreen.rowPath(o.tool(), r, rules.menus()));
        }
        ok.numbers.add(BigDecimal.valueOf(rows.size()));   // "2건"처럼 고른 줄 수
        String note = o.totalCnt() > rows.size() ? "조회 " + String.format("%,d", o.totalCnt()) + "건 중 " + rows.size() + "건 표시" : null;
        String title = rules.meeting() ? rules.toolNames().getOrDefault(o.tool(), o.tool()) : Periods.honest(t.path("title").asString("").strip(), evidence.values());
        if (!rules.meeting() && (!ok.text(title) || Completion.unsupported(title, evidence.values(), rules.labels()))) title = "";
        return new Table(title, cols.stream().map(c -> rules.labels().getOrDefault(c, c)).toList(), rows, paths.stream().allMatch(java.util.Objects::isNull) ? null : paths, note);
    }

    private static final Pattern SAYS_TABLE = Pattern.compile("(?:아래|다음|위|함께 보인) ?(?:의 )?표(?=[는은에가를의로와 ,.]|$)|표(?:로|에) (?:정리|보여|보이|적|담|나타)"),
            SAYS_ORDER = Pattern.compile("순서대로|차례대로|순서는|[0-9]순위|(?<![0-9])[1-9]위(?:는|가|로)|첫째");

    /** 글이 말한 조회. 줄이 있는 조회가 여럿이면 그 줄의 값이 글에 가장 많이 나오는 것이고, 같으면 정하지 않는다: 다른 주제의 표를 붙이는 것보다 없는 편이 낫다 */
    private static Outcome about(String text, List<Outcome> read) {
        if (read.size() < 2) return read.isEmpty() ? null : read.getFirst();
        String plain = text.replace(",", "");
        Outcome best = null;
        long top = 0;
        for (Outcome o : read) {
            long n = o.rows().stream().flatMap(r -> r.values().stream()).filter(v -> v instanceof String || v instanceof Number).map(v -> v instanceof BigDecimal d ? d.toPlainString() : v.toString()).filter(v -> v.length() > 1).distinct()
                    .filter(v -> Pattern.compile("(?<![0-9A-Za-z.])" + Pattern.quote(v.replace(",", "")) + "(?![0-9A-Za-z])").matcher(plain).find()).count();
            if (n > top) {
                top = n;
                best = o;
            } else if (n == top) best = null;
        }
        return best;
    }

    private static final String SEE_BELOW = "아래 자료를 확인해 주세요.";

    /**
     * 표를 말했는데 없거나, 차례를 말하고 뺀 문장 때문에 일부만 남았으면 조회한 줄을 표로 붙인다.
     * @return 붙일 표, 없으면 null
     */
    private static Table owed(String text, boolean cut, Map<String, Outcome> evidence, Rules rules, Allowed ok) {
        if (!SAYS_TABLE.matcher(text).find() && !(cut && SAYS_ORDER.matcher(text).find())) return null;
        Outcome o = about(text, evidence.values().stream().filter(x -> x.ok() && !x.rows().isEmpty()).toList());
        return o == null ? null : adminTable(JSON.createObjectNode(), o, true, evidence, rules, ok);
    }

    private static Table table(JsonNode t, Map<String, Outcome> evidence, Rules rules, Allowed ok) {
        Outcome o = evidence.get(t.path("ref").asString());
        if (rules.forAdmin()) return adminTable(t, o, rules.meeting(), evidence, rules, ok);
        if (o == null || !o.ok() || t.path("columns").isEmpty() || t.path("rows").isEmpty()) return null;
        List<String> cols = new ArrayList<>();
        for (JsonNode c : t.path("columns")) {
            if (o.rows().stream().noneMatch(r -> r.containsKey(c.asString()))) return null;
            if (o.rows().stream().anyMatch(r -> r.get(c.asString()) instanceof Map || r.get(c.asString()) instanceof Collection)) return null;   // 묶음 칸은 표의 한 칸에 쓸 수 없다
            cols.add(c.asString());
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        for (JsonNode n : t.path("rows")) {
            if (!n.isInt() || n.asInt() < 0 || n.asInt() >= o.rows().size()) return null;
            Map<String, Object> r = o.rows().get(n.asInt());
            rows.add(cols.stream().map(c -> r.get(c) == null ? "-" : c.equals("screen") ? screen(r.get(c).toString()) : r.get(c).toString()).toList());
            paths.add(rules.forAdmin() ? AiScreen.rowPath(o.tool(), r, rules.menus()) : null);
        }
        ok.numbers.add(BigDecimal.valueOf(rows.size()));   // "2건"처럼 고른 줄 수
        String note = rules.forAdmin() && o.totalCnt() > rows.size() ? "조회 " + String.format("%,d", o.totalCnt()) + "건 중 " + rows.size() + "건 표시" : null;
        if (rules.meeting()) return new Table(rules.toolNames().getOrDefault(o.tool(), o.tool()), cols.stream().map(c -> rules.labels().getOrDefault(c, c)).toList(), rows, paths.stream().allMatch(java.util.Objects::isNull) ? null : paths, note);
        String title = rules.forAdmin() ? Periods.honest(t.path("title").asString("").strip(), evidence.values()) : t.path("title").asString("").strip();
        return new Table(ok.text(title) && !Completion.unsupported(title, evidence.values(), rules.labels()) ? title : "", cols.stream().map(c -> rules.labels().getOrDefault(c, c)).toList(), rows, paths.stream().allMatch(java.util.Objects::isNull) ? null : paths, note);
    }

    private static String screen(String code) {
        for (AiScreen s : AiScreen.values()) if (s.name().equals(code)) return s.label;
        return code;
    }

    /** 이번 실행의 자료와 질문에 있는 값 */
    /**
     * 누구에게나 같은 설명이어야 하는 답에서 뺄 글 (치수-한계 B). 이 도우미는 고객을 모르므로 사이즈를 권하는 말은 모두 근거가 없다.
     * 정해 둔 말만 볼 수 있어 돌려 말하면 놓칠 수 있다. 그래도 모델이 고객에 대해 아는 것이 없어 새어 나갈 값은 없다
     */
    private static final Pattern PERSONAL = Pattern.compile("(?i)\\b(?:fits?|fitting|suits?|suited (?:to|for)|right for|perfect for|best for|good for) (?:you|most|many|everyone|anyone)\\b|\\b(?:right|perfect|best|ideal|correct|your|usual|normal|regular) size\\b"
            + "|\\byour (?:own )?(?:body|chest|bust|waist|hips?|height|weight|shoulders?|measurements?|build|figure)\\b|\\bsiz(?:e|ing) (?:up|down)\\b|\\b(?:one|a) size (?:up|down|larger|smaller|bigger)\\b|\\btrue to size\\b|\\bruns? (?:small|large|big)\\b"
            + "|\\bif you(?:'re| are|r)\\b|\\bfor (?:a|an) [0-9.]+ ?(?:cm|kg|in|inch)|\\brecommend|고객님|추천|맞(?:습니다|아요|을 거)"),
            SIZE_NAME = Pattern.compile("\\b(?:XXS|XS|S|M|L|XL|XXL|XXXL|FREE)\\b|(?i:\\bsize \\S+|\\b(?:a|an|the) (?:small|medium|(?:extra )?large)\\b(?! \\w))"),
            ADVICE = Pattern.compile("(?i)\\b(?:choose|take|pick|order|buy|get|try|go|suggest|advise|want|need|should|would|will|works?|good|great|better|best|safe|ideal|for you|you|fits?|suits?)\\b|고르|선택|좋");

    /** 모델 말고 다른 사람이 입은 모습이나 고를 것을 말하는 글: "A 175 cm person will look great", "people usually go with the middle option" */
    private static final Pattern SOMEONE = Pattern.compile("(?i)\\b(?:persons?|people|someone|somebody|anyone|everyone|shoppers?|customers?|buyers?|wearers?|men|women|guys|ladies|those who)\\b(?!['’]s)|\\blooks? (?:great|good|nice|amazing|best|better|flattering|perfect)\\b|\\bflatter\\w*|\\b(?:middle|in-between) (?:option|size|one)\\b|\\b(?:go|going) (?:with|for)\\b|\\bopt(?:s|ed|ing)? for\\b"
            + "|사람|분들|어울(?:려|립|리)");

    /** 한 문장에 사이즈 이름과 권하는 말이 함께 있는가 */
    private static boolean advises(String s) {
        for (String one : s.split("(?<=[.!?。])\\s+|\\n")) if (SIZE_NAME.matcher(one).find() && ADVICE.matcher(one).find()) return true;
        return false;
    }

    /** 칸의 이름으로 정한 갈래 (시험에서 이름표의 단위와 맞댄다) */
    public static String kindOf(String key) { return Allowed.kind(key); }

    private static class Allowed {
        private final Set<BigDecimal> numbers = new HashSet<>();
        private final Set<String> codes = new HashSet<>();
        private final Map<String, Set<String>> byField = new java.util.HashMap<>();
        /** "2026-12-05"와 해를 적지 않은 "12-05", 시각은 "14:00" */
        private final Set<String> dates = new HashSet<>(), clocks = new HashSet<>();
        private final Set<Integer> years = new HashSet<>(), months = new HashSet<>(), days = new HashSet<>();

        /** 누구에게나 같은 설명이어야 하는 답 */
        private final boolean general;

        Allowed(String given, Collection<Outcome> outcomes) { this(given, outcomes, false); }

        /** 질문에만 있는 수. 조회한 사실의 근거가 아니다 (HX-34) */
        private final Set<BigDecimal> asked = new HashSet<>();
        private final Set<String> longNos = new HashSet<>();
        /** 이번에 조회한 날. 질문에만 있는 날은 들지 않는다 */
        private final Set<String> read = new HashSet<>();
        private final String given;
        private final Collection<Outcome> seen;

        Allowed(String given, Collection<Outcome> outcomes, boolean general) { this(given, outcomes, general, false); }

        /** @param facts 질문의 수를 근거로 쓰지 않는가. 번호와 날짜는 무엇을 물었는지 가리키는 말이라 그대로 쓸 수 있다 */
        Allowed(String given, Collection<Outcome> outcomes, boolean general, boolean facts) {
            this.general = general;
            this.seen = outcomes;
            this.given = given == null ? "" : given;
            add(given);
            add(ShopTalk.digits(given));
            if (facts) {
                asked.addAll(numbers);
                numbers.clear();
            }
            for (Outcome o : outcomes) if (o.ok()) add(o.asOf().toString());   // 읽은 때는 조회한 날이 아니다
            Set<String> only = Set.copyOf(dates);
            dates.clear();
            for (Outcome o : outcomes) {
                if (!o.ok()) continue;
                numbers.add(BigDecimal.valueOf(o.totalCnt()));
                numbers.add(BigDecimal.valueOf(o.rows().size()));
                for (long n : new long[]{o.totalCnt(), o.rows().size()}) kinds.computeIfAbsent(number(String.valueOf(n)), z -> new HashSet<>()).add("수");
                collect(o.summary());
                collect(o.conditions());   // 기간처럼 실제로 적용한 조건도 말할 수 있다 (E11)
                days(o.conditions().get("from"), o.conditions().get("to"));
                o.rows().forEach(this::collect);
                // "결재 대기가 1건": 상태마다 센 수도 조회한 것이다
                if (!o.truncated()) o.rows().stream().map(r -> r.get("approvalStatus") != null ? r.get("approvalStatus") : r.get("status")).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.groupingBy(x -> x, java.util.stream.Collectors.counting())).values().forEach(n -> {
                    numbers.add(BigDecimal.valueOf(n));
                    kinds.computeIfAbsent(number(String.valueOf(n)), z -> new HashSet<>()).add("수");
                });
            }
            read.addAll(dates);
            dates.addAll(only);
            asked.removeAll(numbers);
            typed = facts;
        }

        /** 관리자 답에서만: 수가 든 칸의 갈래. 할인율 60을 "60장"이라고 하거나 재고 3을 "3%"라고 하지 않게 한다 (셋째 판) */
        private boolean typed;
        private final Map<BigDecimal, Set<String>> kinds = new java.util.HashMap<>();
        private static final Pattern UNIT = Pattern.compile("([0-9][0-9,]*(?:[.][0-9]+)?) ?(%|퍼센트|프로(?![가-힣])|원|장|개(?!월)|건|명|벌|켤레)");

        /**
         * 이름표에 적은 단위가 이름의 끝과 다르면 단위가 맞다: discount는 count로 끝나지만 원이고, 건수로 읽어 맞는 할인 금액의 문장을 모두 뺐었다 (12-27 실제 매출-2, 매출-3).
         * 이름으로 알 수 없던 칸은 단위가 있어도 그대로 모르는 것으로 둔다: 막는 문장을 늘리지 않는다
         */
        static String kind(String key) {
            String named = named(key), unit = UNITS.getOrDefault(key, "");
            return named.isEmpty() || unit.isEmpty() ? named : unit;
        }

        private static final Map<String, String> UNITS = units();

        private static Map<String, String> units() {
            Map<String, String> out = new java.util.HashMap<>();
            try (java.io.InputStream in = AiAnswerReader.class.getResourceAsStream("/ai/labels.tsv")) {
                for (String l : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                    String[] p = l.strip().split("\t");
                    if (p.length > 2) out.put(p[0], p[2].startsWith("원") ? "원" : p[2].startsWith("%") ? "%" : List.of("건", "개", "장", "명", "벌").contains(p[2]) ? "수" : "");
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return out;
        }

        private static String named(String key) {
            return key.matches(".*(?:Rt|Rate|Ratio|Pct|Percent)$") ? "%" : key.matches(".*(?:Amt|Price|netSales|NetSales|Amount)$") ? "원" : key.matches(".*(?:Qty|Cnt|count|Count)$") ? "수" : "";
        }

        /** 단위와 칸의 갈래가 어긋나는 수가 있는가. 갈래를 모르는 칸에도 있는 수는 막지 않는다 */
        private boolean mistyped(String s) {
            if (!typed) return false;
            Matcher m = UNIT.matcher(s);
            while (m.find()) {
                Set<String> k = kinds.get(number(m.group(1)));
                String u = m.group(2).startsWith("원") ? "원" : m.group(2).matches("%|퍼센트|프로") ? "%" : "수";
                if (k != null && !k.contains("") && !k.contains(u)) return true;
            }
            return false;
        }

        private static final Pattern QUOTED = Pattern.compile("질문(?:에 적힌|에 적으신|의|에 나온) (?:수(?:인|는)? )?([0-9][0-9,.]*[0-9]|[0-9])(?:장|개|건|벌|명|원|%|위|일)?");

        /** 송장번호처럼 줄표로 이은 번호와 쉼표 없는 긴 번호. 세거나 잰 수가 아니다 */
        private static final Pattern LONG_NO = Pattern.compile("(?<![0-9])[0-9]{2,}(?:-[0-9]{2,})+(?![0-9])|(?<![0-9,.])[0-9]{9,}(?![0-9,.]*[0-9]| ?(?:장|개|건|벌|명|원|%))");

        /** 질문이나 자료에 똑같이 있는 긴 번호를 지운 글. 없는 번호는 남아 아래의 수 검사에 걸린다 */
        private String knownNo(String s) { return LONG_NO.matcher(s).replaceAll(x -> longNos.contains(x.group()) ? " " : x.group()); }

        /** 앞의 달을 이어받은 날에 그 달을 적은 글. 이번에 조회한 날일 때만 적으므로, 조회하지 않은 날은 질문의 수로 남아 걸린다 */
        private String nextDays(String s) {
            for (int i = 0; i < 31; i++) {   // "14일, 16일, 20일"처럼 이어지면 하나씩
                String t = NEXT_DAY.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + m.group(2) + m.group(3) + (read.contains(two(m.group(1)) + "-" + two(m.group(4).replace("일", ""))) ? m.group(1) + "월 " : "") + m.group(4)));
                if (t.equals(s)) return s;
                s = t;
            }
            return s;
        }

        /** echoed가 찾은 "20일"이 이번에 조회한 날인가. 달을 적지 않아 문장이 맞는지는 알 수 없다 */
        boolean readDay(String said) { return said.matches("[0-9]{1,2}일") && read.stream().anyMatch(d -> d.endsWith("-" + two(said.replace("일", "")))); }

        /** 이 문장이 질문에만 있는 수를 사실처럼 말하면 그 수, 아니면 null. "질문에 적힌 987장"처럼 누구의 수인지 밝힌 것은 된다 */
        String echoed(String s) {
            String rest = CODE.matcher(nextDays(LIST_MARK.matcher(Amounts.spelledOut(s)).replaceAll(""))).replaceAll(" ");
            for (Pattern p : List.of(ISO_DATE, DATE, CLOCK)) rest = p.matcher(rest).replaceAll(" ");
            rest = knownNo(rest);
            if (!rest.matches("(?s).*(?:맞|확인|사실|실제|충분|넉넉).*")) rest = QUOTED.matcher(rest).replaceAll(" ");
            Matcher m = NUMBER.matcher(rest);
            while (m.find()) if (asked.contains(number(m.group()))) {
                String unit = rest.substring(m.end()).replaceAll("(?s)^ ?((?:장|개|건|벌|명|원|%|위|일|배)?).*", "$1");
                if (unit.equals("위") && !given.replace(" ", "").contains(m.group() + unit)) continue;   // 답이 차례를 매긴 "2위"를, 질문의 다른 2 때문에 사람이 적은 수라고 하지 않는다
                return m.group() + unit;
            }
            return null;
        }

        /** 질문의 수도 쓸 수 있다 (가정으로 물은 것) */
        void assume() { numbers.addAll(asked); }

        private String quoted(String s) { return QUOTED.matcher(s).replaceAll(r -> asked.contains(number(r.group(1))) ? " " : Matcher.quoteReplacement(r.group())); }

        /** "7일 동안"처럼 기간의 날수. 날짜로 읽을 수 없으면 건너뛴다 */
        private void days(Object from, Object to) {
            if (from == null || to == null) return;
            try {
                numbers.add(BigDecimal.valueOf(ChronoUnit.DAYS.between(LocalDate.parse(from.toString()), LocalDate.parse(to.toString())) + 1));
            } catch (DateTimeParseException e) {
                // 날짜가 아닌 조건
            }
        }

        private void collect(Object v) {
            if (v instanceof Map<?, ?> m) m.forEach((k, x) -> {
                if (x instanceof Number n) kinds.computeIfAbsent(number(new BigDecimal(n.toString()).abs().toPlainString()), z -> new HashSet<>()).add(kind(k.toString()));
                if (x instanceof String s) byField.computeIfAbsent(k.toString(), n -> new HashSet<>()).add(s);
                collect(x);
            });
            else if (v instanceof Collection<?> c) c.forEach(this::collect);
            else if (v != null) add(v instanceof BigDecimal d ? d.toPlainString() : v instanceof String t ? ShopTalk.digits(t) : v.toString());
        }

        private void add(String given) {
            LEFT_ALIAS.matcher(given).results().forEach(x -> codes.add(x.group()));   // 자료에 원래 있던 글은 쓸 수 있다
            String s = Amounts.spelledOut(given);
            String rest = ISO_DATE.matcher(s).replaceAll(m -> date(m.group(1), m.group(2), m.group(3)));
            rest = DATE.matcher(rest).replaceAll(m -> date(m.group(1), m.group(2), m.group(3)));
            rest = CLOCK.matcher(rest).replaceAll(m -> { clocks.add(clock(m.group(1), m.group(2))); return " "; });
            rest = MONTH.matcher(rest).replaceAll(m -> { months.add(Integer.valueOf(m.group(1))); return " "; });
            Matcher m = CODE.matcher(rest);
            while (m.find()) codes.add(m.group());
            // 요청 번호 같은 긴 번호의 숫자는 업무 수치가 아니다. 같은 짧은 이름의 숫자는 쓸 수 있다
            m = NUMBER.matcher(CODE.matcher(rest).replaceAll(c -> c.group().length() >= 8 ? " " : c.group()));
            LONG_NO.matcher(s).results().forEach(x -> longNos.add(x.group()));
            while (m.find()) numbers.add(number(m.group()));
        }

        private String date(String y, String m, String d) {
            if (y != null) {
                dates.add(y + "-" + two(m) + "-" + two(d));
                years.add(Integer.valueOf(y));
            }
            dates.add(two(m) + "-" + two(d));
            months.add(Integer.valueOf(m));
            days.add(Integer.valueOf(d));
            return " ";
        }

        private static String two(String n) { return n.length() == 1 ? "0" + n : n; }

        private static String clock(String h, String m) { return two(h) + ":" + m; }

        boolean has(String field, String value) { return byField.getOrDefault(field, Set.of()).contains(value); }

        boolean text(String s) {
            s = typed ? ZeroStatus.known(NumberWords.digits(s), seen) : ShopTalk.digits(s);
            if (general && (PERSONAL.matcher(s).find() || SOMEONE.matcher(s).find() || advises(s))) return false;
            if (LEFT_ALIAS.matcher(s).results().anyMatch(x -> !codes.contains(x.group()))) return false;
            if (mistyped(Amounts.spelledOut(s))) return false;
            String rest = quoted(LIST_MARK.matcher(Amounts.spelledOut(s)).replaceAll(""));   // "169만 원" = 1,690,000
            // 기간의 끝날은 이번에 조회한 날이어야 한다. 자료를 읽은 날(27일)이 우연히 맞아 "12월 14일부터 27일까지"가 지나가지 않게
            if (typed && NEXT_DAY.matcher(rest).results().anyMatch(m -> m.group(3).matches(".*(?:부터|에서|[~∼〜–—-]).*") && !read.contains(two(m.group(1)) + "-" + two(m.group(4).replace("일", ""))))) return false;
            for (Pattern p : List.of(ISO_DATE, DATE)) {   // 날짜를 다 적었으면 자료에 있는 날이어야 한다
                Matcher d = p.matcher(rest);
                while (d.find()) if (!dates.contains((d.group(1) == null ? "" : d.group(1) + "-") + two(d.group(2)) + "-" + two(d.group(3)))) return false;
                rest = d.replaceAll(" ");
            }
            rest = knownNo(rest);
            Matcher c = CLOCK.matcher(rest);
            while (c.find()) if (!clocks.contains(clock(c.group(1), c.group(2)))) return false;
            rest = c.replaceAll(" ");
            // 일부만 적은 날짜: 자료의 날짜와 맞으면 지우고, 아니면 아래에서 보통 숫자로 본다
            rest = SHORT_DATE.matcher(rest).replaceAll(x -> dates.contains(two(x.group(1)) + "-" + two(x.group(2))) ? " " : x.group());
            rest = HOUR.matcher(rest).replaceAll(x -> known(x.group(1), Integer.parseInt(x.group(2)), x.group(3)) ? " " : x.group());
            rest = YEAR.matcher(rest).replaceAll(x -> years.contains(Integer.valueOf(x.group(1))) ? " " : x.group());
            rest = MONTH.matcher(rest).replaceAll(x -> months.contains(Integer.valueOf(x.group(1))) ? " " : x.group());
            rest = DAY.matcher(rest).replaceAll(x -> days.contains(Integer.valueOf(x.group(1))) ? " " : x.group());
            Matcher m = CODE.matcher(rest);
            while (m.find()) if (!codes.contains(m.group())) return false;
            m = NUMBER.matcher(CODE.matcher(rest).replaceAll(" "));
            while (m.find()) if (!numbers.contains(number(m.group()))) return false;
            return true;
        }

        /** "오후 2시", "14시", "10시 41분" */
        private boolean known(String half, int hour, String minute) {
            int h = "오후".equals(half) && hour < 12 ? hour + 12 : "오전".equals(half) && hour == 12 ? 0 : hour;
            return clocks.stream().anyMatch(k -> Integer.parseInt(k.substring(0, 2)) == h && (minute == null || Integer.parseInt(k.substring(3)) == Integer.parseInt(minute)));
        }

        /** 1,000 = 1000 = 1000.0, 07 = 7 */
        private static BigDecimal number(String s) {
            BigDecimal d = new BigDecimal(s.replace(",", "")).stripTrailingZeros();
            return d.scale() < 0 ? d.setScale(0) : d;
        }
    }
}
