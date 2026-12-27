package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.size.SizeTopics;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 사이즈 도우미의 답에서 서버가 쓰는 것. 실측 표는 늘 붙이고, 모델의 글을 버렸을 때(치수-한계 B)는 product_info의 값으로 글을 쓴다.
 * 물은 것을 먼저 말하고, 자료가 없으면 없다고 한다. 어느 사이즈가 맞는지, 무엇을 고를지는 말하지 않는다
 */
final class SizeFacts {

    private static final List<String> LETTERS = List.of("XXS", "XS", "S", "M", "L", "XL", "XXL", "XXXL");

    private SizeFacts() {}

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
