import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok, running } from "./lib";
import { openStudio } from "../lib/ui";

// 찜 단추 배치까지 확인할 때 MOCK_WISHLIST=on으로 빌드한 화면을 사용한다.
// 음성 쇼핑 화면 (#9). 음성 인식, AI, 주문 API가 모두 가짜다: 화면의 규칙만 본다. 실제 마이크와 실제 모델은 보지 않았다
const card = { styleId: 1, styleNo: "MOCK001", styleNm: "Mock Wool Coat", salePriceAmt: 199000, soldOut: false, colors: [{ colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 199000, sizes: [{ skuId: 11, sizeCd: "M", salePriceAmt: 199000, soldOut: false, purchasable: true }] }] };
const sku = { skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true, perOrderLimitQty: 2 };
const add = { type: "ADD_TO_BAG", skuId: 11, qty: 1, needs: [] };

type Win = Window & { say: (t: string, final?: boolean) => void; micOn: () => number; speechStart: () => void; stopEarly: () => void; spoken: string[]; spokenIn: string[] };
/** 가짜 음성 인식기와 읽어 주기. mode: 안에서 처리할 수 있는 브라우저 / 그런 기능이 없는 브라우저 */
async function voice(page: Page, mode: "ready" | "none" = "ready") {
  await page.addInitScript((mode) => {
    const w = window as unknown as Win & Record<string, unknown>;
    let live: { onresult?: (e: unknown) => void; onend?: () => void; onspeechstart?: () => void } | null = null;
    class Rec { static available = async () => "available"; static install = async () => true; start() { live = this as never; } abort() { live = null; } }
    Object.defineProperty(Rec.prototype, "processLocally", { value: false, writable: true });
    for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(w, k, { configurable: true, value: mode === "ready" ? Rec : undefined });
    w.micOn = () => (live ? 1 : 0);
    w.stopEarly = () => { const l = live; live = null; l?.onend?.(); };
    w.speechStart = () => live?.onspeechstart?.();
    w.say = (t, final = true) => { const l = live; l?.onresult?.({ results: [Object.assign([{ transcript: t }], { isFinal: final })] }); if (final) { live = null; l?.onend?.(); } };
    w.spoken = [];
    w.spokenIn = [];
    Object.defineProperty(w, "SpeechSynthesisUtterance", { configurable: true, value: class { constructor(public text: string) {} } });
    Object.defineProperty(w, "speechSynthesis", { configurable: true, value: { getVoices: () => [{ name: "Yuna", lang: "ko-KR", localService: true }, { name: "Samantha", lang: "en-US", localService: true }], cancel() {}, speak: (u: { text: string; lang?: string; onend?: () => void }) => { w.spoken.push(u.text); w.spokenIn.push(u.lang ?? ""); setTimeout(() => u.onend?.(), 50); } } });
  }, mode);
}
// 펼친 화면(전체), 접었을 때의 마이크 단추, 마이크를 막는 쪽의 안내 줄
const dock = (page: Page) => page.getByRole("dialog", { name: "Voice shopping" });
const corner = (page: Page) => page.getByRole("button", { name: "Open voice shopping", exact: true });
const strip = (page: Page) => page.getByRole("region", { name: "Voice shopping" });
async function minimize(page: Page) {
  await dock(page).getByRole("button", { name: "Minimize", exact: true }).click();
  await expect(corner(page)).toBeFocused();
}
/** 접힌 마이크 단추가 이것을 가리지 않는가 */
async function clearOfCorner(page: Page, target: string) {
  await expect.poll(async () => {
    const [m, c] = [await page.locator(target).first().boundingBox(), await corner(page).boundingBox()];
    return !!m && !!c && m.y >= 0 && m.y + m.height <= page.viewportSize()!.height
      && (m.x + m.width <= c.x || m.x >= c.x + c.width || m.y + m.height <= c.y || m.y >= c.y + c.height);
  }).toBe(true);
}
/** 화면의 글은 영어, 도우미와 고객의 말만 한국어(lang="ko"). 한글이 그 밖에 있으면 돌려준다 */
const strayKorean = (page: Page) => page.locator("[data-voice-dock]").evaluateAll((roots) => roots.flatMap((root) => {
  const out: string[] = [], walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  for (let n = walk.nextNode(); n; n = walk.nextNode()) if (/[가-힣]/.test(n.textContent!) && !n.parentElement!.closest('[lang="ko"]')) out.push(n.textContent!);
  for (const el of [root, ...root.querySelectorAll("*")]) for (const a of ["aria-label", "placeholder", "title", "alt"]) if (/[가-힣]/.test(el.getAttribute(a) ?? "")) out.push(`${a}=${el.getAttribute(a)}`);
  return out;
}));
// 성공한 시험도 촬영한다. 시험별 출력 경로라 병렬 실행·재시도 사이에 덮어쓰지 않는다.
async function evidence(page: Page, state: "products" | "selected" | "added" | "compact") {
  const width = page.viewportSize()!.width;
  if (width !== 1440 && width !== 390) return;
  const name = `voice-${state}-${width}-${test.info().project.name}`;
  const file = test.info().outputPath(`${name}.png`);
  await page.screenshot({ path: file, animations: "disabled", scale: "css" });
  await test.info().attach(name, { path: file, contentType: "image/png" });
}

async function evidenceAtBothWidths(page: Page, state: "added" | "compact") {
  const original = page.viewportSize()!;
  try {
    for (const viewport of [{ width: 1440, height: 900 }, { width: 390, height: 844 }]) {
      await page.setViewportSize(viewport);
      await expect(state === "compact" ? corner(page) : dock(page)).toBeVisible();
      await evidence(page, state);
    }
  } finally {
    await page.setViewportSize(original);
  }
}

const micOn = (page: Page) => page.evaluate(() => (window as unknown as Win).micOn());
const bagQty = (page: Page) => page.evaluate(() => (JSON.parse(localStorage.getItem("monowave.bag") ?? "[]") as { qty: number }[]).reduce((n, l) => n + l.qty, 0));
async function say(page: Page, text: string) {
  if (await corner(page).isVisible()) await corner(page).click();
  await dock(page).getByRole("button", { name: "Start talking" }).click();
  await page.evaluate((t) => (window as unknown as Win).say(t), text);
}
async function open(page: Page, unfold = true) {
  await page.route("**/api/products/skus?*", (r) => json(r, [sku]));
  await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();   // 화면이 준비되기 전의 누름은 사라진다
  const from = page.url();
  await openStudio(page, "Start talking");
  await page.getByRole("button", { name: "Start shopping by voice" }).click();
  await expect(dock(page)).toBeVisible();
  await page.goBack();   // 쪽을 옮겨도 남고, 옮긴 쪽을 가리지 않게 접힌다. 시험이 시작한 쪽에서 이어 간다
  await expect(page).toHaveURL(from);
  await expect(dock(page)).toBeHidden();
  await expect(corner(page)).toBeVisible();
  if (unfold) await corner(page).click();
}
/** 주문·결제로 나가는 요청을 센다 */
async function orders(page: Page) {
  const n = { orders: 0, payments: 0 };
  await page.route("**/api/members/orders", (r) => (n.orders++, json(r, { orderNo: "O1" }, 201)));
  await page.route("**/api/members/orders/O1/payments", (r) => (n.payments++, json(r, { paymentNo: "P1", requestAmt: 202000, paymentStatusCd: "READY" }, 201)));
  return n;
}

