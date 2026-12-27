import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 실행 상세의 "회의 진행 순서". 가짜 응답이라 화면의 판단만 본다. 실제 회의의 기록으로 확인하는 것은 따로다.
const T = (s: number) => `2026-12-27T17:00:${String(s).padStart(2, "0")}.000000`;
type O = Record<string, unknown>;
const model = (from: number, to: number, o: O = {}) => ({ kind: "MODEL", sn: 1, turn: 1, attempt: 1, status: "SUCCEEDED", stopCd: "END", failureCd: null, vendorResult: null, waitMs: 0, startedAt: T(from), endedAt: T(to), durationMs: (to - from) * 1000, inputTokens: 10, outputTokens: 5, usageVerified: true, costUsd: 0, ...o });
const tool = (at: number, o: O = {}) => ({ kind: "TOOL", sn: 2, askedBySn: 1, toolCd: "stock_search", menuCd: "INV_STOCK", status: "SUCCEEDED", rejectionCd: null, failureCd: null, resultCnt: 3, truncated: false, startedAt: T(at), endedAt: T(at), durationMs: 5, ...o });
const node = (o: O) => ({
  runNo: "MEET-0", parentRunNo: null, childSn: 0, agentCd: "OPERATIONS_MEETING", agentVer: "1", modelNm: "fake-1", fake: true, budgetCd: "ADMIN", status: "SUCCEEDED", failureCd: null, stepCd: null, acceptedAt: T(0), startedAt: T(0), endedAt: T(40), cancelRequestedAt: null,
  expiresAt: T(59), expectedUsd: 0, actualUsd: 0, queueMs: 0, durationMs: 1000, calls: [] as unknown[], times: { permitWaitMs: 0, modelMs: 0, toolMs: 0, openCallCnt: 0 }, usage: { modelCallCnt: 0, toolCallCnt: 0, inputTokens: 0, outputTokens: 0, costUsd: 0 }, ...o,
});
const child = (sn: number, agentCd: string, from: number | null, to: number | null, o: O = {}) => node({ runNo: `MEET-${sn}`, parentRunNo: "MEET-0", childSn: sn, agentCd, acceptedAt: T(3), startedAt: from === null ? null : T(from), endedAt: to === null ? null : T(to), durationMs: from !== null && to !== null ? (to - from) * 1000 : null, calls: from === null ? [] : [model(from, from + 1), tool(from + 1)], ...o });
const chief = [model(0, 2), tool(2, { sn: 2, askedBySn: null }), tool(31, { sn: 3, askedBySn: null }), model(32, 38, { sn: 4, turn: 2 })];

async function open(page: Page, run: O, children: unknown[]) {
  await adminSession(page, ["SYS_AI:READ", "SYS_BATCH:READ"], [], 200, true);
  await page.route("**/api/admin/ops/ai/runs/*", (r) => json(r, { readAt: T(45), stale: false, value: { run, children, total: { modelCallCnt: 0, toolCallCnt: 0, inputTokens: 0, outputTokens: 0, costUsd: 0 } } }));
  await page.goto(`${ADMIN}/ops-center/ai/MEET-0`);
  return page.getByRole("region", { name: "회의 진행 순서" });
}
const row = (flow: ReturnType<Page["getByRole"]>, name: string) => flow.locator("ol > li").filter({ has: flow.page().getByRole("heading", { name, exact: true }) });

