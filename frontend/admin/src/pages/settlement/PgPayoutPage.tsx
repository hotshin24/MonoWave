import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { label, NEGATIVE_SETTLEMENT_METHOD, PG_PAYOUT_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num, won } from "../../lib/format";
import { fetchPayouts, PAYOUT_KEYS } from "../../lib/settlementPg";
import { useSearchForm } from "../../lib/useSearchForm";
import { ReconTabs } from "./ReconTabs";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import { usePgVendors } from "./usePgVendors";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// PG가 지급일마다 보내는 돈 (4차 정산, 30번). 받은 파일의 줄을 지급일과 상점으로 더한 값이고, 통장 입금과 맞으면 들어온 돈이 채워진다.
// 모자란 날의 처리 방식은 PG 계약을 보고 정하는 일이라 여기서는 보이기만 한다.
const HEADS = [["지급일"], ["PG"], ["상점"], ["거래", true], ["승인", true], ["취소", true], ["수수료", true], ["넘어온 금액", true], ["붙잡은 돈 (변동 / 잔액)", true], ["받을 돈", true], ["들어온 돈", true], ["상태"]] as const;

export function PgPayoutPage() {
  const sf = useSearchForm(PAYOUT_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const vendors = usePgVendors();
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["pgPayouts", query.toString()], queryFn: () => fetchPayouts(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>대사</h1>
      <ReconTabs />
      {data && <SourceNote data={data} />}
      <form className={styles.filters} aria-label="PG 지급 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="PG" value={draft.vendorId} onChange={(v) => set("vendorId", v)} empty="전체" list={vendors} />
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} empty="전체" list={PG_PAYOUT_STATUS} />
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button><button type="button" className={styles.reset} onClick={sf.reset}>초기화</button></div>
      </form>
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <p className={styles.count}>목록 <span>{num(data.totalCnt)}</span>건</p>
          <DataTable label="PG 지급 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>PG 지급이 없습니다. 받은 파일에서 PG 정산 파일을 올리면 생깁니다.</EmptyRow> : data.items.map((p) => (
              <tr key={p.pgPayoutId}>
                <th scope="row" className={table.nowrap}>{date(p.payoutDt)}</th><td className={table.nowrap}>{p.vendorNm ?? "-"}</td><td className={table.nowrap}>{p.pgMidVal}</td><td className={table.num}>{num(p.transactionCnt)}</td>
                <td className={table.num}>{won(p.approvedAmt)}</td><td className={table.num}>{won(p.canceledAmt)}</td><td className={table.num}>{won(p.feeTotalAmt)}</td><td className={table.num}>{won(p.carriedInAmt)}</td>
                <td className={table.num}>{won(p.heldChangeAmt)} / {won(p.heldBalanceAmt)}</td>
                <td className={table.num}>{won(p.expectedPayoutAmt)}{p.shortfallAmt < 0 && <><br /><span className={table.badgeStrong}>모자란 금액 {won(p.shortfallAmt)}</span></>}</td>
                <td className={table.num}>{p.depositedAmt == null ? "-" : won(p.depositedAmt)}</td>
                <td className={table.nowrap}><span className={p.pgPayoutStatusCd === "MISMATCHED" ? table.badgeStrong : table.badge}>{label(PG_PAYOUT_STATUS, p.pgPayoutStatusCd)}</span>{p.negativeSettlementMethodCd && <><br />모자란 금액: {label(NEGATIVE_SETTLEMENT_METHOD, p.negativeSettlementMethodCd)}</>}</td>
              </tr>
            ))}
          </DataTable>
          <p className={form.small}>받을 돈 = 승인 − 취소 − 수수료 + 넘어온 금액 − 붙잡은 돈의 변동입니다. 0보다 작으면 받을 돈은 0이고 모자란 금액으로 남습니다. 모자란 금액을 다음 지급에서 뺄지는 PG 계약을 확인한 뒤 정합니다.</p>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
    </>
  );
}
