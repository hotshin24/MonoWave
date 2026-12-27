package com.shop.ai.size;

import com.shop.ai.run.AiRunService;
import com.shop.ai.tool.AiSubject;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.SizeCheckService;
import com.shop.product.service.SizeMeasurements;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;





@Service
public class SizeQuestionService {

    static final int MAX = 300;
    private static final Pattern HANGUL = Pattern.compile("[가-힣]");

    /** 받은 글이 로그에 남지 않게 한다 */
    public record Question(String question, String conversationNo) {
        @Override public String toString() { return "SizeQuestion"; }
    }

    public record Part(String code, String name) {}

    /**
     * @param kind AI 모델에 물었음(run이 있음), COMPARED 서버가 견줌(results가 있음), MEASURE 무엇을 쟀는지 모자라 칸으로 받음, BODY 수 없이 몸을 말해 칸으로 받음
     * @param message 서버의 문장. AI가 글을 읽지 않았다는 것을 알린다. 받은 값을 되적지 않는다
     * @param parts 이 상품에서 견줄 수 있는 부위
     * @param facts 물은 낱말에 이어지는 상품 자료 (SizeDirect). AI의 답보다 먼저 보인다
     */
    public record Answer(String kind, String message, List<SizeCheckService.Result> results, List<Part> parts, AiRunService.Accepted run, List<String> facts) {
        public Answer(String kind, String message, List<SizeCheckService.Result> results, List<Part> parts, AiRunService.Accepted run) { this(kind, message, results, parts, run, List.of()); }

        @Override public String toString() { return "SizeAnswer." + kind; }
    }

    private final AiRunService runs;
    private final SizeCheckService sizes;
    private final ProductQueryService products;
    private final CodeCache codes;
    private final boolean open;

    public SizeQuestionService(AiRunService runs, SizeCheckService sizes, ProductQueryService products, CodeCache codes, @Value("${shop.ai.size-typed:false}") boolean open) {
        this.runs = runs;
        this.sizes = sizes;
        this.products = products;
        this.codes = codes;
        this.open = open;
    }

    public boolean open() { return open; }

