import Link from "next/link";
import { cellText, keepTogether, type AiAnswer } from "@/lib/aiRun";
import styles from "./Ai.module.css";

// 답의 공통 조각: 표, 확인할 것·링크·출처. 보통 답(AiConversation)과 상품 찾기 답(FindAnswer)이 함께 쓴다. 답은 글자로만 그린다

/** 화면은 영어이고 답은 고객이 쓴 언어다: 한글이 든 답은 화면 낭독기가 한국어로 읽게 한다 */
export const koreanLang = (text: string) => (/[가-힣]/.test(text) ? "ko" : undefined);

/** AI가 고른 까닭. 서버가 확인한 사실(개수, 값, 재고)과 섞이지 않게 표지를 달아 따로 보인다. 없으면 아무것도 그리지 않는다 */
export function AiNote({ text }: { text?: string }) {
  if (!text) return null;
  return (
    <div role="note" aria-label="AI's note" className={styles.note}>
      <span className={styles.badge}>AI&apos;s note</span>
      <p lang={koreanLang(text)}>{text}</p>
    </div>
  );
}

export function AnswerTables({ answer: a }: { answer: AiAnswer }) {
  return (
    <>
      {a.tables.map((t, i) => (
        <div key={i} className={styles.tableWrap}>
          <table className={styles.table} aria-label={t.title ?? `Table ${i + 1}`}>
            <thead>
              <tr>
                {t.columns.map((h, j) => (
                  <th key={j} scope="col">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {t.rows.map((r, j) => (
                <tr key={j}>
                  {r.map((c, k) => {
                    const v = cellText(c, "Yes", "No");
                    return (
                      <td key={k} className={keepTogether(v) ? styles.nowrap : undefined}>
                        {v}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
    </>
  );
}

export function AnswerNotes({ answer: a, partial, lang }: { answer: AiAnswer; partial: boolean; /** 도우미의 말이 화면과 다른 언어일 때 */ lang?: string }) {
  return (
    <>
      {a.checkPoints.length > 0 && (
        <ul lang={lang}>
          {a.checkPoints.map((p, i) => (
            <li key={i}>{p}</li>
          ))}
        </ul>
      )}
      {!partial && a.execution && <p role="note" lang={lang}>{a.execution.text}</p>}
      {partial && <p>Some information couldn&apos;t be checked, so this answer may be incomplete.</p>}
      {a.links.length > 0 && (
        <ul>
          {a.links.map((l) => (
            <li key={l.path + l.label}>
              <Link href={l.path}>{l.label}</Link>
            </li>
          ))}
        </ul>
      )}
      {a.sources.length > 0 && (
        <details className={styles.sources}>
          <summary>
            {a.sources.length} source{a.sources.length > 1 ? "s" : ""}
          </summary>
          <ul>
            {a.sources.map((s, i) => (
              <li key={i}>{s.path ? <Link href={s.path}>{s.label}</Link> : s.label}</li>
            ))}
          </ul>
        </details>
      )}
    </>
  );
}
