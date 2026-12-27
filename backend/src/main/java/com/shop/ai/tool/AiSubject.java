package com.shop.ai.tool;

import com.shop.common.actor.Actor;

/** 누구의 권한으로 도는가. 접수할 때 잡아 메모리로만 들고 다닌다. 토큰은 담지 않는다 */
public sealed interface AiSubject {

    Actor actor();

    /** @param requestIp 질문을 보낸 요청의 접속 주소. 실행하는 동안 접속 기록에만 쓰고 저장하지 않는다. 접수가 아닌 자리에서는 null */
    record Admin(long adminUserId, long adminSessionId, String requestIp) implements AiSubject {
        public Admin(long adminUserId, long adminSessionId) { this(adminUserId, adminSessionId, null); }

        /** 로그나 오류 글에 접속 주소가 섞이지 않게 뺀다 */
        @Override public String toString() { return "Admin[" + adminUserId + ", " + adminSessionId + "]"; }

        @Override public Actor actor() { return Actor.admin(adminUserId); }
    }

    /** deviceId = 로그인한 기기 행 */
    record Member(long memberId, long deviceId) implements AiSubject {
        @Override public Actor actor() { return Actor.member(memberId); }
    }
}
