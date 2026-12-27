package com.shop.ai.answer;

import com.shop.ai.search.ProductSearch.Result;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 조건 없이 찾은 답을 어떻게 보일지. 실제 모델에서는 모델이 뜻을 읽어 정하고, 아래의 낱말은 모델이 말하지 않았을 때만 쓴다. "우산 있어요?"처럼 우리가 알아듣지 못한 말이면 전체 상품을 맞는 상품이라고 하지 않고 되묻고,
 * "What's new?"처럼 그냥 둘러보는 말이면 상품을 그대로 보인다. 둘러보는 말은 글의 낱말이 모두 아래에 있을 때뿐이다: 모르는 낱말이 하나라도 있으면 그것을 찾는 것일 수 있다.
 */
final class Browsing {

    private static final Set<String> EN = new HashSet<>(List.of((
            "what what's whats is are s m d ll ve re t i i'm i'd a an the and or of to in on at for from by it its there here do does you your u we our us me my have has had got get can could would should will may might please thanks thank just only "
            + "any anything some something someone everything every all else other others another different more next again still "
            + "show see look looking browse browsing around through find finding search shop shopping list give tell help want like love need choose pick picks recommend recommendation recommendations suggest suggestion suggestions surprise "
            + "new newest latest recent recently arrival arrivals arrived in-season season this week month now today popular best trending trend trends trendy bestseller bestsellers seller sellers selling top hot favorite favorites good nice great cool pretty cute "
            + "cheap cheaper cheapest affordable low lower lowest price prices priced first sort order "
            + "store collection range selection stock available style styles product products item items thing things piece pieces clothes clothing stuff not sure don don't know idea ideas it's that's let's lets").split(" ")));
    /** 한 낱말(띄어쓰기로 나눈 것)이 통째로 맞아야 한다. "볼캡", "주얼리", "새우"처럼 앞 글자만 같은 물건은 맞지 않는다 */
    private static final Pattern KO = Pattern.compile("(?:(?:신상품|신상|새로운|새로|새|최신|최근|요즘|유행하는|유행|인기|베스트|추천|아무거나|아무|뭐|뭘|뭔가|무엇|무슨|어떤|전체|전부|모두|모든|다른|다|좀|가장|제일|더|많이|잘|팔리는|나가는|나온|들어온|예쁜|괜찮은|좋은|오늘|이번|시즌|지금|싼|저렴한|낮은|가격|순서|순|먼저|그냥|여기|한번|어디)"
            + "|상품|제품|옷|거|것|물건|스타일|종류)+(?:들)?(?:이|가|은|는|을|를|도|만|로|으로|부터|중에|중|에|의|예요|에요|인가요|야|요|죠|지)?"
            + "|(?:보여|추천해|골라|알려|찾아|해)(?:줘|줘요|주세요|주실래요|줄래요|줄래|봐|봐요)?|(?:보고|구경하고|둘러보고|사고)|싶어요?|싶은데요?|싶습니다|볼게요?|볼까요?|볼래요?|둘러볼게요?|구경할게요?|구경만?|할게요?|할래요?|있어요?|있나요|있니|있습니까|있을까요?|있는|주세요|줘요?|팔아요|파나요");

    private Browsing() {}

    /** 걸린 조건이 하나도 없이 찾은 결과인가. 풀어 준 조건, 이번에 빼 달라고 한 조건, 빼고 찾은 값이나 상품이 있으면 고객이 무엇을 찾는지는 아는 것이다 */
    static boolean nothing(Result r) {
        return r.state().conditions().isEmpty() && r.relaxed().isEmpty() && r.removed().isEmpty() && r.state().excluded().isEmpty() && r.state().waived().isEmpty();
    }

    /**
     * 뜻은 모델이 읽는다: 모델이 까닭을 말했으면 그대로 따른다. 서버가 지키는 것은 조건이 하나도 없는 결과를 맞는 상품이라고 하지 않는 것({@link #nothing})뿐이다.
     * 낱말로 정하는 것은 모델이 까닭을 말하지 않았을 때(테스트 모델)만이다
     * @param asked 고객이 이번에 쓴 글 @param noFilter 조건 없이 찾은 까닭 (SearchAnswer.Turn), 모르면 null
     */
    static boolean unclear(String asked, String noFilter, Result r) { return r != null && nothing(r) && (r.hits().isEmpty() || (noFilter == null ? !just(asked) : !noFilter.equals("BROWSE"))); }

    /** 무엇이라고 말하지 않고 둘러보겠다는 말인가. 글이 없으면(단추) 그렇다고 본다 */
    static boolean just(String asked) {
        if (asked == null) return true;
        List<String> words = Pattern.compile("[^\\p{L}\\p{N}'-]+").splitAsStream(asked.toLowerCase(Locale.ROOT).replace('’', '\'')).filter(w -> w.codePoints().anyMatch(Character::isLetterOrDigit)).toList();
        return words.stream().allMatch(w -> EN.contains(w) || KO.matcher(w).matches());
    }
}
