"use client";

import { useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { useShell } from "@/components/layout/ShellProvider";
import { ProductCard } from "@/components/product/ProductCard";
import form from "@/components/ui/Form.module.css";
import { AGENT, aiApi, canRetry, failureText, MEASUREMENT_BLOCKED, sendErrorText, SIZE_ENABLED } from "@/lib/ai";
import { isDone, readAnswer, useAiConversation, type AiAnswer, type AiApi, type AiContext, type AiFollow, type AiTurn, type TurnStore } from "@/lib/aiRun";
import type { ProductCardData } from "@/lib/product";
import { readImageFeatures } from "@/lib/aiExtras";
import { readFound } from "@/lib/productSearch";
import { voiceAnswerText, voiceBagAnswer } from "@/lib/voiceAnswer";
import { AiNote, AnswerNotes, AnswerTables, koreanLang } from "./AnswerParts";
import { FindAnswer } from "./FindAnswer";
import styles from "./Ai.module.css";
import voice from "./VoiceDock.module.css";

const MAX_QUESTION = 1000;

/** 답 하나를 도우미마다 다르게 그릴 때 받는 것. null을 돌려주면 보통 답으로 그린다 */
export type AnswerView = { turn: AiTurn; answer: AiAnswer<ProductCardData>; partial: boolean; /** 마지막 답이고 도는 질문이 없을 때만 이어서 누를 수 있다 */ active: boolean; ask: (question: string, follow?: AiFollow) => void };

/**
 * intro: 첫 질문 전에 예시 대신 보일 폼. store·api: 대화를 다른 곳에 둘 때 (사진 검색은 메모리). onReset: "Start over"를 누르면 대화 대신 이것을 부른다. render: 그 도우미만의 답.
 * lead: 상품 찾기 모양의 답에서 상품들 맨 앞에 놓을 것 (사진 검색의 고객 사진).
 */
export function AiConversation({ agentCd, label, placeholder, examples = [], context, intro, api = aiApi, store, onReset, render, lead }: {
  agentCd: string; label: string; placeholder: string; examples?: string[]; context?: AiContext;
  intro?: (ask: (question: string) => void) => ReactNode; api?: AiApi; store?: TurnStore; onReset?: () => void; render?: (v: AnswerView) => ReactNode; lead?: (t: AiTurn) => ReactNode;
}) {
  const c = useAiConversation(api, agentCd, `${agentCd}.${context?.targetNo ?? ""}`, store);
  const [text, setText] = useState("");
  // 상품 찾기: 마지막으로 받은 상태 토큰. 더 보기와 조건을 바꾼 것까지 다음 질문에 이어진다. 메모리에만 둔다
  const token = useRef<{ turn: string; value: string } | undefined>(undefined);
  const lastAnswer = [...c.turns].reverse().find((t) => t.run?.status === "SUCCEEDED" || t.run?.status === "PARTIALLY_SUCCEEDED");
  const follow = (): AiFollow | undefined => (token.current && token.current.turn === lastAnswer?.key ? { stateToken: token.current.value } : undefined);

  function submit() {
    if (!text.trim() || c.busy) return;
    c.ask(text, context, follow());
    setText("");
  }
  function onKeyDown(e: KeyboardEvent) {
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      submit();
    }
  }

  return (
    <section className={styles.conversation} aria-label={label}>
      {c.turns.length === 0 && intro?.((q) => c.ask(q, context))}
      {c.turns.length === 0 && examples.length > 0 && (
        <ul className={styles.examples} aria-label="Example questions">
          {examples.map((q) => (
            <li key={q}>
              <button type="button" className={styles.example} onClick={() => c.ask(q, context)}>
                {q}
              </button>
            </li>
          ))}
        </ul>
      )}
      <div role="log" aria-label="Questions and answers">
        <ol className={styles.turns}>
        {c.turns.map((t) => (
          <li key={t.key}>
            {t.fresh && <p className={styles.state}>Your earlier chat has ended, so this started a new one.</p>}
            <p className={styles.question}>{t.question || "Loading your question…"}</p>
            <TurnState
              turn={t}
              busy={c.busy}
              onRetry={() => c.retry(t)}
              onCancel={c.cancel}
              found={(answer, partial) => {
                const active = t.key === lastAnswer?.key && !c.busy;
                const own = render?.({ turn: t, answer, partial, active, ask: (q, f) => c.ask(q, context, f) });
                if (own) return own;
                const start = readFound(t.run?.answer);
                return start ? (
                  <FindAnswer
                    runNo={t.run!.runNo}
                    answer={answer}
                    start={start}
                    partial={partial}
                    active={active}
                    agentCd={agentCd === AGENT.find ? undefined : agentCd}
                    tile={lead?.(t)}
                    asked={t.question}
                    seen={readImageFeatures((t.run?.answer as { imageFeatures?: unknown } | null)?.imageFeatures)}
                    onToken={(value) => (token.current = { turn: t.key, value })}
                    onAsk={(o) => c.ask(o.label, context, { ...follow(), choice: { runNo: t.run!.runNo, optionNo: o.optionNo } })}
                  />
                ) : null;
              }}
            />
          </li>
        ))}
      </ol>
      </div>
      {(c.turns.length > 0 || !intro) && <form className={styles.ask} onSubmit={(e) => (e.preventDefault(), submit())}>
        <label>
          Your question
          <textarea rows={3} maxLength={MAX_QUESTION} placeholder={placeholder} value={text} onChange={(e) => setText(e.target.value)} onKeyDown={onKeyDown} />
        </label>
        <button type="submit" className={styles.send} disabled={c.busy || !text.trim()}>
          {c.busy ? "Answering…" : "Send"}
        </button>
        {c.turns.length > 0 && !c.busy && (
          <button type="button" className={styles.link} onClick={() => ((token.current = undefined), onReset ? onReset() : c.reset())}>
            Start over
          </button>
        )}
      </form>}
    </section>
  );
}

