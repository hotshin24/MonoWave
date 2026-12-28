import { expect, test, type Locator, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 휴대폰 폭 주문서의 결제 막대 (F-268): 칸에 글을 쓰는 동안 내려가 있다가, 다른 것을 누르는 순간 되올라와 그것을 덮으면 안 된다.
// 가짜 응답이라 화면의 규칙만 본다. 쿠폰과 적립금은 `playwright test -c playwright.mock.config.ts checkout-dock`처럼 이름으로 고르면 켜서 빌드한다.
const W = 390, H = 844;
test.use({ viewport: { width: W, height: H }, hasTouch: true });

const bar = (page: Page) => page.locator("[data-pay-dock]");
const field = (page: Page, name: string) => page.getByLabel(name, { exact: true });
const COUPON = { memberCouponId: 2, kind: "CART_COUPON", name: "₩5,000 for you", benefit: { method: "FIXED_AMOUNT", value: 5000, maxAmt: null }, minPurchaseAmt: 0, expiresAt: "2099-12-31T23:59:59", skuIds: [] };

async function open(page: Page) {
  await memberSession(page);
  const zips: string[] = [];
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: 1 }])));
  await page.route("**/api/members/me", (r) => json(r, { memberNo: "M1", name: "Test", nickname: "Test" }));
  await page.route("**/api/members/payments/pg-config", (r) => json(r, { pg: "FAKE" }));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Dock Coat", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 100000, purchasable: true }]));
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE_ACCESS" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  await page.route("**/api/members/orders/quote", (r) => {
    const b = r.request().postDataJSON() as { postalCode?: string; cartMemberCouponId?: number; pointUseAmt?: number };
    if (b.postalCode) zips.push(b.postalCode);
    const coupon = b.cartMemberCouponId ? 5000 : 0, point = b.pointUseAmt ?? 0;
    return json(r, { lines: [{ skuId: 11, qty: 1, unitPriceAmt: 100000, productAmt: 100000 }], productTotalAmt: 100000, gradeDiscountAmt: 0, promotionDiscountAmt: 0, couponDiscountAmt: coupon, pointUsedAmt: point, maxPointUseAmt: 3000,
      baseDeliveryFeeAmt: 3000, deliveryFeeDiscountAmt: 0, deliveryFeeAmt: 3000, paymentAmt: 103000 - coupon - point, expectedPointAmt: 0, availableCoupons: [COUPON], unusedCoupons: {}, appliedTermsVer: "2026-12-01" });
  });
  await page.goto(`${CUSTOMER}/checkout`);
  await expect(page.getByRole("button", { name: /^Pay now/ })).toContainText("₩103,000");
  await page.getByRole("region", { name: "Delivery address" }).getByRole("button", { name: "Edit", exact: true }).click();
  await expect(bar(page)).toHaveCSS("position", "fixed");
  return { zips };
}

/** 칸에 쓰는 중에, 막대가 되올라오면 덮일 자리(화면 맨 아래)로 누를 것을 옮기고 그 가운데를 돌려준다 */
async function whileTyping(page: Page, typeIn: Locator, target: Locator) {
  const H = page.viewportSize()!.height;
  await typeIn.focus();
  await expect(bar(page)).toHaveCSS("position", "static");
  await target.evaluate((el, h) => scrollBy({ top: el.getBoundingClientRect().bottom - (h - 25), behavior: "instant" }), H);
  const b = (await target.boundingBox())!, at = { x: b.x + Math.min(b.width / 2, 150), y: b.y + b.height / 2 };
  expect(at.y, "막대가 덮을 자리").toBeGreaterThan(H - 100);
  expect(await target.evaluate((el, p) => { const hit = document.elementFromPoint(p.x, p.y); return !!hit && (el === hit || el.contains(hit)); }, at), "누르기 전에는 가려지지 않음").toBe(true);
  return at;
}
const press = { mouse: (page: Page, at: { x: number; y: number }) => page.mouse.click(at.x, at.y), touch: (page: Page, at: { x: number; y: number }) => page.touchscreen.tap(at.x, at.y) };

/** 막대가 화면 아래로 돌아와 있고 결제 단추와 대화 단추가 서로 가리지 않는다 */
async function back(page: Page) {
  const H = page.viewportSize()!.height;
  await expect(bar(page)).toHaveCSS("position", "fixed");
  await expect(bar(page)).not.toHaveAttribute("data-held", /.*/);
  await expect.poll(async () => {
    const b = (await bar(page).boundingBox())!, c = (await page.getByRole("button", { name: "Open chat" }).boundingBox())!;
    return { bottom: Math.round(b.y + b.height), apart: c.y + c.height <= b.y };
  }).toEqual({ bottom: H, apart: true });
  await expect(bar(page).getByRole("button", { name: /^(Pay now|Updating)/ })).toBeInViewport({ ratio: 1 });
}

