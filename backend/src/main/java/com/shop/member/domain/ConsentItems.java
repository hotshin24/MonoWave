package com.shop.member.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 동의 항목 묶음 (회원 정책명세 동의 항목 목록, 17-3). 가입·마이페이지·결과 통지가 함께 쓴다. */
public final class ConsentItems {

    /** 필수 동의·고지 확인: 언제나 Y, 철회 대상 아님 (법률 L9-1) */
    public static final Set<String> REQUIRED = Set.of("TERMS_OF_SERVICE", "PRIVACY_NOTICE");

    /** 동의할 때 문서 버전을 남기는 개인정보 동의 5개 (CK_MBR_CONSENT_TERMS_VER) */
    public static final Set<String> VERSIONED_OPTIONAL = Set.of("MARKETING_PRIVACY_COLLECTION", "BODY_INFORMATION", "ADVERTISING_PLATFORM_SHARE",
            "ANALYTICS_OVERSEAS_TRANSFER", "REFUND_ACCOUNT_STORAGE", "PERSONALIZED_EXHIBITION");

    /** 광고 수신 4개 (정보통신망법 50조, 처리 결과 통지 대상). 순서 = 통지 문구 순서 */
    public static final List<String> ADS = List.of("ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH", "NIGHT_ADVERTISING");

    /** 통지 문구의 항목 이름 (알림  예시) */
    public static final Map<String, String> AD_LABEL = Map.of("ADVERTISING_SMS", "문자", "ADVERTISING_EMAIL", "이메일",
            "ADVERTISING_PUSH", "앱 푸시", "NIGHT_ADVERTISING", "야간");

    /**
     * 마이페이지에서 바꿀 수 있는 항목 : 가입 때 받은 선택 동의 8개 + 이용·제공 내역 통지.
     * 환불 계좌 보관은 계좌 등록 때 받는 동의라 넣지 않는다(1차는 가입 때 N). 순서 = 화면 순서
     */
    public static final List<String> EDITABLE = List.of("ADVERTISING_EMAIL", "ADVERTISING_SMS", "ADVERTISING_PUSH", "NIGHT_ADVERTISING",
            "MARKETING_PRIVACY_COLLECTION", "BODY_INFORMATION", "ADVERTISING_PLATFORM_SHARE", "ANALYTICS_OVERSEAS_TRANSFER", "PRIVACY_USAGE_NOTICE", "PERSONALIZED_EXHIBITION");

    



    public static final Set<String> CLOSED = Set.of("ANALYTICS_OVERSEAS_TRANSFER");

    /**
     * 가입 뒤에 따로 받는 동의: 구매 기록으로 맞춤 기획전 (회원, 2026-12-25 15:13 답). 가입 요청에 있어도 행을 만들지 않는다.
     * 동의 글의 버전(shop.member.terms-versions)이 없으면 켤 수 없고 화면에도 보이지 않는다
     */
    public static final Set<String> AFTER_JOIN = Set.of("PERSONALIZED_EXHIBITION");

    /** 안내·통지 최근 발송 일시를 현재 행에 두는 항목 (CK_MBR_CONSENT_NOTICE_SENT_AT) */
    public static final Set<String> NOTICE_CARRIED = Set.of("PRIVACY_USAGE_NOTICE", "ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH",
            "NIGHT_ADVERTISING");

    private ConsentItems() {
    }
}
