import { useEffect, useMemo, useState } from "react";
import { accessToken, useSession } from "@/components/layout/session";
import { photoSpent, type AiApi, type AiError, type AiTurn } from "./aiRun";
import { memberCall } from "./order";
import { aiServiceModes, type AiServiceId } from "@/config/aiStudio";

// 고객 AI 도우미. 로그인한 회원만. 계약은 docs/AI설계_3번인계_실행엔진_2026-12-24.md 7장 [초안].
export const aiApi: AiApi = {
  start: (body, key) => memberCall("/api/members/ai/runs", { method: "POST", body: JSON.stringify(body) }, key),
  get: (runNo) => memberCall(`/api/members/ai/runs/${encodeURIComponent(runNo)}`),
  cancel: (runNo) => memberCall(`/api/members/ai/runs/${encodeURIComponent(runNo)}/cancel`, { method: "POST" }),
};

/** 백엔드가 연결되기 전에는 단추를 숨긴다: 빌드할 때 NEXT_PUBLIC_AI_ASSISTANT=on일 때만 보임 */
export const AI_ENABLED = process.env.NEXT_PUBLIC_AI_ASSISTANT === "on";

/** 음성 쇼핑(#9). 화면 태그 트리의 사용자 확인과 연결 전에는 꺼 둔다: 빌드할 때 NEXT_PUBLIC_AI_VOICE=on일 때만 보임 */
export const VOICE_ENABLED = AI_ENABLED && process.env.NEXT_PUBLIC_AI_VOICE === "on" && !!aiServiceModes.voice;

/** Find my size. 배포 판에서는 꺼 둔다: 빌드할 때 NEXT_PUBLIC_AI_SIZE=on이고 AI Studio에서도 열었을 때만(음성과 같음) 단추와 탭이 보임 */
export const SIZE_ENABLED = AI_ENABLED && process.env.NEXT_PUBLIC_AI_SIZE === "on" && !!aiServiceModes.size;

export type AiTab = "find" | "size" | "style" | "voice";
 
export const AGENT: Record<AiTab, string> = { find: "PRODUCT_FINDER", size: "SIZE_HELPER", style: "STYLIST", voice: "VOICE_SHOPPING" };   // #1, #2, #9
export const PHOTO_AGENT = "IMAGE_PRODUCT_FINDER";
/** AI Studio의 서비스 → 서버의 도우미 */
export const SERVICE_AGENT: Record<AiServiceId, string> = { ...AGENT, photo: PHOTO_AGENT };
const openHere = new Set((Object.keys(aiServiceModes) as AiServiceId[]).map((id) => SERVICE_AGENT[id]));

/** typed: 글로 물을 수 있음, fake: 테스트 모델이 답함. 서버가 말하지 않으면 둘 다 아닌 것으로 본다 */
type Agent = { agentCd: string; typed: boolean; fake: boolean };
let asked: { token: string; list: Promise<Agent[]> } | undefined;
/** 서버가 지금 이 회원에게 열어 둔 도우미. 목록에 없으면 단추와 탭을 그리지 않는다. 사진 검색은 실제 업체로 보내는 스위치가 꺼져 있으면 서버가 목록에서 뺀다.
 * AI Studio 설정(config/aiStudio.ts)에서 열지 않은 도우미도 뺀다. undefined: 읽는 중, null: 읽지 못함 */
function useOpenAgents(): Agent[] | null | undefined {
  const { status } = useSession();
  const [list, setList] = useState<Agent[] | null>();
  useEffect(() => {
    const token = accessToken();
    if (!AI_ENABLED || status !== "signedIn" || !token) return;
    if (asked?.token !== token) {
      const list = memberCall<{ agentCd?: string; typed?: boolean; fake?: boolean }[]>("/api/members/ai/agents").then((l) => (Array.isArray(l) ? l.flatMap((a) => (a.agentCd ? [{ agentCd: a.agentCd, typed: a.typed === true, fake: a.fake === true }] : [])) : []));
      asked = { token, list };
      list.catch(() => (asked = undefined));
    }
    let alive = true;
    asked.list.then((l) => alive && setList(l.filter((a) => openHere.has(a.agentCd))), () => alive && setList(null));
    return () => {
      alive = false;
    };
  }, [status]);
  return status === "signedIn" ? list : NO_AGENTS;
}
const NO_AGENTS: Agent[] = [];

