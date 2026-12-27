import { Link } from "react-router";
import { FAKE } from "../../../components/ai/AiAnswerView";
import { SectionCard } from "../../../components/ui/SectionCard";
import { TEXT } from "../../../config/meetingText";
import { num, shortDateTime, won } from "../../../lib/format";
import type { Lineup } from "../../../lib/meeting";
import { can, useMe } from "../../../lib/session";
import form from "../../../components/ui/Form.module.css";
import table from "../../../components/ui/Table.module.css";
import styles from "./SynthesisCard.module.css";

/** 서버가 상품마다 판매와 재고를 나란히 놓고 쓴 문장. 결론의 자리는 좁아 글만 두고, 표는 아래에 넓게 */
export function LineupText({ l, fake }: { l: Lineup; fake: boolean }) {
  return (
    <section className={styles.card} aria-labelledby="lineup-h">
      <p className={styles.top}><span className={table.badge}>{TEXT.rule}</span>{fake && <span className={table.badge}>{FAKE}</span>}</p>
      <h2 id="lineup-h">{TEXT.lineup}</h2>
      {l.text.split("\n").filter((x) => x.trim()).map((x, i) => <p key={i} data-say>{x}</p>)}
      {l.lines === null ? <p className={form.alert} role="alert">{TEXT.lineupLost}</p> : l.lines.length > 0 && <p className={styles.top}>{TEXT.lineupBelow(l.lines.length)}</p>}
    </section>
  );
}

/** 줄의 차례는 서버가 정한 그대로. 없는 값은 "-"이고 0과 다르다 */
export function LineupTable({ l }: { l: Lineup }) {
  const { data: me } = useMe(), q = (n: number | null) => (n === null ? "-" : num(n));
  if (!l.lines?.length) return null;
  return (
    <SectionCard title={TEXT.lineupTable}>
      <p className={form.small}>{[l.from && l.to && `판매 조회 기간 ${l.from} ~ ${l.to}`, l.stockReadAt && `재고 ${TEXT.readAt(shortDateTime(l.stockReadAt))}`].filter(Boolean).join(" · ")}</p>
      <div className={table.wrap} role="region" aria-label={TEXT.lineupTable} tabIndex={0}>
        <table className={table.table}>
          <thead><tr>{l.rankBy && <th scope="col" className={table.num}>{TEXT.rankOf(l.rankBy)}</th>}<th scope="col">품번</th><th scope="col">상품</th><th scope="col" className={table.num}>판매 수량</th><th scope="col" className={table.num}>판매 금액</th><th scope="col" className={table.num}>재고 (모든 옵션)</th><th scope="col">가장 적은 옵션</th></tr></thead>
          <tbody>{l.lines.map((x) => (
            <tr key={x.styleNo}>
              {l.rankBy && <td className={table.num}>{x.rank === null ? "-" : `${num(x.rank)}위`}</td>}
              <td className={table.nowrap}>{can(me, "INV_STOCK") ? <Link className={form.textLink} to={`/stocks?styleNo=${x.styleNo}`}>{x.styleNo}</Link> : x.styleNo}</td>
              <td>{x.name ?? "-"}</td><td className={table.num}>{q(x.soldQty)}</td><td className={table.num}>{x.salesAmt === null ? "-" : won(x.salesAmt)}</td><td className={table.num}>{q(x.stockQty)}</td>
              <td className={table.nowrap}>{x.low ? <>{x.low.name} <b>{num(x.low.qty)}개</b></> : "-"}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
    </SectionCard>
  );
}
