import type { CSSProperties } from "react";
import { MEETING_AGENTS } from "../../../config/aiCenter";
import { faceOf } from "../../../config/meetingText";
import type { ServiceState } from "../../../lib/aiAdmin";
import { ServiceIcon } from "../../../components/ai/ServiceIcon";
import styles from "./Center.module.css";

/** 회의에 참여하는 에이전트와 역할 (읽기 전용). 이름, 색, 맡은 자료는 운영 회의실의 것을 그대로 쓴다 */
export function Participants({ services }: { /** 읽지 못했으면 상태를 적지 않는다 */ services?: ServiceState[] }) {
  return (
    <ul className={styles.people}>
      {MEETING_AGENTS.map((cd) => {
        const f = faceOf(cd, cd), chief = cd === "OPERATIONS_MEETING";
        return (
          <li key={cd} style={{ "--c": f.color, "--ink": f.ink } as CSSProperties}>
            <ServiceIcon name={f.icon} />
            <h3>{f.name}</h3>
            <p>{chief ? "질문을 나눠 업무를 배정하고 결과를 종합합니다." : `${f.target} 자료를 조회하고 분석합니다.`}</p>
            {services?.find((s) => s.agentCd === cd)?.worksInMeeting === false && <p><b>지금은 회의에서 사용할 수 없음</b></p>}
          </li>
        );
      })}
    </ul>
  );
}