export function useAgentList(): string[] | null | undefined {
  const list = useOpenAgents();
  return useMemo(() => list && list.map((a) => a.agentCd), [list]);
}

 
export function useSizeTyped(): boolean {
  const list = useOpenAgents();
  return SIZE_ENABLED && !!list?.some((a) => a.agentCd === AGENT.size && a.typed);
}

/** 외부 AI를 부르지 않는다고 적어도 되는가: 서버가 이 도우미(정하지 않으면 열린 도우미 모두)를 테스트 모델이라고 했을 때만. 모르면 적지 않는다 */
export function useTestModel(agentCd?: string): boolean {
  const list = useOpenAgents()?.filter((a) => !agentCd || a.agentCd === agentCd);
  return !!list?.length && list.every((a) => a.fake);
}
/** useTestModel이 참일 때만 보인다 */
export const TEST_MODEL_TEXT = "Demo: Test model answers. No external AI is called.";

/** 열린 도우미. 읽는 중이거나 읽지 못했으면 비어 있다 */
export function useAgents(): string[] {
  return useAgentList() ?? NONE;
}
const NONE: string[] = [];

/** 글에 몸 치수가 있는 것 같아 서버가 AI에 보내지 않음 (치수-글 A) */
export const MEASUREMENT_BLOCKED = "AI_MEASUREMENT_NOT_SENT";

/** 이름을 소개하는 글이라 보내지 않음 */
export const NAME_BLOCKED = "AI_NAME_NOT_SENT";

export function sendErrorText(e: AiError): string {
  if (e.code === NAME_BLOCKED) return "Please leave names out. We didn't send your message to AI. Tell us what you're looking for instead.";
  if (e.code === MEASUREMENT_BLOCKED) return "Your message looks like it includes a body measurement or a health detail, so we didn't send it to AI. Tell us only what product you want." + (SIZE_ENABLED ? " Compare sizes with Find my size on the product page." : " Please leave measurements out and check Size & Fit on the product page.");
  if (e.status === 401) return "Your session has ended. Please sign in again.";
  if (e.status === 403 || e.status === 404) return "This answer isn't available.";
  if (e.code === "AI_STATE_CHANGED") return "This search has changed or ended. Ask again to continue.";
  if (e.status === 409) return "This request has expired. Please ask again.";
  // 서버가 까닭을 나눠 준다. 둘을 한 문장에 섞으면 하루 횟수를 다 쓴 것으로 오해한다
  if (e.status === 429)
    return e.reason === "BUSY" ? "Still answering your last question. Please wait for it to finish."
      : e.reason === "DAILY_LIMIT" ? "You've used all of today's questions. Please come back tomorrow."
      : "We can't take this question right now. Please try again in a moment.";
  if (e.status === 503) return "The assistant isn't available right now. Please try again later.";
  if (e.status === 400) return "Please check your question and try again.";
  return "The connection was lost. Try again to pick up the same request.";
}

// 실패 안내는 사유 코드로 영문을 고른다 (서버 문구는 관리자용 한글)
const SPLIT = "Please ask about one thing at a time.";
const FAILURE: Record<string, string> = {
  TOKEN_LIMIT: SPLIT,
  COST_LIMIT: SPLIT,
  ANSWER_CUT: SPLIT,
  CALL_LIMIT: SPLIT,
  QUEUE_TIMEOUT: "It's busy right now. Please try again in a moment.",
  BAD_REPLY: "We couldn't prepare an answer. Please try again.",
  TIMEOUT: "That took too long. Please try again.",
  MODEL_REFUSED: "I can't help with that request.",
  SPEND_LIMIT: "The assistant isn't available right now.",
  SERVICE_LIMIT: "This assistant has reached its limit for now. The other assistants still work.",
  NOT_SENT: "We couldn't get an AI answer to this question. Please leave out names, contact details, addresses and health or body details, then ask again.",
  SUBJECT_REVOKED: "Please sign in again.",
};
export const failureText = (code?: string) => FAILURE[code ?? ""] ?? "Something went wrong. Please try again.";

export const canRetry = (t: AiTurn) =>
  !photoSpent(t) &&
  t.error?.reason !== "DAILY_LIMIT" &&   // 오늘은 다시 눌러도 같다
  !(t.error?.code === "AI_STATE_CHANGED" && t.follow?.choice) &&   // 지난 단추는 다시 보내지 않는다
  (t.error ? ![400, 401, 403, 404].includes(t.error.status ?? 0) : !["SUBJECT_REVOKED", "SPEND_LIMIT", "SERVICE_LIMIT", "NOT_SENT", "MODEL_REFUSED"].includes(t.run?.failure?.code ?? ""));
