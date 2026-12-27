import { useQuery } from "@tanstack/react-query";
import { fetchReconOptions } from "../../lib/settlementRecon";

/** PG 정산 파일을 받는 업체 [번호, 이름] */
export function usePgVendors(): (readonly [string, string])[] {
  const { data } = useQuery({ queryKey: ["settlementReconOptions"], queryFn: fetchReconOptions, staleTime: 60_000 });
  return (data?.vendors ?? []).filter((v) => v.fileTypeCds.includes("PG_SETTLEMENT")).map((v) => [String(v.externalVendorId), v.vendorNm] as const);
}
