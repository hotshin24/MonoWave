package com.shop.ai.run;

import com.shop.ai.run.AiRows.Run;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 회원 모듈이 부르는 AI 쪽 창구 */
@Service
public class AiMemberSupport {

    private final AiMapper mapper;

    public AiMemberSupport(AiMapper mapper) { this.mapper = mapper; }

    /**
     * 탈퇴 확정: 도는 실행을 끝내고, 질문·답·내용 해시와 도구 호출의 인자·근거를 비우고, 요청 키를 실행 번호로 만든 값으로 바꾸고, 실행과 대화의 회원 연결을 끊는다. 횟수와 비용 기록은 남는다.
     * 탈퇴 시각은 회원 행에도 있어, 같은 값이 AI 기록에 남으면 다시 이어진다. 그래서 날짜만 넣고, 도는 실행은 만료 일시로 닫는다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forget(long memberId, LocalDateTime now) {
        for (Run r : mapper.lockOfMember(memberId)) {
            if (!r.aiRunStatusCd.equals("ACCEPTED") && !r.aiRunStatusCd.equals("RUNNING")) continue;
            mapper.revokeModelCalls(r.aiRunId, r.expiresAt);   // 늦은 답이 비용을 바꾸지 못하게 먼저 닫고 비용을 더한다
            mapper.revokeToolCalls(r.aiRunId, r.expiresAt);
            mapper.revokeRun(r.aiRunId, r.expiresAt);
        }
        LocalDateTime day = now.toLocalDate().atStartOfDay();
        mapper.unlinkModelCalls(memberId);
        mapper.unlinkToolCalls(memberId);
        mapper.unlinkRuns(memberId, day);
        mapper.unlinkConversations(memberId, day);
    }

    /** 요청 키를 바꾸기 전에 탈퇴한 회원의 실행 가운데 원문이 남은 것. 다 바꾸면 대상이 없다 */
    public java.util.List<Long> keysLeft(long after, int size) { return mapper.findKeysLeft(after, size); }

    @Transactional
    public boolean purgeKey(long runId) { return mapper.purgeKey(runId) == 1; }
}