for (const [how, act] of Object.entries(press)) {
  test(`${how}: 상세 주소를 적고 Continue를 한 번 누르면 배송지를 확인한다`, async ({ page }) => {
    const { zips } = await open(page);
    await field(page, "Apt, suite or floor*").fill("202");
    await act(page, await whileTyping(page, field(page, "Apt, suite or floor*"), page.getByRole("button", { name: "Continue", exact: true })));
    await expect(page.getByRole("button", { name: /^Pay now/ })).toBeEnabled();
    expect(zips).toEqual(["04524"]);   // 한 번만
    await back(page);
  });
  test(`${how}: 전화번호를 적고 Find address를 한 번 누르면 창이 열린다`, async ({ page }) => {
    await page.setViewportSize({ width: W, height: 640 });   // 쪽의 위쪽에 있어 낮은 화면에서만 막대 자리까지 온다
    await page.route(/kakaocdn|daumcdn/, (r) => r.abort());
    await open(page);
    await act(page, await whileTyping(page, field(page, "Phone number*"), page.getByRole("button", { name: "Find address", exact: true })));
    await expect(page.locator("dialog[open]")).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(page.locator("dialog[open]")).toHaveCount(0);
    await field(page, "Phone number*").blur();
    await back(page);
  });
  test(`${how}: 배송 요청을 적고 동의를 한 번 누르면 골라진다`, async ({ page }) => {
    await open(page);
    const agree = page.getByRole("checkbox", { name: /I have checked the items/ });
    await act(page, await whileTyping(page, field(page, "Delivery request (optional)"), page.locator("label").filter({ has: agree })));
    await expect(agree).toBeChecked();
    await back(page);
  });
  if (process.env.MOCK_COUPONS === "on") test(`${how}: 쿠폰 목록을 열고 화면 아래쪽 쿠폰을 한 번 누르면 골라진다`, async ({ page }) => {
    await open(page);
    const slot = page.getByRole("group").filter({ has: page.getByRole("option", { name: /₩5,000 for you/ }) });
    const box = page.getByRole("combobox").and(page.locator("section[aria-labelledby='co-discounts'] *")).first();
    await act(page, await whileTyping(page, field(page, "Delivery request (optional)"), box));
    await expect(box).toHaveAttribute("aria-expanded", "true");
    const option = slot.getByRole("option", { name: /₩5,000 for you/ });
    await act(page, await whileTyping(page, box, option));
    await expect(page.getByRole("button", { name: /^Pay now/ })).toContainText("₩98,000");
    await expect(option).toHaveCount(0);
  });
  if (process.env.MOCK_POINTS === "on") test(`${how}: 적립금을 적고 Use all을 한 번 누르면 모두 쓴다`, async ({ page }) => {
    await open(page);
    await field(page, "Points to use").fill("100");
    await expect(page.getByRole("button", { name: "Use all", exact: true })).toBeEnabled();
    await expect(page.getByRole("button", { name: /^Pay now/ })).toContainText("₩102,900");
    await act(page, await whileTyping(page, field(page, "Points to use"), page.getByRole("button", { name: "Use all", exact: true })));
    await expect(page.getByRole("button", { name: /^Pay now/ })).toContainText("₩100,000");
    await back(page);
  });
}

// 컴퓨터의 두 번 누름은 detail 2, 휴대폰은 1로 올 수 있다. 둘째 누름은 Pay now가 그 자리로 돌아와 눌릴 수 있게 된 바로 그때 보낸다
for (const detail of [2, 1]) test(`동의를 고른 채 Continue를 빠르게 두 번 눌러도 주문하지 않고, Pay now는 한 번에 된다 (detail ${detail})`, async ({ page }) => {
  await open(page);
  let orders = 0;
  await page.route("**/api/members/orders", (r) => (orders++, json(r, { code: "TEST_STOP" }, 409)));
  for (const name of [/I have checked the items/, /I agree to the Terms/]) await page.getByRole("checkbox", { name }).check();
  const at = await whileTyping(page, field(page, "Apt, suite or floor*"), page.getByRole("button", { name: "Continue", exact: true }));
  await page.evaluate(({ x, y, detail }) => {
    const second = () => {
      const pay = document.elementFromPoint(x, y)?.closest<HTMLButtonElement>("[data-pay-dock] button");
      if (!pay || pay.disabled) return void requestAnimationFrame(second);
      pay.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, clientX: x, clientY: y, detail }));
      document.body.dataset.second = pay.textContent!;
    };
    addEventListener("click", () => requestAnimationFrame(second), { capture: true, once: true });
  }, { ...at, detail });
  await page.mouse.click(at.x, at.y);
  await expect(page.locator("body")).toHaveAttribute("data-second", /^Pay now/);
  await page.waitForTimeout(800);
  expect(orders).toBe(0);
  await page.mouse.click(at.x, at.y);   // 같은 자리라도 따로 누른 것은 된다
  await expect.poll(() => orders).toBe(1);
});

test("누른 채 있는 동안만 막대가 머물고, 단추 밖에서 떼어도 돌아온다", async ({ page }) => {
  const { zips } = await open(page);
  const at = await whileTyping(page, field(page, "Apt, suite or floor*"), page.getByRole("button", { name: "Continue", exact: true }));
  await page.mouse.move(at.x, at.y);
  await page.mouse.down();
  await expect(bar(page)).toHaveCSS("position", "static");
  await page.mouse.move(at.x, 200);
  await page.mouse.up();
  await field(page, "Apt, suite or floor*").blur();
  await back(page);
  expect(zips).toEqual([]);
});
for (const type of ["pointercancel", "blur"]) test(`누름이 ${type === "blur" ? "창을 떠나며 끊겨도" : "취소돼도"} 막대가 돌아온다`, async ({ page }) => {
  await open(page);
  const at = await whileTyping(page, field(page, "Apt, suite or floor*"), page.getByRole("button", { name: "Continue", exact: true }));
  await page.mouse.move(at.x, at.y);
  await page.mouse.down();
  await expect(bar(page)).toHaveAttribute("data-held", "");
  await field(page, "Apt, suite or floor*").blur();
  await expect(bar(page)).toHaveCSS("position", "static");   // 칸의 초점이 풀린 것만으로는 놓지 않는다
  await page.evaluate((t) => window.dispatchEvent(t === "blur" ? new Event(t) : new PointerEvent(t)), type);
  await back(page);
  await page.mouse.up();
  await back(page);
});
