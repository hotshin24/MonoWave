import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// : ·계약_토스.md에서 구현 열람 전에 고정한 기대값. 모의 화면 시험은 서버 무결성의 증거가 아니다.
async function open(page: Page, pending = false) {
  await memberSession(page);
  let orders = 0;
  // 견적의 답을 붙잡아 두는 문. hold로 닫고 release로 연다
  let release = () => {};
  let gate = Promise.resolve();
  const hold = () => { gate = new Promise<void>((resolve) => { release = resolve; }); };
  if (pending) hold();
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: 1 }])));
  await page.route("**/api/members/me", (r) => json(r, { memberNo: "M1", name: "Test", nickname: "Test" }));
  await page.route("**/api/members/payments/pg-config", (r) => json(r, { pg: "FAKE" }));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Contract Coat", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 100000, purchasable: true }]));
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  await page.route("**/api/members/orders/quote", async (r) => {
    const qty: number = r.request().postDataJSON().items[0].qty;
    await gate;
    await json(r, { lines: [{ skuId: 11, qty, unitPriceAmt: 100000, productAmt: 100000 * qty }], productTotalAmt: 100000 * qty, gradeDiscountAmt: 0, promotionDiscountAmt: 0, couponDiscountAmt: 0, baseDeliveryFeeAmt: 3000, deliveryFeeDiscountAmt: 0, deliveryFeeAmt: 3000, paymentAmt: 100000 * qty + 3000, expectedPointAmt: 0, availableCoupons: [], unusedCoupons: {}, appliedTermsVer: "2026-12-01" });
  });
  await page.route("**/api/members/orders", (r) => { orders++; return json(r, { code: "NOT_EXPECTED" }, 409); });
  await page.route(/https:\/\/([^/]*\.)?tosspayments\.com\//, (r) => r.abort());
  await page.goto(`${CUSTOMER}/checkout`);
  return { hold, release: () => release(), orders: () => orders };
}
const pay = (page: Page) => page.getByRole("button", { name: /^(Pay now|Updating|Placing)/ });
for (const width of [1440, 390]) {
  // 구성·검사: 단일 주문서·서버 견적·지원 수단·접근성·넘침·모바일 고정 결제.
  test(`새 주문서 계약 ${width}`, async ({ page }, info) => {
    await page.setViewportSize({ width, height: 900 });
    const state = await open(page);
    await expect(pay(page)).toContainText("₩103,000");
    // 배송지 확인의 Continue는 확정된 주문서에 있다 (customer_07_checkout.html). 누르기 전에는 결제가 막히고 까닭을 말한다
    const next = page.getByRole("button", { name: "Continue", exact: true });
    const reason = page.getByText("Check your delivery address with Continue before paying.", { exact: true });
    await expect(next).toBeVisible();
    await expect(pay(page)).toBeDisabled();
    await expect(reason).toBeVisible();
    expect(state.orders()).toBe(0);
    await expect(page.getByRole("main")).toContainText("Contract Coat");
    await expect(page.getByRole("radio").first()).toBeVisible();
    await expect(page.getByRole("radio", { name: /virtual account|bank transfer|deposit/i })).toHaveCount(0);
    await expect(page.getByText(/^(Deposit|Deposit balance)$/i)).toHaveCount(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    expect((await new AxeBuilder({ page }).include("main").analyze()).violations).toEqual([]);
    if (width === 390) {
      await page.evaluate(() => scrollTo(0, document.body.scrollHeight / 2));
      const box = await pay(page).boundingBox();
      expect(box).not.toBeNull();
      expect(box!.y).toBeGreaterThanOrEqual(0);
      expect(box!.y + box!.height).toBeLessThanOrEqual(900);
    }
    // 누르면 배송지 확인이 끝나 결제할 수 있고, 배송지를 바꾸면 다시 확인하기 전까지 막힌다
    const address = page.getByRole("region", { name: "Delivery address" });
    await next.click();
    await expect(pay(page)).toBeEnabled();
    await expect(next).toHaveCount(0);
    await expect(reason).toHaveCount(0);
    await address.getByRole("button", { name: "Edit", exact: true }).click();
    await expect(pay(page)).toBeDisabled();
    await address.getByRole("button", { name: "Edit", exact: true }).click();
    await page.getByLabel("Apt, suite or floor*").fill("202");
    await expect(pay(page)).toBeDisabled();
    await expect(reason).toBeVisible();
    await next.click();
    await expect(address).toContainText("202");
    await expect(pay(page)).toBeEnabled();
    expect(state.orders()).toBe(0);
    if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/checkout-contract-${width}-${info.project.name}.png`, fullPage: true });
  });
}
// : 서버 견적 대기 중 결제 금지, 응답 뒤 서버 금액 재확인.
test("견적 응답 전에는 주문하지 않고 응답 후 서버 금액을 읽는다", async ({ page }) => {
  const state = await open(page, true);
  try {
    await expect(pay(page)).toBeDisabled();
    expect(state.orders()).toBe(0);
    state.release();
    await expect(pay(page)).toContainText("₩103,000");
    // 배송지 확인 전에는 견적과 상관없이 막히므로, 확인을 끝내 결제할 수 있게 된 뒤 견적만 다시 기다리게 한다
    await page.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(pay(page)).toBeEnabled();
    state.hold();
    const asked = page.waitForRequest((r) => r.url().endsWith("/orders/quote") && r.postDataJSON().items[0].qty === 2);
    await page.evaluate(() => {   // 다른 탭에서 수량을 바꾼 것처럼
      localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 2, addedAt: 1 }]));
      window.dispatchEvent(new StorageEvent("storage", { key: "monowave.bag" }));
    });
    await asked;
    await expect(pay(page)).toBeDisabled();
    await expect(page.getByText("Waiting for the updated total…", { exact: true })).toBeVisible();
    await expect(pay(page)).not.toContainText("₩103,000");
    expect(state.orders()).toBe(0);
  } finally { state.release(); }
  await expect(pay(page)).toContainText("₩203,000");
  await expect(pay(page)).toBeEnabled();
  expect(state.orders()).toBe(0);
});