function GoToSize({ styleNo, label }: { styleNo?: string; label: string }) {
  const { openAi } = useShell();
  return (
    <button type="button" className={styles.link} onClick={() => openAi("size", styleNo)}>
      {label}
    </button>
  );
}

/** numbered: 음성 쇼핑. "두 번째 거"라고 말할 수 있게 상품에 번호를 붙이고, 주문·결제를 했다는 말은 안내로 바꾼다. 도우미의 말은 한국어, 화면의 글은 영어다 (변경) */
/** found: 상품 찾기 답이면 조건 줄이 있는 화면을 돌려준다. null이면 보통 답으로 그린다 */
export function TurnState({ turn: t, busy, numbered = false, onRetry, onCancel, found, bagReceipt }: {
  turn: AiTurn; busy: boolean; numbered?: boolean; onRetry: () => void; onCancel: () => void; found?: (answer: AiAnswer<ProductCardData>, partial: boolean) => ReactNode; bagReceipt?: string;
}) {
  const fail = (text: string, action = "Try again") => (
    <p className={form.alert} role="alert">
      {text}{" "}
      {canRetry(t) && (
        <button type="button" className={styles.link} disabled={busy} onClick={onRetry}>
          {action}
        </button>
      )}
    </p>
  );
  // 치수가 든 것 같은 글은 서버가 AI에 보내지 않는다 (치수-글 A). 고객이 고쳐 쓰거나 치수 칸으로 간다
  if (t.error?.code === MEASUREMENT_BLOCKED)
    return (
      <div role="alert" className={form.notice}>
        <p>{sendErrorText(t.error)}</p>
        {SIZE_ENABLED && <GoToSize styleNo={t.context?.targetNo} label="Open Find my size" />}
      </div>
    );
  if (t.error) return fail(sendErrorText(t.error));
  if (t.stalled) return fail("This is taking longer than usual and hasn't finished yet.", "Keep checking");
  const r = t.run;
  if (r && isDone(r)) {
    if (r.status === "FAILED") return fail(failureText(r.failure?.code), "Ask again");
    if (r.status === "CANCELED") return fail("Canceled.", "Ask again");
    const parsed = readAnswer<ProductCardData>(r.answer);
    const answer = parsed && numbered ? voiceBagAnswer({ ...parsed, text: voiceAnswerText(parsed.text, r.answer) }, r.answer, bagReceipt) : parsed;
    const partial = r.status === "PARTIALLY_SUCCEEDED";
    return answer ? (found?.(answer, partial) ?? <Answer answer={answer} numbered={numbered} partial={partial} />) : fail("We couldn't read this answer.", "Ask again");
  }
  const looked = r?.progress?.toolCallCnt ?? 0;
  return (
    <div className={styles.state} role="status">
      <span>
        {t.canceling ? "Canceling…" : !r ? "Sending…" : r.status === "ACCEPTED" ? "Waiting for your turn…" : looked ? "Checking products…" : "Working on your question…"}
      </span>
      {t.runNo && !t.canceling && (
        <button type="button" className={styles.link} onClick={onCancel}>
          Cancel
        </button>
      )}
    </div>
  );
}

/** 음성 쇼핑에서 상품과 함께 온 글. 상품이 먼저 보이게 긴 글만 한 줄로 줄이고, 글은 한 번만 둔다 (읽어 주는 프로그램이 두 번 읽지 않게) */
function VoiceReply({ text }: { text: string }) {
  const [all, setAll] = useState(false);
  const long = text.length > 60 || text.includes("\n");
  return (
    <div className={voice.reply}>
      <p lang="ko" className={long && !all ? voice.oneLine : undefined}>{text}</p>
      {long && (
        <button type="button" className={styles.link} aria-expanded={all} onClick={() => setAll(!all)}>
          {all ? "Show less" : "Show full text"}
        </button>
      )}
    </div>
  );
}

/** 답은 글자로만 그린다. 상품은 서버가 고른 상품 카드 자료를 기존 카드로 보인다 (가격·품절은 서버 값) */
function Answer({ answer: a, partial, numbered }: { answer: AiAnswer<ProductCardData>; partial: boolean; numbered: boolean }) {
  return (
    <article data-ai-products={!numbered && a.products.length > 0 ? "" : undefined} className={`${styles.answer} ${numbered ? voice.voiceAnswer : ""}`} aria-label="AI answer">
      <span className={styles.badge}>{a.fake ? "Test model answer (no external AI is called)" : "AI answer"}</span>
      {a.text && (numbered && a.products.length > 0 ? <VoiceReply text={a.text} /> : <p lang={numbered ? "ko" : koreanLang(a.text)}>{a.text}</p>)}
      <AiNote text={a.note} />
      <AnswerTables answer={a} />
      {a.products.length > 0 && (
        <ul className={`${styles.products} ${numbered ? voice.products : ""}`} aria-label={numbered ? "Products found" : undefined}>
          {a.products.map((p, i) => (
            <li key={p.styleNo}>
              {numbered && <span className={styles.badge}>No. {i + 1}</span>}
              <ProductCard product={p} sizeOpen="float" from={{ source: "RECOMMENDATION" }} />
            </li>
          ))}
        </ul>
      )}
      <AnswerNotes answer={a} partial={partial} lang={numbered ? "ko" : undefined} />
    </article>
  );
}
