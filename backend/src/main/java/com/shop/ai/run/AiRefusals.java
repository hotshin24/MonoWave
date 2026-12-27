package com.shop.ai.run;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 접수하지 않은 AI 질문 (자연어 시연 관제 그룹, 12-27). 거절한 질문은 실행 행을 만들지 않아 관제 화면에 보이지 않던 것을 센다.
 * 이 서버의 메모리에만 있고 다시 켜면 사라진다. 질문의 글, 회원과 관리자의 번호는 받지도 적지도 않는다: 때, 도우미, 고객인지 관리자인지, 까닭뿐이다.
 */
@Component
public class AiRefusals {

    /** 화면에 보일 최근 것. 건수는 오늘 전부를 센다 */
    static final int LATEST = 20;

    /** 접수를 막은 까닭. 이용자에게는 말하지 않는 것(금액)도 관제에는 보인다 */
    public enum Why {
        /** 하루 금액 한도 */ DAILY_COST,
        /** 한 사람의 하루 횟수 */ DAILY_COUNT,
        /** 업체 지출 한도(비용의 문 포함)로 새 접수를 닫아 둠 */ SPEND_LIMIT,
        /** 앞선 질문이 아직 도는 중 */ BUSY,
        /** 자리가 없음 */ CROWDED,
        /** 개인정보로 보이는 글 */ PRIVATE_TEXT,
        /** 글자 수, 형식, 화면 값 */ INPUT,
        /** 꺼 둔 도우미, 시작하지 않은 설정 */ CLOSED,
        /** 권한이나 로그인 */ NOT_ALLOWED,
        OTHER
    }

    /** 까닭을 아는 거절. 이용자의 응답은 보통 거절과 똑같다 */
    static final class Refused extends BusinessException {
        private final Why why;

        Refused(ErrorCode code, String message, Why why) {
            super(code, message);
            this.why = why;
        }
    }

    /** @param agentCd 이 서버가 모르는 이름이면 null: 받은 글을 되적지 않는다 */
    public record One(LocalDateTime at, String agentCd, boolean customer, Why why) {}

    private final Clock clock;
    private final LocalDateTime since;
    private final Deque<One> latest = new ArrayDeque<>();
    private final Map<Why, Integer> counts = new TreeMap<>();
    private LocalDate day;

    public AiRefusals(Clock clock) {
        this.clock = clock;
        this.since = LocalDateTime.now(clock);
    }

    static Why why(BusinessException e) {
        if (e instanceof Refused r) return r.why;
        return switch (e.code()) {
            case AI_MEASUREMENT_NOT_SENT, AI_NAME_NOT_SENT -> Why.PRIVATE_TEXT;
            case AI_INPUT_INVALID -> Why.INPUT;
            case AI_NOT_ALLOWED -> Why.NOT_ALLOWED;
            case AI_UNAVAILABLE -> Why.CLOSED;
            case AI_LIMITED -> "BUSY".equals(e.properties().get("reason")) ? Why.BUSY : "DAILY_LIMIT".equals(e.properties().get("reason")) ? Why.DAILY_COUNT : Why.CROWDED;
            default -> Why.OTHER;
        };
    }

    synchronized void add(String agentCd, boolean customer, BusinessException e) {
        LocalDateTime now = LocalDateTime.now(clock);
        today(now.toLocalDate());
        Why why = why(e);
        counts.merge(why, 1, Integer::sum);
        latest.addFirst(new One(now, agentCd, customer, why));
        if (latest.size() > LATEST) latest.removeLast();
    }

    /** 오늘 것만 */
    public synchronized Map<String, Object> read() {
        LocalDate date = LocalDate.now(clock);
        today(date);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("since", since.toLocalDate().equals(date) ? since : date.atStartOfDay());   // 이때부터 센 것이다
        m.put("total", counts.values().stream().mapToInt(Integer::intValue).sum());
        m.put("counts", counts.entrySet().stream().map(x -> Map.of("why", x.getKey(), "cnt", x.getValue())).toList());
        m.put("latest", List.copyOf(latest));
        return m;
    }

    private void today(LocalDate date) {
        if (date.equals(day)) return;
        day = date;
        counts.clear();
        latest.clear();
    }
}
