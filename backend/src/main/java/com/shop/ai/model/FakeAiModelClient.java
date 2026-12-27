package com.shop.ai.model;

import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/** 가짜 모델 (비용 0, 밖으로 나가지 않음). 에이전트마다 답을 차례로 넣어 두고 한 번에 하나씩 꺼낸다. 넣어 둔 답이 없으면 정해진 글로 답한다.
 * Bean이 아니라 앱에서는 만들어지지 않는다. 설정으로 고르게 될 때 운영 설정에서는 켤 수 없어야 한다 (인계 11장). */
public class FakeAiModelClient implements AiModelClient {

    public interface Step {
        Reply reply(Request r) throws InterruptedException;
    }

    public static final Usage USAGE = new Usage(100, 20, 0, 0);

    private final Map<String, Queue<Step>> steps = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>(), all = new CopyOnWriteArrayList<>();
    private final Map<String, Reply> last = new ConcurrentHashMap<>();

    public FakeAiModelClient then(String agent, Step step) {
        steps.computeIfAbsent(agent, k -> new ConcurrentLinkedQueue<>()).add(step);
        return this;
    }

    /** 도구를 부르는 답 */
    public FakeAiModelClient thenTools(String agent, ToolCall... calls) {
        return then(agent, r -> new Reply(null, List.of(calls), Stop.TOOL_USE, USAGE, "fake", "fake"));
    }

    public FakeAiModelClient thenText(String agent, String text) {
        return then(agent, r -> new Reply(text, List.of(), Stop.END, USAGE, "fake", "fake"));
    }

    public FakeAiModelClient thenError(String agent, AiModelException.Kind kind) {
        return then(agent, r -> { throw new AiModelException(kind); });
    }

    /** 넣어 둔 답을 모두 비운다 */
    public void clear() { steps.clear(); }

    /** 받은 요청 (시험용). 도구를 부르지 않은 답을 엔진이 한 번 다시 물은 것은 빼고, 그것까지는 {@link #everyRequest} */
    public List<Request> requests() { return List.copyOf(requests); }

    public List<Request> everyRequest() { return List.copyOf(all); }

    @Override
    public Reply call(Request r) throws InterruptedException {
        all.add(r);
        // 다시 묻는 요청이면 앞의 답을 되풀이한다: 도구 없이 끝내기로 한 모델. 다르게 답하는 모델은 thenAgain으로 넣는다
        if (com.shop.ai.engine.AiRunLoop.askedAgain(r.messages())) {
            Queue<Step> again = steps.get(r.agent() + " again");
            Step s = again == null ? null : again.poll();
            Reply before = last.get(key(r));
            if (s != null) return s.reply(r);
            if (before != null) return before;
        }
        requests.add(r);
        Reply reply = next(r);
        last.put(key(r), reply);
        return reply;
    }

    private static String key(Request r) { return r.agent() + r.runTag() + r.messages().getFirst().text(); }

    /** 엔진이 한 번 다시 물었을 때의 답 */
    public FakeAiModelClient thenAgain(String agent, Step step) { return then(agent + " again", step); }

    private Reply next(Request r) throws InterruptedException {
        Queue<Step> q = steps.get(r.agent());
        Step s = q == null ? null : q.poll();
        return s != null ? s.reply(r) : new Reply("(테스트 모델의 답)", List.of(), Stop.END, USAGE, "fake", "fake");
    }
}