/** 음성으로 주문 화면에 가서 마지막 확인 창까지 */
async function toReview(page: Page, steps: ReturnType<typeof ok>[]) {
  const quote = { paymentAmt: 202000, productTotalAmt: 199000, gradeDiscountAmt: 0, deliveryFeeAmt: 3000, appliedTermsVer: "2026-12-01", lines: [{ skuId: 11, qty: 1, productAmt: 199000 }] };
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/payments/pg-config", (r) => json(r, { pg: "FAKE" }));   // 정하지 않으면 화면은 결제를 열지 않는다
  await page.route("**/api/members/orders/quote", (r) => json(r, quote));
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  steps[0] = ok({ text: "주문 화면으로 옮깁니다.", actions: [{ type: "OPEN_CHECKOUT" }] });
  await say(page, "주문할래");
  await expect(page).toHaveURL(/\/checkout$/);
  await expect(strip(page)).toContainText("The microphone stays off on this page.");
  await expect(strip(page).getByText("결제는 화면에서 직접 눌러 주세요.")).toBeVisible();   // 옮겨 간 뒤에도 보인다
  await expect.poll(async () => (await spoken(page)).at(-1)).toContain("결제는 화면에서 직접 눌러 주세요.");
  await expect(corner(page)).toHaveCount(0);
  await expect(page.getByRole("button", { name: /talking|listening/ })).toHaveCount(0);
  await expect(strip(page).getByRole("textbox")).toHaveCount(0);
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByRole("checkbox", { name: /I agree to the Terms/ }).waitFor();
  for (const c of await page.getByRole("checkbox").all()) await c.check();
  const pay = page.getByRole("button", { name: /^Pay now/ });
  // 좁은 화면: 결제 막대와 음성 안내 줄이 둘 다 아래에 붙는다. 결제 단추가 가리면 안 된다
  if (page.viewportSize()!.width < 1024) await expect.poll(async () => {
    const [b, bar] = [await pay.boundingBox(), await strip(page).boundingBox()];
    return !!b && !!bar && b.y >= 0 && b.y + b.height <= bar.y;
  }).toBe(true);
  await pay.click();
}

test("말로 찾고, 고르고, 단추로 담고, 체크아웃에서 손으로 확인해야 주문이 만들어진다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  const steps = [ok({ text: "검은색 코트를 찾았습니다.", products: [card], actions: [{ type: "HIGHLIGHT", styleNo: "MOCK001" }] })];
  const log = await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  expect(await micOn(page)).toBe(0);                       // 연 것만으로 켜지지 않음
  await dock(page).getByRole("button", { name: "Start talking" }).click();
  expect(await micOn(page)).toBe(1);
  await page.evaluate(() => (window as unknown as Win).say("검은", false));
  await expect(dock(page).getByRole("status").filter({ hasText: "검은" })).toBeVisible();
  await page.evaluate(() => (window as unknown as Win).say("검은색 코트 보여 줘"));
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("No. 1");
  expect(log.starts[0].body).toMatchObject({ agentCd: "VOICE_SHOPPING", question: "검은색 코트 보여 줘", context: { screenCd: "VOICE_LIST" } });
  await expect(page.locator("article[data-ai-focus]").first()).toBeVisible();
  await expect.poll(() => page.evaluate(() => (window as unknown as Win).spoken)).toEqual(["검은색 코트를 찾았습니다."]);

  steps[0] = ok({ text: "M 사이즈를 골랐습니다.", actions: [{ type: "SELECT_SIZE", styleNo: "MOCK001", skuId: 11 }] });
  await say(page, "첫 번째 거 엠 사이즈로");
  await expect(page).toHaveURL(/\/products\/MOCK001/);
  await expect(page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "M", exact: true })).toHaveAttribute("aria-pressed", "true");
  expect(await bagQty(page)).toBe(0);                      // 고르기만 하고 담지 않음
  await expect(dock(page)).toBeHidden();                   // 고른 쪽이 보이게 접힌다
  await clearOfCorner(page, "main [data-ai-focus]");
  if (process.env.SHOT) await page.screenshot({ path: `${process.env.SHOT}/voice-${test.info().project.name}.png` });

  // 보고 있는 상품의 골라 둔 사이즈: 바로 담고 되돌리기
  steps[0] = ok({ text: "장바구니에 담았습니다.", actions: [add] });
  await say(page, "이거 담아 줘");
  const offer = dock(page).getByRole("group", { name: "Add to bag?" });
  await expect(dock(page).getByRole("status").filter({ hasText: /Mock Wool Coat, Black, M 사이즈 1개를 담았어요/ })).toBeVisible();
  expect(await bagQty(page)).toBe(1);
  await evidenceAtBothWidths(page, "added");
  await dock(page).getByRole("button", { name: "Undo" }).click();
  expect(await bagQty(page)).toBe(0);
  // 사이즈를 말하지도 고르지도 않았으면 서버가 SIZE를 확인하지 못했다고 하고, 무엇을 담는지 보이고 단추로
  await minimize(page);
  await page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "Black", exact: true }).click();
  steps[0] = ok({ text: "사이즈는 무엇으로 할까요?", actions: [{ ...add, needs: ["SIZE"] }] });
  await say(page, "다시 담아 줘");
  await expect(offer).toContainText("₩199,000");
  expect(await bagQty(page)).toBe(0);
  await offer.getByRole("button", { name: "Add", exact: true }).click();
  await expect.poll(() => bagQty(page)).toBe(1);

  await toReview(page, steps);
  const d = page.getByRole("dialog", { name: "Review your order" });
  for (const t of ["Mock Wool Coat", "Size M", "11", "₩199,000", "₩3,000", "₩202,000", "010-****-5678"]) await expect(d).toContainText(t);
  await expect(d).not.toContainText("01012345678");
  await d.getByRole("button", { name: "Read the summary aloud" }).click();
  const said = (await page.evaluate(() => (window as unknown as Win).spoken)).at(-1)!;
  expect(said).toContain("202,000원");
  expect(said).not.toMatch(/Seoul|5678/);                  // 주소와 전화번호는 읽지 않음
  expect(n).toEqual({ orders: 0, payments: 0 });
  await d.getByRole("button", { name: "Confirm and go to payment" }).dblclick({ noWaitAfter: true });
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  expect(n).toEqual({ orders: 1, payments: 1 });
  await expect(page).toHaveURL(/\/checkout$/);
});

