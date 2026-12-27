import type { Coverage } from "../../lib/stats";
import { dateRanges } from "../../lib/dateRanges";
import form from "../../components/ui/Form.module.css";

/** 집계 누락은 서버의 판정만 사용한다. 값이 0인 행을 누락으로 추정하지 않는다. */
export function StatCoverage({ coverage }: { coverage?: Coverage }) {
  if (!coverage) return null;
  const dates = [...new Set(coverage.missingDates)].sort();
  return <>
    <StatSourceNotice coverage={coverage} />
    {dates.length > 0 && <p className={form.notice} role="status">{dates.length}일({dateRanges(dates)})의 집계가 없어 합계에 빠졌습니다.</p>}
    {coverage.liveDate && <p className={form.small}>{coverage.liveDate.slice(5)}은 집계 전 값입니다.</p>}
  </>;
}

/** 출처는 서버가 실제 저장 자료와 원장을 확인한 범위만 사용한다. */
export function StatSourceNotice({ coverage }: { coverage?: Coverage }) {
  const ranges = coverage?.statisticsOnlyRanges;
  if (!ranges?.length) return null;
  return <p className={form.notice} role="note">이 기간은 통계만 있는 가상 자료입니다. 주문·결제 원장과 대조한 매출이 아닙니다. ({ranges.map(r => `${r.from} ~ ${r.to}`).join(", ")})</p>;
}
