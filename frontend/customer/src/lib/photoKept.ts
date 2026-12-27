import { useSyncExternalStore } from "react";
import { aiApi } from "./ai";
import { isDone, newKey, whenAiCleared, type AiApi, type AiTurn, type TurnStore } from "./aiRun";

// 사진 검색의 사진과 결과는 한 묶음이다: 함께 남거나 함께 사라진다 (2026-12-27).
// 이 탭의 메모리에만 둔다. 저장소, 주소, 로그에 넣지 않으므로 새로고침하면 둘 다 없다. 상품을 보고 돌아오는 동안에는 남는다
type Kept = { url: string; turns: AiTurn[] };
let kept: Kept | null = null;
let seq = 0;   // 지우거나 새로 시작할 때마다 바뀐다: 대화를 새로 그려 앞의 답이 남지 않게
let view = { seq, url: null as string | null };
const listeners = new Set<() => void>();

function set(next: Kept | null) {
  const old = kept;
  kept = next;
  view = { seq: ++seq, url: next?.url ?? null };
  listeners.forEach((l) => l());
  if (!old) return;
  URL.revokeObjectURL(old.url);
  // 도는 중에 지웠으면 취소한다. 접수 응답을 아직 못 받았으면 photoApi가 받은 뒤에 취소한다
  const last = old.turns[old.turns.length - 1];
  if (last?.runNo && !isDone(last.run)) void aiApi.cancel(last.runNo).catch(() => undefined);
}

/** 사진과 결과를 지운다 */
export const dropPhoto = () => void (kept && set(null));
/** 새 사진으로 찾기 시작한다. 앞의 사진과 결과는 지운다. 보내는 일은 새로 그린 대화가 이 질문의 키로 한다 */
export const startPhoto = (question: string, image: string, url: string) =>
  set({ url, turns: [{ key: newKey(), question, photo: true, follow: { photo: { image, imageSendConfirmed: true } } }] });

const get = () => view, none = { seq: 0, url: null };
export const usePhotoKept = () => useSyncExternalStore((l) => (listeners.add(l), () => void listeners.delete(l)), get, () => none);

/** 지워진 뒤에 늦게 온 것은 받지 않는다 */
export const photoTurns: TurnStore = {
  load: () => kept?.turns ?? [],
  save: (_, turns) => {
    if (kept && kept.turns[0]?.key === turns[0]?.key) kept.turns = turns;
  },
};
export const photoApi: AiApi = {
  ...aiApi,
  start: async (body, key) => {
    const mine = seq;
    const run = await aiApi.start(body, key);
    if (mine !== seq && run?.runNo) void aiApi.cancel(run.runNo).catch(() => undefined);
    return run;
  },
};

whenAiCleared(dropPhoto);   // 로그아웃, 회원이 바뀜
