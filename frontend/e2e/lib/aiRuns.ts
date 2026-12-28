import { randomBytes } from "node:crypto";
import { sql } from "./l2db";

/**
 * AI를 켜지 않은 시험 DB에 끝난 실행 기록을 둔다: 성공 3, 부분 성공 2, 실패 1, 취소 1 (어제 접수, 테스트 모델, 비용 0).
 * **AI를 부른 기록이 아니다.** 화면이 숫자를 맞게 그리는지만 보는 자료라, 이것으로 통과한 시험을 AI가 된다는 근거로 쓰지 않는다. 실행 번호는 e2e-로 시작하고 만든 이와 배포 버전은 e2e다.
 * 켜지 않으면 실행이 하나도 없어 화면의 숫자와 표를 볼 수 없다. AI를 부르지 않고 질문과 답도 넣지 않는다. l2db가 시험 컨테이너가 아니면 막는다.
 * 오늘이 아니라 어제로 두는 것은 오늘의 실행 수를 견주는 다른 시험과 겹치지 않게 하려는 것이다.
 * @returns 넣은 것만 지우는 함수
 */
export function seedAiRuns(): () => void {
  // l2db는 이름이 없으면 shop-e2e로 본다. 넣는 일은 어느 DB인지 적혀 있을 때만 한다
  if (!/^shop-(e2e|l2)$/.test(process.env.E2E_DB_CONTAINER ?? "")) throw new Error("시험 DB의 컨테이너 이름(E2E_DB_CONTAINER)을 확인하지 못해 시험 기록을 넣지 않음");
  const mark = `e2e-${randomBytes(12).toString("hex")}`, ver = 100_000 + Math.floor(Math.random() * 900_000);
  const ended: [string, string | null][] = [["SUCCEEDED", null], ["SUCCEEDED", null], ["SUCCEEDED", null], ["PARTIALLY_SUCCEEDED", null], ["PARTIALLY_SUCCEEDED", null], ["FAILED", "TIMEOUT"], ["CANCELED", null]];
  const at = "CURRENT_DATE - INTERVAL 12 HOUR", version = `(SELECT AI_AGENT_VERSION_ID FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD = 'OPERATIONS_ASSISTANT' AND AGENT_VER = ${ver})`;
  const clean = () => { sql(`DELETE FROM SYS_AI_RUN WHERE RUN_NO LIKE '${mark}-%'; DELETE FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD = 'OPERATIONS_ASSISTANT' AND AGENT_VER = ${ver} AND APPLICATION_VER = 'e2e'`); };
  try {
    sql(`INSERT INTO SYS_AI_AGENT_VERSION (AI_AGENT_CD, AGENT_VER, CHANGE_REASON_CN, INSTRUCTION_CN, MODEL_VENDOR_CD, MODEL_NM, TOOL_LIST_JSON, RESULT_SCHEMA_JSON, CONTENT_HASH, APPLICATION_VER,
           INPUT_TOKEN_UNIT_PRICE_AMT, OUTPUT_TOKEN_UNIT_PRICE_AMT, CACHE_READ_TOKEN_UNIT_PRICE_AMT, CACHE_WRITE_TOKEN_UNIT_PRICE_AMT, UNIT_PRICE_VERIFIED_DT, MODEL_CALL_LIMIT_CNT, TOOL_CALL_LIMIT_CNT,
           RUN_INPUT_TOKEN_LIMIT_CNT, RUN_OUTPUT_TOKEN_LIMIT_CNT, REQUEST_INPUT_TOKEN_LIMIT_CNT, REQUEST_OUTPUT_TOKEN_LIMIT_CNT, MODEL_CALL_TIMEOUT_SECOND_CNT, RUN_TIMEOUT_SECOND_CNT, RUN_COST_LIMIT_AMT, CREATED_BY_TYPE_CD, CREATED_BY)
         VALUES ('OPERATIONS_ASSISTANT', ${ver}, '화면 시험의 실행 기록용', '화면 시험용. 부르지 않음', 'FAKE', 'fake', '[]', '{}', UNHEX(SHA2('${mark}', 256)), 'e2e', 0, 0, 0, 0, CURRENT_DATE, 1, 0, 1000, 1000, 1000, 1000, 60, 120, 0.01, 'SYSTEM', 'e2e');
         INSERT INTO SYS_AI_RUN (RUN_NO, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, FAILURE_REASON_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT, AI_BUDGET_TYPE_CD,
           PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY)
         VALUES ${ended.map(([status, why], i) => `('${mark}-${i}', ${version}, 'ADMIN', (SELECT MIN(ADMIN_USER_ID) FROM SYS_ADMIN_USER), '${mark}-${i}', '${status}', ${why ? `'${why}'` : "NULL"}, ${at}, ${at}, ${at} + INTERVAL 5 SECOND, ${at} + INTERVAL 2 MINUTE, 'ADMIN', 'AI_CONTENT', CURRENT_DATE, CURRENT_DATE + INTERVAL 1 YEAR, 'SYSTEM', 'e2e')`).join(", ")}`);
  } catch (e) { clean(); throw e; }
  return clean;
}