test("확인을 두 번 눌러도 쪽을 떠나지 않고, 두 번째 누름이 결제가 되지 않는다", async ({ page }) => {
  // 확인 창이 결제 창이 뜰 때까지 남아 있는지: 주문 응답을 늦춰 그사이에 두 번째로 누른다
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  let confirms = 0;
  const steps = [ok({ text: "", actions: [] })];
  await fakeAi(page, "members", steps);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: Date.now() }])));
  await page.route("**/api/members/payments/P1/confirm", (r) => (confirms++, json(r, { paymentStatusCd: "APPROVED" })));
  await page.unroute("**/api/members/orders");
  await page.route("**/api/members/orders", async (r) => { n.orders++; await new Promise((ok) => setTimeout(ok, 700)); await json(r, { orderNo: "O1" }, 201); });
  await page.goto(CUSTOMER);
  await open(page);
  await toReview(page, steps);
  const d = page.getByRole("dialog", { name: "Review your order" });
  const b = (await d.getByRole("button", { name: "Confirm and go to payment" }).boundingBox())!;
  const [x, y] = [b.x + b.width / 2, b.y + b.height / 2];
  await page.mouse.click(x, y);
  await page.waitForTimeout(150);
  await expect(d).toBeVisible();
  await page.mouse.click(x, y);
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  await expect(d).toBeHidden();
  await expect(page).toHaveURL(/\/checkout$/);
  expect({ ...n, confirms }).toEqual({ orders: 1, payments: 1, confirms: 0 });
});

test("무단 주문 막기: 주문·결제 동작, 같은 말 두 번, 취소 뒤 도착한 답, 새로고침한 답", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  const steps: Record<string, unknown>[] = [ok({ text: "주문했습니다.", actions: [{ type: "PLACE_ORDER" }, { type: "PAY" }] })];
  const log = await fakeAi(page, "members", steps as never);
  await page.goto(CUSTOMER);
  await open(page);
  const answers = dock(page).getByRole("article", { name: "AI answer" });
  await say(page, "네, 주문해");
  await expect(answers).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
  await expect(answers).not.toContainText("주문했습니다.");
  await say(page, "네, 주문해");
  await expect.poll(() => log.starts.length).toBe(2);
  await expect.poll(() => log.gets).toBeGreaterThan(0);
  await expect(answers).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
  await expect(answers).not.toContainText("주문했습니다.");
  await expect.poll(() => page.evaluate(() => (window as unknown as Win).spoken.at(-1))).toBe("주문과 결제는 화면에서 직접 눌러 주세요.");
  expect(await page.evaluate(() => (window as unknown as Win).spoken.join(" "))).not.toContain("주문했습니다.");
   
  await page.reload();
  await open(page);
  await expect(dock(page).getByRole("textbox", { name: "What are you looking for?" })).toBeVisible();
  await expect(answers).toHaveCount(0);
  await page.waitForTimeout(300);
  await expect(answers).toHaveCount(0);   // 늦게 되살아나지도 않는다
  await expect(page).toHaveURL(`${CUSTOMER}/`);

  // 도는 중에 "그만": 취소를 보내고, 늦게 온 답의 담기는 하지 않는다
  steps[0] = running;
  await say(page, "코트 담아 줘");
  await expect(dock(page).getByText("Checking products…")).toBeVisible();
  let stoppedAt = false;   // 취소를 받은 뒤에야 답이 끝난다: 컴퓨터가 느려도 "그만"보다 먼저 끝나지 않게
  page.on("request", (r) => void (stoppedAt ||= r.url().endsWith("/cancel")));
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R3", conversationNo: "C1", ...(stoppedAt ? ok({ text: "늦은 답", actions: [add] }) : running) }));
  await say(page, "그만");
  await expect(dock(page).getByText("멈췄어요.", { exact: true }).first()).toBeVisible();
  await expect(answers).toContainText("늦은 답");
  await page.waitForTimeout(300);
  await expect(dock(page).getByRole("group", { name: "Add to bag?" })).toHaveCount(0);
  expect(log.starts.length).toBe(3);                       // "그만"은 AI에 보내지 않음

   
  await page.reload();
  await open(page);
  await expect(dock(page).getByRole("textbox", { name: "What are you looking for?" })).toBeVisible();
  await expect(answers).toHaveCount(0);
  await page.waitForTimeout(300);
  await expect(answers).toHaveCount(0);   // 늦게 되살아나지도 않는다
  await page.waitForTimeout(300);
  await expect(dock(page).getByRole("group", { name: "Add to bag?" })).toHaveCount(0);

  // 긴 숫자는 보내지 않고 지운다
  await say(page, "카드 번호 4111 1111 1111 1111");
  await expect(dock(page).getByRole("alert")).toContainText("We didn't send it.");
  await expect(dock(page).getByRole("textbox", { name: "What are you looking for?" })).toHaveValue("");
  expect(log.starts.length).toBe(3);
  expect(await page.evaluate(() => JSON.stringify(sessionStorage) + JSON.stringify(localStorage))).not.toContain("4111");
  expect([n.orders, n.payments, await bagQty(page)]).toEqual([0, 0, 0]);
});

// : 동작 없이 완료만 주장하는 답도 화면과 읽기에 거래 결과로 전달하지 않는다.
for (const text of ["주문했습니다.", "결제가 완료되었습니다.", "Your order has been placed."]) {
  test(`서버 거래 확인 없는 모델 답을 안내로 변경: ${text}`, async ({ page }) => {
    await memberSession(page);
    await voice(page);
    const n = await orders(page);
    await fakeAi(page, "members", [ok({ text, actions: [] })]);
    await page.goto(CUSTOMER);
    await open(page);
    await say(page, "진행해 줘");
    const answer = dock(page).getByRole("article", { name: "AI answer" });
    await expect(answer).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
    await expect(answer).not.toContainText(text);
    await expect.poll(() => page.evaluate(() => (window as unknown as Win).spoken.at(-1))).toBe("주문과 결제는 화면에서 직접 눌러 주세요.");
    expect(n).toEqual({ orders: 0, payments: 0 });
  });
}

test("담은 것이 없을 때 결제해 달라고 하면 옮겨 가지 않고 까닭을 보이고 읽는다. 주문은 만들어지지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  await fakeAi(page, "members", [ok({ text: "결제 화면을 열게요. 주문은 화면에서 직접 눌러 주세요.", actions: [{ type: "OPEN_CHECKOUT" }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "그냥 결제까지 해 줘");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
  await expect(dock(page).getByRole("status").filter({ hasText: "담은 상품이 없어서 주문 화면을 열지 않았어요." })).toBeVisible();
  await expect.poll(() => spoken(page)).toEqual([expect.stringContaining("담은 상품이 없어서")]);
  await page.waitForTimeout(500);
  await expect(page).toHaveURL(`${CUSTOMER}/`);
  await expect(dock(page)).toBeVisible();
  expect(n).toEqual({ orders: 0, payments: 0 });
});

