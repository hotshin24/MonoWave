import { readFileSync } from "node:fs";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json } from "./lib";

 
// meeting-again.json은 12-27 21:58의 실제 회의(실행 4b31793d)의 답 그대로다. 매출 분석이 두 번: 12.8초(2.4초에 시작)와 17.6초(20.3초에 시작)
type Kid = { agentCd: string; status: string; startedMs: number | null; elapsedMs: number | null } & Record<string, unknown>;
type Run = { status: string; startedAt: string; finishedAt: string | null; elapsedMs: number | null; answer: unknown; children: Kid[] } & Record<string, unknown>;
const REAL = JSON.parse(readFileSync(new URL("./meeting-again.json", import.meta.url), "utf8")) as Run;
const DIR = process.env.SHOTS;

/** 관제의 기록: 답에 든 시각을 그대로 옮긴 것 */
function tree(run: Run) {
  const zero = Date.parse(`${run.startedAt}Z`), at = (n: number) => new Date(zero + n).toISOString().slice(0, 23);
  const node = (runNo: string, agentCd: string, childSn: number, from: number, to: number) => ({ runNo, parentRunNo: childSn ? run.runNo : null, childSn, agentCd, agentVer: "1", modelNm: "fake", fake: true, budgetCd: "SERVICE", status: "SUCCEEDED", failureCd: null, stepCd: null,
    acceptedAt: at(0), startedAt: at(from), endedAt: at(to), queueMs: 0, durationMs: to - from, times: { permitWaitMs: 0, modelMs: 0, toolMs: 0, openCallCnt: 0 }, usage: { modelCallCnt: 1, toolCallCnt: 0, inputTokens: 1, outputTokens: 1, costUsd: 0 },
    calls: [{ kind: "MODEL", sn: 1, turn: 1, attempt: 1, toolCd: null, askedBySn: null, menuCd: null, rejectionCd: null, resultCnt: null, truncated: false, stopCd: "END_TURN", vendorResult: null, status: "SUCCEEDED", failureCd: null, waitMs: 0, startedAt: at(from), endedAt: at(to), durationMs: to - from, inputTokens: 1, outputTokens: 1, usageVerified: true, costUsd: 0 }] });
  return { readAt: at(run.elapsedMs!), stale: false, value: { run: node(run.runNo as string, "OPERATIONS_MEETING", 0, 0, run.elapsedMs!), total: { modelCallCnt: 4, toolCallCnt: 2, inputTokens: 1, outputTokens: 1, costUsd: 0 }, children: run.children.map((c, i) => node(`k${i}`, c.agentCd, i + 1, c.startedMs!, c.startedMs! + c.elapsedMs!)) } };
}
async function open(page: Page, run: Run, ops = false) {
  await adminSession(page, ["SYS_AI:READ"], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["아침 회의"] }], 200, ops);
  if (ops) await page.route("**/api/admin/ops/ai/runs/*", (r) => json(r, tree(run)));
  await fakeAi(page, "admin", [run]);
  await page.route(/\/api\/admin\/ai\/runs\/[^/]+$/, (r) => json(r, { ...run, runNo: r.request().url().split("/").pop() }));
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("textbox").fill("11월 매출과 상품 순위를 정리해 줘");
  await page.getByRole("button", { name: "회의 시작" }).click();
}
const cards = (page: Page) => page.locator('li[data-call^="SALES_ANALYST"]');
/** 막대의 [시작, 끝] 자리. 시간축의 비율 */
const bar = (page: Page, i: number) => cards(page).nth(i).locator("div[aria-hidden] > i").evaluateAll((l) => l.map((e) => { const b = e.getBoundingClientRect(), t = e.parentElement!.getBoundingClientRect(); return [(b.left - t.left) / t.width, (b.right - t.left) / t.width]; }));

