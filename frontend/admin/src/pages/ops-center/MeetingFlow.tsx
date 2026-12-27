import type { CSSProperties, ReactNode } from "react";
import { ServiceIcon } from "../../components/ai/ServiceIcon";
import { AGENT_FACE, faceOf } from "../../config/meetingText";
import { label } from "../../config/codes";
import { AI_RUN_STATUS } from "../../lib/aiAdmin";
import { num } from "../../lib/format";
import { MEETING, meetingFlow, retried, whyStopped, type Flow, type Step } from "../../lib/meetingFlow";
import { ms, notJoined, type RunNode, type RunTree } from "../../lib/opsCenter";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import panel from "../../components/ui/Panel.module.css";
import styles from "./MeetingFlow.module.css";

const face = (r: RunNode) => faceOf(r.agentCd, r.agentCd);
const names = (l: RunNode[]) => [...new Set(l.map((r) => face(r).name))].join(", ");
const again = (n: number) => n > 0 && `모델 재시도 ${num(n)}번`;

/** 회의의 순서: 배정 → 에이전트의 차례 → 종합. 순서와 앞 결과의 흐름은 저장된 시각으로 정하고, 기록에 없는 것은 없다고 적는다 */
export function MeetingFlow({ tree }: { tree: RunTree }) {
  const { run, children } = tree, f = meetingFlow(tree);
  if (!f) return null;
  const others = Object.keys(AGENT_FACE).filter((cd) => cd !== MEETING && !children.some((c) => c.agentCd === cd)), retries = [run, ...children].reduce((n, r) => n + retried(r), 0);
  // 골랐는데 시작하지 못하고 줄도 남지 않은 에이전트가 있으면 회의는 성공으로 끝나지 않는다. 그때와 도는 중에는 고르지 않았다고 단정하지 않는다
  const chosen = run.status === "SUCCEEDED" ? "총괄 에이전트가 이번 질문에 고르지 않은 에이전트(권한과는 상관없음):" : "실행 기록이 없는 에이전트(고르지 않았거나 시작하지 못함):";
  return (
    <section className={`${panel.card} ${page.block}`} aria-labelledby="run-flow">
      <h2 id="run-flow">회의 진행 순서</h2>
      <ol className={styles.steps}>
        <Row name="업무 배정" note={`총괄 에이전트가 질문을 읽고 ${children.length - f.steps.filter((s) => s.added).reduce((n, s) => n + s.agents.length, 0)}개 에이전트를 골랐습니다.${f.readBefore ? ` 서버가 대상을 확인하려고 ${num(f.readBefore)}번 조회했습니다.` : ""}`} />
        {f.steps.map((s, i) => (
          <Row key={s.agents[0].runNo} name={s.added ? "추가 확인" : f.steps.length > 1 ? `${i + 1}차 분석` : "분석"} note={noteOf(s, i)}>
            {s.agents.map((r) => <Agent key={r.runNo} r={r} did={[label(AI_RUN_STATUS, r.status), r.durationMs != null && ms(r.durationMs), again(retried(r))]} />)}
          </Row>
        ))}
        {f.waiting.length > 0 && <Row name="대기" note="필요한 앞 결과가 나오면 시작합니다.">{f.waiting.map((r) => <Agent key={r.runNo} r={r} did={["앞 결과를 기다리는 중"]} />)}</Row>}
        {f.stopped.length > 0 && <Row name="시작하지 않음" note="AI를 호출하지 않아 비용이 없습니다.">{f.stopped.map((r) => <Agent key={r.runNo} r={r} did={[whyStopped(run)]} />)}</Row>}
        {f.absent.length > 0 && <Row name="참여하지 않음" note="총괄 에이전트가 골랐지만 부를 수 없었습니다.">{f.absent.map((r) => <Agent key={r.runNo} r={r} did={[notJoined(r.failureCd)]} />)}</Row>}
        <Row name="종합" note={[f.readAfter > 0 && `서버가 비교에 필요한 자료를 ${num(f.readAfter)}번 더 조회했습니다.`,
          mergeText(f, run)].filter(Boolean).join(" ")} />
      </ol>
      <p className={form.small}>
        {others.length > 0 && `${chosen} ${others.map((cd) => faceOf(cd, cd).name).join(", ")}. `}
        {retries > 0 ? `모델 호출을 다시 한 횟수는 총괄을 포함해 모두 ${num(retries)}번입니다. ` : "다시 한 모델 호출은 없습니다. "}
        순서는 저장된 시작·종료 시각으로 정했습니다. 총괄 에이전트가 고른 이유는 저장하지 않습니다.
      </p>
    </section>
  );
}

/** 부른 것과 답을 받은 것을 나눠 말한다. 받은 답을 서버가 다 쓰지 못할 수 있어, 회의가 일부만 성공했으면 그렇다고 덧붙인다 */
function mergeText(f: Flow, run: RunNode): string {
  if (f.merging === "NONE") return run.endedAt ? "종합을 위한 모델 호출 기록이 없습니다." : "에이전트의 분석이 모두 끝나면 시작합니다.";
  const from = f.merged.length > 0 ? `${names(f.merged)}의 결과를 넘겨 ` : "";
  if (f.merging === "OPEN") return `${from}총괄 에이전트가 종합하고 있습니다.`;
  if (f.merging === "DONE") return `${from}총괄 에이전트의 종합 답을 받았습니다.${run.status === "PARTIALLY_SUCCEEDED" ? " 회의가 일부만 성공해 종합이 다 쓰이지 않았을 수 있습니다." : ""}`;
  return `${from}종합을 요청했지만 ${{ CUT: "답이 길이 상한에서 끊겼습니다", FAILED: "실패했습니다", LOST: "끝난 기록이 없습니다" }[f.merging]}.`;
}

function noteOf(s: Step, i: number): string {
  if (s.added) return "총괄 에이전트가 앞의 결과를 읽은 뒤 한 번 더 불렀습니다.";
  if (i === 0) return s.agents.length > 1 ? `서로 기다리지 않고 ${s.agents.length}개가 함께 시작했습니다.` : "먼저 시작했습니다.";
  if (s.given.length === 1) return `${names(s.given)}의 결과를 받아 시작했습니다.`;
  if (s.given.length > 1) return `먼저 끝난 ${names(s.given)} 가운데 필요한 결과를 받아 시작했습니다. 어느 결과인지는 기록에 없습니다.`;
  return "앞의 분석이 끝난 뒤 시작했습니다.";
}

function Row({ name, note, children }: { name: string; note: string; children?: ReactNode }) {
  return <li><h3>{name}</h3><p>{note}</p>{children && <ul className={styles.agents}>{children}</ul>}</li>;
}

function Agent({ r, did }: { r: RunNode; did: (string | false | undefined)[] }) {
  const f = face(r);
  return (
    <li style={{ "--c": f.color, "--ink": f.ink } as CSSProperties}>
      <ServiceIcon name={f.icon} />
      <div><b>{f.name}</b><span>맡은 자료: {f.target}</span><span>{did.filter(Boolean).join(" · ")}</span></div>
    </li>
  );
}
