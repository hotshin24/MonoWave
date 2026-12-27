import { readChildren } from "./aiExtras";
import type { AiRun } from "./aiRun";

// 운영 회의실 (켜기-회의 A, 회의실-화면 A). 갈린 판단과 기준은 서버가 조회한 값으로 만든 것이라 화면은 옮겨 보이기만 한다
/** 서버가 이름으로 갈라 준 값. 옛 답에는 없고, 그때는 fact의 글에서 읽는다 */
export type Discount = { requestNo: string; maxDiscountRt: number; limitRt: number | null };
export type StockFact = { options: { name: string; qty: number }[]; totalQty: number; /** 옵션이 모두 왔는가. 서버는 적은 것부터 셋만 준다 */ whole: boolean };
/** 순위를 세운 기준. 칸(rankBy)이 없는 옛 기록은 판매 금액이고, 모르는 기준은 null이라 그 순위를 보이지 않는다 */
export type RankBy = "SALES_AMT" | "SOLD_QTY";
const rankByOf = (v: unknown): RankBy | null => (v === undefined || v === null ? "SALES_AMT" : v === "SALES_AMT" || v === "SOLD_QTY" ? v : null);
/** value: 기준이 금액이면 판매 금액, 수량이면 판매 수량 */
export type Ranking = { from: string; to: string; by: RankBy; rows: { rank: number; styleNo: string; name: string; value: number }[] };
/** 상품마다 판매와 재고를 나란히 놓은 목록. text가 없으면 다음 회차만 읽는 것이라 보이지 않는다. lines가 null이면 읽지 못함, 비면 조건에 맞는 상품이 없음 */
export type LineupLine = { styleNo: string; name: string | null; rank: number | null; soldQty: number | null; salesAmt: number | null; stockQty: number | null; low: { name: string; qty: number } | null };
export type Lineup = { text: string; lines: LineupLine[] | null; from: string | null; to: string | null; /** null: 모르는 기준. 순위를 보이지 않는다 */ rankBy: RankBy | null; stockReadAt: string | null };
export type Side = { agent: string; fact: string; discount?: Discount; stock?: StockFact; /** 칸으로 온 첫 순위의 기준. 순위가 칸으로 오지 않으면 undefined */ rankBy?: RankBy | null };
export type Conflict = { styleNo: string; pair: string; sides: Side[] };
export type Basis = { agent: string; what: string; period: string | null; scope: string | null; readAt: string | null; whole: boolean };
/** 질문한 기간. matched: 조회한 기간과 같은가 (집계한 조회가 없으면 null) */
export type Asked = { label: string; from: string; to: string; matched: boolean | null };
export type SystemCheck = { finished: boolean; jobCnt: number; doneCnt: number; violatedCnt: number; unverifiedCnt: number; readAt: string | null };
/** 종합과 개선안. effort는 조회한 값이 아니라 AI의 어림이다 */
export type Synthesis = { findings: { text: string; agents: string[]; /** AI가 틀리게 쓴 자리를 서버가 조회한 값으로 바로잡은 문장인가. 아니면 AI가 쓴 것이다 */ byServer: boolean }[]; actions: { no: number; text: string; agent: string | null; effort: "LOW" | "MID" | "HIGH" | null }[] };
/** 앞 에이전트가 다음 에이전트에게 실제로 넘긴 것. 서버가 넘긴 글에서 읽어 적는다. 표가 비었으면 서버가 쓴 요약만 넘긴 것이다 */
export type Handed = { from: string; to: string; tables: { title: string; rows: number; leftOut: number }[]; styleNos: string[]; periods: string[] };
/** 첫 답들을 본 총괄이 에이전트 하나를 한 번 더 부르려 한 것. 글은 모두 서버의 것이고, 더 물은 말은 받지 않는다. failed: 부르지 못함, 답을 받지 못함 */
export type FollowUp = { agentCd: string; reason: string; told: string; outcome: "DONE" | "NO_ANSWER" | "NOT_CALLED" };
const FOLLOW: Record<string, FollowUp["outcome"]> = { DONE: "DONE", FAILED: "NO_ANSWER", NO_BUDGET: "NOT_CALLED", NO_TIME: "NOT_CALLED", NOT_AVAILABLE: "NOT_CALLED" };
export type Meeting = { lineup: Lineup | null; followUp: FollowUp | null; /** null: 기록하지 않던 때의 답이거나 읽지 못함 */ handed: Handed[] | null; conflicts: Conflict[]; notCompared: string[]; basis: Basis[]; order: string[]; asked: Asked | null; systemCheck: SystemCheck | null; rankings: Ranking[]; /** 서버가 견줄 자료가 있었는가. 칸이 있으면 부분의 글도 서버가 쓴 것이다. 옛 답이면 null */ compared: boolean | null;
  /** 대기 중인 요청이 여럿이라 되묻는 회차. 이때는 에이전트를 부르지 않는다 */ ask: { totalCnt: number; requests: WaitingRequest[] } | null; /** 서버가 쓴 결론: 대안의 금액 차이, 상품마다의 결론 */ compareText: string | null; conclusions: Map<string, string>; /** 갈린 판단도 상품의 결론도 없을 때, 서버가 조회한 값으로 쓴 핵심 줄. 최대 셋 (HX-49) */ keyLines: { agentCd: string; text: string }[]; /** 이번 회차에 상품마다 돌아온 값 (갈리지 않은 상품도) */ products: unknown[]; /** 서버가 정한 이 회차의 상품 */ subjectStyles: string[]; /** AI가 여러 에이전트의 결과를 이어 쓴 글. 없으면 null */ synthesis: Synthesis | null };
