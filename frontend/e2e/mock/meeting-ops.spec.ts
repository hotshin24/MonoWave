import { expect, test, type Locator, type Page } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json, ok } from "./lib";

// 회의실 안의 관제 막대 : 회차마다 따로 읽히고, 길이는 기록 그대로이고, 색을 빼도 모양으로 갈린다. 숫자와 답은 모두 지어낸 것이다
const DIR = process.env.SHOTS;
const NAMES: Record<string, string> = { PRICE_REVIEW: "가격 결재 도우미", SALES_ANALYST: "매출 분석", OPERATIONS_ASSISTANT: "운영 도우미", DAILY_CHECK_EXPLAINER: "매일 검증 해설" };
const used = { modelCallCnt: 2, toolCallCnt: 1, inputTokens: 900, outputTokens: 80, costUsd: 0.002 };
/** 밀리초까지 적은 기록. 1차는 10시, 2차는 10시 7분에 시작 */
function tree(runNo: string, minute: number, total: number, kids: [string, number, number][]) {
  const at = (ms: number) => new Date(Date.UTC(2026, 11, 25, 10, minute, 0, ms)).toISOString().slice(0, 23);
  const call = (sn: number, kind: string, from: number, to: number, waitMs = 0) => ({ kind, sn, turn: sn === 1 ? 1 : 2, attempt: 1, toolCd: "stock_search", askedBySn: 1, menuCd: null, rejectionCd: null, resultCnt: 3, truncated: false, stopCd: "END_TURN", vendorResult: null,
    status: "SUCCEEDED", failureCd: null, waitMs, startedAt: at(from), endedAt: at(to), durationMs: to - from, inputTokens: 100, outputTokens: 10, usageVerified: true, costUsd: 0.001 });
  const node = (no: string, agentCd: string, childSn: number, from: number, to: number, calls: object[]) => ({ runNo: no, parentRunNo: childSn ? runNo : null, childSn, agentCd, agentVer: "1", modelNm: "fake", fake: true, budgetCd: "SERVICE", status: "SUCCEEDED",
    failureCd: null, stepCd: null, acceptedAt: at(0), startedAt: at(from), endedAt: at(to), queueMs: 0, durationMs: to - from, calls, times: { permitWaitMs: 0, modelMs: 0, toolMs: 0, openCallCnt: 0 }, usage: used });
  return { readAt: at(total), stale: false, value: { run: node(runNo, "OPERATIONS_MEETING", 0, 0, total, [call(1, "MODEL", 0, 1500)]), total: used,
    children: kids.map(([cd, from, to], i) => node(`${runNo}-${i}`, cd, i + 1, from, to, [call(1, "MODEL", from, from + 1200, i === 1 ? 500 : 0), call(2, "TOOL", from + 1200, from + 1240), call(3, "MODEL", from + 1240, to)])) } };
}
const TREES: Record<string, object> = {
  R1: tree("R1", 0, 10_000, [["PRICE_REVIEW", 1600, 6000], ["SALES_ANALYST", 1600, 7000], ["OPERATIONS_ASSISTANT", 1600, 8000], ["DAILY_CHECK_EXPLAINER", 1600, 5000]]),
  R2: tree("R2", 7, 5_000, [["PRICE_REVIEW", 1600, 4000], ["OPERATIONS_ASSISTANT", 1600, 4800]]),
};
const answer = (cds: string[]) => ok({ text: "답을 모았습니다.", tables: [], drafts: [], products: [], fake: true, checkPoints: [], links: [], sources: [], meeting: { conflicts: [], notCompared: [], basis: [], order: [] } },
  { missingParts: [], children: cds.map((agentCd) => ({ agentCd, name: NAMES[agentCd], status: "SUCCEEDED", question: "", failure: null, elapsedMs: 1000, inputTokens: null, outputTokens: null, costUsd: null, text: "조회했습니다.", tables: [], checkPoints: [], sources: [] })) });
