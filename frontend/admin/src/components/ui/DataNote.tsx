import { useQuery } from "@tanstack/react-query";
import { fetchDataNote } from "../../lib/stats";
import page from "./Page.module.css";

/**
 * 그래프에 그린 기간 안에서 자료를 만든 방법이 바뀌면 그 사실 한 줄 (매출·주문의 날짜 그래프 바로 아래).
 * 글과 날짜는 서버 설정이 정한다. 경계가 없거나 읽지 못하면 아무것도 보이지 않는다: 그래프를 읽는 데 꼭 필요한 값은 아니다
 */
export function DataNote({ from, to }: { from?: string | null; to?: string | null }) {
  const { data } = useQuery({ queryKey: ["statDataNote", from, to], queryFn: () => fetchDataNote(from!, to!), enabled: !!from && !!to, staleTime: 600_000, retry: false });
  return data?.note ? <p className={page.muted} role="note">{data.note}</p> : null;
}
