import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 날짜 그래프 아래의 자료 경계 안내 (components/ui/DataNote). 글과 날짜는 서버 설정이 정하고, 화면은 그린 기간을 그대로 묻는다
const NOTE = "시험용 안내: 이날부터 자료를 만든 방법이 다릅니다.";
const DAYS = Array.from({ length: 14 }, (_, i) => `2026-12-${String(13 + i).padStart(2, "0")}`);
const trend = DAYS.map((dt) => ({ dt, orderAmt: 1000, orderCnt: 1, paidAmt: 1000, paidCnt: 1, paidOrderCnt: 1, netSalesAmt: 1000 }));
const sales = { orderAmt: 1000, orderCnt: 1, paidAmt: 1000, paidCnt: 1 };

async function open(page: Page, path: string, answer: [unknown, number]) {
  const asked: string[] = [];
  await page.clock.setFixedTime(new Date("2026-12-26T15:00:00+09:00"));
  await adminSession(page, ["ORD_ORDER:READ", "SYS_STAT_SALES:READ"], []);
  await page.route("**/api/admin/stats/data-note?*", (r) => { const q = new URL(r.request().url()).searchParams; asked.push(`${q.get("from")}~${q.get("to")}`); return json(r, ...answer); });
  await page.route("**/api/admin/dashboards/orders**", (r) => json(r, { name: "orders", baseAt: "2026-12-26T15:00:00", sections: { sales: { today: sales, month: sales, monthFrom: "2026-12-01" }, listFrom: "2026-09-26", todo: {}, done: {}, trend } }));
  await page.route("**/api/admin/stats/sales?*", (r) => json(r, DAYS.map((salesDt) => ({ salesDt, salesChannelCd: "PC", paidOrderCnt: 1, paidAmt: 1000, netSalesAmt: 1000 }))));
  await page.route("**/api/admin/home/order-flow?*", (r) => json(r, DAYS.map((flowDt) => ({ flowDt, paidOrderCnt: 1, shippedCnt: 1, deliveredItemCnt: 1, confirmedItemCnt: 1 }))));
  await page.goto(ADMIN + path);
  return asked;
}
const PATHS: [string, string, string][] = [["주문 대시보드", "/dashboards/orders", "2026-12-13~2026-12-26"], ["홈", "/", "2026-12-13~2026-12-26"], ["매출 통계", "/stats/sales?from=2026-12-15&to=2026-12-22", "2026-12-15~2026-12-22"]];

for (const [name, path, period] of PATHS) {
  test(`${name}: 그린 기간을 묻고 받은 글 한 줄을 보인다`, async ({ page }) => {
    const asked = await open(page, path, [{ note: NOTE }, 200]);
    await expect(page.getByRole("note").filter({ hasText: NOTE })).toHaveCount(1);
    expect(new Set(asked)).toEqual(new Set([period]));
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  });
  for (const [why, answer] of [["경계가 없으면", [{ note: null }, 200]], ["아직 조회가 없는 서버면", [{ code: "NOT_FOUND" }, 404]]] as [string, [unknown, number]][]) test(`${name}: ${why} 아무것도 보이지 않는다`, async ({ page }) => {
    const asked = await open(page, path, answer);
    await expect.poll(() => asked.length).toBeGreaterThan(0);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText(/data-note|null|undefined|시험용 안내/)).toHaveCount(0);
  });
}