const send = async (page: Page, text: string) => { await page.getByRole("textbox").fill(text); await page.getByRole("button", { name: /^(회의 시작|보내기)$/ }).click(); };
/** 막대마다 [기록의 밀리초, 그 줄에서 차지한 비율, 높이, 배경 무늬] */
const bars = (l: Locator) => l.locator("[data-ms]").evaluateAll((all) => all.map((e) => { const b = e.getBoundingClientRect(), t = e.parentElement!.getBoundingClientRect(); return [Number((e as HTMLElement).dataset.ms), b.width / t.width, b.height, getComputedStyle(e).backgroundImage] as const; }));

test("두 회차의 막대가 회차마다 자기 시간축으로 따로 나오고, 길이는 기록의 비율 그대로다", async ({ page }) => {
  await adminSession(page, ["SYS_AI:READ"], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["아침 회의"] }], 200, true);
  await page.route("**/api/admin/ops/ai/runs/*", (r) => json(r, TREES[r.request().url().split("/").pop()!]));
  let second = false;
  await fakeAi(page, "admin", [answer(Object.keys(NAMES))]);
  await page.route("**/api/admin/ai/runs/R2", (r) => { second = true; return json(r, { runNo: "R2", conversationNo: "C1", ...answer(["PRICE_REVIEW", "OPERATIONS_ASSISTANT"]) }); });
  await page.goto(`${ADMIN}/ai/meeting`);
  await send(page, "할인 요청을 확인해 주세요.");
  await expect(page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" })).toBeVisible();
  await send(page, "재고를 다시 확인해 주세요.");
  await expect.poll(() => second).toBe(true);
  await page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" }).click();
  await page.locator("summary", { hasText: "할인 요청을 확인해" }).click();   // 앞 회의는 접혀 있다
  await page.locator("summary", { hasText: "1차 실행 내역" }).click();
  const one = page.getByRole("region", { name: "1차 실행 내역" }), two = page.getByRole("region", { name: /AI 관제 · 이 실행의 내역/ });
  await expect(one).toContainText("동시에 조사한 구간 · 최대 4개");
  await expect(two).toContainText("동시에 조사한 구간 · 최대 2개");
  await expect(one).toContainText("전체 10.0초");
  await expect(two).toContainText("전체 5.0초");
  await expect(one).toContainText("시스템 검증 에이전트");
  await expect(two, "2차에 부르지 않은 에이전트는 2차의 막대에 없다").not.toContainText("시스템 검증 에이전트");
  await expect(one.getByRole("link", { name: "관제센터에서 열기" })).toHaveAttribute("href", "/ops-center/ai/R1");
  for (const [l, total, n] of [[one, 10_000, 13], [two, 5_000, 7]] as const) {
    const all = await bars(l);
    expect(all).toHaveLength(n);
    // 1px까지는 어긋날 수 있다(보이지 않는 막대의 최소 너비). 40ms인 조회를 늘려 그리지 않는다
    for (const [ms, w] of all) expect(Math.abs(w - ms / total), `${ms}ms`).toBeLessThan(0.012);
    const tool = all.filter(([ms]) => ms === 40), model = all.filter(([ms]) => ms !== 40);
    expect(Math.max(...tool.map((x) => x[2])), "DB 조회는 모델보다 낮은 막대").toBeLessThan(Math.min(...model.map((x) => x[2])));
    expect(new Set(model.map((x) => x[3])), "모델은 무늬 없이 꽉 참").toEqual(new Set(["none"]));
    expect(tool.every((x) => x[3].includes("repeating-linear-gradient")), "DB 조회는 세로줄 무늬").toBe(true);
  }
  await expect(one).toContainText("모델 호출 차례 대기");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  if (DIR) {
    const w = page.viewportSize()!.width;
    await one.screenshot({ path: `${DIR}/관제1_1차_${w}.png` });
    await two.screenshot({ path: `${DIR}/관제1_2차_${w}.png` });
    await page.addStyleTag({ content: "html{filter:grayscale(1)}" });
    await one.screenshot({ path: `${DIR}/관제1_1차_색뺌_${w}.png` });
  }
});

