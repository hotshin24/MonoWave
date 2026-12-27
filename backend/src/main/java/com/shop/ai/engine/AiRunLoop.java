package com.shop.ai.engine;

import com.shop.ai.model.AiImage;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.Message;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.ToolResult;
import com.shop.ai.model.AiModelException;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

/**
 * 실행 한 건의 반복: 모델 호출 → 도구 함께 조회 → 결과를 모델에. 엔진 스레드에서 돌고 트랜잭션을 열지 않는다.
 * 멈추는 까닭은 하나씩 이름이 있다. 재시도는 여기 한 곳에서만 한다.
 */
public class AiRunLoop {

    private static final Logger log = LoggerFactory.getLogger(AiRunLoop.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final int VENDOR_PROMPT_TOKENS = 1_000;   // 넉넉히 잡은 값. 실제 모델 시험에서 확인
    /** 도구를 하나도 부르지 않고 끝내려 할 때 한 번만 보내는 글. 답을 정해 주지 않는다: 자료가 필요 없는 말이면 그대로 답하면 된다 */
    static final String LOOK_FIRST = "[From the server, not from the person] Use an allowed tool if the answer needs example store data. Otherwise return the final JSON object using the supplied schema.";

    /** 도구가 고를 것을 주었는데 답의 그 칸을 비워 냈을 때 한 번만 보내는 글. 무엇을 고르라고 정해 주지 않는다 */
    static final String PICK_ONE = "[From the server, not from the person] The tool returned valid choices, but \"%s\" is empty. Pick one and return the complete final JSON object with its ID in \"%s\". Keep the response language.";

    /** 고를 것이 있는데 비워 둔 칸의 이름. 없으면 null. 가장 뒤의 결과만 본다 */
    private static String unpicked(String text, Map<String, Outcome> evidence) {
        String key = null;
        for (Outcome o : evidence.values()) if (o.state() instanceof Picks p) key = p.pickKey();
        if (key == null || text == null || text.isBlank()) return null;
        try {
            tools.jackson.databind.JsonNode a = JSON.readTree(text);
            return a.isObject() && a.path(key).asString("").isBlank() ? key : null;
        } catch (tools.jackson.core.JacksonException e) {
            return null;
        }
    }

    /** 할 일을 이미 정한 답인가: 음성의 "장바구니 열어 줘"처럼 화면 동작만 고른 답은 찾을 자료가 없으므로 다시 묻지 않는다 */
    private static boolean acts(String text) {
        try {
            return text != null && !text.isBlank() && JSON.readTree(text).path("actions").isArray() && !JSON.readTree(text).path("actions").isEmpty();
        } catch (tools.jackson.core.JacksonException e) {
            return false;
        }
    }

    /** 도구 없이 끝내려 한 답을 한 번 다시 묻는 요청이거나, 고르지 않은 답을 다시 묻는 요청인가 */
    public static boolean askedAgain(List<Message> messages) { 
        String s = messages.getLast().text();
        return s != null && (s.equals(LOOK_FIRST) || s.startsWith(PICK_ONE.substring(0, PICK_ONE.indexOf('%'))));
    }

    private static final int TOOLS_AT_ONCE = 4;   // 초안: DB 허가 2개에 몰리지 않게 함께 부르는 도구 수

    /** 시간과 재시도. 재시도는 호출마다 maxRetries번, 업체가 기다릴 시간을 알려 주지 않으면 retryMin~retryMax 사이 무작위 */
    public record Timing(int maxRetries, Duration retryMin, Duration retryMax, Duration modelTimeout, Duration total) {
        /** 확정한 초기값 */
        public static Timing initial() { return new Timing(1, Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(60), Duration.ofSeconds(120)); }

        Duration waitFor(AiModelException e) {
            return e.retryAfter() != null ? e.retryAfter() : Duration.ofNanos(ThreadLocalRandom.current().nextLong(retryMin.toNanos(), retryMax.toNanos() + 1));
        }
    }

    /** units = 숫자 칸 이름 → 단위. 도구 결과에 나온 칸의 것만 모델에 함께 준다 */
    public record Agent(String code, String model, String system, List<AiTool> tools, Timing timing, AiModelClient.Options options, Map<String, Object> resultSchema, Map<String, String> units) {}

    public enum End { SUCCEEDED, PARTIALLY_SUCCEEDED, CANCELED, FAILED }

    public enum Failure { MODEL_ERROR, MODEL_REFUSED, ANSWER_CUT, SPEND_LIMIT, TOKEN_LIMIT, COST_LIMIT, TIMEOUT, SERVER_STOPPED, CALL_LIMIT, SUBJECT_REVOKED, BAD_REPLY, INTERNAL }

    /** 자료를 누가 찾았는가. 서버의 대비가 찾은 것을 AI의 성공으로 세지 않으려고 나눈다. MODEL_AGAIN = 서버가 한 번 다시 물은 뒤에 모델이 도구를 골랐다, NONE = 아무 도구도 부르지 않았다. SERVER_ONLY = 몸 이야기가 있어 모델에 묻지 않고 서버만 찾았다. MODEL_PICKED_AGAIN = 모델이 스스로 찾았지만 고르지 않아 서버가 한 번 다시 물었다 */
    public enum Lookup { MODEL, MODEL_AGAIN, MODEL_PICKED_AGAIN, SERVER, NONE, SERVER_ONLY }

    /** 조회하지 못한 도구와 까닭. partly = 같은 도구의 다른 조회는 성공했다 */
    public record Missed(String tool, AiToolGate.Denial denial, boolean partly, String why) {
        public Missed(String tool, AiToolGate.Denial denial, boolean partly) { this(tool, denial, partly, null); }
    }

    /**
     * answer = 검사하기 전의 모델 답, evidence = 자료 번호(r2) → 이번 실행의 도구 결과. 둘 다 성공일 때만 있다.
     * missed = 끝내 조회하지 못한 것. 모델이 말하지 않아도 서버가 화면에 밝힌다 (HX-9)
     */
    public record Result(End end, Failure failure, String answer, Map<String, Outcome> evidence, List<Missed> missed, Lookup lookup) {
        public Result(End end, Failure failure, String answer, Map<String, Outcome> evidence, List<Missed> missed) { this(end, failure, answer, evidence, missed, null); }

        public Result(End end, Failure failure, String answer, Map<String, Outcome> evidence) { this(end, failure, answer, evidence, List.of()); }

        public Result(End end, Failure failure, String answer) { this(end, failure, answer, Map.of()); }

        static Result failed(Failure f) { return new Result(End.FAILED, f, null); }
    }

    /** @param turn 몇 번째 모델 차례인지. 다시 불러도 같은 차례 @param retryOfSeq 다시 부른 원래 호출의 순번, 처음이면 null */
    public record ModelStart(int seq, int turn, int attempt, Integer retryOfSeq, AiRunAllowance.Charge upper) {}

    /** 답을 받았으면 stop, 오류면 error가 있다. 길이 초과와 거절도 답을 받은 것이다 */
    public record ModelEnd(int seq, AiRunAllowance.Charge charge, AiModelClient.Stop stop, AiModelException.Kind error, String vendorCode,
                           String requestId, String model, Duration permitWait) {}

    /** 실행이 이미 취소되었거나 닫힘. 기록하는 쪽이 던지고, 모델은 부르지 않는다 */
    public static class StoppedException extends RuntimeException {}

    /** 호출 기록 자리. 질문·답·조회 결과는 넘기지 않는다 */
    public interface Recorder {
        /**
         * 부르기 바로 전. DB 허가와 모델 허가를 함께 쥐지 않으려고 모델 허가를 받기 전에 저장한다. 저장에 실패하면 부르지 않는다.
         * upper를 먼저 적어 두면 끝난 기록이 오지 않아도 쓴 돈이 적게 잡히지 않는다
         */
        default void modelStarted(ModelStart start) {}

        /** 모델 허가를 얻은 뒤, 부르기 바로 앞. 짧은 조회 트랜잭션 안에서 불린다. 실행이나 부모가 이미 닫혔거나 취소되었으면 false (P0 D16) */
        default boolean stillRunning() { return true; }

        /** 시작을 적었지만 남은 시간 안에 모델 허가를 못 얻어 부르지 않았다 */
        default void modelNotCalled(int seq) {}

        default void modelEnded(ModelEnd end) {}

        /** seq는 모델 호출과 이어지는 실행 안 순번. 함께 부르는 도구도 답에 적힌 차례대로 이 스레드가 시작 전에 매긴다 */
        default void toolStarted(int seq, int modelSeq, String callId, String tool) {}

        /** sentChars = 모델에 돌려준 글자 수 */
        default void toolEnded(int seq, Outcome outcome, int sentChars) {}
    }

    private final AiModelClient client;
    private final AiCallPermits permits;
    private final AiToolGate gate;
    private final AiRunExecutor executor;

    public AiRunLoop(AiModelClient client, AiCallPermits permits, AiToolGate gate, AiRunExecutor executor) {
        this.client = client;
        this.permits = permits;
        this.gate = gate;
        this.executor = executor;
    }

    /** @param allowance 이 실행의 몫. 자식 실행에는 부모의 것을 그대로 넘긴다 */
    public Result run(Agent agent, AiRunAllowance allowance, AiSubject subject, String question, BooleanSupplier canceled, Recorder recorder) { return run(agent, allowance, subject, question, null, canceled, recorder); }

    /** @param image 질문에 붙인 사진, 없으면 null */
    public Result run(Agent agent, AiRunAllowance allowance, AiSubject subject, String question, AiImage image, BooleanSupplier canceled, Recorder recorder) { return run(agent, allowance, subject, question, image, AiTool.Talk.NONE, canceled, recorder); }

    



    public Result serverOnly(Agent agent, AiRunAllowance allowance, AiSubject subject, AiTool.Talk talk, BooleanSupplier canceled, Recorder recorder) {
        try {
            AiTool due = agent.tools().stream().filter(t -> t.due() != null && t.due().test(talk)).findFirst().orElse(null);
            if (due == null) return Result.failed(Failure.INTERNAL);
            if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
            allowance.reserveTools(1);
            recorder.toolStarted(1, 0, null, due.name());
            Outcome o = gate.call(subject, AiToolGate.index(agent.tools()), due.name(), Map.of(), talk);
            recorder.toolEnded(1, o, 0);
            if (o.denial() != null && o.denial().fatal || !gate.stillAlive(subject)) return Result.failed(Failure.SUBJECT_REVOKED);
            return new Result(End.SUCCEEDED, null, "{\"text\":\"\"}", o.ok() ? Map.of("r1", o) : Map.of(), missed(List.of(new Asked(o.tool(), Map.of(), o.denial(), null))), Lookup.SERVER_ONLY);
        } catch (AiRunAllowance.ExhaustedException e) {
            return Result.failed(e.failure());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.failed(Failure.SERVER_STOPPED);
        } catch (Exception e) {
            log.error("AI 실행 내부 오류 {} {}", agent.code(), e.getClass().getName());   // 글이 섞일 수 있어 종류만
            return Result.failed(Failure.INTERNAL);
        }
    }

    /** @param talk 도구에 그대로 넘긴다 */
    public Result run(Agent agent, AiRunAllowance allowance, AiSubject subject, String question, AiImage image, AiTool.Talk talk, BooleanSupplier canceled, Recorder recorder) {
        Timing b = agent.timing();
        long end = allowance.deadline(b.total());
        Map<String, AiTool> tools = AiToolGate.index(agent.tools());
        List<AiModelClient.ToolSpec> specs = agent.tools().stream().map(t -> new AiModelClient.ToolSpec(t.name(), t.description(), t.schema(), t.requiredParams())).toList();
        // 접수에서 걸러도 앞선 대화, 상품 글, 시험 화면에 남아 있을 수 있어 보내기 바로 앞에서 한 번 더
        // 주문번호와 회원번호는 이 실행에서만 쓰는 임시 이름으로 바꿔 보내고 답과 도구 인자에서 되돌린다. 근거(evidence)와 기록은 원래 번호 그대로다
        AiNumberAlias alias = new AiNumberAlias();
        alias.hide(talk.earlier());   // 앞에서 송장번호라고 적은 값을 먼저 알려 둔다. 그 질문은 모델에 주는 앞선 대화에서 이미 빠졌을 수 있다
        List<Message> messages = new ArrayList<>(List.of(Message.user(alias.hide(AiPrivateText.hide(AiPhoneNumber.hide(question))), image)));
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        List<Asked> asks = new ArrayList<>();
        // JSON 답 형식과 도구를 함께 주면 모델이 도구를 건너뛰고 빈 형식만 채우는 일이 있다 (실제 모델 AI_RUN 488~491, 공식 문서 Prompting Claude Haiku 5.5). 도구가 있는 도우미는 모두 여기서 막는다:
        // ① 첫 호출에는 형식을 주지 않는다 ② 도구 없이 끝나면 한 번만 다시 묻는다 ③ 그래도 부르지 않았는데 도구 없이 답할 수 없는 말(due)이면 서버가 한 번 찾는다. 어느 길이었는지는 Result.lookup에 남는다
        boolean tooled = !specs.isEmpty() && agent.resultSchema() != null;
        Reply skipped = null;   // 도구를 하나도 부르지 않은 첫 답. 다시 묻기에 쓴다
        Reply open = null;   // 고를 것을 받고도 고르지 않은 답. 한 번 다시 묻고, 다시 물은 것이 잘못되면 이 답으로 끝낸다
        int openTurn = 0;
        AiTool due = agent.tools().stream().filter(t -> t.due() != null && t.due().test(talk)).findFirst().orElse(null);
        Sent known = null;   // 업체가 토큰 수를 알려 준 마지막 요청
        int seq = 0, modelSeq = 0, turn = 0;   // seq = 모델·도구 호출이 함께 쓰는 실행 안 순번
        try {
            while (true) {
                Reply reply = null;
                turn++;
                Integer retryOf = null;
                for (int attempt = 1; reply == null; attempt++) {
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    Duration left = Duration.ofNanos(end - System.nanoTime());
                    if (left.isNegative() || left.isZero()) return Result.failed(Failure.TIMEOUT);
                    List<Message> soFar = List.copyOf(messages);
                    AiRunAllowance.Hold hold;
                    try {
                        hold = allowance.reserveModel(inputUpper(agent, soFar, specs, known), canceled);
                    } catch (AiRunAllowance.ExhaustedException e) {
                        if ((open != null || skipped != null) && attempt == 1) {   // 다시 물을 몫이 없으면 앞의 답으로 끝낸다
                            reply = open != null ? open : skipped;
                            break;
                        }
                        // 끊긴 호출은 요금이 나갔을 수 있어 상한만큼 쓴 것으로 남는다. 다시 부를 몫이 모자라면 질문이 길어서가 아니라 모델 오류로 끝낸다
                        if (attempt > 1) return Result.failed(Failure.MODEL_ERROR);
                        throw e;
                    }
                    modelSeq = ++seq;
                    try {
                        recorder.modelStarted(new ModelStart(modelSeq, turn, attempt, retryOf, hold.upper()));
                    } catch (RuntimeException e) {
                        hold.land();   // 함께 도는 갈래가 오지 않을 답을 기다리지 않게. 몫은 최대치 그대로 둔다
                        throw e;
                    }
                    long asked = System.nanoTime();
                    long[] waited = {-1};   // 허가를 받아 부르기 시작했으면 기다린 시간
                    try {
                        reply = permits.model(left, () -> !canceled.getAsBoolean() && recorder.stillRunning(), rest -> {
                            waited[0] = System.nanoTime() - asked;
                            return client.call(new AiModelClient.Request(agent.code(), agent.model(), agent.system(), soFar, specs,
                                hold.maxOutputTokens(), rest.compareTo(b.modelTimeout()) < 0 ? rest : b.modelTimeout(), agent.options(), agent.resultSchema(), allowance.tag(), tooled && soFar.size() == 1));
                        });
                        if (reply == null) throw new StoppedException();
                    } catch (StoppedException e) {   // 허가를 기다리는 동안 끝난 실행. 모델은 부르지 않았다
                        hold.cancel();
                        recorder.modelNotCalled(modelSeq);
                        throw e;
                    } catch (InterruptedException e) {
                        if (waited[0] < 0) {
                            hold.cancel();
                            recorder.modelNotCalled(modelSeq);
                        } else recorder.modelEnded(new ModelEnd(modelSeq, hold.settleUnknown(), null, AiModelException.Kind.INTERRUPTED, null, null, null, Duration.ofNanos(waited[0])));
                        throw e;
                    } catch (AiRejectedException e) {   // 남은 시간 안에 모델 허가를 못 얻음. 모델은 부르지 않았다
                        hold.cancel();
                        recorder.modelNotCalled(modelSeq);
                        return Result.failed(Failure.TIMEOUT);
                    } catch (AiModelException e) {
                        recorder.modelEnded(new ModelEnd(modelSeq, e.kind().free ? hold.settle(new AiModelClient.Usage(0, 0, 0, 0)) : hold.settleUnknown(), null, e.kind(), e.vendorCode(), null, null, Duration.ofNanos(waited[0])));
                        retryOf = modelSeq;
                        // 한 번 다시 묻는 호출이 오류로 끝나면 앞에서 받은 답을 버리지 않는다. 쓴 돈은 위에서 적었다
                        if (skipped != null && turn == 2 && skipped.text() != null && !skipped.text().isBlank() && e.kind() != AiModelException.Kind.REFUSED && e.kind() != AiModelException.Kind.SPEND_LIMIT) {
                            reply = skipped;
                            break;
                        }
                        if (open != null && turn == openTurn + 1 && e.kind() != AiModelException.Kind.REFUSED && e.kind() != AiModelException.Kind.SPEND_LIMIT) {
                            reply = open;
                            break;
                        }
                        if (!e.kind().retryable || attempt > b.maxRetries()) return Result.failed(switch (e.kind()) {
                            case SPEND_LIMIT -> Failure.SPEND_LIMIT;
                            case REFUSED -> Failure.MODEL_REFUSED;
                            case BAD_REPLY -> Failure.BAD_REPLY;
                            case TIMEOUT -> Failure.TIMEOUT;
                            default -> Failure.MODEL_ERROR;
                        });
                        Duration wait = b.waitFor(e);
                        if (wait.toNanos() >= end - System.nanoTime()) return Result.failed(Failure.MODEL_ERROR);   // 기다려도 부를 시간이 없다
                        Thread.sleep(wait);
                        continue;
                    } catch (RuntimeException e) {   // 부르기 바로 앞의 확인에서 DB 오류. 부르지 않은 호출에 상한 비용이 남지 않게 (D25). 부른 뒤의 오류는 상한을 그대로 둔다
                        if (waited[0] < 0) {
                            hold.cancel();
                            recorder.modelNotCalled(modelSeq);
                        } else hold.land();
                        throw e;
                    }
                    // try 밖에서 적는다: 끝 기록을 저장하지 못한 것을 "부르지 않음"으로 읽고 과금된 호출의 행을 지우지 않게. 저장에 실패하면 상한 비용의 행이 남는다
                    recorder.modelEnded(new ModelEnd(modelSeq, hold.settle(reply.usage()), reply.stop(), null, null, reply.requestId(), reply.model(), Duration.ofNanos(waited[0])));
                    if (AiRunAllowance.inputOf(reply.usage()) > 0) known = new Sent(soFar.size(), AiRunAllowance.inputOf(reply.usage()));
                }
                if (System.nanoTime() - end >= 0) return Result.failed(Failure.TIMEOUT);   // 늦게 온 답은 답으로도 도구 요청으로도 쓰지 않는다. 사용량은 위에서 적었다 (P0 D6)
                if (reply.stop() == AiModelClient.Stop.REFUSED) return Result.failed(Failure.MODEL_REFUSED);
                if (open != null && turn == openTurn + 1 && reply.calls().isEmpty() && (reply.stop() == AiModelClient.Stop.LENGTH || reply.text() == null || reply.text().isBlank())) reply = open;
                if (reply.stop() == AiModelClient.Stop.LENGTH) return Result.failed(Failure.ANSWER_CUT);   // 끊긴 답도 끊긴 도구 인자도 쓰지 않는다
                if (reply.calls().isEmpty() && tooled && asks.isEmpty() && skipped == null && !acts(reply.text())) {
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    skipped = reply;
                    if (reply.text() != null && !reply.text().isBlank()) messages.add(Message.model(reply));   // 빈 답은 돌려줄 수 없다
                    messages.add(Message.user(LOOK_FIRST));
                    continue;
                }
                if (reply.calls().isEmpty() && due != null && asks.isEmpty()) {   // 모델의 글은 찾기 전에 쓴 것이라 쓰지 않는다. 모델을 다시 부르지 않아 비용이 늘지 않는다
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    allowance.reserveTools(1);
                    int toolSeq = ++seq;
                    recorder.toolStarted(toolSeq, modelSeq, "server", due.name());
                    AiRunExecutor.Branch<Outcome> b1 = executor.fork(List.<Callable<Outcome>>of(() -> gate.call(subject, tools, due.name(), Map.of(), talk)), Duration.ofNanos(Math.max(1_000_000, end - System.nanoTime()))).getFirst();
                    Outcome o = b1.ok() ? b1.value() : Outcome.denied(due.name(), AiToolGate.Denial.INTERRUPTED);
                    recorder.toolEnded(toolSeq, o, 0);   // 모델에 보내지 않았다
                    if (o.denial() != null && o.denial().fatal || !gate.stillAlive(subject)) return Result.failed(Failure.SUBJECT_REVOKED);
                    if (o.ok()) evidence.put("r" + toolSeq, o);
                    asks.add(new Asked(o.tool(), Map.of(), o.denial(), null));
                    return new Result(End.SUCCEEDED, null, "{\"text\":\"\"}", evidence, missed(asks), Lookup.SERVER);
                }
                if (reply.calls().isEmpty()) {
                    if (reply.text() == null || reply.text().isBlank()) return Result.failed(Failure.BAD_REPLY);
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    String key = open == null ? unpicked(reply.text(), evidence) : null;
                    if (key != null) {
                        log.info("AI가 고르지 않아 한 번 다시 물음 {} {}", agent.code(), key);
                        open = reply;
                        openTurn = turn;
                        messages.add(Message.model(reply));
                        messages.add(Message.user(PICK_ONE.formatted(key, key)));
                        continue;
                    }
                    return gate.stillAlive(subject) ? new Result(End.SUCCEEDED, null, alias.restore(reply.text()), evidence, missed(asks), asks.isEmpty() ? Lookup.NONE : open != null ? Lookup.MODEL_PICKED_AGAIN : skipped != null ? Lookup.MODEL_AGAIN : Lookup.MODEL) : Result.failed(Failure.SUBJECT_REVOKED);
                }
                if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                if (reply.calls().stream().map(AiModelClient.ToolCall::id).distinct().count() < reply.calls().size()) return Result.failed(Failure.BAD_REPLY);   // 결과를 어느 요청에 돌려줄지 모른다
                allowance.reserveTools(reply.calls().size());
                List<Callable<Outcome>> work = new ArrayList<>();
                int firstToolSeq = seq + 1;
                for (AiModelClient.ToolCall c : reply.calls()) {
                    recorder.toolStarted(++seq, modelSeq, c.id(), AiToolGate.nameForRecord(tools, c.name()));
                    Map<String, Object> args = alias.restore(c.args());
                    work.add(() -> gate.call(subject, tools, c.name(), args, talk));
                }
                List<AiRunExecutor.Branch<Outcome>> done = new ArrayList<>();
                for (int i = 0; i < work.size(); i += TOOLS_AT_ONCE)
                    done.addAll(executor.fork(work.subList(i, Math.min(i + TOOLS_AT_ONCE, work.size())), Duration.ofNanos(Math.max(1_000_000, end - System.nanoTime()))));
                List<Outcome> outcomes = new ArrayList<>();
                for (int i = 0; i < done.size(); i++) outcomes.add(done.get(i).ok() ? done.get(i).value() : Outcome.denied(AiToolGate.nameForRecord(tools, reply.calls().get(i).name()), AiToolGate.Denial.INTERRUPTED));
                int[] keep = outcomes.stream().mapToInt(o -> o.rows() == null ? 0 : o.rows().size()).toArray();
                List<ToolResult> results = resultsOf(reply, outcomes, keep, firstToolSeq, agent, alias);
                // 줄이 많아 다음 요청이 몫을 넘으면 오류로 끝내지 않고, 줄이 가장 많은 조회의 뒤쪽을 덜 보낸다. 잘렸다고 알리고 건수와 합계는 그대로다. 화면의 표는 서버가 조회한 전체로 만든다 (12-28 시험대 찾8)
                for (int big; (big = widest(keep)) >= 0; ) {
                    List<Message> next = new ArrayList<>(messages);
                    next.add(Message.model(reply));
                    next.add(Message.tools(results));
                    if (inputUpper(agent, next, specs, known) <= allowance.inputRoom()) break;
                    keep[big] /= 2;
                    results = resultsOf(reply, outcomes, keep, firstToolSeq, agent, alias);
                }
                for (int i = 0; i < keep.length; i++) if (outcomes.get(i).ok() && keep[i] < outcomes.get(i).rows().size()) log.info("AI에 보내는 줄을 줄임 {} {} {} -> {}", agent.code(), outcomes.get(i).tool(), outcomes.get(i).rows().size(), keep[i]);
                boolean revoked = false;
                for (int i = 0; i < outcomes.size(); i++) {
                    AiModelClient.ToolCall c = reply.calls().get(i);
                    Outcome o = outcomes.get(i);
                    recorder.toolEnded(firstToolSeq + i, o, results.get(i).json().length());
                    if (o.ok()) evidence.put("r" + (firstToolSeq + i), o);
                    asks.add(new Asked(o.tool(), c.args() == null ? Map.of() : c.args(), o.denial(), o.ok() ? com.shop.ai.tool.AiSeen.gap(o) : null));
                    revoked |= o.denial() != null && o.denial().fatal;
                }
                if (revoked) return Result.failed(Failure.SUBJECT_REVOKED);
                messages.add(Message.model(reply));
                messages.add(Message.tools(results));
            }
        } catch (AiRunAllowance.ExhaustedException e) {
            return Result.failed(e.failure());
        } catch (StoppedException e) {
            return new Result(End.CANCELED, null, null);
        } catch (InterruptedException e) {
            // 지금 실행 스레드를 끊는 것은 앱을 끌 때뿐이다 (취소는 canceled로 온다). 자식 실행을 붙이면 부모의 시간 초과와 나눠야 한다
            Thread.currentThread().interrupt();
            return Result.failed(Failure.SERVER_STOPPED);
        } catch (Exception e) {
            if (Thread.currentThread().isInterrupted()) return Result.failed(Failure.SERVER_STOPPED);   // 닫힌 스레드 풀이 도구를 거절함
            // 오류 글에는 질문이나 조회한 값이 들어 있을 수 있어 종류와 난 자리만 남긴다
            StackTraceElement at = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
            log.error("AI 실행 내부 오류 {} {} {}", agent.code(), e.getClass().getName(), at);
            return Result.failed(Failure.INTERNAL);
        }
    }

    /** 줄을 더 줄일 수 있는 조회 가운데 줄이 가장 많은 것. 없으면 -1 */
    private static int widest(int[] keep) {
        int at = -1;
        for (int i = 0; i < keep.length; i++) if (keep[i] > 1 && (at < 0 || keep[i] > keep[at])) at = i;
        return at;
    }

    private static List<ToolResult> resultsOf(Reply reply, List<Outcome> outcomes, int[] keep, int firstToolSeq, Agent agent, AiNumberAlias alias) {
        List<ToolResult> out = new ArrayList<>();
        for (int i = 0; i < outcomes.size(); i++) {
            Outcome o = outcomes.get(i);
            // 관리자가 적은 글(요청 제목 등)에 든 번호도 가린다
            out.add(new ToolResult(reply.calls().get(i).id(), !o.ok(), alias.hide(AiPrivateText.hide(AiPhoneNumber.hide(JSON.writeValueAsString(forModel(o, "r" + (firstToolSeq + i), agent.units(), keep[i])))))));
        }
        return out;
    }

    private record Asked(String tool, Map<String, Object> args, AiToolGate.Denial denial, String gap) {}

    /**
     * 끝내 조회하지 못한 것. 같은 도구를 같은 조건으로 다시 불러 성공했으면 뺀다. 조건을 잘못 적어 거절된 것은 고쳐 불러 성공했으면 뺀다.
     * 없는 도구를 부른 것은 조회할 자료가 없는 것이라 세지 않는다.
     */
    private static List<Missed> missed(List<Asked> asks) {
        Map<String, Missed> out = new LinkedHashMap<>();
        for (Asked a : asks) {
            if (a.gap() != null) {   // 성공했지만 찾지 못했거나 볼 수 있는 것만 받음
                out.putIfAbsent(a.tool(), new Missed(a.tool(), null, true, a.gap()));
                continue;
            }
            if (a.denial() == null || a.denial() == AiToolGate.Denial.TOOL) continue;
            boolean same = asks.stream().anyMatch(b -> b.denial() == null && b.tool().equals(a.tool()) && b.args().equals(a.args())), any = asks.stream().anyMatch(b -> b.denial() == null && b.tool().equals(a.tool()));
            if (!same && !(any && a.denial() == AiToolGate.Denial.ARGUMENT)) out.putIfAbsent(a.tool(), new Missed(a.tool(), a.denial(), any));
        }
        return List.copyOf(out.values());
    }

    /** 이미 보낸 요청의 메시지 수와, 업체가 알려 준 그 요청의 입력 토큰 */
    private record Sent(int messages, long tokens) {}

    /**
     * 이번 요청의 입력 토큰 상한: 보낼 글의 바이트 수(토큰 하나는 적어도 1바이트) + 그대로 돌려줄 지난 답의 몫 + 업체가 도구와 답 형식 때문에 붙이는 지시문.
     * 앞에서 보낸 글은 업체가 센 실제 토큰을 알므로 그 값으로 세고, 새로 붙은 글만 바이트로 센다. 다시 바이트로 세면 지시문과 도구가 실제의 3배로 잡혀,
     * 한 번 조회한 뒤 답을 부르지 못하고 TOKEN_LIMIT로 끝난다 (12-28 시험대 찾8). 첫 요청에는 답 형식이 없었을 수 있어 형식은 언제나 새로 센다
     */
    private static long inputUpper(Agent agent, List<Message> messages, List<AiModelClient.ToolSpec> specs, Sent known) {
        Object form = agent.resultSchema() == null ? Map.of() : agent.resultSchema();
        long all = upper(List.of(agent.system(), messages, specs, form), messages);
        if (known == null) return all;
        List<Message> added = messages.subList(known.messages(), messages.size());
        return Math.min(all, known.tokens() + upper(List.of(added, form), added));
    }

    private static long upper(List<?> sent, List<Message> messages) {
        return JSON.writeValueAsBytes(sent).length + VENDOR_PROMPT_TOKENS + messages.stream().filter(m -> m.turn() != null).mapToLong(m -> m.turn().tokensUpper()).sum()
                + messages.stream().filter(m -> m.image() != null).mapToLong(m -> m.image().tokensUpper()).sum();
    }

    /** 거절은 까닭만 알린다. 권한과 담당 범위는 구분하지 않는다 */
    /** 숫자 칸마다 단위. 실측처럼 안쪽에 든 칸도 본다 */
    private static void units(Object v, Map<String, String> labels, Map<String, String> out) {
        if (v instanceof Map<?, ?> m) m.forEach((k, x) -> {
            if (x instanceof Number && labels.containsKey(k.toString())) out.put(k.toString(), labels.get(k.toString()));
            else units(x, labels, out);
        });
        else if (v instanceof java.util.Collection<?> c) c.forEach(x -> units(x, labels, out));
    }

    /**
     * 금액에 쉼표를 넣어 준다. 모델은 받은 모양 그대로 옮겨 적으므로 답에도 쉼표가 들어가고, 10~19억의 금액이 전화번호 모양으로 읽히지 않는다 (12-27 실제 회의에서 비용의 문이 막음). 근거로 남는 값은 그대로 수다
     */
    static Object readable(Object v, Map<String, String> labels) {
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            m.forEach((k, x) -> out.put(k.toString(), x instanceof Number n && "원".equals(labels.get(k.toString())) ? won(n) : readable(x, labels)));
            return out;
        }
        return v instanceof java.util.Collection<?> c ? c.stream().map(x -> readable(x, labels)).toList() : v;
    }

