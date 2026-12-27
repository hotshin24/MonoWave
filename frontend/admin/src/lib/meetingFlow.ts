import { gap, notJoined, type Call, type RunNode, type RunTree } from "./opsCenter";

// 회의 한 건의 순서. 새로 저장하는 것도, 새로 받는 것도 없다. 저장된 시작·종료 시각과 상태로만 정한다.
// 앞 결과가 필요한 에이전트는 서버가 처음에 접수만 해 두고, 그 결과가 모두 나왔을 때만 시작한다 (AiMeeting의 waves).
// 그래서 앞 묶음이 다 끝난 뒤에 시작했으면 바로 앞 묶음의 결과를 하나 이상 받은 것이다. 어느 것을 받았는지는 기록에 없어, 하나뿐일 때만 이름을 단정한다.
export const MEETING = "OPERATIONS_MEETING";

/** 다음 에이전트나 종합에 넘길 답이 나왔는가 */
export const produced = (r: RunNode) => r.status === "SUCCEEDED" || r.status === "PARTIALLY_SUCCEEDED";
const read = (r: RunNode) => r.calls.some((c) => c.kind === "TOOL" && c.status === "SUCCEEDED");
export const retried = (r: RunNode) => r.calls.filter((c) => c.kind === "MODEL" && c.attempt > 1).length;

export type Step = { /** 총괄이 앞의 결과를 읽은 뒤에 부른 것: 앞 차례가 끝나고 이 차례가 시작하기 전에 총괄의 모델 호출이 있다 */ added: boolean; agents: RunNode[]; /** 결과를 받았을 수 있는 바로 앞 묶음의 에이전트. 첫 묶음이면 비었다. 하나면 그것을 받은 것이다 */ given: RunNode[] };
export type Flow = {
  steps: Step[];
  /** 앞 결과를 기다리는 중 */ waiting: RunNode[];
  /** 접수만 되고 시작하지 않은 채 끝남 */ stopped: RunNode[];
  /** 권한이나 설정이 없어 부르지 못함 */ absent: RunNode[];
  /** 배정 단계의 모델 호출 */ plan: Call[];
  /** 모든 에이전트가 끝난 뒤의 모델 호출. 아직이거나 없으면 비었다 */ merge: Call[];
  /** 마지막 종합 호출이 지금 어떤가. 호출이 끝난 것과 답을 쓸 수 있는 것은 다르다 */ merging: Merging;
  /** 종합에 넘긴 에이전트 */ merged: RunNode[];
  /** 총괄 단계에서 서버가 직접 읽은 조회: 배정 전후와 종합 전 */ readBefore: number; readAfter: number;
};

/** NONE 부르지 않음, OPEN 도는 중, DONE 답을 받음, CUT 답이 길이 상한에서 끊김, FAILED 실패하거나 거절함, LOST 회의는 끝났는데 호출의 끝이 없음 */
export type Merging = "NONE" | "OPEN" | "DONE" | "CUT" | "FAILED" | "LOST";
function mergingOf(last: Call | undefined, run: RunNode): Merging {
  if (!last) return "NONE";
  if (!run.endedAt && (!last.endedAt || last.status !== "SUCCEEDED")) return "OPEN";   // 실패한 호출도 회의가 도는 동안에는 다시 부를 수 있다
  if (!last.endedAt) return "LOST";
  const stop = last.kind === "MODEL" ? last.stopCd : null;
  return last.status !== "SUCCEEDED" || stop === "REFUSED" ? "FAILED" : stop === "LENGTH" ? "CUT" : "DONE";
}

/** 회의가 아니거나 하위 실행이 없으면 null */
export function meetingFlow({ run, children }: Pick<RunTree, "run" | "children">): Flow | null {
  if (run.agentCd !== MEETING || children.length === 0) return null;
  const absent = children.filter((c) => notJoined(c.failureCd)), rest = children.filter((c) => !notJoined(c.failureCd));
  const started = rest.filter((c) => c.startedAt).sort((a, b) => gap(b.startedAt!, a.startedAt!) || a.childSn - b.childSn);
  const steps: Step[] = [];
  for (const c of started) {
    const last = steps[steps.length - 1];
    if (last && !last.agents.every((x) => x.endedAt && gap(x.endedAt, c.startedAt!) >= 0)) last.agents.push(c);
    else steps.push({ agents: [c], given: last ? last.agents.filter(produced) : [],
      added: !!last && run.calls.some((m) => m.kind === "MODEL" && last.agents.every((x) => gap(x.endedAt!, m.startedAt) >= 0) && gap(m.startedAt, c.startedAt!) >= 0) });
  }
  const first = started[0]?.startedAt, open = rest.some((c) => !c.endedAt), ends = started.map((c) => c.endedAt).filter((x): x is string => !!x).sort((a, b) => gap(b, a));
  const end = open ? undefined : ends[ends.length - 1];
  const before = (c: Call) => !first || gap(c.startedAt, first) >= 0, after = (c: Call) => !!end && gap(end, c.startedAt) >= 0;
  const models = run.calls.filter((c) => c.kind === "MODEL"), reads = run.calls.filter((c) => c.kind === "TOOL" && c.askedBySn == null), merge = models.filter(after);
  return {
    steps, absent, merge, merging: mergingOf(merge[merge.length - 1], run), plan: models.filter((c) => before(c) && !after(c)),
    waiting: rest.filter((c) => !c.startedAt && !c.endedAt), stopped: rest.filter((c) => !c.startedAt && c.endedAt),
    merged: merge.length > 0 ? started.filter((c) => produced(c) && read(c)) : [],
    readBefore: reads.filter((c) => !after(c)).length, readAfter: reads.filter(after).length,
  };
}

/** 시작하지 않고 끝난 까닭. 회의가 스스로 실패했으면 어느 쪽인지 기록에 없다 */
export const whyStopped = (run: RunNode) => (run.status === "CANCELED" ? "회의가 취소되어 시작하지 않음" : run.status === "FAILED" ? "시작하기 전에 회의가 끝남" : "필요한 앞 결과가 나오지 않아 부르지 않음");
