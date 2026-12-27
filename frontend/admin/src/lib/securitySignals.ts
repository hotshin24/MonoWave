import { adminCall } from "./api";

// 보안 판정 (계약: 보안 분석 2판 6장). 판정은 서버가 하고 화면은 그대로 옮긴다. 사람을 가리키는 값은 오지 않는다. 빈 값은 0이 아니다
export type SecuritySignal = {
  area: string; areaNm: string; code: string; name: string; verdict: string; count?: number | null; unit?: string | null; basis?: string | null; lastAt?: string | null;
  action?: string | null; screen?: string | null; path?: string | null;
};
export type SecurityReport = {
  from: string; to: string; asOf: string; totals: { over: number; within: number; countOnly: number; unchecked: number };
  lines: SecuritySignal[]; unchecked: { area: string; areaNm: string; why: string }[]; notRecorded: { code: string; name: string; basis?: string | null }[];
};
export const fetchSecuritySignals = (days: number) => adminCall<SecurityReport>(`/api/admin/security/signals?days=${days}`);

export const UNCHECKED = "확인하지 못함";
const VERDICT: Record<string, string> = { FOUND: "기준에 걸림", NONE: "걸리지 않음", NO_STANDARD: "승인된 기준 없음", NOT_RECORDED: "기록 없음" };
/** 모르는 판정은 걸리지 않음으로 읽히지 않게 확인하지 못함으로 보인다 */
export const verdictText = (v: string) => VERDICT[v] ?? UNCHECKED;
const WHY: Record<string, string> = { NOT_PERMITTED: "볼 권한이 없습니다", FAILED: "조회하지 못했습니다" };
export const whyText = (why: string) => `${WHY[why] ?? "까닭을 받지 못했습니다"}. 0건을 뜻하지 않습니다.`;