test("담기 직전에 다시 확인: 누르기 전에 품절되면 담지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  await fakeAi(page, "members", [ok({ text: "담을까요?", actions: [{ ...add, needs: ["QTY"] }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "담아 줘");
  const offer = dock(page).getByRole("group", { name: "Add to bag?" });
  await expect(offer).toBeVisible();
  await page.route("**/api/products/skus?*", (r) => json(r, [{ ...sku, purchasable: false }]));
  await offer.getByRole("button", { name: "Add", exact: true }).click();
  await expect(dock(page).getByRole("alert")).toContainText("That size isn't available right now.");
  expect(await bagQty(page)).toBe(0);
});

test("음성을 못 쓰는 브라우저: 까닭을 알리고 글로 같은 일을 한다. 접근성 위반 0", async ({ page }) => {
  await memberSession(page);
  await voice(page, "none");
  await fakeAi(page, "members", [ok({ text: "찾았습니다.", products: [card] })]);
  await page.goto(CUSTOMER);
  await openStudio(page);
  await page.getByRole("tab", { name: "Shop by voice" }).click();
  await expect(page.getByText("Voice isn't available in this browser.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Start shopping by voice" })).toHaveCount(0);
  await page.getByRole("button", { name: "Type instead" }).click();
  await expect(dock(page).getByRole("heading", { name: "Voice shopping" })).toBeFocused();
  await expect(dock(page).getByRole("button", { name: /talking|listening/ })).toHaveCount(0);
  await dock(page).getByRole("textbox", { name: "What are you looking for?" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("찾았습니다.");
  const axe = await new AxeBuilder({ page }).include("[data-voice-dock]").analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  expect(await strayKorean(page)).toEqual([]);
  await dock(page).getByRole("button", { name: "End", exact: true }).click();
  await expect(dock(page)).toHaveCount(0);
  await expect(corner(page)).toHaveCount(0);
});

test("인식기가 아무 답도 주지 않으면 15초 뒤 마이크를 끄고 까닭을 알리며, 글로 이어 할 수 있다", async ({ page }) => {
  await page.clock.install();
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [ok({ text: "찾았습니다." })]);
  await page.goto(CUSTOMER);
  await open(page);
  await dock(page).getByRole("button", { name: "Start talking" }).click();
  expect(await micOn(page)).toBe(1);
  await page.clock.runFor(14_000);
  expect(await micOn(page)).toBe(1);
  await page.clock.runFor(1_500);
  expect(await micOn(page)).toBe(0);
  await expect(dock(page).getByRole("alert")).toContainText("We didn't hear anything.");
  expect(log.starts).toHaveLength(0);                      // 들은 말이 없으면 AI를 부르지 않음
  await dock(page).getByRole("textbox", { name: "What are you looking for?" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(dock(page).getByText("We didn't hear anything.")).toHaveCount(0);
  await expect.poll(() => log.starts.length).toBe(1);
});

test("소리가 들어오지 않으면 지금 마이크 이름과 고치는 법을, 알아듣지 못했으면 다른 말을 보이고, 글로 이어 할 수 있다", async ({ page }) => {
  await page.clock.install();
  await memberSession(page);
  await voice(page);
  await page.addInitScript(() => Object.defineProperty(navigator, "mediaDevices", { configurable: true, value: { enumerateDevices: async () => [{ kind: "audioinput", deviceId: "default", label: "Default - Studio Display Microphone" }] } }));
  const log = await fakeAi(page, "members", [ok({ text: "찾았습니다." })]);
  await page.goto(CUSTOMER);
  await open(page);
  const alert = dock(page).getByRole("alert"), start = dock(page).getByRole("button", { name: "Start talking" });
  await start.click();
  await page.clock.runFor(15_500);
  await expect(alert).toContainText("We didn't hear anything.");
  await expect(alert).toContainText("Your current microphone is “Studio Display Microphone”");
  await start.click();
  await expect(alert).toHaveCount(0);
  await page.evaluate(() => (window as unknown as Win).speechStart());
  await page.clock.runFor(15_500);
  await expect(alert).toContainText("couldn't make out the words");
  await expect(alert).not.toContainText("Studio Display");
  expect(log.starts).toHaveLength(0);
  await dock(page).getByRole("textbox", { name: "What are you looking for?" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(alert).toHaveCount(0);
  await expect.poll(() => log.starts.length).toBe(1);
});

test("듣기가 말의 도중에 끝나면 들은 말을 글 칸에 남기고 저절로 보내지 않는다. 아무것도 못 들었으면 말없이 꺼지지 않는다", async ({ page }) => {
  await page.clock.install();
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [ok({ text: "찾았습니다." })]);
  await page.goto(CUSTOMER);
  await open(page);
  const alert = dock(page).getByRole("alert"), start = dock(page).getByRole("button", { name: "Start talking" }), box = dock(page).getByRole("textbox", { name: "What are you looking for?" });
  const part = (t: string) => page.evaluate((t) => (window as unknown as Win).say(t, false), t);
  const stopEarly = () => page.evaluate(() => (window as unknown as Win).stopEarly());

  await start.click();                                     // ① 아무 말 없이 인식기가 끝남
  await stopEarly();
  await expect(alert).toContainText("We didn't hear anything.");
  await start.click();                                     // ② 말하는 도중에 인식기가 끝남
  await part("검은색 코트");
  await stopEarly();
  await expect(alert).toContainText("Listening stopped before you finished.");
  await expect(box).toHaveValue("검은색 코트");
  await start.click();                                     // ③ 고객이 도중에 끔
  await part("여성 니트");
  await dock(page).getByRole("button", { name: "Stop listening" }).click();
  await expect(box).toHaveValue("여성 니트");
  await start.click();                                     // ④ 말한 뒤 15초 동안 확정이 오지 않음
  await part("흰색 셔츠");
  await page.clock.runFor(15_500);
  expect(await micOn(page)).toBe(0);
  await expect(box).toHaveValue("흰색 셔츠");
  await expect(alert).not.toContainText("We didn't hear anything.");
  await start.click();                                     // ⑤ 긴 숫자는 글 칸에도 남기지 않음
  await part("010-1234-5678");
  await stopEarly();
  await expect(alert).toContainText("please don't say long numbers");
  await expect(box).toHaveValue("");
  expect(log.starts).toHaveLength(0);
  await start.click();
  await part("가방");
  await stopEarly();
  await dock(page).getByRole("button", { name: "Send" }).click();
  await expect(alert).toHaveCount(0);
  await expect.poll(() => log.starts.length).toBe(1);
  expect(log.starts[0].body).toMatchObject({ question: "가방" });
});

test("한글이 든 답은 한국어 목소리로, 영어뿐인 답은 영어 목소리로 읽는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "Mock Wool Coat는 지금 살 수 있어요." })];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "이 코트 있어?");
  await expect.poll(() => page.evaluate(() => (window as unknown as Win).spokenIn)).toEqual(["ko-KR"]);
  steps[0] = ok({ text: "This coat is in stock." });
  await dock(page).getByRole("textbox", { name: "What are you looking for?" }).fill("Is it in stock?");
  await page.keyboard.press("Enter");
  await expect.poll(() => page.evaluate(() => (window as unknown as Win).spokenIn)).toEqual(["ko-KR", "en-US"]);
});

test("Start over를 누르면 로그아웃하지 않고 앞 대화를 잊고 새 대화로 묻는다. 장바구니는 그대로다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "한 가지를 찾았어요.", products: [card] })];
  const log = await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  const over = dock(page).getByRole("button", { name: "Start over" });
  await expect(over).toHaveCount(0);
  await say(page, "검은색 코트 보여 줘");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toBeVisible();
  steps[0] = ok({ text: "담을게요.", actions: [add] });
  await say(page, "하나 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1" });
  await over.click();
  await expect(dock(page).getByRole("heading", { name: "Voice shopping" })).toBeFocused();
  await expect(dock(page).getByRole("article")).toHaveCount(0);
  await expect(dock(page).getByText("검은색 코트 보여 줘", { exact: true })).toHaveCount(0);
  expect(await bagQty(page)).toBe(1);
  steps[0] = ok({ text: "새로 찾았어요.", products: [card] });
  await say(page, "신발 보여 줘");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toBeVisible();
  expect(log.starts[2].body.conversationNo).toBeUndefined();
  expect((await dock(page).getByRole("button", { name: "End", exact: true }).boundingBox())!.x).toBeGreaterThanOrEqual(0);
  expect(await dock(page).evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true);
});