test("실패한 조회와 거절된 조회는 모양과 글이 성공과 다르다 (HX-36)", async ({ page }) => {
  await adminSession(page, ["SYS_AI:READ"], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["아침 회의"] }], 200, true);
  const t = structuredClone(TREES.R1) as { value: { children: { status: string; calls: Record<string, unknown>[] }[] } };
  t.value.children[0].calls[1].status = "FAILED";
  Object.assign(t.value.children[1].calls[1], { status: "REJECTED", rejectionCd: "PERMISSION" });
  Object.assign(t.value.children[2].calls[2], { status: "FAILED", failureCd: "TIMEOUT" });
  await page.route("**/api/admin/ops/ai/runs/*", (r) => json(r, t));
  await fakeAi(page, "admin", [answer(Object.keys(NAMES))]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await send(page, "할인 요청을 확인해 주세요.");
  await page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" }).click();
  const ops = page.getByRole("region", { name: /AI 관제 · 이 실행의 내역/ });
  await expect(ops.getByText(/^✕실패 40ms$/)).toBeVisible();
  await expect(ops.getByText(/^✕거절 \(권한 없음\) 40ms$/)).toBeVisible();
  await expect(ops.getByText("✕", { exact: true })).toHaveCount(4);   // 막대 셋과 범례
  const tools = (await bars(ops)).filter(([ms]) => ms === 40);
  expect(tools.filter((x) => x[3] === "none"), "하지 못한 조회는 세로줄이 없는 빈 막대").toHaveLength(2);
  expect(tools.filter((x) => x[3] !== "none")).toHaveLength(2);
  if (DIR) await ops.screenshot({ path: `${DIR}/관제1_실패_${page.viewportSize()!.width}.png` });
});

test("관제 권한이 없으면 앞 회차에도 실행 내역이 없다", async ({ page }) => {
  await adminSession(page, [], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["아침 회의"] }]);
  await fakeAi(page, "admin", [answer(["PRICE_REVIEW"])]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await send(page, "할인 요청을 확인해 주세요.");
  await expect(page.getByRole("form", { name: "이어 묻기" })).toBeVisible();
  await send(page, "재고를 다시 확인해 주세요.");
  await page.locator("summary", { hasText: "할인 요청을 확인해" }).click();
  await expect(page.getByText("1차 실행 내역")).toHaveCount(0);
});

/** 두 에이전트가 자료를 읽었다: 근거가 없으면 화면은 그 글을 보이지 않는다 */
const READ = ["매출 분석", "운영 도우미"].map((agent) => ({ agent, what: "자료", period: null, scope: null, readAt: null, whole: true }));
/** 새 회의 하나를 열어 끝난 보고서까지. 회의를 이어 가며 답을 바꾸면 앞 회차가 함께 보여, 경우마다 새로 연다 */
async function one(page: Page, meeting: object, more: (kids: Record<string, unknown>[]) => Record<string, unknown>[] = () => []) {
  const base = answer(["SALES_ANALYST", "OPERATIONS_ASSISTANT"]) as unknown as { answer: { meeting: object }; children: Record<string, unknown>[] };
  await adminSession(page, ["SYS_AI:READ"], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["아침 회의"] }], 200, true);
  await fakeAi(page, "admin", [answer(["SALES_ANALYST", "OPERATIONS_ASSISTANT"])]);
  await page.route(/\/api\/admin\/ai\/runs\/[^/]+$/, (r) => json(r, { runNo: r.request().url().split("/").pop(), conversationNo: "C1", ...base, children: [...base.children, ...more(base.children)], answer: { ...base.answer, meeting: { ...base.answer.meeting, basis: READ, ...meeting } } }));
  await page.goto(`${ADMIN}/ai/meeting`);
  await send(page, "잘 팔린 상품의 재고를 확인해 주세요.");
  await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
}
const GIVEN = { from: "SALES_ANALYST", to: "OPERATIONS_ASSISTANT", tables: [{ title: "판매 순위", rows: 5, leftOut: 2 }], styleNos: ["A1", "A2", "A3", "A4", "A5", "A6"], periods: ["2026-12-21 ~ 2026-12-27"] };

