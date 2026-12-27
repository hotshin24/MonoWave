package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.size.SizeTopics;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 사이즈 도우미의 답에서 서버가 쓰는 것. 실측 표는 늘 붙이고, 모델의 글을 버렸을 때(치수-한계 B)는 product_info의 값으로 글을 쓴다.
 * 물은 것을 먼저 말하고, 자료가 없으면 없다고 한다. 어느 사이즈가 맞는지, 무엇을 고를지는 말하지 않는다
 */
final class SizeFacts {

    private static final List<String> LETTERS = List.of("XXS", "XS", "S", "M", "L", "XL", "XXL", "XXXL");

    /** 보고 있는 상품의 품번. 모델에 준 글의 "[상품 …]"이나 이어 묻기의 "[지금 …, 화면 PRODUCT_DETAIL …]" 가운데 마지막 것 */
    private static final Pattern VIEWED = Pattern.compile("(?m)^\\[(?:상품|지금 [^\\]\\n]*, 화면 PRODUCT_DETAIL) ([A-Z][A-Z0-9]{7,11})\\]");
    /** 상품 자료에 없으면 말할 수 없는 느낌과 성질. 묶음마다 하나라도 자료에 있으면 그 묶음의 말은 근거가 있다 */
    private static final List<Pattern> FEELS = List.of("warm\\w*|coz(?:y|ier)|cosy|insulat\\w*|thermal\\w*|따뜻\\S*|따듯\\S*|포근\\S*|보온\\S*", "stretch\\w*|elastic\\w*|flexib\\w*|신축\\S*|늘어나\\S*|탄력\\S*", "soft\\w*|smooth\\w*|silky|plush|부드러\\S*|부드럽\\S*",
            "breathab\\w*|breathes?|airy|cool(?:ing)?|통기\\S*|통풍\\S*|시원\\S*", "light ?weight|lighter|featherlight|heav(?:y|ier|yweight)|weighty|thick\\w*|thin(?:ner)?|bulky|두꺼\\S*|두껍\\S*|두툼\\S*|얇\\S*|가벼\\S*|가볍\\S*|무거\\S*|무겁\\S*",
            "water ?-?(?:proof|resistant|repellent)|windproof|rainproof|방수\\S*|방풍\\S*", "durab\\w*|sturdy|long-lasting|hard-?wearing|튼튼\\S*|견고\\S*", "itch\\w*|scratch\\w*|따가\\S*|까슬\\S*", "comfort\\w*|comfy|편안\\S*|편하\\S*", "wrinkle\\w*|crease\\w*|구김\\S*").stream().map(p -> Pattern.compile("(?i)(?<![a-z])(?:" + p + ")(?![a-z])")).toList();
    private static final Pattern NOT_KNOWN = Pattern.compile("(?i)\\b(?:does(?: not|n['’]t)|do(?: not|n['’]t)) (?:say|tell|list|mention|state|describe|include)\\b|\\b(?:not|isn['’]t|aren['’]t) (?:listed|stated|mentioned|given|described)\\b|\\bno (?:information|details?)\\b|(?:없|않|모르)"),
            IN_GENERAL = Pattern.compile("(?i)\\b(?:generally|usually|typically|often|tends? to|known (?:for|to)|in general)\\b|보통|대체로|일반적"), THIS_ONE = Pattern.compile("(?i)\\b(?:this|it|its|the (?:coat|jacket|knit|sweater|dress|garment|piece|product|item|trousers|pants|shoes|bag|fabric|material))\\b|very|deep|이 (?:옷|상품|제품|코트)");

    private SizeFacts() {}

    /** 보고 있는 상품을 읽은 결과만. 어느 상품을 보고 있는지 모르면 하나도 쓰지 않는다 */
    static Map<String, Outcome> viewed(String given, Map<String, Outcome> evidence) {
        String no = VIEWED.matcher(given).results().map(m -> m.group(1)).reduce((a, b) -> b).orElse(null);
        Map<String, Outcome> mine = new LinkedHashMap<>();
        evidence.forEach((ref, o) -> { if (no != null && o.ok() && !o.rows().isEmpty() && no.equals(o.rows().getFirst().get("styleNo"))) mine.put(ref, o); });
        return mine;
    }