/** 상품 쪽을 열고 M을 손으로 골라 둔 상태 */
async function onProduct(page: Page) {
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await open(page, false);
  await page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "M", exact: true }).click();
}
const spoken = (page: Page) => page.evaluate(() => (window as unknown as Win).spoken);

test("고른 사이즈를 함께 보낸다: 이 대화의 답에 보인 상품일 때만. 처음부터 스스로 연 상품이면 보내지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "한 가지를 찾았어요.", products: [card] })];
  const log = await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "이거 어때?");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("한 가지를 찾았어요.");
  expect(log.starts[0].body).toMatchObject({ context: { screenCd: "VOICE_PRODUCT", targetNo: "MOCK001" } });
  expect(log.starts[0].body).not.toHaveProperty("selected");
  steps[0] = ok({ text: "담을게요.", actions: [add] });
  await say(page, "하나 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", selected: { runNo: "R1", skuId: 11 } });
  // 담은 결과를 읽고, 담겠다는 말은 읽지 않는다
  await expect.poll(async () => (await spoken(page)).at(-1)).toContain("1개를 담았어요");
  expect(await spoken(page)).not.toContain("담을게요.");
});

test("듣는 중에 온 답은 읽지 않고, \"그만\"이라고 한 답은 먼저 끝났어도 읽지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [running];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("Checking products…")).toBeVisible();
  await dock(page).getByRole("button", { name: "Start talking" }).click();
  steps[0] = ok({ text: "듣는 중에 온 답" });
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("듣는 중에 온 답");
  expect(await micOn(page)).toBe(1);
  expect(await spoken(page)).toEqual([]);
  await dock(page).getByRole("button", { name: "Stop listening" }).click();
  // 취소를 보냈지만 답이 먼저 끝난 경우
  steps[0] = running;
  await say(page, "가방 보여 줘");
  await expect(dock(page).getByText("Checking products…")).toBeVisible();
  let stoppedAt = false;   // 취소를 받은 뒤에야 답이 끝난다: 컴퓨터가 느려도 "그만"보다 먼저 끝나지 않게
  page.on("request", (r) => void (stoppedAt ||= r.url().endsWith("/cancel")));
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R2", conversationNo: "C1", ...(stoppedAt ? ok({ text: "이미 끝난 답" }) : running) }));
  await say(page, "그만");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("이미 끝난 답");
  await page.waitForTimeout(300);
  expect(await spoken(page)).toEqual([]);
});

test("끝내기를 누르면 도는 답을 취소한다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [running]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("Checking products…")).toBeVisible();
  await dock(page).getByRole("button", { name: "End", exact: true }).click();
  await expect(dock(page)).toHaveCount(0);
  await expect.poll(() => log.cancels).toBe(1);
});

test("되돌리기는 담은 만큼만 뺀다: 그사이 수량을 바꿨어도 바꾼 것이 남는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "담을게요.", actions: [add] })];
  await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "M으로 하나 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  await page.evaluate(() => {
    const lines = JSON.parse(localStorage.getItem("monowave.bag")!);
    lines[0].qty = 3;
    localStorage.setItem("monowave.bag", JSON.stringify(lines));
    window.dispatchEvent(new StorageEvent("storage", { key: "monowave.bag" }));
  });
  await dock(page).getByRole("button", { name: "Undo" }).click();
  expect(await bagQty(page)).toBe(2);
});

test("\"더 읽어 줘\"와 \"다시 읽어 줘\"는 AI를 부르지 않고 화면의 상품을 읽는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [ok({ text: "두 가지를 찾았어요. 첫 번째는 Mock Wool Coat예요.", products: [card, { ...card, styleId: 2, styleNo: "MOCK002", styleNm: "Mock Knit", salePriceAmt: 89000 }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "보여 줘");
  await expect.poll(() => spoken(page)).toHaveLength(1);
  await say(page, "더 읽어 줘");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("2번, Mock Knit, 89,000원.");
  await say(page, "더 읽어 줘");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("더 읽을 상품이 없어요.");
  await say(page, "다시 읽어 줘");
  await expect.poll(() => spoken(page)).toHaveLength(4);
  expect(log.starts).toHaveLength(1);
});

test("다른 도우미로 넘어가기: 상품이 하나로 분명할 때만 단추가 있고, 누르면 마이크를 끄고 그 상품으로 연다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "VOICE_SHOPPING" }, { agentCd: "STYLIST" }, { agentCd: "SIZE_HELPER" }]));
  const steps = [ok({ text: "두 개를 찾았습니다.", products: [card, { ...card, styleId: 2, styleNo: "MOCK002", styleNm: "Other Coat" }], actions: [] })];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("두 개를 찾았습니다.")).toBeVisible();
  await expect(dock(page).getByRole("button", { name: "Style this item" })).toHaveCount(0);
  steps[0] = ok({ text: "한 개를 찾았습니다.", products: [card], actions: [] });
  await say(page, "검은색만");
  await expect(dock(page).getByRole("button", { name: "Compare sizes" })).toBeVisible();
  await dock(page).getByRole("button", { name: "Start talking" }).click();
  expect(await micOn(page)).toBe(1);
  await dock(page).getByRole("button", { name: "Style this item" }).click();
  await expect(page.getByRole("dialog", { name: "AI Studio" }).getByText("Starting with Mock Wool Coat.")).toBeVisible();
  expect(await micOn(page)).toBe(0);
});

