import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { CARD_COMPANY, EASY_PAY_PROVIDER, label, PAYMENT_METHOD } from "../../config/codes";
import { date, isAmount, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { addContract, endContract, fetchContracts, parseShare, shareText, type ContractInput, type FeeContract } from "../../lib/settlementPg";
import { useSafeAction } from "../../lib/useSafeAction";
import { ReconTabs } from "./ReconTabs";
import { DataTable, EmptyRow, NotReady } from "./SettlementParts";
import { usePgVendors } from "./usePgVendors";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// PG 수수료 계약 (4차 정산, 30번). 율은 고치지 않는다: 앞 계약을 끝내고 새 계약을 등록해, 지난 거래가 그때의 율로 남는다.
const HEADS = [["결제 수단"], ["카드사 / 제공사"], ["기간"], ["수수료율", true], ["건당", true], ["무이자 분담"], ["메모"], ["처리"]] as const;

export function FeeContractPage() {
  const { data: me } = useMe();
  const vendors = usePgVendors(), [params, setParams] = useSearchParams();
  const vendor = params.get("vendorId") ?? vendors[0]?.[0] ?? "";
  const [open, setOpen] = useState<"add" | FeeContract | null>(null), [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["pgFeeContracts", vendor], queryFn: () => fetchContracts(vendor), enabled: vendor !== "" });
  const write = can(me, "SCM_SETTLEMENT_RECONCILIATION", "WRITE"), done = (t: string) => { setOpen(null); setNotice(t); };
  return (
    <>
      <h1 className={styles.title}>대사</h1>
      <ReconTabs />
      <div className={styles.filters}><SelectField label="PG" value={vendor} onChange={(v) => { setNotice(""); setParams(v ? { vendorId: v } : {}); }} list={vendors} /></div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {vendor === "" ? <p className={form.small}>PG 정산 파일을 받는 업체가 없습니다. 외부 업체에서 먼저 등록하세요.</p> : !data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          <div className={styles.countRow}>
            <p className={styles.count}>계약 <span>{num(data.length)}</span>건</p>
            {write && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setOpen("add"); }}>계약 등록</button>}
          </div>
          <DataTable label="PG 수수료 계약 목록" heads={HEADS}>
            {data.length === 0 ? <EmptyRow cols={HEADS.length}>등록한 계약이 없습니다. 계약이 없으면 PG가 뗀 수수료가 맞는지 견줄 수 없습니다.</EmptyRow> : data.map((c) => (
              <tr key={c.pgFeeContractId}>
                <th scope="row" className={table.nowrap}>{label(PAYMENT_METHOD, c.paymentMethodCd)}</th><td className={table.nowrap}>{c.easyPayProviderCd ? label(EASY_PAY_PROVIDER, c.easyPayProviderCd) : c.cardCompanyCd ? label(CARD_COMPANY, c.cardCompanyCd) : "구분 없음"}</td>
                <td className={table.nowrap}>{date(c.applyStartDt)} ~ {c.applyEndDt ? date(c.applyEndDt) : "계속"}</td><td className={table.num}>{c.feeRt}%</td><td className={table.num}>{won(c.fixedFeeAmt)}</td>
                <td>{shareText(c.interestFreeShareJson)}</td><td>{c.contractMemoCn ?? "-"}</td>
                <td className={table.nowrap}>{write && !c.applyEndDt ? <button type="button" className={styles.toolSmall} onClick={() => { setNotice(""); setOpen(c); }}>끝내기</button> : "-"}</td>
              </tr>
            ))}
          </DataTable>
          <p className={form.small}>카드사를 정한 계약이 먼저이고, 없으면 카드사 구분 없는 계약을 씁니다. 이미 올린 파일의 기대 수수료는 바뀌지 않으니, 다시 견주려면 고친 파일을 같은 기간으로 다시 올리세요.</p>
        </>
      )}
      {open === "add" && <AddDialog vendorId={Number(vendor)} onClose={() => setOpen(null)} onDone={done} />}
      {open && open !== "add" && <EndDialog c={open} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}

