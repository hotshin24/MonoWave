package com.shop.member.api;

import com.shop.ai.run.AiRunService;
import com.shop.ai.outfit.OutfitDesk;
import com.shop.ai.search.ProductSearchDesk;
import com.shop.ai.tool.AiSubject;
import com.shop.common.security.JwtService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 고객 AI 도우미. 로그인한 회원만 쓴다  */
@RestController
@RequestMapping("/api/members/ai")
public class MemberAiController {

    private final AiRunService runs;

    private final ProductSearchDesk desk;

    private final OutfitDesk outfits;

    private final com.shop.ai.size.SizeQuestionService sizes;

    public MemberAiController(AiRunService runs, ProductSearchDesk desk, OutfitDesk outfits, com.shop.ai.size.SizeQuestionService sizes) {
        this.sizes = sizes;
        this.runs = runs;
        this.desk = desk;
        this.outfits = outfits;
    }

    /** 상품 찾기의 더 보기, 정렬, 조건 바꾸기. 모델을 부르지 않고 저장하지 않는다  */
    @PostMapping("/product-search")
    public ProductSearchDesk.Response search(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestBody ProductSearchDesk.Request body) {
        return desk.search(subject(jwt), channel, body);
    }

    /** 코디의 한 부위 바꾸기, 사이즈 고르기, 합계. 모델을 부르지 않고 저장하지 않는다 */
    @PostMapping("/outfit")
    public OutfitDesk.Response outfit(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestBody OutfitDesk.Request body) {
        return outfits.change(subject(jwt), channel, body);
    }

    /** 지금 쓸 수 있는 도우미 */
    @GetMapping("/agents")
    public List<Agent> agents(@AuthenticationPrincipal Jwt jwt) {
        return runs.agents(subject(jwt)).stream().map(a -> new Agent(a.agentCd(), a.agentNm(), a.examples(), !"SIZE_HELPER".equals(a.agentCd()) || sizes.open(), runs.testModel(a.agentCd()))).toList();
    }

    /** @param fake 테스트 모델이 답하는가. 참일 때만 화면이 외부 AI를 부르지 않는다고 적는다
     * @param typed 글로 물을 수 있는가. 화면은 이것을 읽어 글 칸을 보인다: 서버의 스위치만 바꾸면 되고 화면을 다시 만들지 않는다 */
    public record Agent(String agentCd, String agentNm, List<String> examples, boolean typed, boolean fake) {}

    /** 질문 접수: 새로 받으면 202, 같은 요청 키면 200 */
    @PostMapping("/runs")
    public ResponseEntity<Map<String, Object>> start(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                                     @RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody AiRunService.Start body) {
        return respond(runs.accept(subject(jwt), channel, key, body));
    }

    /**
     * 정해 둔 물음으로 이 상품의 핏을 묻는다. 본문을 받지 않는다: 고객이 쓴 글이 들어올 자리가 없다 (치수-한계 B)
     */
    @PostMapping("/products/{styleNo}/fit-notes/{topic}")
    public ResponseEntity<Map<String, Object>> fitNote(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                       @PathVariable String styleNo, @PathVariable String topic, jakarta.servlet.http.HttpServletRequest http) {
        if (http.getContentLengthLong() > 0 || http.getHeader("Transfer-Encoding") != null || http.getQueryString() != null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please choose one of the questions.");
        // 요청 키는 그대로 저장되므로 화면이 만드는 UUID만 받는다
        if (key == null || !key.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please try again.");
        return respond(runs.ask(subject(jwt), channel, key, "SIZE_HELPER", styleNo, topic));
    }

    /** 사이즈를 글로 묻는다 (A안). 수나 몸 이야기가 있으면 모델을 부르지 않고 서버가 실측으로 답한다. 접속 기록에 남지 않게 본문으로만 받고 캐시하지 않는다 */
    @PostMapping("/products/{styleNo}/size-questions")
    public ResponseEntity<Map<String, Object>> sizeQuestion(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                            @PathVariable String styleNo, @RequestBody com.shop.ai.size.SizeQuestionService.Question body, jakarta.servlet.http.HttpServletRequest http) {
        if (key == null || !key.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please try again.");
        var a = sizes.ask(subject(jwt), channel, key, styleNo, body, http.getRemoteAddr());
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("kind", a.kind());
        if (a.message() != null) out.put("message", a.message());
        if (!a.facts().isEmpty()) out.put("facts", a.facts());
        if (a.run() != null) out.put("run", a.run().run());
        else {
            out.put("results", a.results());
            out.put("parts", a.parts());
            if (!a.choices().isEmpty()) out.put("choices", a.choices());
        }
        return ResponseEntity.status(a.run() != null && a.run().created() ? HttpStatus.ACCEPTED : HttpStatus.OK).cacheControl(org.springframework.http.CacheControl.noStore()).body(out);
    }

    /** 상태와 답 (본인 것만) */
    @GetMapping("/runs/{runNo}")
    public Map<String, Object> get(@AuthenticationPrincipal Jwt jwt, @PathVariable String runNo) { return runs.get(subject(jwt), runNo); }

    /** 취소 요청: 202, 이미 끝났으면 200 */
    @PostMapping("/runs/{runNo}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable String runNo) { return respond(runs.cancel(subject(jwt), runNo)); }

    private static ResponseEntity<Map<String, Object>> respond(AiRunService.Accepted a) { return ResponseEntity.status(a.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(a.run()); }

    /** 기기 번호가 없는 옛 토큰으로는 로그아웃을 확인할 수 없어 다시 로그인하게 한다 */
    private static AiSubject.Member subject(Jwt jwt) {
        if (!(jwt.getClaim(JwtService.DEVICE) instanceof Number n)) throw new BusinessException(ErrorCode.AI_NOT_ALLOWED, "Please sign in again.");
        return new AiSubject.Member(Long.parseLong(jwt.getSubject()), n.longValue());
    }
}
