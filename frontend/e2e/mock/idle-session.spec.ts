import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 켜 둔 화면이 스스로 다시 읽는 요청에만 X-Auto-Refresh가 붙는다. 서버는 표시된 요청으로 비활동 만료(30분)를 미루지 않는다 (AdminAuthTest).
async function watch(page: Page, api: string) {
  const marked: boolean[] = [];
  page.on("request", (r) => { if (new URL(r.url()).pathname === api) marked.push(r.headers()["x-auto-refresh"] !== undefined); });
  return marked;
}
const board = { name: "notifications", baseAt: "2026-12-28T10:00:00", sections: { today: { channels: { SMS: { sent: 8, failed: 2, waiting: 5 } }, fallback: 0, suppressed: 0 }, trend: [], types: [], failures: [] } };

test("대시보드: 쪽을 연 것과 [새로 고침]은 표시하지 않고, 45초마다 스스로 읽은 것은 표시한다", async ({ page }) => {
  await page.clock.install();
  await adminSession(page, ["SYS_NOTIFICATION:READ"], []);
  await page.route("**/api/admin/dashboards/notifications**", (r) => json(r, board));
  const all: boolean[] = [];
  page.on("request", (r) => { if (r.url().includes("/api/admin/")) all.push(r.headers()["x-auto-refresh"] !== undefined); });
  await page.goto(`${ADMIN}/dashboards/notifications`);
  await expect(page.getByText("기준 2026-12-28 10:00")).toBeVisible();
  expect(all.includes(false), "쪽을 연 것은 사람이 한 일").toBe(true);
  const reads = await watch(page, "/api/admin/dashboards/notifications");
  for (const n of [1, 2]) {
    await page.clock.runFor(46_000);
    await expect.poll(() => reads.length).toBe(n);
  }
  expect(reads).toEqual([true, true]);
  await page.getByRole("button", { name: "새로 고침" }).click();
  await expect.poll(() => reads.length).toBe(3);
  expect(reads[2], "사람이 누른 새로 고침").toBe(false);
  await page.clock.runFor(46_000);
  await expect.poll(() => reads.length).toBe(4);
  expect(reads[3], "누른 뒤에 스스로 읽은 것").toBe(true);
  // 누른 채 놓인 자판의 되풀이는 사람이 한 일로 세지 않는다
  await page.keyboard.down("Shift");
  await page.clock.runFor(46_000);
  await expect.poll(() => reads.length).toBe(5);
  await page.keyboard.down("Shift");
  await page.clock.runFor(46_000);
  await expect.poll(() => reads.length).toBe(6);
  expect(reads.slice(4)).toEqual([false, true]);
});

for (const [name, path, api, menus] of [
  ["AI 통합 대시보드", "/ai", "/api/admin/ai/services", ["SYS_AI:READ"]],
  ["AI 관제", "/ops-center/ai", "/api/admin/ops/ai", ["SYS_BATCH:READ", "SYS_AI:READ"]],
  ["시스템 관제", "/ops-center/system", "/api/admin/ops/system", ["SYS_BATCH:READ", "SYS_AI:READ"]],
] as const) test(`${name}: 스스로 다시 읽는 요청에 표시한다`, async ({ page }) => {
  await page.clock.install();
  await adminSession(page, [...menus], [], 200, true);
  await page.goto(`${ADMIN}${path}`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.clock.runFor(2_000);
  const reads = await watch(page, api);
  await page.clock.runFor(70_000);
  await expect.poll(() => reads.length).toBeGreaterThan(0);
  expect(reads.every(Boolean)).toBe(true);
});