    private static Object won(Number n) {
        java.math.BigDecimal d = new java.math.BigDecimal(n.toString());
        return d.abs().compareTo(java.math.BigDecimal.valueOf(1000)) < 0 ? n : String.format("%,d", d.toBigInteger()) + (d.stripTrailingZeros().scale() > 0 ? "." + d.stripTrailingZeros().toPlainString().split("[.]")[1] : "");
    }

    private static Map<String, Object> forModel(Outcome o, String ref, Map<String, String> labels, int keep) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (o.ok()) {
            // 마지막 답은 ref와 줄 번호 i로 자료를 가리킨다. 값은 서버가 채운다 (구현 명세 2장)
            m.put("ref", ref);
            m.put("tool", o.tool());
            m.put("asOf", o.asOf().toString());
            m.put("conditions", o.conditions());
            Map<String, String> units = new LinkedHashMap<>();
            units(o.summary(), labels, units);
            units(o.rows(), labels, units);
            m.put("units", units);
            m.put("totalCnt", o.totalCnt());
            m.put("truncated", o.truncated() || keep < o.rows().size());
            if (keep < o.rows().size()) m.put("rowsNote", "Only the first " + keep + " of " + o.rows().size() + " rows are here. The other rows exist. Do not say most, least, all or none about rows you cannot see.");
            if (!o.summary().isEmpty()) m.put("summary", readable(o.summary(), labels));
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Map<String, Object> r : o.rows().subList(0, keep)) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("i", rows.size());
                ((Map<?, ?>) readable(r, labels)).forEach((k, v) -> x.put(k.toString(), v));
                rows.add(x);
            }
            m.put("rows", rows);
        } else {
            m.put("error", switch (o.denial()) {
                case PERMISSION, SCOPE, SUBJECT -> "권한 없음";
                case TOOL -> "없는 도구";
                case ARGUMENT -> "인자가 맞지 않음";
                case BUSY -> "지금 바쁨";
                case FAILED, INTERRUPTED -> "조회 실패";
            });
        }
        return m;
    }
}
