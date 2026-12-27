import type { ReactNode } from "react";
import { FAKE } from "../../../components/ai/AiAnswerView";
import { faceOf, TEXT } from "../../../config/meetingText";
import type { Synthesis } from "../../../lib/meeting";
import table from "../../../components/ui/Table.module.css";
import styles from "./SynthesisCard.module.css";

/** 여러 에이전트의 결과를 AI가 이어 쓴 결론과 개선안. 결론의 맨 위에 둔다. 글은 AI가 쓴 것이고, 드는 품은 조회한 값이 아니라 AI의 어림이라고 적는다 */
export function SynthesisCard({ s, lead, fake, left, nameOf }: { s: Synthesis; /** 화면이 모르는 도우미는 서버가 준 이름으로 */ nameOf: (agentCd: string) => string; /** 결론보다 먼저 볼 말 */ lead?: ReactNode; fake: boolean; /** 끝까지 마치지 못한 에이전트와 그 상태 */ left: string[] }) {
  const names = (l: (string | null)[]) => [...new Set(l.filter((x) => x !== null).map((cd) => faceOf(cd, nameOf(cd)).name))].join(", ");
  const byAi = s.actions.length > 0 || s.findings.some((x) => !x.byServer);   // 서버의 문장뿐이면 카드에 "AI 작성"이라고 하지 않는다
  return (
    <section className={styles.card} aria-labelledby="syn-h">
      <p className={styles.top}>{byAi && <span className={table.badge}>{TEXT.aiWritten}</span>}{fake && <span className={table.badge}>{FAKE}</span>}</p>
      {lead}
      {s.findings.length > 0 && <>
        <h2 id="syn-h">{TEXT.synthesis}</h2>
        <ul>{s.findings.map((x, i) => <li key={i}>{x.byServer && <span className={table.badge}>{TEXT.corrected}</span>}<span data-say>{x.text}</span>{x.agents.length > 0 && <small>{TEXT.from}: {names(x.agents)}</small>}</li>)}</ul>
      </>}
      {s.actions.length > 0 && <>
        <h2 id={s.findings.length ? undefined : "syn-h"}>{TEXT.actions}</h2>
        <ol>{s.actions.map((x) => <li key={x.no}><b aria-hidden="true">{x.no}</b><div><span data-say>{x.text}</span>{(x.agent || x.effort) && <small>{[x.agent && `${TEXT.from}: ${names([x.agent])}`, x.effort && TEXT.effortNote(TEXT.effort[x.effort])].filter(Boolean).join(" · ")}</small>}</div></li>)}</ol>
      </>}
      {left.length > 0 && <p>{left.join(" / ")}. {TEXT.notNormal}</p>}
      <p className={styles.top}>{byAi ? TEXT.synthesisNote : TEXT.correctedNote}</p>
    </section>
  );
}