export type WaitingRequest = { requestNo: string; styleNo: string; styleNm: string | null; styleCnt: number | null; maxDiscountRt: number | null; requestedAt: string | null };

type Obj = Record<string, unknown>;
const obj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);
const text = (v: unknown): v is string => typeof v === "string" && v.trim() !== "";
const opt = (v: unknown) => (text(v) ? v : null);
const askedOf = (v: unknown): Asked | null => (obj(v) && text(v.label) && text(v.from) && text(v.to) ? { label: v.label, from: v.from, to: v.to, matched: typeof v.matched === "boolean" ? v.matched : null } : null);
/** 수가 하나라도 빠지면 null: 0으로 보이면 위반이 없는 것으로 읽힌다 */
const checkOf = (v: unknown): SystemCheck | null => (obj(v) && typeof v.finished === "boolean" && [v.jobCnt, v.doneCnt, v.violatedCnt, v.unverifiedCnt].every((n) => typeof n === "number" && n >= 0) ? { ...(v as SystemCheck), readAt: opt(v.readAt) } : null);

const nums = (v: unknown): v is number => typeof v === "number" && Number.isFinite(v);
function sideOf(s: Obj): Side {
  const l = Array.isArray(s.discounts) ? s.discounts.filter((d): d is Obj => obj(d) && text(d.requestNo) && nums(d.maxDiscountRt)) : [], k = s.stock, d = l[0];
  const options = obj(k) && Array.isArray(k.options) && k.options.every((o) => obj(o) && nums(o.qty)) ? (k.options as Obj[]).map((o) => ({ name: optionOf([o.color, o.size].filter(text).join(" / ")), qty: o.qty as number })) : null;
  const k0 = Array.isArray(s.ranks) ? s.ranks.find(obj) : undefined;
  return { agent: s.agent as string, fact: s.fact as string, ...(k0 && { rankBy: rankByOf(k0.rankBy) }),
    ...(d && { discount: { requestNo: d.requestNo as string, maxDiscountRt: d.maxDiscountRt as number, limitRt: nums(d.limitRt) ? d.limitRt : null } }),
    // 옵션의 합이 전체와 다르면 일부만 온 것이라 도넛으로 그리지 않는다 (도넛은 할인 계산에서 읽은 옵션으로)
    ...(options?.length && obj(k) && nums(k.totalQty) && { stock: { options, totalQty: k.totalQty, whole: options.reduce((a, o) => a + o.qty, 0) === k.totalQty } }) };
}
const rankingOf = (v: unknown): Ranking | null => {
  if (!obj(v) || !text(v.from) || !text(v.to) || !Array.isArray(v.rows)) return null;
  const by = rankByOf(v.rankBy), key = by === "SOLD_QTY" ? "soldQty" : "salesAmt";
  if (!by) return null;
  const rows = v.rows.filter((r): r is Obj => obj(r) && nums(r.rank) && text(r.styleNo) && nums(r[key]));
  return rows.length === v.rows.length ? { from: v.from, to: v.to, by, rows: rows.map((r) => ({ rank: r.rank as number, styleNo: r.styleNo as string, name: text(r.name) ? r.name : (r.styleNo as string), value: r[key] as number })) } : null;
};

/** 한 줄이라도 읽지 못하면 null: 빠진 요청이 있는데 고르게 하지 않는다 */
function askOf(v: unknown): Meeting["ask"] {
  if (!obj(v) || !nums(v.totalCnt) || !Array.isArray(v.requests) || !v.requests.length || !v.requests.every((r) => obj(r) && text(r.requestNo) && text(r.styleNo))) return null;
  const n = (x: unknown) => (nums(x) ? x : null);
  return { totalCnt: v.totalCnt, requests: (v.requests as Obj[]).map((r) => ({ requestNo: r.requestNo as string, styleNo: r.styleNo as string, styleNm: opt(r.styleNm), styleCnt: n(r.styleCnt), maxDiscountRt: n(r.maxDiscountRt), requestedAt: opt(r.requestedAt) })) };
}