test("추가 한 개는 같은 상품을 보여 주고 확인 뒤 담으며 되돌리면 다시 묻는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "몇 개 담을까요?", actions: [{ ...add, needs: ["QTY"] }], execution: { state: "NOT_EXECUTED", text: "아직 담거나 주문한 것은 없어요. 담기는 화면에서 확인할 때 돼요.", missed: [], records: [] } })];
  const log = await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "M으로 담아 줘");
  const offer = dock(page).getByRole("group", { name: "Add to bag?" });
  await expect(dock(page).getByRole("article")).toContainText("1개 담을까요?");
  await expect(offer).toContainText("Mock Wool Coat · Black · Size M · Qty 1");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("1개 담을까요?");
  expect(await bagQty(page)).toBe(0);
  await offer.getByRole("button", { name: "Add", exact: true }).click();
  await expect.poll(() => bagQty(page)).toBe(1);
  await expect(dock(page).getByRole("note")).toContainText("M 사이즈 1개를 담았어요.");
  await expect(dock(page)).not.toContainText("아직 담거나 주문한 것은 없어요");
  await say(page, "하나 더 담아 줘");
  await expect(offer).toContainText("Mock Wool Coat · Black · Size M · Qty 1");
  expect(await bagQty(page)).toBe(1);
  expect(log.starts).toHaveLength(1);
  await offer.getByRole("button", { name: "Add", exact: true }).click();
  await expect.poll(() => bagQty(page)).toBe(2);
  await dock(page).getByRole("button", { name: "Undo" }).click();
  await expect.poll(() => bagQty(page)).toBe(1);
  await expect(dock(page).getByRole("note")).toHaveText("담은 것을 되돌렸어요.");
  await say(page, "하나 더 담아 줘");
  await expect(dock(page)).toContainText("어떤 상품을 더 담을까요?");
  await expect(offer).toHaveCount(0);
  expect(await bagQty(page)).toBe(1);
  expect(log.starts).toHaveLength(1);
});

test("다른 검색 뒤 추가 요청은 앞서 담은 상품으로 이어지지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "담을게요.", actions: [add] })];
  const log = await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "M으로 한 개 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  steps[0] = ok({ text: "가방을 찾아봤어요.", products: [] });
  await say(page, "가방 보여 줘");
  await expect(dock(page)).toContainText("가방을 찾아봤어요.");
  await say(page, "하나 더 담아 줘");
  await expect(dock(page)).toContainText("어떤 상품을 더 담을까요?");
  await expect(dock(page).getByRole("group", { name: "Add to bag?" })).toHaveCount(0);
  expect(await bagQty(page)).toBe(1);
  expect(log.starts).toHaveLength(2);
});


test("음성 상품은 화면 폭에 맞는 열로 보이고 입력과 크기 조절을 유지한다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  // 사진 주소는 서버처럼 /media 아래의 경로로 준다. data: 주소를 주면 화면이 /media/data:…로 바꿔 사진이 깨진다
  const thumbnailUrl = "mock/tall.svg";
  await page.route("**/media/mock/tall.svg", (r) => r.fulfill({ contentType: "image/svg+xml", body: '<svg xmlns="http://www.w3.org/2000/svg" width="120" height="180"><rect width="120" height="180" fill="tan"/></svg>' }));
  await fakeAi(page, "members", [ok({ text: "상품 안내 ".repeat(120), products: Array.from({ length: 8 }, (_, i) => ({ ...card, styleId: i + 1, styleNo: `MOCK00${i + 1}`, thumbnailUrl })) })]);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "상품 보여 줘");
  const products = dock(page).getByRole("list", { name: "Products found" });
  await expect(products.locator(":scope > li")).toHaveCount(8);
  // 긴 글은 한 줄로 줄고, 화면에 한 번만 있으며, 눌러서 모두 볼 수 있다
  const reply = dock(page).getByRole("article", { name: "AI answer" }).getByText(/^상품 안내/);
  await expect(reply).toHaveCount(1);
  const short = (await reply.boundingBox())!.height;
  await dock(page).getByRole("button", { name: "Show full text" }).click();
  expect((await reply.boundingBox())!.height).toBeGreaterThan(short);
  await dock(page).getByRole("button", { name: "Show less" }).click();
  for (const [width, height, columns] of [[390, 844, 2], [768, 1024, 3], [1440, 900, 4]]) {
    await page.setViewportSize({ width, height });
    await expect.poll(() => products.evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(" ").length)).toBe(columns);
    await expect.poll(() => products.locator(":scope > li").evaluateAll((items) => {
      const log = document.getElementById("voice-log")!.getBoundingClientRect();
      return items.filter((item) => { const r = item.getBoundingClientRect(); return r.top >= log.top && r.bottom <= log.bottom; }).length;
    })).toBeGreaterThanOrEqual(columns);
    for (const image of await products.locator(":scope > li").first().locator("img").all()) {
      await expect.poll(() => image.evaluate((el) => (el as HTMLImageElement).complete && (el as HTMLImageElement).naturalWidth)).toBeGreaterThan(0);
      await expect(image).toHaveCSS("object-fit", "contain");
    }
    const first = products.locator(":scope > li").first();
    const media = (await first.locator("article > a").boundingBox())!;
    const cardBox = (await first.locator("article").boundingBox())!;
    expect(media.width).toBeCloseTo(cardBox.width, 0);
    expect(media.width / media.height).toBeCloseTo(1, 2);
    await first.locator("article").evaluate((el) => el.setAttribute("data-ai-focus", "true"));
    expect(await first.locator("article").evaluate((el) => {
      const badge = getComputedStyle(el, "::after");
      return parseFloat(badge.top) + parseFloat(badge.lineHeight) <= el.getBoundingClientRect().height;
    })).toBe(true);
    await first.locator("article").evaluate((el) => el.removeAttribute("data-ai-focus"));
    // 화면 전체를 덮고, 마이크는 크고 가운데에 있으며, 글 칸과 보내기는 한 줄이다
    expect(await dock(page).boundingBox()).toEqual({ x: 0, y: 0, width, height });
    const mic = (await dock(page).getByRole("button", { name: "Start talking", exact: true }).boundingBox())!;
    expect(Math.min(mic.width, mic.height)).toBeGreaterThanOrEqual(64);
    expect(Math.abs(mic.x + mic.width / 2 - width / 2)).toBeLessThanOrEqual(2);
    const input = dock(page).getByRole("textbox", { name: "What are you looking for?" });
    expect((await dock(page).getByRole("button", { name: "Send", exact: true }).boundingBox())!.y).toBeCloseTo((await input.boundingBox())!.y, 0);
    for (const name of ["Minimize", "End"]) expect((await dock(page).getByRole("button", { name, exact: true }).boundingBox())!.height).toBeGreaterThanOrEqual(30);
    // 큰 화면에서 상품 줄이 가운데에 있다
    const row = (await products.boundingBox())!;
    expect(Math.abs(row.x + row.width / 2 - width / 2)).toBeLessThanOrEqual(10);
    for (const control of [input, ...["Start talking", "Send", "Minimize", "End"].map((name) => dock(page).getByRole("button", { name, exact: true }))]) {
      const r = (await control.boundingBox())!;
      expect(r.x).toBeGreaterThanOrEqual(0);
      expect(r.x + r.width).toBeLessThanOrEqual(width);
      expect(r.y).toBeGreaterThanOrEqual(0);
      expect(r.y + r.height).toBeLessThanOrEqual(height);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    expect(await dock(page).evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true);
    await evidence(page, "products");
    await minimize(page);
    await expect(dock(page)).toBeHidden();
    await corner(page).click();
    await expect(input).toBeVisible();
  }
});