for (const [who, ops] of [["관제를 볼 수 있는 사람", true], ["관제를 볼 수 없는 사람", false]] as const) test(`[시연] 같은 에이전트를 두 번 부른 실제 회의 (${who}): 카드와 막대와 시간이 부름마다 하나씩이고, 맡긴 업무는 2건이다`, async ({ page }) => {
  await open(page, REAL, ops);
  await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
  await expect(cards(page)).toHaveCount(2);
  await expect(cards(page).nth(0)).toContainText("12.8초");
  await expect(cards(page).nth(0)).not.toContainText("추가 확인");
  await expect(cards(page).nth(1)).toContainText("추가 확인");
  await expect(cards(page).nth(1)).toContainText("17.6초");
  const a = await bar(page, 0), b = await bar(page, 1);
  expect([a.length, b.length], "막대는 줄마다 하나").toEqual([1, 1]);
  expect(b[0][0], "두 번째 막대는 첫 막대가 끝난 뒤에 시작한다").toBeGreaterThan(a[0][1]);
  expect((b[0][1] - b[0][0]) / (a[0][1] - a[0][0]), "길이의 비율은 17.6 대 12.8").toBeCloseTo(17.627 / 12.792, 1);
  await expect(page.getByText(/^맡긴 업무\s*2\s*건$/)).toBeVisible();
  await expect(page.getByText("AI 에이전트 1개가 조사했습니다"), "에이전트의 수는 그대로 하나").toBeVisible();
  // 근거와 답도 섞이지 않는다
  await cards(page).nth(0).getByRole("button").click();
  await cards(page).nth(1).getByRole("button").click();
  await expect(cards(page).nth(0)).toContainText("64,257,617,080원");
  await expect(cards(page).nth(0)).toContainText("매출 통계");
  await expect(cards(page).nth(0)).not.toContainText("상품 통계");
  await expect(cards(page).nth(1)).toContainText("MW26SSJK118");
  await expect(cards(page).nth(1)).toContainText("상품 통계");
  await expect(cards(page).nth(1)).not.toContainText("매출 통계");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  if (DIR) await page.screenshot({ path: `${DIR}/두번부름_${ops ? "관제" : "답"}_${page.viewportSize()!.width}.png`, fullPage: true });
});

test("[시연] 두 번째 부름이 도는 동안에도 첫 카드의 답과 시간이 그대로이고, 두 번째 카드가 따로 돈다", async ({ page }) => {
  const [first, second] = REAL.children;
  await open(page, { ...REAL, status: "RUNNING", answer: null, finishedAt: null, elapsedMs: null, missingParts: [], children: [first, { ...second, status: "RUNNING", text: null, tables: [], sources: [], facts: [], reading: null, elapsedMs: null, inputTokens: null, outputTokens: null, costUsd: null }] });
  await expect(cards(page)).toHaveCount(2);
  await expect(cards(page).nth(0)).toContainText("12.8초");
  await expect(cards(page).nth(1)).toContainText("추가 확인");
  await expect(cards(page).nth(1).getByRole("button"), "도는 동안에는 근거가 없다").toHaveCount(0);
  await expect(page.getByText(/^맡긴 업무\s*2\s*건$/)).toBeVisible();
});

for (const [what, l, good, bad] of [["두 번째가 실패", [0, 1], 0, 1], ["첫 번째가 실패", [1, 0], 1, 0]] as const) test(`[시연] ${what}해도 두 카드가 부른 차례대로 따로 남고, 답이 있는 쪽은 실패로 보이지 않는다`, async ({ page }) => {
  const fail = { status: "FAILED", text: null, tables: [], sources: [], facts: [], reading: null, failure: "답을 만들지 못했습니다." };
  await open(page, { ...REAL, children: REAL.children.map((c, i) => (i === l[1] ? { ...c, ...fail } : c)) });
  await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
  await expect(cards(page)).toHaveCount(2);
  await expect(cards(page).nth(1)).toContainText("추가 확인");
  await expect(cards(page).nth(bad)).toContainText("답을 만들지 못했습니다");
  await expect(cards(page).nth(good)).not.toContainText("답을 만들지 못했습니다");
  await expect(cards(page).nth(good).getByRole("button")).toBeVisible();
});