/** 한 줄이라도 읽지 못하면 null: 빠진 줄이 있는데 이것이 전부로 읽히지 않게. 모르는 어림은 적지 않는다 */
function synthesisOf(v: unknown): Synthesis | null {
  if (!obj(v)) return null;
  const f = v.findings ?? [], a = v.actions ?? [];
  if (!Array.isArray(f) || !Array.isArray(a) || !(f.length + a.length) || ![...f, ...a].every((x) => obj(x) && text(x.text))) return null;
  return { findings: (f as Obj[]).map((x) => ({ text: x.text as string, agents: Array.isArray(x.agents) ? x.agents.filter(text) : [], byServer: x.writer === "SERVER" })),
    actions: (a as Obj[]).map((x, i) => ({ no: nums(x.no) ? x.no : i + 1, text: x.text as string, agent: opt(x.agent), effort: x.effort === "LOW" || x.effort === "MID" || x.effort === "HIGH" ? x.effort : null })) };
}

/** 서버의 글 앞에는 같은 종합이 한 번 더 들어 있다(화면과 음성이 함께 쓰는 글). 카드로 그린 줄만 빼고 나머지는 그대로 둔다 */
export function withoutSynthesis(t: string, s: Synthesis | null): string {
  if (!s) return t;
  const same = (x: string) => x === "해 볼 일 (드는 품은 AI의 어림):" || s.findings.some((f) => f.text === x) || s.actions.some((a) => x.startsWith(`${a.no}. ${a.text} (`));
  return t.split("\n").filter((x) => !same(x.trim())).join("\n").trim();
}

/** 한 줄이라도 읽지 못하면 줄을 모두 버리고 글만 남긴다: 일부만 보이면 그것이 전부로 읽힌다 */
function lineupOf(v: unknown): Lineup | null {
  if (!obj(v) || !text(v.text)) return null;
  const blank = (x: unknown) => x === undefined || x === null, may = (x: unknown) => blank(x) || nums(x), n = (x: unknown) => (nums(x) ? x : null);
  const good = Array.isArray(v.lines) && v.lines.every((x) => obj(x) && text(x.styleNo) && [x.rank, x.soldQty, x.salesAmt, x.stockQty].every(may) && (blank(x.low) || (obj(x.low) && nums(x.low.qty) && [x.low.color, x.low.size].some(text))));
  return { text: v.text, from: opt(v.from), to: opt(v.to), rankBy: rankByOf(v.rankBy), stockReadAt: opt(v.stockReadAt),
    lines: good ? (v.lines as Obj[]).map((x) => ({ styleNo: x.styleNo as string, name: opt(x.name), rank: n(x.rank), soldQty: n(x.soldQty), salesAmt: n(x.salesAmt), stockQty: n(x.stockQty), low: obj(x.low) ? { name: optionOf([x.low.color, x.low.size].filter(text).join(" / ")), qty: x.low.qty as number } : null })) : null };
}

const count = (v: unknown): v is number => nums(v) && Number.isInteger(v) && v >= 0;
/** 한 줄이라도 읽지 못하면 null: 일부만 보이면 이것만 넘긴 것으로 읽힌다 */
function handedOf(v: unknown): Handed[] | null {
  const strings = (l: unknown): l is string[] => Array.isArray(l) && l.every(text);
  if (!Array.isArray(v) || !v.every((h) => obj(h) && text(h.from) && text(h.to) && strings(h.styleNos) && strings(h.periods) && Array.isArray(h.tables) && h.tables.every((t) => obj(t) && typeof t.title === "string" && count(t.rows) && count(t.leftOut)))) return null;
  return v as Handed[];
}

const followUpOf = (v: unknown): FollowUp | null => (obj(v) && text(v.agent) && text(v.reason) && text(v.told) && text(v.result) && FOLLOW[v.result] ? { agentCd: v.agent, reason: v.reason, told: v.told, outcome: FOLLOW[v.result] } : null);