test("앞 결과를 받은 에이전트가 다음 차례로 보이고, 재시도와 서버의 추가 조회와 종합이 이어진다", async ({ page }) => {
   
  const flow = await open(page, node({ calls: chief }), [child(1, "OPERATIONS_ASSISTANT", 12, 30, { calls: [model(12, 13, { status: "FAILED", failureCd: "TIMEOUT", stopCd: null }), model(14, 15, { sn: 2, attempt: 2 }), tool(16, { sn: 3 })] }), child(2, "SALES_ANALYST", 3, 11)]);
  await expect(flow.locator("ol > li > h3")).toHaveText(["업무 배정", "1차 분석", "2차 분석", "종합"]);
  await expect(row(flow, "업무 배정")).toContainText("2개 에이전트를 골랐습니다. 서버가 대상을 확인하려고 1번 조회했습니다.");
  await expect(row(flow, "1차 분석")).toContainText("매출 분석 에이전트");
  await expect(row(flow, "2차 분석")).toContainText("매출 분석 에이전트의 결과를 받아 시작했습니다.");
  await expect(row(flow, "2차 분석")).toContainText("모델 재시도 1번");
  await expect(row(flow, "종합")).toContainText("서버가 비교에 필요한 자료를 1번 더 조회했습니다. 매출 분석 에이전트, 재고·운영 에이전트의 결과를 넘겨 총괄 에이전트의 종합 답을 받았습니다.");
  await expect(flow).toContainText("총괄 에이전트가 이번 질문에 고르지 않은 에이전트(권한과는 상관없음): 가격 심사 에이전트, 시스템 검증 에이전트, 경영 시뮬레이션 에이전트.");
  await expect(flow).toContainText("고른 이유는 저장하지 않습니다");
  await expect(page.getByText("참여하지 않은 에이전트는"), "모두 부를 수 있었으면 권한 이야기를 하지 않는다").toHaveCount(0);
  expect((await new AxeBuilder({ page }).include("section[aria-labelledby=run-flow]").analyze()).violations).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("함께 시작했으면 앞 결과를 썼다고 하지 않고, 앞이 여럿이면 하나로 단정하지 않으며, 실패한 결과는 받은 것에 넣지 않는다", async ({ page }) => {
  const flow = await open(page, node({ calls: [model(0, 2), model(32, 38, { sn: 2 })] }), [child(1, "SALES_ANALYST", 3, 9), child(2, "PRICE_REVIEW", 3, 11), child(3, "DAILY_CHECK_EXPLAINER", 3, 10, { status: "FAILED", failureCd: "TIMEOUT" }), child(4, "OPERATIONS_ASSISTANT", 12, 30)]);
  await expect(row(flow, "1차 분석")).toContainText("서로 기다리지 않고 3개가 함께 시작했습니다.");
  await expect(row(flow, "2차 분석")).toContainText("먼저 끝난 매출 분석 에이전트, 가격 심사 에이전트 가운데 필요한 결과를 받아 시작했습니다. 어느 결과인지는 기록에 없습니다.");
  await expect(row(flow, "종합")).not.toContainText("시스템 검증 에이전트");
});

test("진행 중에는 기다리는 에이전트가 보이고 종합을 했다고 하지 않는다", async ({ page }) => {
  const flow = await open(page, node({ status: "RUNNING", endedAt: null, durationMs: null, calls: [model(0, 2)] }), [child(1, "SALES_ANALYST", 3, null, { status: "RUNNING" }), child(2, "OPERATIONS_ASSISTANT", null, null, { status: "ACCEPTED" })]);
  await expect(row(flow, "분석")).toContainText("먼저 시작했습니다.");
  await expect(row(flow, "대기")).toContainText("재고·운영 에이전트");
  await expect(row(flow, "종합")).toContainText("에이전트의 분석이 모두 끝나면 시작합니다.");
});

test("앞 결과가 없어 부르지 않은 것, 권한이 없는 것, 회의 취소가 서로 다르다. 회의가 아니면 구역이 없다", async ({ page }) => {
  const failed = child(1, "SALES_ANALYST", 3, 9, { status: "FAILED", failureCd: "TIMEOUT" }), price = child(3, "PRICE_REVIEW", 3, 9), left = child(2, "OPERATIONS_ASSISTANT", null, 10, { status: "CANCELED" }), no = child(4, "DAILY_CHECK_EXPLAINER", null, 3, { status: "FAILED", failureCd: "NOT_PERMITTED" });
  let flow = await open(page, node({ status: "PARTIALLY_SUCCEEDED", calls: [model(0, 2)] }), [failed, left, price, no]);
  await expect(row(flow, "시작하지 않음")).toContainText("필요한 앞 결과가 나오지 않아 부르지 않음");
  await expect(row(flow, "참여하지 않음")).toContainText("권한 없음");
  await expect(page.getByText("참여하지 않은 에이전트는 총괄 에이전트가 골랐지만")).toBeVisible();
  await expect(flow).toContainText("실행 기록이 없는 에이전트(고르지 않았거나 시작하지 못함): 경영 시뮬레이션 에이전트.");
  await expect(row(flow, "종합")).toContainText("종합을 위한 모델 호출 기록이 없습니다.");
  await expect(flow).toContainText("다시 한 모델 호출은 없습니다.");
  await page.unrouteAll({ behavior: "ignoreErrors" });
  flow = await open(page, node({ status: "CANCELED", calls: [model(0, 2)] }), [failed, left]);
  await expect(row(flow, "시작하지 않음")).toContainText("회의가 취소되어 시작하지 않음");
  await page.unrouteAll({ behavior: "ignoreErrors" });
  flow = await open(page, node({ agentCd: "SALES_ANALYST", calls: [model(0, 2)] }), []);
  await expect(page.getByRole("heading", { name: "사용량", exact: true })).toBeVisible();
  await expect(flow).toHaveCount(0);
});

test("종합 호출이 도는 중이거나 실패하거나 끊겼으면 종합 답을 받았다고 하지 않는다", async ({ page }) => {
  const kids = [child(1, "SALES_ANALYST", 3, 9)], failed = { status: "FAILED", stopCd: null, failureCd: "MODEL_ERROR" };
  for (const [run, merge, text] of [
    [{ status: "RUNNING", endedAt: null, durationMs: null }, [{ endedAt: null, durationMs: null, status: "REQUESTED", stopCd: null }], "총괄 에이전트가 종합하고 있습니다."],
    [{ status: "RUNNING", endedAt: null, durationMs: null }, [failed], "총괄 에이전트가 종합하고 있습니다."],
    [{ status: "PARTIALLY_SUCCEEDED" }, [failed], "종합을 요청했지만 실패했습니다."],
    [{ status: "PARTIALLY_SUCCEEDED" }, [{ stopCd: "LENGTH" }], "종합을 요청했지만 답이 길이 상한에서 끊겼습니다."],
    [{ status: "FAILED", failureCd: "SERVER_STOPPED" }, [{ endedAt: null, durationMs: null, status: "REQUESTED", stopCd: null }], "종합을 요청했지만 끝난 기록이 없습니다."],
    [{}, [failed, { attempt: 2, sn: 4 }], "종합 답을 받았습니다."],
    [{ status: "PARTIALLY_SUCCEEDED" }, [{}], "종합이 다 쓰이지 않았을 수 있습니다."],
  ] as [O, O[], string][]) {
    await page.unrouteAll({ behavior: "ignoreErrors" });
    const flow = await open(page, node({ ...run, calls: [model(0, 2), ...merge.map((m, i) => model(32 + i, 33 + i, { sn: 3, turn: 2, ...m }))] }), kids);
    await expect(row(flow, "종합")).toContainText(text);
    if (!text.includes("받았습니다") && !text.includes("다 쓰이지")) await expect(row(flow, "종합")).not.toContainText("답을 받았습니다");
  }
});

test("[시연] 총괄이 앞 결과를 읽은 뒤 더 부른 것은 '추가 확인'으로 갈리고, 처음 배정한 수에 넣지 않는다", async ({ page }) => {
  const calls = [model(0, 2), model(12, 15, { sn: 2 }), model(26, 32, { sn: 3 })];
  const flow = await open(page, node({ calls }), [child(1, "SALES_ANALYST", 3, 9), child(2, "OPERATIONS_ASSISTANT", 3, 11), child(3, "OPERATIONS_ASSISTANT", 16, 25)]);
  await expect(flow.locator("ol > li > h3")).toHaveText(["업무 배정", "1차 분석", "추가 확인", "종합"]);
  await expect(row(flow, "업무 배정")).toContainText("2개 에이전트를 골랐습니다.");
  await expect(row(flow, "추가 확인")).toContainText("총괄 에이전트가 앞의 결과를 읽은 뒤 한 번 더 불렀습니다.");
  await expect(row(flow, "추가 확인")).toContainText("재고·운영 에이전트");
});
