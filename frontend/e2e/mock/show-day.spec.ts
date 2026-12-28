import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { openStudio } from "../lib/ui";
import { ADMIN, adminSession, CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

 
// 정해 둔 응답으로 화면의 규칙만 본다.

/* ── 관리자 ── */
async function login(page: Page, permissions: string[], next = "") {
  let authenticated = false;
  await adminSession(page, permissions, []);
  await page.route("**/api/admin/me", (r) => json(r, authenticated ? { adminUserId: 1, loginId: "admin.root", adminNm: "시험", stage: "ACTIVE", permissions, warehouseScopes: [] } : { code: "UNAUTHORIZED" }, authenticated ? 200 : 401));
  await page.route("**/api/admin/auth/login", (r) => json(r, { passwordChangeRequired: false }));
  await page.route("**/api/admin/auth/mfa/send", (r) => json(r, {}));
  await page.route("**/api/admin/auth/mfa", (r) => { authenticated = true; return json(r, {}); });
  await page.goto(`${ADMIN}/login${next && `?next=${encodeURIComponent(next)}`}`);
  await page.getByLabel("로그인 ID").fill("admin.root");
  await page.getByLabel("비밀번호", { exact: true }).fill("test-password");
  await page.getByRole("button", { name: "로그인", exact: true }).click();
  await page.getByLabel("인증번호", { exact: true }).fill("123456");
  await page.getByRole("button", { name: "확인", exact: true }).click();
}
for (const [what, permissions, next, path] of [
  ["AI 메뉴를 볼 수 있으면 통합 대시보드", ["SYS_AI:READ"], "", "/ai"],
  ["AI 메뉴가 없으면 홈", ["ORD_ORDER:READ"], "", "/"],
  ["돌아갈 주소가 있으면 그 주소", ["SYS_AI:READ", "ORD_ORDER:READ"], "/orders?status=PAID", "/orders?status=PAID"],
] as const) test(`로그인 뒤 첫 화면: ${what}`, async ({ page }) => {
  await login(page, [...permissions], next);
  await expect(page).toHaveURL(`${ADMIN}${path}`);
});

const dashboards: Record<string, [menu: string, first: string, second: string]> = {
  orders: ["ORD_ORDER", "최근 14일 결제·환불", "주문 단계 흐름"],
  products: ["PRD_STYLE", "상품 분류별 판매 트리맵", "상품 현황"],
  inventory: ["INV_STOCK", "최근 14일 출고·배송 완료", "창고별 재고"],
  notifications: ["SYS_NOTIFICATION", "최근 14일 발송", "오늘 채널별 발송 상태"],
  security: ["SYS_PII_ACCESS_LOG", "최근 14일 로그인 실패·개인정보 조회", "오늘 보안"],
  stats: ["SYS_STAT_SALES", "순매출 추이", "매출 요약"],
};
for (const [name, [menu, first, second]] of Object.entries(dashboards)) test(`대시보드 ${name}: 불러오는 동안 추이 그림의 자리가 맨 위`, async ({ page }) => {
  await adminSession(page, [`${menu}:READ`], [], 200, true);
  await page.route(`**/api/admin/dashboards/${name}**`, () => {});   // 답하지 않는다
  await page.goto(`${ADMIN}/dashboards/${name}`);
  await expect(page.getByRole("main").getByRole("heading", { level: 2 })).toHaveText([first, second]);
});

test("대시보드는 보이는 동안 45초마다 다시 읽고, 가려져 있으면 읽지 않는다", async ({ page }) => {
  await page.clock.install();
  await adminSession(page, ["SYS_NOTIFICATION:READ"], []);
  let reads = 0;
  await page.route("**/api/admin/dashboards/notifications**", (r) => json(r, { name: "notifications", baseAt: `2026-12-28T10:0${reads++}:00`, sections: { today: { channels: { SMS: { sent: 8, failed: 2, waiting: 5 } }, fallback: 0, suppressed: 0 }, trend: [], types: [], failures: [] } }));
  await page.goto(`${ADMIN}/dashboards/notifications`);
  await expect(page.getByText("기준 2026-12-28 10:00")).toBeVisible();
  const before = reads;
  await page.clock.runFor(40_000);
  expect(reads).toBe(before);
  await page.clock.runFor(6_000);
  await expect.poll(() => reads).toBe(before + 1);
  await expect(page.getByText(`기준 2026-12-28 10:0${before}`)).toBeVisible();
  // 다시 읽는 동안에도 그림과 표가 사라지지 않는다
  await expect(page.getByTestId("loading-placeholder")).toHaveCount(0);
  await page.evaluate(() => {
    Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "hidden" });
    document.dispatchEvent(new Event("visibilitychange"));
  });
  await page.clock.runFor(100_000);
  expect(reads).toBe(before + 1);
});