/** 하나라도 읽지 못하면 null: 일부만 보이면 "갈린 상품이 이것뿐"으로 읽힌다 */
export function readMeeting(answer: unknown): Meeting | null {
  const m = obj(answer) ? answer.meeting : null;
  if (!obj(m) || !Array.isArray(m.conflicts) || !Array.isArray(m.notCompared) || !Array.isArray(m.basis)) return null;
  const good = m.conflicts.every((c) => obj(c) && text(c.styleNo) && text(c.pair) && Array.isArray(c.sides) && c.sides.length > 1 && c.sides.every((s) => obj(s) && text(s.agent) && text(s.fact)))
    && m.notCompared.every(text) && m.basis.every((b) => obj(b) && text(b.agent) && text(b.what));
  if (!good) return null;
  return {
    lineup: lineupOf(m.lineup), handed: handedOf(m.handed), followUp: followUpOf(m.followUp),
    conflicts: (m.conflicts as Obj[]).map((c) => ({ styleNo: c.styleNo as string, pair: c.pair as string, sides: (c.sides as Obj[]).map(sideOf) })), notCompared: m.notCompared as string[],
    basis: (m.basis as Obj[]).map((b) => ({ agent: b.agent as string, what: b.what as string, period: opt(b.period), scope: opt(b.scope), readAt: opt(b.readAt), whole: b.whole === true })),
    order: Array.isArray(m.order) ? m.order.filter(text) : [],   // 없으면 서버가 준 차례 그대로 (전의 보고서)
    asked: askedOf(m.asked), systemCheck: checkOf(m.systemCheck), rankings: Array.isArray(m.rankings) ? m.rankings.map(rankingOf).filter((x) => x !== null) : [], compared: typeof m.compared === "boolean" ? m.compared : null,
    synthesis: synthesisOf(m.synthesis),
    subjectStyles: obj(m.subject) && Array.isArray(m.subject.styleNos) ? m.subject.styleNos.filter(text) : [], ask: askOf(m.ask), compareText: opt(m.compareText), keyLines: (Array.isArray(m.keyLines) ? m.keyLines : []).flatMap((x) => (obj(x) && text(x.agent) && text(x.text) ? [{ agentCd: x.agent, text: x.text }] : [])).slice(0, 3), products: Array.isArray(m.products) ? m.products : [], conclusions: new Map((Array.isArray(m.products) ? m.products : []).flatMap((p) => (obj(p) && text(p.styleNo) && text(p.conclusion) ? [[p.styleNo, p.conclusion] as const] : []))),
  };
}

/** 질문에 붙인 것이 상품인가 가격 요청인가 */
/** 서버가 접수하지 않은 질문 (앞 질문에 답하는 중, 한도 등). 조사한 것이 없으므로 회차로 세지 않는다 */
export const refusedTurn = (t: { error?: unknown; runNo?: string }) => !!t.error && !t.runNo;
export const styleOf = (t?: { context?: { screenCd: string; targetNo?: string } }) => (t?.context?.screenCd === "STYLE_DETAIL" ? (t.context.targetNo ?? null) : null);
export const requestOf = (t?: { context?: { screenCd: string; targetNo?: string } }) => (t?.context?.screenCd === "PRICE_REQUEST" ? (t.context.targetNo ?? null) : null);

type Row = NonNullable<ReturnType<typeof readChildren>>[number];
export type Child = Row & { /** 같은 에이전트의 다른 부름. 총괄이 한 번 더 불렀을 때만 */ other?: Row };
/** 에이전트마다 한 줄. 두 번 불렀으면 답이 있는 앞의 것이 그 에이전트의 자리에 서고(앞에 답이 없으면 뒤의 것), 나머지는 other로 남는다: 뒤의 실패가 앞의 답을 덮지 않게 */
export function childrenOf(r?: AiRun): Child[] | null {
  const l = r?.children === undefined ? [] : readChildren(r.children);
  if (!l) return null;
  const by = new Map<string, Child>();
  for (const c of l) { const a = by.get(c.agentCd); by.set(c.agentCd, !a ? c : a.answer.text || !c.answer.text ? { ...a, other: c } : { ...c, other: a }); }
  return [...by.values()];
}

/** 부른 차례대로 부름마다 하나. key: 에이전트의 자리에 선 것은 코드 그대로이고, 나머지 하나는 뒤에 "/other" */
export type CallOf = { key: string; c: Child };
export function callsOf(c: Child): CallOf[] {
  const { other, ...own } = c, l: CallOf[] = [{ key: c.agentCd, c: own }];
  if (other) l.push({ key: `${c.agentCd}/other`, c: other });
  return l.sort((a, b) => (a.c.startedMs ?? Infinity) - (b.c.startedMs ?? Infinity) || 0);
}

