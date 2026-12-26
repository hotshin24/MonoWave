/** 기획전 과 공지·유출 공지 띠. 빌드할 때 =on일 때만 보임 */
export const EXHIBITIONS_ENABLED = process.env.NEXT_PUBLIC_EXHIBITIONS === "on";
export const NOTICES_ENABLED = process.env.NEXT_PUBLIC_NOTICES === "on";

/** 담당자가 고른 어울리는 상품  */
export const PAIRINGS_ENABLED = process.env.NEXT_PUBLIC_PAIRINGS === "on";

/** 담당자가 짜는 메인 과 전시 메뉴. 메뉴를 켜면 메뉴·목록·경로 표시·사이트맵이 모두 전시 메뉴를 읽는다 */
export const HOME_DISPLAY_ENABLED = process.env.NEXT_PUBLIC_HOME_DISPLAY === "on";
export const DISPLAY_MENU_ENABLED = process.env.NEXT_PUBLIC_DISPLAY_MENU === "on";
/** 목록 API에 경로를 넣는 이름 */
export const LIST_PATH_PARAM = DISPLAY_MENU_ENABLED ? "menu" : "category";

export const NOTICE_TYPE: Record<string, string> = {
  GENERAL: "Notice",
  EVENT_RESULT: "Event results",
  PII_BREACH: "Personal data incident",
  REVIEW_POLICY: "Review policy",
  TERMS_CHANGE: "Terms and policy changes",
};
