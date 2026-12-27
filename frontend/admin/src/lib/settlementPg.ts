import { adminCall, adminDownload } from "./api";
import type { Sourced } from "./settlement";

// PG 지급과 수수료 계약, 통장 거래 맞추기 (4차 정산). AdminSettlementPgController · AdminSettlementBankController.
// 금액은 모두 서버가 계산한 값이다. 화면은 다시 더하지 않는다.
type Opt<T> = T | null;

export type PgPayout = {
  pgPayoutId: number; externalVendorId: number; vendorNm?: Opt<string>; pgMidVal: string; payoutDt: string; transactionCnt: number; approvedAmt: number; canceledAmt: number; feeTotalAmt: number;
  /** 앞 지급에서 넘어온 모자란 금액 (0 이하) */ carriedInAmt: number; heldChangeAmt: number; heldBalanceAmt: number; /** 받을 돈 (0 이상) */ expectedPayoutAmt: number; /** 모자란 금액 (0 이하) */ shortfallAmt: number;
  depositedAmt?: Opt<number>; matchedAt?: Opt<string>; pgPayoutStatusCd: string; negativeSettlementMethodCd?: Opt<string>; negativeSettlementBasisJson?: Opt<string>;
};
export type FeeContract = {
  pgFeeContractId: number; externalVendorId: number; paymentMethodCd: string; cardCompanyCd?: Opt<string>; easyPayProviderCd?: Opt<string>; applyStartDt: string; applyEndDt?: Opt<string>; feeRt: number; fixedFeeAmt: number;
  /** {"3": 1.5} 할부 개월마다 우리가 부담하는 율 */ interestFreeShareJson?: Opt<string>; contractMemoCn?: Opt<string>; rowVer: number;
};
export type ContractInput = {
  externalVendorId: number; paymentMethodCd: string; cardCompanyCd: Opt<string>; easyPayProviderCd: Opt<string>; applyStartDt: string; applyEndDt: Opt<string>; feeRt: number; fixedFeeAmt: number; interestFreeShare: Opt<Record<string, number>>; contractMemoCn: Opt<string>;
};
export const PAYOUT_KEYS = ["vendorId", "status", "page", "size"] as const;

const PG = "/api/admin/settlement-pg", BANK = "/api/admin/settlement-bank";
const post = (path: string, body?: unknown): Promise<unknown> => adminCall(path, { method: "POST", ...(body === undefined ? {} : { body: JSON.stringify(body) }) });

export const fetchPayouts = (q: URLSearchParams): Promise<Sourced & { page: number; size: number; totalCnt: number; items: PgPayout[] }> => adminCall(`${PG}/payouts?${q}`);
export const fetchContracts = (vendorId: string): Promise<FeeContract[]> => adminCall(`${PG}/fee-contracts?vendorId=${encodeURIComponent(vendorId)}`);
export const addContract = (b: ContractInput) => post(`${PG}/fee-contracts`, b);
export const endContract = (id: number, b: { applyEndDt: string; rowVer: number }) => post(`${PG}/fee-contracts/${id}/end`, b);
/** 올려 둔 PG 파일을 우리 결제와 다시 맞춘다 */
export const reconcilePgFile = (id: number) => post(`${PG}/files/${id}/reconcile`);
export const downloadPgFile = (id: number) => adminDownload(`${PG}/files/${id}/original`);
export const downloadTemplate = (kind: "PG_SETTLEMENT" | "BANK_STATEMENT") => adminDownload(kind === "PG_SETTLEMENT" ? `${PG}/files/template` : `${BANK}/transactions/template`);

export const reconcileBank = (b: { start: string; end: string }) => post(`${BANK}/reconcile`, b);
export const matchPayout = (bankId: number, pgPayoutId: number) => post(`${BANK}/transactions/${bankId}/pg-payout`, { pgPayoutId });
/** 나간 송금이 되돌아온 것: 나간 거래와 들어온 거래를 짝으로 묶는다 */
export const pairReturned = (withdrawalId: number, depositBankTransactionId: number) => post(`${BANK}/transactions/${withdrawalId}/returned`, { depositBankTransactionId });
export const classifyBank = (bankId: number, targetCd: string) => post(`${BANK}/transactions/${bankId}/classify`, { targetCd });

/** 무이자 분담 글 {"3":1.5,"6":2} → "3개월 1.5%, 6개월 2%" */
export function shareText(json?: Opt<string>): string {
  if (!json) return "-";
  return Object.entries(JSON.parse(json) as Record<string, number>).sort((a, b) => Number(a[0]) - Number(b[0])).map(([m, r]) => `${m}개월 ${r}%`).join(", ");
}
/** "3:1.5, 6:2" → {"3":1.5,"6":2}. 비었으면 null, 모양이 틀리면 undefined */
export function parseShare(text: string): Record<string, number> | null | undefined {
  if (text.trim() === "") return null;
  const out: Record<string, number> = {};
  for (const part of text.split(",")) {
    const m = part.trim().match(/^(\d{1,2})\s*:\s*(\d{1,3}(?:\.\d{1,3})?)$/);
    if (!m || Number(m[1]) < 2 || Number(m[1]) > 60 || Number(m[2]) > 100 || String(Number(m[1])) in out) return undefined;
    out[String(Number(m[1]))] = Number(m[2]);
  }
  return out;
}