/** 권한 없음과 사용할 수 없음은 시작하지 않은 것이라 실패가 아니다  */
export const isSkipped = (c: Child) => c.status === "NOT_PERMITTED" || c.status === "NOT_AVAILABLE";
/** 맡았으나 아직 시작하지 않은 것: 앞 에이전트의 결과나 자리를 기다린다. 멈춘 것이 아니다 */
export const isQueued = (c: Child) => c.status === "ACCEPTED" && c.startedMs === null;
/** 시작하지 않고 끝난 것: 먼저 끝나야 할 일이 실패했거나 회의가 멈췄다. 까닭은 서버가 "확인하지 못한 부분"에 적는다. 사람이 취소했다고 읽히지 않게 "취소"라고 하지 않는다 */
export const isUnstarted = (c: Child) => c.status === "CANCELED" && c.startedMs === null;
export const isEnded = (c: Child) => !["ACCEPTED", "RUNNING"].includes(c.status);

/**
 * 도우미가 자료를 읽은 상태 (HX-32). 카드, 막대, 보고서, 다시 연 화면이 모두 이것을 쓴다.
 * 서버가 상태를 주면(reading) 그대로다. 주지 않으면 아는 데까지만 가른다: 보고서의 근거(basis)는 성공한 조회마다 하나이고 0건이어도 있으므로,
 * 없으면 부르지 않았거나 모두 실패한 것이다(NO_BASIS). 보고서가 없으면(도는 중, 실패, 취소) 조회 시각이 있을 때만 읽은 것을 알고, 없으면 모른다(UNKNOWN).
 */
export type Read = NonNullable<Child["reading"]>["state"] | "READ" | "NO_BASIS" | "UNKNOWN";
export function readOf(c: Child, m: Meeting | null): Read | null {
  if (c.status !== "SUCCEEDED" && c.status !== "PARTIALLY_SUCCEEDED" && !(c.status === "FAILED" && c.reading)) return null;
  if (c.reading) return c.reading.state;
  if (m) return m.basis.some((b) => b.agent === c.name) ? "READ" : "NO_BASIS";
  return (c.answer.sources ?? []).some((s) => !!s.readAt) ? "READ" : "UNKNOWN";
}
/** 글과 수를 보여도 되는가: 읽은 자료가 있을 때만. 0건은 읽은 것이다 */
export const usable = (r: Read | null) => r === "COMPLETE" || r === "EMPTY" || r === "PARTIAL" || r === "READ";
export const wrote = (c: Child) => c.reading?.writing !== "FAILED";
/** 다 읽고 글까지 쓴 것 */
export const complete = (c: Child, r: Read | null) => usable(r) && r !== "PARTIAL" && wrote(c);

const READ_LABEL: Record<Read, string> = {
  NOT_READ: "조회하지 않음", FAILED: "조회 실패", EMPTY: "조회 완료 · 0건", PARTIAL: "일부만 조회함", COMPLETE: "조회 완료", READ: "조회 완료", NO_BASIS: "확인하지 못함", UNKNOWN: "조회 여부 알 수 없음",
};
/** 시작했으나 조회 전에 끊긴 것. 스스로 조회하지 않은 것(NOT_READ, 끝까지 돎)과 다르다 */
const cutOff = (c: Child, r: Read | null) => r === "NOT_READ" && !wrote(c);
/** null이면 실행 상태의 말을 쓴다. "분석 완료"는 모두 읽고 글까지 쓴 도우미에게만 한다 */
export function readLabel(c: Child, r: Read | null, done: boolean): string | null {
  if (isUnstarted(c)) return "시작하지 않음";
  if (!r || (r === "READ" && wrote(c))) return null;
  if (cutOff(c, r)) return "조회 전에 중단됨";
  if (r === "UNKNOWN" && !done) return "조회 확인 중";
  if (r === "COMPLETE" && wrote(c)) return c.status === "SUCCEEDED" ? "분석 완료" : null;
  return READ_LABEL[r] + (usable(r) && !wrote(c) ? " · 분석 글을 만들지 못함" : "");
}
const READ_NOTE: Partial<Record<Read, string>> = {
  NOT_READ: "자료를 조회하지 않아 답을 보이지 않습니다.", FAILED: "자료를 조회하지 못해 답을 보이지 않습니다.", EMPTY: "조건에 맞는 자료가 0건입니다. 조회에 실패한 것이 아닙니다.", PARTIAL: "일부 자료를 읽지 못했습니다.",
  NO_BASIS: "자료를 조회하지 않았거나 조회에 실패해 답을 보이지 않습니다.", UNKNOWN: "조회한 기록을 확인할 수 없어 답을 보이지 않습니다. 조회에 실패했다는 뜻은 아닙니다.",
};
export function readNote(c: Child, r: Read | null, done: boolean): string | null {
  if (!r || (r === "UNKNOWN" && !done)) return null;
  const reasons = c.reading?.reasons.length ? `읽지 못한 자료: ${c.reading.reasons.join(", ")}.` : "";
  return [cutOff(c, r) ? "분석을 시작했으나 자료를 조회하기 전에 중단되어 답을 보이지 않습니다." : READ_NOTE[r], reasons, usable(r) && !wrote(c) && "자료는 조회했으나 분석 글을 만들지 못했습니다."].filter(Boolean).join(" ") || null;
}
/** 서버가 준 "확인하지 못한 부분"에 빠진 도우미가 있으면 같은 말로 더한다 */
export const missingWith = (missing: string[], l: Child[], m: Meeting | null) => [...missing, ...l.flatMap((c) => {
  const r = readOf(c, m);
  if (!r || complete(c, r) || missing.some((x) => x.startsWith(c.name))) return [];
  return [`${c.name} (${[r === "NO_BASIS" ? "조회한 자료 없음" : readLabel(c, r, true), ...(c.reading?.reasons ?? [])].join(", ")})`];
})];