    public Answer ask(AiSubject.Member member, SalesChannel channel, String key, String styleNo, Question q, String address) {
        if (!open) throw new BusinessException(ErrorCode.AI_UNAVAILABLE, "Typed size questions aren't available right now.");
        String text = q == null || q.question() == null ? "" : q.question().strip();
        if (text.isEmpty() || text.length() > MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please type a question of up to " + MAX + " characters.");
        ProductDetail d = products.detail(channel, styleNo);
        List<String> labels = labels(d);
        boolean korean = HANGUL.matcher(text).find();
        SizeWords.Read read = SizeWords.read(text);
        boolean unsure = read.kind() == SizeWords.Kind.UNSURE, someone = unsure && SizeWords.personal(text);
        if (read.kind() == SizeWords.Kind.SEND || unsure && !someone) {
            List<SizeTopics.Topic> topics = SizeTopics.orWhole(text), ai = topics.stream().filter(t -> t.sentence() != null).toList();
            String care = topics.contains(SizeTopics.Topic.CARE) ? care(d, korean) : null;
            List<String> facts = SizeDirect.lines(text, new com.shop.ai.agent.SizeTools(products, codes).facts(d), java.util.stream.Stream.of(SizeDirect.story(d.story), SizeDirect.page(d.summaryDesc, d.designerNoteCn, d.stylingTipCn)).flatMap(List::stream).toList(), korean);
            if (!ai.isEmpty()) return new Answer("AI", (korean ? "쓰신 글은 AI에 보내지 않았어요. 주제만 물었어요: " : "Your words weren't sent to AI. We asked it only about: ") + ai.stream().map(t -> korean ? t.korean : t.english).collect(java.util.stream.Collectors.joining(", ")) + "."
                    + (care == null ? "" : " " + care), List.of(), List.of(), runs.askSize(member, channel, key, d.styleNo, q.conversationNo(), ai), facts);
            if (care != null) return new Answer("MEASURE", care + (korean ? " 상품 자료로 답했고 AI에 묻지 않았어요." : " This comes from the product's care labels, not from AI."), List.of(), List.of(), null);
        }
        List<Part> parts = parts(d);
        // "Is size 27 in stock?": 상품의 사이즈를 부른 수도 모델에 보내지 않는다. 어느 사이즈를 물었는지 짐작하지 않고 모두 알린다
        if (read.kind() == SizeWords.Kind.MEASURE && labels.stream().map(z -> z.replaceAll("[^0-9]", "")).filter(n -> !n.isEmpty()).anyMatch(n -> text.matches("(?is).*(?:\\bsizes? [a-z]{0,2}" + n + "(?![0-9.])|(?<![0-9])" + n + " ?사이즈).*")))
            return new Answer("MEASURE", (korean ? "숫자가 든 질문은 AI에 보내지 않아요. 지금 살 수 있는 사이즈: " : "We don't send questions with numbers to AI. Sizes you can buy now: ") + buyable(d, korean), List.of(), parts, null);
        if (parts.isEmpty()) return new Answer("MEASURE", korean ? "이 상품에는 실측이 없어 견줄 수 없어요. 적어 주신 내용은 AI에 보내지 않았고 저장하지 않았어요." : "This product has no garment measurements to compare. What you typed wasn't sent to AI or saved.", List.of(), parts, null);
        if (read.kind() == SizeWords.Kind.COMPARE) {
            List<SizeCheckService.Result> out = new ArrayList<>();
            for (SizeCheckService.Request r : read.asks()) if (parts.stream().anyMatch(p -> p.code().equals(r.part()))) out.add(sizes.check(channel, d.styleNo, r, address));
            if (out.size() == read.asks().size()) return new Answer("COMPARED", korean ? "말씀하신 치수를 이 옷의 실측과 견줬어요. 치수는 AI에 보내지 않았고 저장하지 않았어요. 다른 것이 궁금하면 치수 없이 따로 물어 주세요."
                    : "Here is how your measurement compares with this garment. It wasn't sent to AI or saved. For anything else, ask again without measurements.", out, parts, null);
        }
        String message = unsure && !someone
                ? korean ? "무엇을 물으셨는지 알지 못해 AI에 묻지 않았어요. 위의 질문을 눌러 보거나, 소재, 두께, 핏, 세탁처럼 옷만 짧게 물어 주세요. 치수는 맨 위 칸에 넣으면 이 옷의 실측과 견줘 드려요."
                    : "We couldn't tell what you're asking about this garment, so we didn't ask AI. Choose one of the questions above, try a short one about its fabric, thickness, fit or care, or enter a measurement above to compare."
                : someone || read.kind() == SizeWords.Kind.BODY
                ? korean ? "몸에 대한 이야기는 AI에 보내지 않아요. 부위와 치수를 넣으면 이 옷의 실측과 견줘 드릴게요." : "We don't send anything about your body to AI. Enter a measurement above, and we'll compare it with this garment."
                : korean ? "숫자가 든 질문은 AI에 보내지 않아요. 어느 부위를 쟀는지와 단위를 골라 주시면 견줘 드릴게요." : "We don't send questions with numbers to AI. Choose what you measured and the unit above, and we'll compare it.";
        return new Answer(read.kind() == SizeWords.Kind.UNSURE ? "BODY" : read.kind().name(), message, List.of(), parts, null);
    }

    /** 세탁과 취급 기호의 이름. AI에 주는 상품 자료에는 없어 서버가 답한다 */
    private String care(ProductDetail d, boolean korean) {
        List<String> all = new ArrayList<>();
        if (d.careSymbolJson != null) for (tools.jackson.databind.JsonNode c : tools.jackson.databind.json.JsonMapper.shared().readTree(d.careSymbolJson)) {
            CodeRows.Value v = codes.find("CARE_SYMBOL", c.asString());
            if (v != null) all.add(korean || v.codeEnglishNm == null ? v.codeNm : v.codeEnglishNm);
        }
        if (all.isEmpty()) return korean ? "이 상품에는 세탁 방법이 적혀 있지 않아요." : "No care instructions are listed for this product.";
        return (korean ? "세탁과 관리: " : "Care: ") + String.join(", ", all) + ".";
    }

    private static String buyable(ProductDetail d, boolean korean) {
        String all = d.colors.stream().flatMap(c -> c.skus.stream()).filter(k -> k.purchasable).map(k -> k.sizeCd).distinct().collect(java.util.stream.Collectors.joining(", "));
        return all.isEmpty() ? korean ? "없음" : "none" : all;
    }

    private static List<String> labels(ProductDetail d) { return d.colors.stream().flatMap(c -> c.skus.stream()).map(k -> k.sizeCd).distinct().toList(); }

    private List<Part> parts(ProductDetail d) {
        Map<String, Part> out = new LinkedHashMap<>();
        collect(SizeMeasurements.read(d.sizeMeasurementJson), new TreeSet<>()).forEach(p -> {
            CodeRows.Value v = codes.find("MEASUREMENT_PART", p);
            if (v != null) out.put(p, new Part(p, v.codeEnglishNm == null ? p : v.codeEnglishNm));
        });
        return List.copyOf(out.values());
    }

    private static TreeSet<String> collect(Map<?, ?> m, TreeSet<String> out) {
        m.forEach((k, v) -> {
            if (v instanceof Map<?, ?> in) collect(in, out);
            else if (v instanceof Number) out.add(k.toString());
        });
        return out;
    }
}