test("[시연] 앞 에이전트가 넘긴 자료: 넘긴 표의 줄 수, 기간, 상품을 보인다. 표를 넘기지 못했으면 요약만", async ({ page }) => {
  await one(page, { handed: [GIVEN, { ...GIVEN, from: "PRICE_REVIEW", tables: [], styleNos: [], periods: [] }] });
  const l = page.getByRole("region", { name: "앞 에이전트가 넘긴 자료" }).getByRole("listitem");
  await expect(l).toHaveCount(2);
  await expect(l.first()).toContainText("판매 순위 5줄 (2줄은 길어서 뺌), 서버가 쓴 요약");
  await expect(l.first()).toContainText("조회 기간 2026-12-21 ~ 2026-12-27");
  await expect(l.first()).toContainText("상품 A1, A2, A3, A4, A5 외 1개");
  await expect(l.last()).toContainText("서버가 쓴 요약만");
});

for (const [what, handed] of [["기록이 없던 답", undefined], ["한 줄을 읽지 못한 답", [GIVEN, { from: "SALES_ANALYST" }]]] as const) test(`[시연] 앞 에이전트가 넘긴 자료: ${what}에는 구역이 없다`, async ({ page }) => {
  await one(page, handed ? { handed } : {});
  await expect(page.getByRole("region", { name: "앞 에이전트가 넘긴 자료" })).toHaveCount(0);
  await expect(page.getByRole("note").filter({ hasText: "추가 확인" }), "한 번 더 부르지 않은 회의").toHaveCount(0);
});

const AGAIN = (result: string, told: string) => ({ followUp: { agent: "OPERATIONS_ASSISTANT", why: "MISSING", reason: "첫 답에 물음에 답할 자료가 빠져 있어", task: "재고 조회", result, told } });
test("[시연] 한 번 더 부르기: 못 부른 것은 그 까닭과 함께 '부르지 못함'이다", async ({ page }) => {
  await one(page, AGAIN("NO_BUDGET", "이번 회의에 남은 사용량이 모자라 다시 부르지 못했습니다."));
  await expect(page.getByRole("note").filter({ hasText: "추가 확인" }).last()).toContainText("추가 확인: 부르지 못함 · 재고·운영 에이전트. 첫 답에 물음에 답할 자료가 빠져 있어 총괄 에이전트가 한 번 더 확인하려 했습니다. 이번 회의에 남은 사용량이 모자라");
});

test("[시연] 한 번 더 부르기: 두 번째가 실패해도 같은 에이전트의 앞 답이 그대로다", async ({ page }) => {
  await one(page, AGAIN("FAILED", "다시 불렀으나 답을 받지 못해, 처음 결론을 그대로 보입니다."), (kids) => [{ ...kids[1], childSn: 3, status: "FAILED", text: null, failure: "답을 만들지 못했습니다." }]);
  await expect(page.getByRole("note").filter({ hasText: "추가 확인" }).last()).toContainText("추가 확인: 답을 받지 못함");
  const card = page.locator('li[data-agent="OPERATIONS_ASSISTANT"]').first();
  await expect(card).toBeVisible();
  await expect(card).not.toContainText("답을 만들지 못했습니다");
});

test("[시연] 한 번 더 부르기: 받은 답은 상세 보고서에 앞 답과 함께 있다", async ({ page }) => {
  await one(page, AGAIN("DONE", "다시 불러 확인했습니다."), (kids) => [{ ...kids[1], childSn: 3, text: "두 번째로 조회했습니다." }]);
  await expect(page.getByRole("note").filter({ hasText: "추가 확인" }).last()).toContainText("추가 확인함");
  await page.locator("summary", { hasText: "상세 보고서" }).click();
  await page.locator("summary", { hasText: "3개" }).click();
  const report = page.locator("details", { hasText: "상세 보고서" }).first();   // 같은 답이 위의 큰 그림에도 접혀 있다
  await expect(report.getByText("두 번째로 조회했습니다.")).toBeVisible();
  await expect(report.getByText("조회했습니다.", { exact: true }).last()).toBeVisible();
});