/** 매일 검증의 말. 대상이 모두 끝나지 않았으면 결론을 내리지 않는다 */
export function systemCheckText(k: SystemCheck): string[] {
  return [k.finished ? `대상 검사 작업 ${k.jobCnt}개 모두 끝남` : k.doneCnt < k.jobCnt ? `대상 검사 작업 ${k.jobCnt}개 중 ${k.doneCnt}개만 끝남` : `대상 검사 작업 ${k.jobCnt}개는 끝났지만 확인하지 못한 검사가 있음`, k.doneCnt ? `위반이 나온 검사 ${k.violatedCnt}개` : "위반이 있는지 확인하지 못함", k.unverifiedCnt > 0 ? `확인하지 못한 검사 ${k.unverifiedCnt}개` : ""].filter(Boolean);
}

/** 종합 카드의 값 셋. 서버의 규칙이 정해진 모양으로 쓴 근거 문장에서만 읽고, 읽지 못하면 없는 것으로 둔다 */
export type Metrics = { styleNo: string; pairs: string[]; discount?: string; rank?: { rank: string; qty: string; by: RankBy; period: string; dates: string }; stock?: { qty: string; what: string }; /** 팔린 수량보다 재고가 적은 옵션으로 걸림. 재고가 칸이 아니라 글로만 온다 */ short?: true; /** 요청 상세에서 읽은 한도. 읽지 않았으면 null */ limit?: number | null; /** 그 상품의 모든 옵션 */ options?: StockFact; /** 결재 요청의 번호: 근거 문장에 하나만 있을 때 */ requestNo?: string };
/**
 * 판매 순위를 센 기간. 서버가 넘긴 조회 조건에서만 읽는다: 7일이고 끝이 오늘이나 어제일 때만 "최근 7일", 아니면 날짜를 적는다 (HX-18).
 * 기간이 다른 조회가 섞였거나 읽지 못하면 null이고, 그때는 순위를 보이지 않는다.
 */
function salesPeriod(basis: Basis[]): { period: string; dates: string } | null {
  const l = basis.filter((b) => b.what === "상품 통계"), one = new Set(l.map((b) => b.period)).size === 1 ? l[0] : null;
  const m = /^(\d{4})-(\d{2})-(\d{2}) ~ (\d{4})-(\d{2})-(\d{2})$/.exec(one?.period ?? "");
  if (!one?.readAt || !m) return null;
  const read = one.readAt.slice(0, 10), day = (s: string) => Date.parse(`${s}T00:00:00Z`) / 86_400_000;
  const [y1, m1, d1, y2, m2, d2] = m.slice(1).map(Number), to = day(`${m[4]}-${m[5]}-${m[6]}`), from = day(`${m[1]}-${m[2]}-${m[3]}`), ago = day(read) - to;
  const year = y1 !== y2 || y2 !== Number(read.slice(0, 4)), start = `${year ? `${y1}년 ` : ""}${m1}월 ${d1}일`;
  const dates = from === to ? start : `${start}~${y1 !== y2 ? `${y2}년 ` : ""}${y1 !== y2 || m1 !== m2 ? `${m2}월 ` : ""}${d2}일`;
  return { period: to - from === 6 && (ago === 0 || ago === 1) ? "최근 7일간" : dates, dates };
}