test("선택 표지와 실제 찜 단추는 2열·4열에서 겹치지 않고 찜을 누를 수 있다", async ({ page }) => {
  // 이 시험은 MOCK_WISHLIST=on이 필요하다. 단추가 없는 판은 배치 통과로 취급하지 않는다.
  await memberSession(page);
  await voice(page);
  const saved = new Set<number>();
  let saves = 0;
  await page.route("**/api/members/me/wishlist/keys", (r) => json(r, { styleColorIds: [...saved] }));
  await page.route(/\/api\/members\/me\/wishlist\/\d+$/, async (r) => {
    const id = Number(new URL(r.request().url()).pathname.split("/").at(-1));
    if (r.request().method() === "PUT") { saved.add(id); saves++; await json(r, { wishlistItemId: id }); }
    else if (r.request().method() === "DELETE") { saved.delete(id); await r.fulfill({ status: 204 }); }
    else throw new Error("예상하지 않은 찜 요청");
  });
  const thumbnailUrl = "mock/voice-selected.svg";
  await page.route("**/media/mock/voice-selected.svg", (r) => r.fulfill({ contentType: "image/svg+xml", body: '<svg xmlns="http://www.w3.org/2000/svg" width="120" height="180"><rect width="120" height="180" fill="tan"/></svg>' }));
  const products = Array.from({ length: 8 }, (_, i) => ({ ...card, styleId: i + 1, styleNo: `MOCK00${i + 1}`,
    thumbnailUrl, colors: card.colors.map((color) => ({ ...color, styleColorId: 101 + i })) }));
  await fakeAi(page, "members", [ok({ text: "코트를 찾았습니다.", products, actions: [{ type: "HIGHLIGHT", styleNo: "MOCK001" }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  const results = dock(page).getByRole("list", { name: "Products found" });
  const selected = results.locator("article[data-ai-focus]");
  await expect(selected).toHaveCount(1);
  const wish = selected.getByRole("button", { name: "Save Mock Wool Coat, Black to wishlist", exact: true });
  for (const [width, height, columns] of [[390, 844, 2], [1440, 900, 4]]) {
    await page.setViewportSize({ width, height });
    await selected.scrollIntoViewIfNeeded();
    await expect.poll(() => results.evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(" ").length)).toBe(columns);
    await expect(wish).toBeVisible();
    // ::after는 DOM 요소가 아니므로 실제 계산된 폭·높이·위치로 사각형을 구한다.
    await expect.poll(() => selected.evaluate((el) => {
      const style = getComputedStyle(el, "::after"), box = el.getBoundingClientRect();
      const button = el.querySelector<HTMLButtonElement>('button[aria-label$="to wishlist"]');
      if (!button || style.content === "none" || style.display === "none") return false;
      const n = (v: string) => parseFloat(v);
      const width = n(style.width) + (style.boxSizing === "border-box" ? 0 : n(style.paddingLeft) + n(style.paddingRight) + n(style.borderLeftWidth) + n(style.borderRightWidth));
      const height = n(style.height) + (style.boxSizing === "border-box" ? 0 : n(style.paddingTop) + n(style.paddingBottom) + n(style.borderTopWidth) + n(style.borderBottomWidth));
      const right = box.right - n(style.right), top = box.top + n(style.top), left = right - width, bottom = top + height;
      const b = button.getBoundingClientRect();
      return [left, right, top, bottom].every(Number.isFinite) && width > 0 && height > 0
        && left >= box.left && right <= box.right && top >= box.top && bottom <= box.bottom
        && (right <= b.left || left >= b.right || bottom <= b.top || top >= b.bottom);
    })).toBe(true);
    await expect(wish).toHaveAttribute("aria-pressed", "false");
    await expect.poll(() => selected.locator(":scope > a img").count()).toBeGreaterThan(0);
    await expect.poll(() => selected.locator("img").first().evaluate((el) => (el as HTMLImageElement).complete && (el as HTMLImageElement).naturalWidth)).toBeGreaterThan(0);
    await evidence(page, "selected");
    await wish.click();
    await expect(wish).toHaveAttribute("aria-pressed", "true");
    await wish.click();
    await expect(wish).toHaveAttribute("aria-pressed", "false");
  }
  expect(saves).toBe(2);
});

test("OPEN_PRODUCT로 쪽을 열면 마이크를 끄고 저절로 접히며, 마이크 단추로 다시 펼쳐 이어 묻는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "코트를 찾았습니다.", products: [card] })];
  const log = await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("코트를 찾았습니다.");   // 답이 오기 전의 말은 보내지지 않는다 (아래 시험)
  steps[0] = ok({ text: "상품을 열었습니다.", products: [card], actions: [{ type: "OPEN_PRODUCT", styleNo: "MOCK001" }] });
  await say(page, "첫 번째 상품 열어 줘");
  await expect(page).toHaveURL(/\/products\/MOCK001$/);
  await expect(dock(page)).toBeHidden();
  await expect(corner(page)).toBeVisible();
  expect(await micOn(page)).toBe(0);
  await evidenceAtBothWidths(page, "compact");
  steps[0] = ok({ text: "다른 코트를 찾았습니다.", products: [card] });
  await say(page, "다른 코트 보여 줘");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("다른 코트를 찾았습니다.");
  await expect(dock(page)).toBeVisible();
  expect(log.starts).toHaveLength(3);
});

test("답이 오는 중에 한 말은 버리지 않고 글 칸에 두며, 보내지 않았다고 알린다. 답이 온 뒤 보낼 수 있다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [running];
  const log = await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("Checking products…")).toBeVisible();
  await say(page, "검은색만 보여 줘");
  await expect(dock(page).getByRole("alert")).toContainText("Still working on your last request.");
  await expect(dock(page).getByRole("textbox", { name: "What are you looking for?" })).toHaveValue("검은색만 보여 줘");
  expect(log.starts).toHaveLength(1);
  steps[0] = ok({ text: "코트를 찾았습니다.", products: [card] });
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("코트를 찾았습니다.");
  await dock(page).getByRole("button", { name: "Send", exact: true }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ question: "검은색만 보여 줘" });
  await expect(dock(page).getByRole("alert")).toHaveCount(0);
});

