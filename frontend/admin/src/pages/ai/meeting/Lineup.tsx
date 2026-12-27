import { Link } from "react-router";
import { FAKE } from "../../../components/ai/AiAnswerView";
import { SectionCard } from "../../../components/ui/SectionCard";
import { TEXT } from "../../../config/meetingText";
import { num, shortDateTime, won } from "../../../lib/format";
import type { Lineup } from "../../../lib/meeting";
import { can, useMe } from "../../../lib/session";
import form from "../../../components/ui/Form.module.css";
import table from "../../../components/ui/Table.module.css";
import styles from "./Lineup.module.css";
import card from "./SynthesisCard.module.css";

/** 서버가 상품마다 판매와 재고를 나란히 놓고 쓴 문장. 결론의 자리는 좁아 글만 두고, 표는 아래에 넓게 */
export function LineupText({ l, fake }: { l: Lineup; fake: boolean }) {
  return (
    <section className={card.card} aria-labelledby="lineup-h">
      <p className={card.top}><span className={table.badge}>{TEXT.rule}</span>{fake && <span className={table.badge}>{FAKE}</span>}</p>
      <h2 id="lineup-h">{TEXT.lineup}</h2>
      {l.text.split("\n").filter((x) => x.trim()).map((x, i) => <p key={i} data-say>{x}</p>)}
      {l.lines === null ? <p className={form.alert} role="alert">{TEXT.lineupLost}</p> : l.lines.length > 0 && <p className={card.top}>{TEXT.lineupBelow(l.lines.length)}</p>}
    </section>
  );
}

/** 줄의 차례는 서버가 정한 그대로. 없는 값은 "-"이고 0과 다르다 */
export function LineupTable({ l }: { l: Lineup }) {
  const { data: me } = useMe(), q = (n: number | null) => (n === null ? "-" : num(n));
  if (!l.lines?.length) return null;
  const col: [string, boolean][] = [...(l.rankBy ? [[TEXT.rankOf(l.rankBy), true] as [string, boolean]] : []), ["품번", false], ["상품", false], ["판매 수량", true], ["판매 금액", true], ["재고 (모든 옵션)", true], ["가장 적은 옵션", false]];
  return (
    <SectionCard title={TEXT.lineupTable}>
      <p className={form.small}>{[l.from && l.to && `판매 조회 기간 ${l.from} ~ ${l.to}`, l.stockReadAt && `재고 ${TEXT.readAt(shortDateTime(l.stockReadAt))}`].filter(Boolean).join(" · ")}</p>
      <div className={table.wrap} role="region" aria-label={TEXT.lineupTable} tabIndex={0}>
        <table className={`${table.table} ${styles.lines}`} role="table">
          <thead role="rowgroup"><tr role="row">{col.map(([x, right]) => <th key={x} role="columnheader" scope="col" className={right ? table.num : undefined}>{x}</th>)}</tr></thead>
          <tbody role="rowgroup">{l.lines.map((x) => (
            <tr key={x.styleNo} role="row">
              {l.rankBy && <td role="cell" data-label={TEXT.rankOf(l.rankBy)} className={table.num}>{x.rank === null ? "-" : `${num(x.rank)}위`}</td>}
              <td role="cell" data-label="품번" className={table.nowrap}>{can(me, "INV_STOCK") ? <Link className={form.textLink} to={`/stocks?styleNo=${x.styleNo}`}>{x.styleNo}</Link> : x.styleNo}</td>
              <td role="cell" data-label="상품" className={styles.wide}>{x.name ?? "-"}</td><td role="cell" data-label="판매 수량" className={table.num}>{q(x.soldQty)}</td><td role="cell" data-label="판매 금액" className={table.num}>{x.salesAmt === null ? "-" : won(x.salesAmt)}</td><td role="cell" data-label="재고 (모든 옵션)" className={table.num}>{q(x.stockQty)}</td>
              <td role="cell" data-label="가장 적은 옵션" className={table.nowrap}>{x.low ? <>{x.low.name} <b>{num(x.low.qty)}개</b></> : "-"}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
    </SectionCard>
  );
}