export function metricsOf(l: Conflict[], basis: Basis[]): Metrics[] {
  const period = salesPeriod(basis);
  const by = new Map<string, Metrics>();
  for (const c of l) {
    const m = by.get(c.styleNo) ?? { styleNo: c.styleNo, pairs: [] };
    by.set(c.styleNo, m);
    m.pairs.push(c.pair);
    for (const { fact, discount, stock, rankBy } of c.sides) {
      if (discount) m.limit = discount.limitRt;
      if (stock) m.options = stock;
      const d = /최대 할인율 ([\d.]+)%/.exec(fact), r = /^판매 순위 (\d+)위, ([\d,]+)장/.exec(fact);
      const no = /가격 변경 요청 (PCR-\d{8}-\d{3,})/.exec(fact)?.[1];
      if (d && no) m.requestNo = no;
      if (d) m.discount = d[1].replace(/\.0+$/, "");
      // 조회가 여럿이면 첫 줄의 순위만 쓰므로 기준도 첫 줄의 것이다. 두 기준을 섞지 않는다
      const by = rankBy !== undefined ? rankBy : /판매 (금액|수량) 기준/.exec(fact)?.[1] === "수량" ? "SOLD_QTY" : "SALES_AMT";
      if (r && period && by) m.rank = { rank: r[1], qty: r[2], by, ...period };
      if (fact.startsWith("팔린 수량보다 재고가 적은")) m.short = true;
      if (fact.startsWith("재고 ")) {
        // 여러 사이즈면 가장 적은 것을 보이고 몇 개인지 적는다
        const all = [...fact.slice(3).matchAll(/(?:^|, )(.+?) (\d+)장/g)].map((x) => ({ what: x[1], qty: Number(x[2]) })).sort((a, b) => a.qty - b.qty);
        const more = Number(/외 (\d+)개$/.exec(fact)?.[1] ?? 0) + all.length - 1;
        if (all.length) m.stock = { qty: String(all[0].qty), what: more > 0 ? `${all[0].what} 외 ${more}개` : all[0].what };
      }
    }
  }
  return [...by.values()].sort((a, b) => b.pairs.length - a.pairs.length);
}

/**
 * 아직 도는 회의에서, 끝난 에이전트가 가져온 값. 서버가 이름을 붙여 준 칸(children[].facts)만 읽고 글이나 표에서는 뽑지 않는다.
 * 어느 상품의 값인지 분명할 때만 준다: 질문한 품번이 있거나, 지금까지 온 값의 상품이 하나이거나, 할인 요청이 있는 상품이 하나일 때.
 */
export function arrived(l: Child[], question: string | undefined): Metrics | undefined {
  return ofFacts(l.filter(isEnded).flatMap((c) => (Array.isArray(c.facts) ? c.facts : [])), styleIn(question));
}

/** 이름 있는 칸에서 한 상품의 값. 도는 중의 facts와 끝난 뒤의 products가 같은 모양이다. 상품이 하나로 정해지지 않으면 주지 않는다 */
function ofFacts(facts: unknown[], want: string | undefined): Metrics | undefined {
  const rows = facts.filter((f): f is Obj => obj(f) && text(f.styleNo)).map((f) => ({ no: f.styleNo as string, side: sideOf(f), rank: Array.isArray(f.ranks) ? f.ranks.find((k): k is Obj => obj(k) && nums(k.rank) && nums(k.soldQty) && rankByOf(k.rankBy) !== null) : undefined }));
  const only = (x: string[]) => { const s = [...new Set(x)]; return s.length === 1 ? s[0] : undefined; };
  const no = want ?? only(rows.filter((r) => r.side.discount).map((r) => r.no)) ?? only(rows.map((r) => r.no)), mine = rows.filter((r) => r.no === no);
  if (!no || !mine.length) return undefined;
  const d = mine.find((r) => r.side.discount)?.side.discount, k = mine.find((r) => r.rank)?.rank, stock = mine.find((r) => r.side.stock)?.side.stock;
  const period = k && salesPeriod([{ agent: "", what: "상품 통계", period: `${String(k.from)} ~ ${String(k.to)}`, scope: null, readAt: opt(k.readAt), whole: true }]), low = stock && [...stock.options].sort((a, b) => a.qty - b.qty)[0];
  return { styleNo: no, pairs: [], ...(d && { discount: String(d.maxDiscountRt), limit: d.limitRt, requestNo: d.requestNo }), ...(k && period && { rank: { rank: String(k.rank), qty: String(k.soldQty), by: rankByOf(k.rankBy)!, ...period } }), ...(stock && low && { stock: { qty: String(low.qty), what: low.name }, options: stock }) };
}

/** 갈린 상품이 없는 회차: 물은 상품이나 하나뿐인 상품의 값 */
export const productOf = (m: Meeting | null, question: string | undefined) => (m ? ofFacts(m.products, styleIn(question)) : undefined);