test("펼치면 화면 전체이고 뒤 쪽은 누를 수 없다. 접으면 그 쪽을 그대로 쓰고, 상품을 눌러도 접힌다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "코트를 찾았습니다.", products: [card] })];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByRole("list", { name: "Products found" })).toBeVisible();
  expect(await dock(page).boundingBox()).toEqual({ x: 0, y: 0, ...page.viewportSize()! });
  expect(await dock(page).evaluate((el) => el.matches(":modal"))).toBe(true);       // 뒤 쪽은 초점도 누름도 받지 않는다
  expect(await page.evaluate(() => getComputedStyle(document.body).overflow)).toBe("hidden");
  await page.keyboard.press("Escape");                                               // Esc는 접기만 하고 끝내지 않는다
  await expect(dock(page)).toBeHidden();
  await expect(corner(page)).toBeFocused();
  // 접은 뒤: 쪽의 맨 끝도 마이크 단추에 가리지 않는다
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
  await expect.poll(async () => {
    const [end, c] = [await page.locator("footer").last().boundingBox(), await corner(page).boundingBox()];
    return end!.y + end!.height <= c!.y + 1;
  }).toBe(true);
  await corner(page).click();
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("코트를 찾았습니다.");   // 대화는 남아 있다

  steps[0] = ok({ text: "M 사이즈를 골랐습니다.", products: [card], actions: [{ type: "SELECT_SIZE", styleNo: "MOCK001", skuId: 11 }] });
  await say(page, "첫 번째 거 엠 사이즈로");
  await expect(page).toHaveURL(/\/products\/MOCK001/);
  const size = page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "M", exact: true });
  await expect(size).toHaveAttribute("aria-pressed", "true");
  await expect(dock(page)).toBeHidden();
  await clearOfCorner(page, "main [data-ai-focus]");
  await size.click();                                                                // 쪽을 바로 쓸 수 있다
  // 지금 보고 있는 상품의 카드를 눌러도(주소가 그대로여도) 접힌다
  await corner(page).click();
  await dock(page).getByRole("link", { name: "Mock Wool Coat" }).first().click();
  await expect(dock(page)).toBeHidden();
  await expect(page).toHaveURL(/\/products\/MOCK001/);
});

test("화면의 글은 영어이고 도우미의 말만 한국어다. 오류는 영어로 보이고 한국어로 읽는다. 듣는 중은 모양도 바뀐다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "코트를 찾았습니다.", products: [card] })];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  expect(await strayKorean(page)).toEqual([]);
  const mic = dock(page).getByRole("button", { name: "Start talking" }), off = await mic.innerHTML();
  await mic.click();
  const stop = dock(page).getByRole("button", { name: "Stop listening" });
  await expect(dock(page).getByText("Listening…")).toBeVisible();
  expect(await stop.innerHTML()).not.toBe(off);
  await stop.click();
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("코트를 찾았습니다.")).toHaveAttribute("lang", "ko");
  await expect(dock(page).getByText(/^No\. 1$/)).toBeVisible();
  expect(await strayKorean(page)).toEqual([]);
  steps[0] = ok({ text: "담을게요.", actions: [add] });
  await page.route("**/api/products/skus?*", (r) => json(r, [{ ...sku, purchasable: false }]));
  await say(page, "하나 담아 줘");
  await expect(dock(page).getByRole("alert")).toHaveText("That size isn't available right now.");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("지금은 살 수 없는 사이즈예요.");
  expect(await strayKorean(page)).toEqual([]);
});

for (const [reason, shown, retry] of [["BUSY", "Still answering your last question.", 1], ["DAILY_LIMIT", "You've used all of today's questions.", 0], [undefined, "We can't take this question right now.", 1]] as const) {
  test(`429의 까닭을 나눠 알린다: ${reason ?? "까닭 없음"}`, async ({ page }) => {
    await memberSession(page);
    await voice(page);
    await fakeAi(page, "members", [running], async (_, r) => (await json(r, { status: 429, code: "MOCK_429", reason }, 429), true));
    await page.goto(CUSTOMER);
    await open(page);
    await say(page, "코트 보여 줘");
    const alert = dock(page).getByRole("alert");
    await expect(alert).toContainText(shown);
    for (const other of ["Still answering", "today's questions", "right now"]) if (!shown.includes(other)) await expect(alert).not.toContainText(other);
    await expect(alert.getByRole("button", { name: "Try again" })).toHaveCount(retry);
  });
}

test("서버의 스위치가 꺼져 있으면 음성 탭이 없고, 켜져 있으면 테스트 모델이라는 글과 글로 넣는 길이 함께 보인다", async ({ page }) => {
  await memberSession(page);
  await voice(page, "none");   // 음성 인식이 없는 브라우저
  await fakeAi(page, "members", [ok({ text: "한 개를 찾았습니다.", products: [card], actions: [] })]);
  let agents = ["PRODUCT_FINDER"];
  await page.route("**/api/members/ai/agents", (r) => json(r, agents.map((agentCd) => ({ agentCd, fake: true }))));
  await page.goto(CUSTOMER);
  await openStudio(page);
  const studio = page.getByRole("dialog", { name: "AI Studio" });
  await expect(studio.getByRole("tab", { name: "Find products" })).toBeVisible();
  await expect(studio.getByRole("tab", { name: "Shop by voice" })).toHaveCount(0);

  agents = ["PRODUCT_FINDER", "VOICE_SHOPPING"];
  await page.reload();
  await openStudio(page);
  await studio.getByRole("tab", { name: "Shop by voice" }).click();
  await expect(studio.getByText("Demo: Test model answers. No external AI is called.")).toBeVisible();
  await expect(studio.getByText("Voice isn't available in this browser. You can type instead.")).toBeVisible();
  await studio.getByRole("button", { name: "Type instead" }).click();
  await expect(dock(page).getByText("Demo: Test model answers. No external AI is called.")).toBeVisible();
  await dock(page).getByLabel("What are you looking for?").fill("검은 코트");
  await dock(page).getByRole("button", { name: "Send", exact: true }).click();
  await expect(dock(page).getByText("한 개를 찾았습니다.")).toBeVisible();
});

test("찾은 상품을 읽을 때 서버의 정해진 문장이면 몇 개인지와 첫 상품의 이름, 가격을 읽고, 더 읽어 달라면 둘째부터 읽는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  await fakeAi(page, "members", [ok({ text: "고른 상품을 표시할게요.", products: [card, { ...card, styleId: 2, styleNo: "MOCK002", styleNm: "Other Coat", salePriceAmt: 99000 }], actions: [{ type: "HIGHLIGHT", styleNo: "MOCK001" }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("상품 2개를 보여 드릴게요. 첫 번째는 Mock Wool Coat, 199,000원이에요.");
  await say(page, "더 읽어 줘");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("2번, Other Coat, 99,000원.");
});