function AddDialog({ vendorId, onClose, onDone }: { vendorId: number; onClose: () => void; onDone: (t: string) => void }) {
  const [v, setV] = useState({ method: "", card: "", easy: "", start: "", end: "", rate: "", fixed: "0", share: "", memo: "" });
  const put = (k: keyof typeof v) => (x: string) => setV((p) => ({ ...p, [k]: x }));
  const m = useSafeAction(["pgFeeContracts"], (b: ContractInput) => addContract(b), () => onDone("계약을 등록했습니다."));
  const easy = v.method === "EASY_PAY", card = v.method === "CARD" || v.method === "ONE_CLICK", share = parseShare(v.share);
  const rateOk = /^\d{1,3}(\.\d{1,3})?$/.test(v.rate) && Number(v.rate) <= 100, periodOk = v.start !== "" && (v.end === "" || v.start <= v.end);
  const ok = v.method !== "" && (!easy || v.easy !== "") && periodOk && rateOk && isAmount(v.fixed) && Number(v.fixed) <= 1_000_000 && share !== undefined;
  const text = (k: keyof typeof v, name: string, type = "text") => <label className={form.field}><span>{name}</span><input className={form.control} type={type} value={v[k]} onChange={(e) => put(k)(e.target.value)} /></label>;
  return (
    <FormDialog id="fee-contract" title="수수료 계약 등록" okText="등록" wide ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ externalVendorId: vendorId, paymentMethodCd: v.method, cardCompanyCd: card && v.card ? v.card : null, easyPayProviderCd: easy ? v.easy : null, applyStartDt: v.start, applyEndDt: v.end || null, feeRt: Number(v.rate), fixedFeeAmt: Number(v.fixed), interestFreeShare: share ?? null, contractMemoCn: v.memo.trim() || null })}>
      <SelectField label="결제 수단" value={v.method} onChange={(x) => setV((p) => ({ ...p, method: x, card: "", easy: "" }))} empty="고르세요" list={PAYMENT_METHOD} />
      {card && <SelectField label="카드사 (선택)" value={v.card} onChange={put("card")} empty="구분 없음" list={CARD_COMPANY} />}
      {easy && <SelectField label="간편결제 제공사" value={v.easy} onChange={put("easy")} empty="고르세요" list={EASY_PAY_PROVIDER} />}
      {text("start", "시작하는 날", "date")}
      {text("end", "끝나는 날 (선택)", "date")}
      {text("rate", "수수료율 (%)")}
      {v.rate !== "" && !rateOk && <p className={form.small}>0에서 100까지, 소수 셋째 자리까지 적습니다.</p>}
      {text("fixed", "건당 수수료 (원)")}
      {text("share", "무이자 할부에서 우리가 부담하는 율 (선택)")}
      <p className={form.small}>개월:율로 적고 쉼표로 나눕니다. 예: 3:1.5, 6:2</p>
      {share === undefined && <p className={form.alert} role="alert">무이자 분담을 읽을 수 없습니다. 개월은 2~60, 율은 0~100입니다.</p>}
      <MemoField label="메모 (선택)" value={v.memo} onChange={put("memo")} maxLength={334} />
    </FormDialog>
  );
}

function EndDialog({ c, onClose, onDone }: { c: FeeContract; onClose: () => void; onDone: (t: string) => void }) {
  const [end, setEnd] = useState("");
  const m = useSafeAction(["pgFeeContracts"], () => endContract(c.pgFeeContractId, { applyEndDt: end, rowVer: c.rowVer }), () => onDone("계약을 끝냈습니다. 새 율은 새 계약으로 등록하세요."));
  return (
    <FormDialog id="fee-contract-end" title="계약 끝내기" okText="끝내기" ok={end !== "" && end >= c.applyStartDt} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{label(PAYMENT_METHOD, c.paymentMethodCd)}, {date(c.applyStartDt)}부터 {c.feeRt}%</p>
      <label className={form.field}><span>끝나는 날 (이날까지 적용)</span><input className={form.control} type="date" min={c.applyStartDt} value={end} onChange={(e) => setEnd(e.target.value)} /></label>
      <p className={form.notice}>끝낸 계약은 다시 열거나 고칠 수 없습니다.</p>
    </FormDialog>
  );
}