const styleIn = (question: string | undefined) => /[A-Z]{2}\d{2}[A-Z]{4}\d{3}/.exec(question ?? "")?.[0];
/** 그 답의 표에 질문한 품번의 줄이 있고 그 칸이 있으면 그 값 */
function cell(c: Child, question: string | undefined, want: string): string | null {
  const no = styleIn(question);
  if (!no || !Array.isArray(c.answer.tables)) return null;
  for (const t of c.answer.tables) {
    const at = t.columns.indexOf(want), key = t.columns.indexOf("품번"), row = at < 0 || key < 0 ? undefined : t.rows.find((r) => String(r[key]) === no);
    if (row && /^\d+(\.\d+)?$/.test(String(row[at]))) return String(row[at]).replace(/\.0+$/, "");
  }
  return null;
}
/**
 * 에이전트 하나가 끝난 순간의 할인율. 없으면 null이고 모두 끝난 뒤에 채운다.
 * 재고는 읽지 않는다: 표는 창고마다 한 줄이고 일부만 고른 것일 수 있어, 한 줄을 재고 전체로 보이면 틀린 수가 된다.
 */
export const earlyDiscount = (c: Child, question: string | undefined) => (c.agentCd === "PRICE_REVIEW" ? cell(c, question, "최대 할인율") : null);
/** 순위는 조회했으나 언제의 순위인지는 이때의 답에 없다. 수는 보이지 않고 조회한 것만 알린다 (HX-18) */
export const rankRead = (c: Child, question: string | undefined) => c.agentCd === "SALES_ANALYST" && cell(c, question, "순위") !== null;

/**
 * 시스템 검증의 결과: 답의 표에 서버가 채운 "위반 확인", "미검증"의 수만 읽는다. 에이전트가 쓴 "정상입니다"는 쓰지 않는다.
 * 표의 줄은 에이전트가 골라 빠진 실행이 있을 수 있으므로, 위반이 있으면 있다고 하지만 없다고 해서 정상이라고 하지 않는다.
 * 실행 하나의 표(규칙마다 한 줄)에는 서버가 위반이 나온 규칙만 준다. 같은 실행이 표 둘에 나와도 한 번만 센다.
 */
export function checksRead(c: Child): { violated: number; unverified: number; failed: number } | null {
  if (c.agentCd !== "DAILY_CHECK_EXPLAINER" || !Array.isArray(c.answer.tables)) return null;
  const runs = new Map<string, { v: number; u: number; f: boolean }>();
  c.answer.tables.forEach((t, i) => {
    const at = (n: string) => t.columns.findIndex((x) => x.startsWith(n)), v = at("위반이 나온 검사"), u = at("확인하지 못한 검사"), st = at("상태"), key = at("실행 번호"), rule = at("규칙");
    if (v < 0 && u < 0 && st < 0 && rule < 0) return;
    t.rows.forEach((r, j) => {
      const n = (k: number) => (k >= 0 && /^[\d,]+\D*$/.test(String(r[k])) ? Number(String(r[k]).replace(/\D/g, "")) : 0);
      runs.set(key >= 0 && rule < 0 ? String(r[key]) : `${i}.${j}`, { v: v < 0 && rule >= 0 ? 1 : n(v), u: n(u), f: st >= 0 && ["실패", "일부 실패", "중단"].includes(String(r[st])) });
    });
  });
  const l = [...runs.values()], sum = (f: (x: { v: number; u: number; f: boolean }) => number) => l.reduce((a, x) => a + f(x), 0);
  return { violated: sum((x) => x.v), unverified: sum((x) => x.u), failed: l.filter((x) => x.f).length };
}

/** 재고가 적은 옵션의 이름: "Black Leather / FREE 외 1개" → "Black Leather". 상품 전체의 재고로 읽히지 않게 늘 함께 쓴다. 사이즈가 하나뿐인 상품의 FREE는 뺀다 */
export const optionOf = (what: string) => what.replace(/ 외 \d+개$/, "").replace(/ \/ FREE$/, "").replace(" / ", " ");
/** 서버의 글에 남은 도우미 이름을 화면의 이름으로. 뜻은 바꾸지 않는다 */
export const renamed = (s: string, l: Child[], name: (c: Child) => string) => l.reduce((x, c) => x.split(c.name).join(name(c)), s);

/** 이어 물을 때 함께 보낼 품번의 후보: 앞 회차에서 서버가 견준 상품. 가까운 회차부터, 결론 카드와 같은 차례로, 겹치지 않게 */
export const followStyles = (answers: unknown[]): string[] => [...new Set([...answers].reverse().flatMap((a) => { const m = readMeeting(a), l = metricsOf(m?.conflicts ?? [], []).map((x) => x.styleNo); return l.length ? l : [...(m?.conclusions.keys() ?? [])]; }))];   // 갈린 판단이 없으면 서버가 결론을 쓴 상품 (HX-43)
/** 그 회차가 자료를 조회한 때 (가장 늦은 것) */
export const readTime = (m: Meeting | null): string | null => (m?.basis ?? []).reduce<string | null>((a, b) => (b.readAt && (!a || b.readAt > a) ? b.readAt : a), null);
