import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { AGENT, useAgents } from "../../lib/ai";
import { isApiError } from "../../lib/api";
import { num, shortDateTime } from "../../lib/format";
import { fetchSecuritySignals, UNCHECKED, verdictText, whyText, type SecuritySignal } from "../../lib/securitySignals";
import { can, useMe } from "../../lib/session";
import { SelectField } from "../ui/DialogParts";
import { KpiGrid } from "../ui/KpiGrid";
import { PanelFailed, StaleNote } from "../ui/Panel";
import { Loading } from "../ui/Loading";
import { SectionCard } from "../ui/SectionCard";
import { AiCard } from "./AiCard";
import form from "../ui/Form.module.css";
import table from "../ui/Table.module.css";

// 보안 판정과 보안 분석 도우미 (보안 분석 계약 6장). 보안 대시보드가 한 줄로 끼운다. 판정은 AI가 꺼져도 나온다.
// 위험도는 정한 기준이 없어 말이나 색으로 나누지 않는다. 처리 단추도 두지 않는다: 담당 화면에서 사람이 한다.
export function SecuritySignals() {
  const { data: me } = useMe();
  const [days, setDays] = useState("7");
  const [say, setSay] = useState<string | null>(null);
  const helper = useAgents().some((a) => a.agentCd === AGENT.SECURITY);
  const allowed = can(me, "SYS_PII_ACCESS_LOG");
  // 읽을 때마다 접속 기록이 한 줄 남으므로 저절로 다시 읽지 않는다
  const q = useQuery({ queryKey: ["securitySignals", days], queryFn: () => fetchSecuritySignals(Number(days)), enabled: allowed, staleTime: 60_000, refetchOnWindowFocus: false, retry: false });
  if (!allowed) return null;
  const r = q.data, t = r?.totals;
  // 질문은 서버가 정한 규칙 이름과 기간으로만 만든다. 사람을 가리키는 값은 이 화면에 오지도 않는다
  const about = helper ? (s: SecuritySignal) => setSay(`${days === "1" ? "오늘" : `최근 ${days}일`}의 "${s.name}" 규칙을 근거와 확인할 일로 정리해 주세요.`) : undefined;
  const main = r?.lines.filter((s) => s.verdict !== "NONE") ?? [], within = r?.lines.filter((s) => s.verdict === "NONE") ?? [];
  return (
    <>
      <SectionCard title="보안 판정" tools={<SelectField label="기간" value={days} onChange={setDays} list={[["1", "오늘"], ["7", "최근 7일"], ["30", "최근 30일"]]} />}>
        {!r && (q.isError ? (isApiError(q.error) && q.error.status === 404 ? <p className={form.notice} role="note">이 서버는 보안 판정을 제공하지 않습니다. 0건을 뜻하지 않습니다.</p> : <PanelFailed retry={q.refetch} />) : <Loading />)}
        <StaleNote q={q} />
        {r && t && (
          <>
            <p className={form.small}>{r.from} ~ {r.to} · {shortDateTime(r.asOf)}에 조회. 판정은 승인된 기준으로 서버가 합니다. 걸리지 않음이 안전하다는 뜻은 아닙니다.</p>
            <KpiGrid label="보안 판정 요약" items={[
              { key: "over", label: "기준에 걸림", value: t.over, unit: "개 규칙" },
              { key: "within", label: "걸리지 않음", value: t.within, unit: "개 규칙" },
              { key: "count", label: "승인된 기준 없음", value: t.countOnly, unit: "개 규칙", sub: "건수만 보이고 판정하지 않음" },
              { key: "unchecked", label: "확인하지 못함", value: t.unchecked, unit: "개 영역", sub: "0건을 뜻하지 않음" },
            ]} />
            <Signals label="확인할 판정" list={main} about={about} empty={t.unchecked > 0 ? "읽은 영역에서 기준에 걸린 규칙이 없습니다. 확인하지 못한 영역은 아래에 있습니다." : "기준에 걸린 규칙이 없습니다. 안전하다는 뜻은 아닙니다."} />
            {r.unchecked.length > 0 && <><h3>확인하지 못한 영역</h3><ul>{r.unchecked.map((u) => <li key={u.area}><b>{u.areaNm}</b>: {whyText(u.why)}</li>)}</ul></>}
            {within.length > 0 && <details><summary>걸리지 않은 규칙 {within.length}개</summary><Signals label="걸리지 않은 규칙" list={within} about={about} /></details>}
            {r.notRecorded.length > 0 && (
              <>
                <h3>기록 없음</h3>
                <p className={form.small}>아래는 지금 기록을 남기지 않아 세지 못합니다. 일어나지 않았다는 뜻이 아닙니다.</p>
                <ul>{r.notRecorded.map((x) => <li key={x.code}><b>{x.name}</b>{x.basis && `: ${x.basis}`}</li>)}</ul>
              </>
            )}
          </>
        )}
      </SectionCard>
      <AiCard agentCd={AGENT.SECURITY} title="보안 분석" say={say} onSaid={() => setSay(null)} context={{ screenCd: "SECURITY_DASHBOARD" }} examples={["먼저 확인할 보안 기록을 정리해 주세요.", "지난 7일의 로그인 실패를 정리해 주세요.", "보안 점검 보고서를 만들어 주세요."]} />
    </>
  );
}

function Signals({ label, list, empty, about }: { label: string; list: SecuritySignal[]; empty?: string; /** 보안 분석을 쓸 수 있을 때만 */ about?: (s: SecuritySignal) => void }) {
  if (list.length === 0) return empty ? <p>{empty}</p> : null;
  return (
    <div className={table.wrap}>
      <table className={table.table} aria-label={label}>
        <thead><tr><th scope="col">판정</th><th scope="col">규칙</th><th scope="col" className={table.num}>건수</th><th scope="col">센 기준</th><th scope="col">마지막</th><th scope="col">확인할 일</th></tr></thead>
        <tbody>
          {list.map((s) => (
            <tr key={s.code}>
              <td><span className={table.badge}>{verdictText(s.verdict)}</span></td>
              <td>{s.name}<br /><small>{s.areaNm}</small></td>
              <td className={`${table.num} ${table.nowrap}`}>{s.count == null ? (s.verdict === "NOT_RECORDED" ? verdictText(s.verdict) : UNCHECKED) : `${num(s.count)}${s.unit ?? "건"}`}</td>
              <td>{s.basis ?? "-"}</td>
              <td className={table.nowrap}>{s.lastAt ? shortDateTime(s.lastAt) : "-"}</td>
              <td>{s.action ?? "-"}{s.path && /^\/(?![/\\])/.test(s.path) && <> <Link to={s.path} aria-label={`${s.name}: ${s.screen ?? "화면"} 열기`}>{s.screen ?? "화면 열기"}</Link></>}{about && <> <button type="button" className={form.textLink} aria-label={`${s.name} AI에게 물어보기`} onClick={() => about(s)}>AI에게 물어보기</button></>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
