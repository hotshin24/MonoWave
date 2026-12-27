"use client";

import { useEffect, useMemo, useState, type FormEvent } from "react";
import { Field } from "@/components/ui/Field";
import form from "@/components/ui/Form.module.css";
import { AGENT, aiApi, MEASUREMENT_BLOCKED } from "@/lib/ai";
import { useAiConversation, type AiApi, type AiError, type AiRun, type TurnStore } from "@/lib/aiRun";
import { memberCall } from "@/lib/order";
import { readSize, type SizeResult } from "@/lib/sizeCheck";
import { TurnState } from "./AiConversation";
import { koreanLang } from "./AnswerParts";
import { SizeTable } from "./SizeTable";
import styles from "./Size.module.css";

 
// 글에 치수가 있을 수 있으므로 주소, 저장소, 콘솔에 두지 않는다. 이 화면의 메모리에만 있고 쪽을 떠나면 비운다.
const MAX = 300;   // 서버와 같음 (SizeQuestionService.MAX)
const memoryOnly: TurnStore = { load: () => [], save: () => {} };

type Reply = { kind: string; message?: string; facts?: string[]; run?: AiRun; results?: unknown[]; parts?: unknown[]; choices?: string[] };
/** AI를 부르지 않은 답. canMeasure: 치수 칸에서 견줄 수 있는 상품, choices: 대신 물을 수 있는 것 */
type Ours = { message: string; results: SizeResult[]; canMeasure: boolean; choices?: string[] };

export function SizeTalk({ styleNo, onMeasure }: { styleNo: string; onMeasure: () => void }) {
  const [text, setText] = useState("");
  const [empty, setEmpty] = useState(false);
  const [ours, setOurs] = useState<Record<string, Ours>>({});
  const [topic, setTopic] = useState<Record<string, { message: string; facts: string[] }>>({});   // AI에 무엇을 물었는지와, 서버가 상품 자료에서 바로 고른 답
  const api = useMemo<AiApi>(
    () => ({
      ...aiApi,
      start: async (body, key) => {
        const done = (o: Ours) => {
          setOurs({ [key]: o });
          return Promise.reject({ status: 200 } satisfies AiError);   // 실행이 없다: 이 물음은 여기서 끝나고, 앞의 AI 대화는 그대로 이어진다
        };
        let r: Reply;
        try {
          r = await memberCall<Reply>(`/api/members/ai/products/${encodeURIComponent(styleNo)}/size-questions`, { method: "POST", body: JSON.stringify({ question: body.question, conversationNo: body.conversationNo }) }, key);
        } catch (e) {
          if ((e as AiError).code !== MEASUREMENT_BLOCKED) throw e;
          return done({ message: "Your question looks like it includes a measurement, so we didn't send it to AI.", results: [], canMeasure: true });
        }
        if (r.kind === "AI" && r.run) {
          setTopic(r.message ? { [key]: { message: r.message, facts: r.facts ?? [] } } : {});
          return r.run;
        }
        if (!r.message || !["COMPARED", "MEASURE", "BODY"].includes(r.kind)) throw { status: 502 };
        return done({ message: r.message, results: (r.results ?? []).map(readSize), canMeasure: !!r.parts?.length, choices: r.choices });
      },
    }),
    [styleNo],
  );
  const c = useAiConversation(api, AGENT.size, `${AGENT.size}.talk.${styleNo}`, memoryOnly);
  const { reset } = c;
  useEffect(() => {
    const clear = () => (setText(""), setOurs({}), setTopic({}), reset());
    window.addEventListener("pagehide", clear);
    return () => window.removeEventListener("pagehide", clear);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- reset은 그릴 때마다 새로 만들어지지만 하는 일은 같다
  }, []);
  const t = c.turns[c.turns.length - 1];
  const mine = t && ours[t.key];

  function send(e: FormEvent) {
    e.preventDefault();
    setEmpty(!text.trim());
    if (text.trim() && c.ask(text)) setText("");
  }

  return (
    <>
      <form className={styles.form} aria-label="Ask in your own words" noValidate autoComplete="off" onSubmit={send}>
        <Field label="Or ask in your own words" value={text} maxLength={MAX} autoComplete="off" error={empty ? "Type your question." : undefined} onChange={(e) => (setText(e.target.value), setEmpty(false))} />
        <button type="submit" className={styles.main} disabled={c.busy}>
          Ask
        </button>
      </form>
      {mine ? (
        <div role="status" className={`${form.notice} ${styles.result}`}>
          <p lang={koreanLang(mine.message)}>{mine.message}</p>
          {mine.results.map((r, i) => (r.ask ? <p key={i}>We aren&apos;t sure if you measured clothes or your body. Choose it above to compare.</p> : <SizeTable key={i} result={r} />))}
          {mine.canMeasure && (!mine.results.length || mine.results.some((r) => r.ask)) && (
            <button type="button" className={styles.link} onClick={onMeasure}>
              Go to Compare measurements
            </button>
          )}
          {!!mine.choices?.length && (
            <div role="group" aria-label="Questions we can answer" className={`${styles.topics} ${styles.choices}`}>
              {mine.choices.map((q) => (
                <button key={q} type="button" className={styles.topic} lang={koreanLang(q)} disabled={c.busy} onClick={() => c.ask(q)}>
                  {q}
                </button>
              ))}
            </div>
          )}
        </div>
      ) : (
        t && (
          <div className={styles.result}>
            <p className={styles.small}>You asked: {t.question}</p>
            {topic[t.key]?.facts.length > 0 && (
              <section aria-label="From the product details">
                <p className={styles.small}>From the product details, not AI</p>
                <ul className={styles.facts}>
                  {topic[t.key].facts.map((f) => (
                    <li key={f} lang={koreanLang(f)}>
                      {f}
                    </li>
                  ))}
                </ul>
              </section>
            )}
            {topic[t.key] && (
              <p className={styles.small} lang={koreanLang(topic[t.key].message)}>
                {topic[t.key].message}
              </p>
            )}
            <TurnState key={t.key} turn={t} busy={c.busy} onRetry={() => c.retry(t)} onCancel={c.cancel} />
          </div>
        )
      )}
    </>
  );
}
