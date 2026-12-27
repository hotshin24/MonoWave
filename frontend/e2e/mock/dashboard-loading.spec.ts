import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

 
// 쪽마다 볼 수 있는 메뉴 하나(ALL_DASHBOARDS의 anyOf). 최고 관리자라도 화면은 받은 권한 목록으로 판단하므로, 없으면 자료를 묻기 전에 "권한 없음" 쪽이 뜬다
const names = { members: "MBR_MEMBER", orders: "ORD_ORDER", products: "PRD_STYLE", inventory: "INV_STOCK", notifications: "SYS_NOTIFICATION", security: "SYS_PII_ACCESS_LOG", analytics: "SYS_STAT_SALES", stats: "SYS_STAT_SALES" };
for (const width of [390, 1440]) {
  for (const [name, menu] of Object.entries(names)) test(`${name}: ${width}px 응답 전 제목과 본문 자리`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await adminSession(page, [`${menu}:READ`], [], 200, true);
    let release!: () => void;
    const held = new Promise<void>(resolve => { release = resolve; });
    await page.route(`**/api/admin/dashboards/${name}**`, async r => {
      await held;
      await json(r, { code: "INVALID_REQUEST", detail: "모의 조회 실패" }, 400).catch(() => {});
    });
    try {
      await page.goto(`${ADMIN}/dashboards/${name}`);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      const placeholders = page.getByTestId("loading-placeholder");
      await expect(placeholders).toHaveCount(2);
      for (const placeholder of await placeholders.all()) {
        await expect(placeholder.getByRole("status")).toContainText("불러오는 중");
        const box = await placeholder.boundingBox();
        expect(box).not.toBeNull(); expect(box!.width).toBeGreaterThan(0);
        expect(box!.x).toBeGreaterThanOrEqual(0); expect(box!.x + box!.width).toBeLessThanOrEqual(width);
      }
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    } finally { release(); }
  });
  test(`홈: ${width}px 요약·현황·할 일 먼저 표시`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await adminSession(page, ["SYS_STAT_SALES:READ", "ORD_ORDER:READ"], []);
    let release!: () => void;
    const held = new Promise<void>(resolve => { release = resolve; });
    await page.route(/\/api\/admin\/(home\/|stats\/|orders\/supply-deadlines)/, async r => {
      await held;
      await json(r, { code: "INVALID_REQUEST" }, 400).catch(() => {});
    });
    try {
      await page.goto(ADMIN);
      await expect(page.getByRole("heading", { name: "오늘 요약", exact: true })).toBeVisible();
      await expect(page.getByRole("heading", { name: "오늘의 할 일", exact: true })).toBeVisible();
      await expect(page.getByRole("tab", { name: "일별 매출 현황" })).toBeVisible();
      await expect(page.getByRole("region", { name: "오늘 요약" }).getByTestId("loading-placeholder")).toBeVisible();
      await expect(page.getByRole("tabpanel", { name: "일별 매출 현황" }).getByTestId("loading-placeholder")).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    } finally { release(); }
  });
}