    /**
     * 상품 자료에 없는 느낌을 이 상품의 것이라고 말하는가. 자료에 그 말이 있거나, 자료에 없다고 밝히거나, 적힌 소재가 보통 어떤지 말하는 것은 괜찮다
     * @param info 상품 자료, 읽지 못했으면 null
     */
    static boolean feels(String text, Map<String, Object> info) {
        String known = info == null ? "" : info.toString();
        Set<String> materials = info == null || blank(info.get("materials")) ? Set.of() : Pattern.compile("[^\\p{L}]+").splitAsStream(info.get("materials").toString().toLowerCase(java.util.Locale.ROOT)).filter(w -> w.length() > 2).collect(Collectors.toSet());
        for (String one : text.split("(?<=[.!?。])\\s+|\\n")) {
            if (NOT_KNOWN.matcher(one).find()) continue;
            boolean general = IN_GENERAL.matcher(one).find() && !THIS_ONE.matcher(one).find() && materials.stream().anyMatch(one.toLowerCase(java.util.Locale.ROOT)::contains);
            if (!general) for (Pattern p : FEELS) if (p.matcher(one).find() && !p.matcher(known).find()) return true;
        }
        return false;
    }

    /** 실측 표: 줄은 사이즈(작은 것부터), 칸은 부위. 실측이 없으면 null */
    static Table table(Map<String, Object> info) {
        Map<String, Map<String, BigDecimal>> parts = parts(info);
        if (parts.isEmpty()) return null;
        List<String> sizes = parts.values().stream().flatMap(m -> m.keySet().stream()).distinct().sorted(BY_SIZE).toList(), columns = new ArrayList<>(List.of("Size"));
        parts.keySet().forEach(p -> columns.add(p + " (cm)"));
        return new Table("Garment measurements, laid flat", List.copyOf(columns), sizes.stream().map(s -> {
            List<String> row = new ArrayList<>(List.of(s));
            parts.values().forEach(m -> row.add(m.containsKey(s) ? cm(m.get(s)) : "Not listed"));
            return List.copyOf(row);
        }).toList());
    }

    /** @param given 모델에 준 글. 마지막 줄이 이번 물음이다 */
    static String text(Map<String, Object> info, String given) {
        List<String> said = new ArrayList<>();
        for (SizeTopics.Topic t : SizeTopics.asked(given)) said.add(switch (t) {
            case HOW_TO_MEASURE -> how(info);
            case MODEL -> model(info);
            case FABRIC, WARMTH, STRETCH -> materials(info);
            case MEASUREMENTS -> measurements(info);
            case STOCK -> stock(info);
            case DETAILS -> "The product information we checked has no separate entry for lining, pockets or closures.";
            default -> fit(info);
        });
        for (String s : List.of(fit(info), measurements(info), materials(info), model(info))) said.add(s);
        return String.join("\n", new java.util.LinkedHashSet<>(said));
    }

    private static String fit(Map<String, Object> info) {
        return blank(info.get("fit")) ? "No fit is listed for this product." : "Listed fit: " + info.get("fit") + ".";
    }

    private static String materials(Map<String, Object> info) {
        return blank(info.get("materials")) ? "No materials are listed for this product."
                : "Listed materials: " + info.get("materials").toString().strip().replaceAll("[.]+$", "") + ". The product information does not say how warm, thick or stretchy it is.";
    }

    private static String measurements(Map<String, Object> info) {
        Map<String, Map<String, BigDecimal>> parts = parts(info);
        if (parts.isEmpty()) return "No garment measurements are listed for this product.";
        return "Garment measurements, laid flat: " + parts.entrySet().stream().map(p -> {
            List<String> sizes = p.getValue().keySet().stream().sorted(BY_SIZE).toList();
            String first = sizes.getFirst(), last = sizes.getLast();
            String from = cm(p.getValue().get(first)) + " cm (" + first + ")";
            return p.getKey().toLowerCase(java.util.Locale.ROOT) + " " + (sizes.size() == 1 ? from : from + " to " + cm(p.getValue().get(last)) + " cm (" + last + ")");
        }).collect(Collectors.joining("; ")) + ".";
    }

