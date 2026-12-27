import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { BANK_DIRECTION, BANK_MATCH_TARGET, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num, won } from "../../lib/format";
import { classifyBank, fetchPayouts, matchPayout, pairReturned, reconcileBank } from "../../lib/settlementPg";
import { fetchBank, type BankTransaction } from "../../lib/settlementRecon";
import { useSafeAction } from "../../lib/useSafeAction";
import form from "../../components/ui/Form.module.css";

// 통장 거래를 사람이 맞추는 창 (4차 정산, 30번). 무엇과 맞출 수 있는지는 서버가 다시 확인하고, 화면은 후보를 보이기만 한다.
const KEYS = ["bankTransactions", "pgPayouts", "settlementRuns", "settlementDifferences", "supplierPayments", "supplierPayment"];
const BY_HAND = ["VENDOR_BILL", "COMPANY_TRANSFER", "OTHER"], LIMIT = 100;

export function BankMatchDialog({ t, onClose, onDone }: { t: BankTransaction; onClose: () => void; onDone: (m: string) => void }) {
  const deposit = t.bankDirectionCd === "DEPOSIT", open = t.matchStatusCd !== "MATCHED", day = t.transactedAt.slice(0, 10);
  const [how, setHow] = useState(""), [pick, setPick] = useState("");
  const payouts = useQuery({ queryKey: ["pgPayouts", "EXPECTED"], queryFn: () => fetchPayouts(new URLSearchParams({ status: "EXPECTED", size: String(LIMIT) })), enabled: how === "PAYOUT" });
  const deposits = useQuery({ queryKey: ["bankTransactions", "RETURNED", t.bankTransactionId], enabled: how === "RETURNED",
    queryFn: () => fetchBank(new URLSearchParams({ direction: "DEPOSIT", from: day, size: String(LIMIT) })) });
  const m = useSafeAction(KEYS, () => (how === "PAYOUT" ? matchPayout(t.bankTransactionId, Number(pick)) : how === "RETURNED" ? pairReturned(t.bankTransactionId, Number(pick)) : classifyBank(t.bankTransactionId, how)),
    () => onDone(how === "PAYOUT" ? "PG 지급과 맞췄습니다." : how === "RETURNED" ? "나간 돈과 되돌아온 돈을 묶었습니다." : "거래를 구분했습니다."));
  const ways = [
    ...(deposit && open ? [["PAYOUT", "PG 지급과 맞추기"] as const] : []), ...(!deposit ? [["RETURNED", "되돌아온 송금으로 묶기"] as const] : []),
    ...(open ? BY_HAND.filter((c) => !(deposit && c === "VENDOR_BILL")).map((c) => [c, `${label(BANK_MATCH_TARGET, c)}(으)로 구분`] as const) : []),
  ];
  const q = how === "PAYOUT" ? payouts : deposits;
  // 금액이 같은 것을 먼저. 지급 예정일보다 먼저 들어온 돈은 서버가 받지 않으므로 후보에서 뺀다
  const paid = (payouts.data?.items ?? []).filter((p) => p.expectedPayoutAmt > 0 && p.payoutDt <= day).sort((a, b) => Number(b.expectedPayoutAmt === t.transactionAmt) - Number(a.expectedPayoutAmt === t.transactionAmt) || (a.payoutDt < b.payoutDt ? 1 : -1));
  const back = (deposits.data?.items ?? []).filter((d) => ["UNMATCHED", "DIFFERENT"].includes(d.matchStatusCd) && d.companyAccountCd === t.companyAccountCd && d.transactionAmt === t.transactionAmt && d.transactedAt >= t.transactedAt);
  const list = how === "PAYOUT" ? paid.map((p) => [String(p.pgPayoutId), `${date(p.payoutDt)} ${p.vendorNm ?? ""} ${p.pgMidVal} ${won(p.expectedPayoutAmt)}`] as const) : back.map((d) => [String(d.bankTransactionId), `${dateTime(d.transactedAt)} ${won(d.transactionAmt)}`] as const);
  const chosen = how === "PAYOUT" ? paid.find((p) => String(p.pgPayoutId) === pick) : undefined, needPick = how === "PAYOUT" || how === "RETURNED";
  return (
    <FormDialog id="bank-match" title="거래 맞추기" okText="맞추기" wide ok={how !== "" && (!needPick || pick !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <InfoList rows={[["거래", `${dateTime(t.transactedAt)}, ${t.companyAccountNm}`], [label(BANK_DIRECTION, t.bankDirectionCd), won(t.transactionAmt)], ["적요", t.bankSummaryCn ?? "-"], ["이체 번호", t.transferReferenceNo ?? "-"]]} />
      <SelectField label="무엇으로 맞추나" value={how} onChange={(x) => { setHow(x); setPick(""); }} empty="고르세요" list={ways} />
      {needPick && (q.error ? <p className={form.alert} role="alert">{errorText(q.error)}</p> : !q.data ? <p className={form.small} role="status">후보를 읽는 중…</p> : list.length === 0
        ? <p className={form.small}>{how === "PAYOUT" ? "이 날까지 입금을 기다리는 PG 지급이 없습니다." : "같은 계좌에 같은 금액으로, 이 거래 뒤에 들어온 돈이 없습니다."}</p>
        : <SelectField label={how === "PAYOUT" ? "PG 지급" : "되돌아온 입금"} value={pick} onChange={setPick} empty="고르세요" list={list} />)}
      {needPick && q.data && q.data.totalCnt > LIMIT && <p className={form.small}>모두 {num(q.data.totalCnt)}건 가운데 {LIMIT}건에서 찾은 후보입니다. 찾는 것이 없으면 [기간을 정해 다시 맞추기]를 먼저 하세요.</p>}
      {chosen && chosen.expectedPayoutAmt !== t.transactionAmt && <p className={form.alert}>받을 돈은 {won(chosen.expectedPayoutAmt)}인데 들어온 돈은 {won(t.transactionAmt)}입니다. 맞추면 다른 금액이 차이 건으로 남습니다.</p>}
      {how === "OTHER" && <p className={form.notice}>기타로 두면 다시 맞추지 않습니다. 우리가 보낸 이체의 번호가 있는 거래는 서버가 받지 않습니다.</p>}
    </FormDialog>
  );
}

/** 통장 거래를 PG 지급, 협력사 대금과 저절로 다시 맞춘다 */
export function BankReconcileDialog({ onClose, onDone }: { onClose: () => void; onDone: (m: string) => void }) {
  const [start, setStart] = useState(""), [end, setEnd] = useState("");
  const m = useSafeAction(KEYS, () => reconcileBank({ start, end }), () => onDone("다시 맞췄습니다. 남은 차이는 차이 건에 있습니다."));
  return (
    <FormDialog id="bank-reconcile" title="기간을 정해 다시 맞추기" okText="다시 맞추기" ok={start !== "" && end !== "" && start <= end} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <label className={form.field}><span>기간 시작</span><input type="date" className={form.control} value={start} onChange={(e) => setStart(e.target.value)} /></label>
      <label className={form.field}><span>기간 끝</span><input type="date" className={form.control} value={end} onChange={(e) => setEnd(e.target.value)} /></label>
      <p className={form.small}>아직 맞추지 않은 입금과 출금을 번호와 금액으로 견줍니다. 이미 맞춘 거래는 바뀌지 않습니다.</p>
    </FormDialog>
  );
}
