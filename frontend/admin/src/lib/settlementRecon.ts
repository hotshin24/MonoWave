import { adminCall } from "./api";
import type { Sourced } from "./settlement";

// 정산 대사 공통 조회와 PG·은행 파일 적재는 AdminSettlementReconController에 연결한다.
// 다시 맞추기, 직접 맞추기, PG 지급과 계약은 lib/settlementPg.ts.

type Opt<T> = T | null;
type Paged<T> = Sourced & { page: number; size: number; totalCnt: number; items: T[] };

export type SettlementFile = {
  externalFileId: number; externalFileTypeCd: string; vendorNm?: Opt<string>; periodStartDt: string; periodEndDt: string; fileSn: number; externalFileStatusCd: string; fileNm: string; lineCnt?: Opt<number>; totalAmt?: Opt<number>;
  supplyAmt?: Opt<number>; vatAmt?: Opt<number>; taxInvoiceApprovalNo?: Opt<string>; taxInvoiceIssuedDt?: Opt<string>; /** 자동 수집이면 비어 있다 */ uploadedByAdminNm?: Opt<string>; receivedAt: string; loadErrorCn?: Opt<string>;
};
export type SettlementRun = {
  settlementRunId: number; reconciliationKindCd: string; vendorNm?: Opt<string>; periodStartDt: string; periodEndDt: string; runSn: number; settlementRunStatusCd: string; ourCnt?: Opt<number>; ourAmt?: Opt<number>; counterpartCnt?: Opt<number>; counterpartAmt?: Opt<number>;
  differenceCnt: number; differenceAmt: number; startedAt: string; finishedAt?: Opt<string>; /** 배치면 비어 있다 */ executedByAdminNm?: Opt<string>; superseded: boolean;
};
export type BankTransaction = {
  bankTransactionId: number; transactedAt: string; companyAccountCd: string; companyAccountNm: string; bankDirectionCd: string; transactionAmt: number; bankSummaryCn?: Opt<string>; /** 늘 가린 값 */ counterpartAccountMaskedVal?: Opt<string>; transferReferenceNo?: Opt<string>;
  matchStatusCd: string; bankMatchTargetCd?: Opt<string>; matchedText?: Opt<string>; supplierPaymentNo?: Opt<string>; matchedAt?: Opt<string>; /** 우리 기록이 없는 출금 */ unidentified: boolean; actions: Record<string, string | null>;
};
export type ReconOptions = { /** 현재 서버가 적재할 수 있는 종류만 노출한다 */ uploadFileTypeCds: string[]; /** 파일 종류마다의 업체 */ vendors: { externalVendorId: number; vendorNm: string; fileTypeCds: string[] }[] };

export const FILE_KEYS = ["type", "status", "page", "size"] as const;
export const RUN_KEYS = ["kind", "status", "from", "to", "page", "size"] as const;
export const BANK_KEYS = ["direction", "match", "from", "to", "unidentified", "page", "size"] as const;

const A = "/api/admin";

export const fetchReconOptions = (): Promise<ReconOptions> => adminCall(`${A}/settlement-files/options`);
export const fetchFiles = (q: URLSearchParams): Promise<Paged<SettlementFile>> => adminCall(`${A}/settlement-files?${q}`);
export type FileInfo = { externalFileTypeCd: string; externalVendorId: Opt<number>; periodStartDt: string; periodEndDt: string; supplyAmt: Opt<number>; vatAmt: Opt<number>; taxInvoiceApprovalNo: Opt<string>; taxInvoiceIssuedDt: Opt<string> };
/** 틀린 줄이 하나라도 있으면 400과 errors를 받고 아무것도 저장하지 않는다 */
export function uploadFile(info: FileInfo, file: File): Promise<{ lineCnt: number }> {
  const body = new FormData();
  body.append("info", new Blob([JSON.stringify(info)], { type: "application/json" }));
  body.append("file", file);
  return adminCall(`${A}/settlement-files`, { method: "POST", body });
}
export const fetchRuns = (q: URLSearchParams): Promise<Paged<SettlementRun>> => adminCall(`${A}/settlement-runs?${q}`);
export const fetchBank = (q: URLSearchParams): Promise<Paged<BankTransaction>> => adminCall(`${A}/bank-transactions?${q}`);