/* ── 고객: 음성 쇼핑 ── */
const dock = (page: Page) => page.getByRole("dialog", { name: "Voice shopping" });
async function typeInstead(page: Page) {
  await openStudio(page);
  await page.getByRole("tab", { name: "Shop by voice" }).click();
  await page.getByRole("button", { name: "Type instead" }).click();
  await expect(dock(page)).toBeVisible();
}
test("음성 쇼핑: 새로 열면 비어 있고, 접어 둔 창은 이어진다", async ({ page }) => {
  await memberSession(page);
  await page.addInitScript(() => { for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(window, k, { configurable: true, value: undefined }); });
  await fakeAi(page, "members", [ok({ text: "앞에서 받은 답입니다." })]);
  await page.goto(CUSTOMER);
  await typeInstead(page);
  const answer = dock(page).getByRole("article", { name: "AI answer" });
  await dock(page).getByRole("textbox", { name: "What are you looking for?" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(answer).toContainText("앞에서 받은 답입니다.");
  await dock(page).getByRole("button", { name: "Minimize", exact: true }).click();
  const corner = page.getByRole("button", { name: "Open voice shopping", exact: true });
  await expect(corner).toBeFocused();   // 다 접힌 뒤에 (voice-ui의 minimize와 같다)
  await corner.press("Enter");   // Firefox PC에서는 이 쪽에서 막 접은 뒤의 마우스 누름이 화면에 닿지 않는다 (당일 변경 전부터)
  await expect(answer).toContainText("앞에서 받은 답입니다.");
  await dock(page).getByRole("button", { name: "End", exact: true }).click();
  await expect(dock(page)).toHaveCount(0);
  await typeInstead(page);
  await expect(answer).toHaveCount(0);
  await dock(page).getByRole("textbox", { name: "What are you looking for?" }).fill("코트");
  await page.keyboard.press("Enter");
  await expect(answer).toHaveCount(1);
  await page.reload();
  await typeInstead(page);
  await expect(answer).toHaveCount(0);
});

/* ── 고객: 대화 단추 ── */
type Box = { x: number; y: number; width: number; height: number };
const apart = (a: Box, b: Box) => a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y;
async function checkout(page: Page) {
  await memberSession(page);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: 1 }])));
  await page.route("**/api/members/me", (r) => json(r, { memberNo: "M1", name: "Test", nickname: "Test" }));
  await page.route("**/api/members/payments/pg-config", (r) => json(r, { pg: "FAKE" }));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Contract Coat", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 100000, purchasable: true }]));
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  await page.route("**/api/members/orders/quote", (r) => json(r, { lines: [{ skuId: 11, qty: 1, unitPriceAmt: 100000, productAmt: 100000 }], productTotalAmt: 100000, gradeDiscountAmt: 0, promotionDiscountAmt: 0, couponDiscountAmt: 0, baseDeliveryFeeAmt: 3000, deliveryFeeDiscountAmt: 0, deliveryFeeAmt: 3000, paymentAmt: 103000, expectedPointAmt: 0, availableCoupons: [], unusedCoupons: {}, appliedTermsVer: "2026-12-01" }));
  await page.goto(`${CUSTOMER}/checkout`);
  await expect(page.getByRole("button", { name: /^Pay now/ })).toContainText("₩103,000");
}
for (const [width, height] of [[320, 568], [390, 844], [768, 1024]]) test(`주문서 ${width}px: 대화 단추와 창이 결제 막대를 가리지 않는다`, async ({ page }) => {
  await page.setViewportSize({ width, height });
  await checkout(page);
  const bar = page.locator("[data-pay-dock]"), chat = page.getByRole("button", { name: "Open chat" });
  await expect(bar).toHaveCSS("position", "fixed");
  // 동의하기 전(못 누르는 까닭이 한 줄 더 있을 때)과 동의한 뒤 모두
  for (const agreed of [false, true]) {
    if (agreed) for (const c of await page.getByRole("checkbox").all()) await c.check();
    await expect(chat).toBeVisible();
    const [b, c] = [(await bar.boundingBox())!, (await chat.boundingBox())!];
    expect(apart(b, c), `${agreed ? "동의 뒤" : "동의 전"} 결제 막대 ${JSON.stringify(b)} 대화 단추 ${JSON.stringify(c)}`).toBe(true);
  }
  await chat.click();
  const panel = page.getByRole("dialog", { name: "Chat with us" });
  await expect(panel).toBeVisible();
  const p = (await panel.boundingBox())!;
  expect(p.x).toBeGreaterThanOrEqual(0);
  expect(p.y).toBeGreaterThanOrEqual(0);
  expect(p.x + p.width).toBeLessThanOrEqual(width);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});
test("대화 창: 접근성 위반 0, 키보드로 열고 닫기", async ({ page }) => {
  await memberSession(page);
  await page.goto(`${CUSTOMER}/shipping-returns`);
  const button = page.getByRole("button", { name: "Open chat" });
  await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();   // 화면이 준비되기 전의 누름은 사라진다
  await button.focus();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("dialog", { name: "Chat with us" }).getByLabel("Message", { exact: true })).toBeFocused();
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "best-practice"]).analyze();
  expect(r.violations.flatMap((v) => v.nodes.map((n) => `[${v.id}] ${n.target.join(" ")}`))).toEqual([]);
  await page.keyboard.press("Escape");
  await expect(button).toBeFocused();
});
