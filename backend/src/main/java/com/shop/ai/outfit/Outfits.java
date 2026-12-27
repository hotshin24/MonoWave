package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitBuilder.Piece;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 코디의 상품을 읽는 곳. 도구, 답 보기, 바꾸기가 같이 쓴다. 가격과 재고는 부를 때마다 다시 읽고 저장하지 않는다 */
@Service
public class Outfits {

    static final JsonMapper JSON = JsonMapper.builder().build();

    private final ProductQueryService products;
    private final ProductSearch search;

    private final java.time.Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public Outfits(ProductQueryService products, ProductSearch search, java.time.Clock clock) {
        this.products = products;
        this.search = search;
        this.clock = clock;
    }

    /** 때를 보지 않는 계산만 할 때 */
    public Outfits(ProductQueryService products, ProductSearch search) { this(products, search, null); }

    /** 지금이 추운 달(11월~2월)인가 */
    boolean cold() {
        int m = clock == null ? 6 : java.time.LocalDate.now(clock).getMonthValue();
        return m >= 11 || m <= 2;
    }

    /** 그 부위에서 지금 살 수 있는 상품 모두, 싼 것부터. 상의와 하의를 함께 파는 세트는 뺀다: 한 부위로 뽑으면 옷이 겹친다  */
    List<Hit> candidates(SalesChannel channel, OutfitState s, String part, boolean softToo) {
        java.util.Set<String> sets = products.setStyleNos();
        return search.search(channel, s.search(part, softToo), false, false, Integer.MAX_VALUE).hits().stream().filter(h -> !sets.contains(h.styleNo())).toList();
    }

    List<Hit> candidates(SalesChannel channel, OutfitState s, String part, boolean softToo, List<String> refusedColors, List<String> refusedMaterials) {
        java.util.Set<String> sets = products.setStyleNos();
        return search.candidates(channel, s.search(part, softToo), refusedColors, refusedMaterials).stream().filter(h -> !sets.contains(h.styleNo())).toList();
    }

    static List<Piece> pieces(List<Hit> hits) { return hits.stream().map(h -> new Piece(h.styleNo(), h.price().longValueExact())).toList(); }

    /** 지금의 한 줄. price가 null이면 지금 살 수 없다 */
    record Line(Item item, ProductCard card, String colorCd, Long price) {}

    /** @param channel 물은 화면의 채널. 그 채널에서 숨긴 상품은 살 수 없는 줄이 된다 */
    List<Line> lines(SalesChannel channel, OutfitState s) {
        Map<String, ProductCard> cards = products.cards(channel, s.now().stream().map(Item::styleNo).toList()).stream().collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
        return s.now().stream().map(i -> line(i, cards.get(i.styleNo()), s.sizes(i.part()))).toList();
    }

    private static Line line(Item i, ProductCard c, List<String> sizes) {
        BigDecimal best = null;
        String color = i.colorCd();
        if (c != null) for (ProductCard.ColorChip ch : c.colors) {
            if (i.colorCd() != null && !i.colorCd().equals(ch.colorCd)) continue;
            for (ProductCard.Size z : ch.sizes) {
                if (!z.purchasable || !sizes.isEmpty() && !sizes.contains(z.sizeCd)) continue;
                BigDecimal at = z.salePriceAmt != null ? z.salePriceAmt : ch.salePriceAmt != null ? ch.salePriceAmt : c.salePriceAmt;
                if (at != null && (best == null || at.compareTo(best) < 0)) {
                    best = at;
                    color = ch.colorCd;
                }
            }
        }
        return new Line(i, c, color, best == null ? null : best.longValueExact());
    }

    /** 색을 정하지 않은 상품을 화면이 어느 색으로 보일지. 묶음을 만들 때 정해 두어, 글이 말한 색과 화면의 색이 갈라지지 않게 한다 @param sizes 품번마다 고객이 말한 사이즈 */
    Map<String, ProductCard.ColorChip> shown(SalesChannel channel, Map<String, List<String>> sizes) {
        Map<String, ProductCard.ColorChip> out = new LinkedHashMap<>();
        if (sizes.isEmpty()) return out;
        for (ProductCard c : products.cards(channel, List.copyOf(sizes.keySet()))) {
            String color = line(new Item("", c.styleNo, null), c, sizes.getOrDefault(c.styleNo, List.of())).colorCd;
            c.colors.stream().filter(x -> x.colorCd.equals(color)).findFirst().ifPresent(x -> out.put(c.styleNo, x));
        }
        return out;
    }

    /** 화면에 줄 코디. 하나라도 살 수 없으면 합계를 내지 않는다 */
    Map<String, Object> view(SalesChannel channel, OutfitState s) {
        List<Map<String, Object>> items = new ArrayList<>();
        List<Line> lines = lines(channel, s);
        for (Line l : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("part", l.item.part());
            m.put("styleNo", l.item.styleNo());
            m.put("colorCd", l.colorCd);
            m.put("priceAmt", l.price);
            m.put("inStock", l.price != null);
            m.put("sizes", s.sizes(l.item.part()));
            m.put("product", l.card);   // 더는 보이지 않는 상품이면 null
            items.add(m);
        }
        return totals(s, items, lines.stream().map(Line::price).toList());
    }

    static Map<String, Object> totals(OutfitState s, List<Map<String, Object>> items, List<Long> prices) {
        Long total = prices.contains(null) ? null : prices.stream().mapToLong(x -> x).sum();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("gender", s.gender());
        out.put("items", items);
        out.put("totalAmt", total);
        out.put("budgetAmt", s.maxTotal() == null ? null : s.below() ? s.maxTotal() + 1 : s.maxTotal());
        out.put("budgetBelow", s.below());
        out.put("overBudgetAmt", total == null || s.maxTotal() == null || total <= s.maxTotal() ? null : total - (s.below() ? s.maxTotal() + 1 : s.maxTotal()));
        return out;
    }
}