    private static String how(Map<String, Object> info) {
        Map<String, Map<String, BigDecimal>> parts = parts(info);
        return parts.isEmpty() ? "No garment measurements are listed for this product, so there are no parts to compare."
                : "Lay a similar garment flat and measure the same parts as in the table: " + parts.keySet().stream().map(p -> p.toLowerCase(java.util.Locale.ROOT)).collect(Collectors.joining(", ")) + ".";
    }

    private static String stock(Map<String, Object> info) {
        List<String> all = new ArrayList<>();
        for (Map<?, ?> c : maps(info.get("colors"))) {
            List<String> in = maps(c.get("sizes")).stream().filter(s -> Boolean.TRUE.equals(s.get("inStock"))).map(s -> String.valueOf(s.get("size"))).sorted(BY_SIZE).toList();
            all.add(c.get("color") + ": " + (in.isEmpty() ? "sold out" : String.join(", ", in)));
        }
        return all.isEmpty() ? "No colors are listed for this product." : "In stock now. " + String.join("; ", all) + ".";
    }

    private static String model(Map<String, Object> info) {
        List<Map<?, ?>> all = maps(info.get("modelInfo")).stream().filter(m -> !blank(m.get("heightCm"))).toList();
        if (all.isEmpty()) return "No model information is listed for this product.";
        Map<String, List<String>> colors = new LinkedHashMap<>();   // 같은 모델이 여러 컬러를 입었으면 한 번만 말한다
        for (Map<?, ?> m : all) colors.computeIfAbsent("the model is " + cm(m.get("heightCm")) + " cm tall" + (blank(m.get("size")) ? "" : " and wears " + m.get("size")), k -> new ArrayList<>()).add(String.valueOf(m.get("color")));
        String who = colors.size() == 1 ? "T" + colors.keySet().iterator().next().substring(1) : colors.entrySet().stream().map(e -> "In " + String.join(", ", e.getValue()) + ", " + e.getKey()).collect(Collectors.joining(". "));
        return who + ". The model's height and size are only a reference.";
    }

    /** 부위 → 사이즈 → cm. 세트는 구성품마다 다른 부위로 본다 */
    private static Map<String, Map<String, BigDecimal>> parts(Map<String, Object> info) {
        Map<String, Map<String, BigDecimal>> parts = new LinkedHashMap<>();
        for (Map<?, ?> m : maps(info.get("measurements"))) if (!blank(m.get("size")) && !blank(m.get("partNm")) && m.get("cm") instanceof Number n)
            parts.computeIfAbsent((blank(m.get("piece")) ? "" : m.get("piece") + " ") + m.get("partNm"), k -> new LinkedHashMap<>()).put(m.get("size").toString(), new BigDecimal(n.toString()));
        return parts;
    }

    /** XS, S, M …, 숫자 사이즈는 작은 수부터, 그 밖은 뒤에 */
    private static final Comparator<String> BY_SIZE = Comparator.comparingDouble(SizeFacts::order).thenComparing(Comparator.naturalOrder());

    private static double order(String size) {
        int letter = LETTERS.indexOf(size);
        if (letter >= 0) return letter;
        String n = size.replaceAll("[^0-9.]", "");
        return n.matches("[0-9]+(?:[.][0-9]+)?") ? 100 + Double.parseDouble(n) : 100_000;
    }

    private static String cm(Object n) { return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString(); }

    private static boolean blank(Object o) { return o == null || o.toString().isBlank(); }

    private static List<Map<?, ?>> maps(Object o) {
        List<Map<?, ?>> all = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) if (x instanceof Map<?, ?> m) all.add(m);
        return all;
    }
}
