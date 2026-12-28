import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { fetchDashboard, type Dashboard } from "../../lib/dashboards";
import { errorText } from "../../lib/errors";
import { LoadingPlaceholder } from "../../components/ui/LoadingPlaceholder";
import page from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import button from "../../components/ui/Button.module.css";
import d from "./Dashboards.module.css";

const pendingTitles: Record<string, [string, string]> = {
  members: ["등급 분포·오늘 가입", "회원 현황"],
  orders: ["최근 14일 결제·환불", "주문 단계 흐름"],
  products: ["상품 분류별 판매 트리맵", "상품 현황"],
  inventory: ["최근 14일 출고·배송 완료", "창고별 재고"],
  notifications: ["최근 14일 발송", "오늘 채널별 발송 상태"],
  security: ["최근 14일 로그인 실패·개인정보 조회", "오늘 보안"],
  analytics: ["매출 요약", "일별 결제 완료 주문"],
  stats: ["순매출 추이", "매출 요약"],
};

// 대시보드 공통 틀 : 제목 · 기준 시각 · [새로 고침], 오류·불러오는 중, 구역은 children이 그린다.
 
export function DashboardFrame({ name, title, days, tools, children }: {
  name: string; title: string; days?: number; tools?: ReactNode; children: (d: Dashboard) => ReactNode;
}) {
  const q = useQuery({
    queryKey: ["dashboard", name, days ?? null],
    queryFn: () => fetchDashboard(name, days),
    staleTime: 60_000,
    refetchOnWindowFocus: false,
    refetchInterval: 45_000,
  });
  return (
    <>
      <div className={d.head}>
        <h1 className={page.title}>{title}</h1>
        {q.data && <span className={d.updated}>기준 {q.data.baseAt.replace("T", " ").slice(0, 16)}</span>}
        <div className={d.headTools}>
          {tools}
          <button type="button" className={`${button.btn} ${button.line} ${button.small}`} onClick={() => q.refetch()} disabled={q.isFetching}>
            {q.isFetching ? "불러오는 중…" : "새로 고침"}
          </button>
        </div>
      </div>
      {q.error && (
        <p className={form.alert} role="alert">
          {errorText(q.error)}{" "}
          <button type="button" className={form.textLink} onClick={() => q.refetch()}>다시 시도</button>
        </p>
      )}
      <div className={`${d.body} ${d.bi} ${d.reserved}`} aria-busy={q.isFetching}>
        {q.data ? children(q.data) : q.isLoading ? (pendingTitles[name] ?? ["요약", "추이"]).map((heading, i) => (
          <Section key={heading} id={`${name}-pending-${i}`} title={heading}>
            <LoadingPlaceholder chart={i === 0} />
          </Section>
        )) : null}
      </div>
    </>
  );
}

/** 구역 카드: h2 제목 + small 기준 + 오른쪽 링크 */
export function Section({ id, title, note, link, children }: { id: string; title: string; note?: string; link?: ReactNode; children: ReactNode }) {
  return (
    <section className={page.card} aria-labelledby={id}>
      <div className={d.secHead}>
        <h2 id={id}>{title}</h2>
        {note && <small>{note}</small>}
        {link && <span className={d.secLink}>{link}</span>}
      </div>
      {children}
    </section>
  );
}
