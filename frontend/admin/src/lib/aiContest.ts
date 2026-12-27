import { adminCall } from "./api";
import type { CodeList } from "../config/codes";
import { AI_FAILURE, TEST_VERDICT, type TestStep } from "./aiAdmin";

// AI 쇼핑 대회 (켜기-대회 A, 화면 승인 12-25 12:13). 격리된 시험 DB에서 돌린 기록을 읽기만 한다(도는 동안에도 같은 파일이 새로 쓰인다). 순위와 점수를 만들지 않는다.
export type ContestHead = { id: string; contestNo: string | null; openedAt: string | null; closedAt: string | null; modelNm: string | null; commit: string | null; /** 가상 고객 도구의 커밋. 적기 전의 기록은 없음 */ toolCommit?: string | null; environmentNm: string | null; /** 한 명이라도 테스트 모델이면 true */ fake: boolean };
export type ContestRow = ContestHead & { customerCnt: number; successCnt: number; costUsd: number | null };
export type ContestCustomer = {
  personaCd: string; personaNm: string; goalNm: string; keyboardOnly?: boolean; fake?: boolean; modelNm?: string | null;
  started: boolean; status?: string;   success: boolean | null; verdictCd: string | null; verdictNote: string | null; failure?: { code: string } | null;
  used?: { steps: number; costUsd: number; inputTokens?: number; outputTokens?: number } | null; limit?: { steps: number; inputTokens?: number; outputTokens?: number } | null; elapsedMs: number | null;
  route: { path: string; steps: number; elapsedMs: number | null }[]; steps: TestStep[]; problems: { kind: string; where: string; note: string }[];
};
/** comparable: 모델, 코드 버전, 가짜 여부가 모두 같음. 아니면 나란히 견주지 않는다 */
export type Contest = ContestHead & { comparable: boolean; differ: string[]; notes: string[]; customers: ContestCustomer[] };

export const fetchContests = () => adminCall<{ items: ContestRow[]; unreadableCnt: number }>("/api/admin/ai/contests");
export const fetchContest = (id: string) => adminCall<Contest>(`/api/admin/ai/contests/${encodeURIComponent(id)}`);

/** 끝난 시각이 없으면 도는 중. 한 명의 상한이 10분이라 30분이 지나면 멈춘 기록으로 본다 */
export const POLL_MS = 3000;
export const live = (r: ContestHead) => !r.closedAt && !!r.openedAt && Date.now() - new Date(`${r.openedAt.slice(0, 19)}+09:00`).getTime() < 30 * 60_000;
export const when = (r: ContestHead) => (r.closedAt ? "돌려 둔 결과" : live(r) ? "지금 도는 중" : "끝나지 않은 기록");
/** 마지막 행동이 포기인 것. 사지 못한 것이 "판정 안 됨"에 가려지지 않게 따로 말한다 (r44) */
const gaveUp = (c: ContestCustomer) => c.success !== true && (c.steps.at(-1)?.action?.startsWith("give_up") ?? false);
/** 한도에 닿은 것은 AI의 실패와 다르다. 끊긴 기록에 남은 "진행 중"도 진행 중이라고 하지 않는다 */
export const outcome = (c: ContestCustomer, running: boolean) => (!c.started ? "시작하지 않음" : c.status === "RUNNING" ? (running ? "진행 중" : "끝나지 않음") : c.verdictCd === "LIMITED" ? "한도에 닿아 멈춤" : c.success === true ? "성공" : c.success === false ? "실패" : gaveUp(c) ? "스스로 포기함" : "판정 안 됨");
const nameOf = (list: CodeList, cd?: string | null) => list.find((x) => x[0] === cd)?.[1] ?? null;
/** 토큰 상한은 입력과 출력 가운데 더 찬 쪽을 수와 함께 말한다. 다음 호출이 넘을 것 같으면 미리 멈추므로 "닿음"이다 */
function tokens(c: ContestCustomer): string | null {
  const u = c.used, l = c.limit;
  if (c.failure?.code !== "TOKEN_LIMIT" || !u?.inputTokens || !l?.inputTokens || !l.outputTokens) return null;
  const input = u.inputTokens / l.inputTokens >= (u.outputTokens ?? 0) / l.outputTokens;
  return `AI가 ${input ? "읽을" : "쓸"} 수 있는 글의 한도(${(input ? l.inputTokens : l.outputTokens).toLocaleString("ko-KR")}토큰)에 닿음`;
}
/** 까닭: 끝나게 한 것(한도, 환경)을 먼저, 그다음 DB로 확인한 글. 둘 다 없으면 null */
export function cause(c: ContestCustomer): string | null {
  const end = tokens(c) ?? nameOf(AI_FAILURE, c.failure?.code), raw = c.verdictNote && c.verdictNote === c.failure?.code;   // 판정 글이 코드 그대로면 한글 이름으로 갈음
  const head = end ?? (c.verdictCd === "LIMITED" || c.verdictCd === "ENVIRONMENT" ? nameOf(TEST_VERDICT, c.verdictCd) : null);
  // 할 일은 다 했는데 말하기 전에 멈춘 것: 한 사실이 숨지도, 성공으로 보이지도 않게 풀어 쓴다 (r50)
  const note = c.verdictCd === "LIMITED" && c.verdictNote === "업무 결과는 맞음" ? "과제대로 된 것은 DB로 확인했지만, 끝났다고 알리기 전에 한도에 닿아 성공으로 세지 않음"
    // 주문만 만들고 결제 전에 멈추면 결제, 재고, 출고가 모두 어긋난 것으로 줄줄이 적힌다. 산 것이 아니라는 한 가지로 말한다 (r56)
    : c.success !== true && c.verdictNote?.includes("주문 상태 PAYMENT_PENDING") ? "주문은 만들었지만 결제를 마치지 못함(결제 대기). 산 것이 아님" : c.verdictNote;
  return [head, raw ? null : note].filter(Boolean).join(". ") || null;
}
/** 모델에 보내지 않으려고 바꾼 자리표시를 사람이 읽을 말로 */
export const goal = (s: string) => s.replace(/\{\{email\}\}/g, "(가린 이메일)").replace(/\{\{phone\}\}/g, "(가린 전화번호)");
export const seconds = (ms: number | null | undefined) => {
  if (typeof ms !== "number") return "-";
  const s = Math.round(ms / 1000);   // 분과 초를 나누기 전에 반올림한다 (4분 60초가 나오지 않게)
  return ms < 59_950 ? `${(ms / 1000).toFixed(1)}초` : `${Math.floor(s / 60)}분 ${s % 60}초`;
};
export function stuck(c: ContestCustomer): string {
  if (!c.started) return "-";
  // 끝난 곳을 먼저 말한다. 중간에 한 번 걸렸다 지나간 곳을 막힌 곳처럼 보이지 않게 (r59)
  const last = c.steps.at(-1), s = c.steps.find((x) => x.error);
  if (last && gaveUp(c)) return `${last.stepNo}단계, ${last.path} (여기서 포기)`;
  return s ? `${s.stepNo}단계, ${s.path}${s.stepNo !== last?.stepNo ? " (다시 해서 지나감)" : ""}` : "없음";
}
