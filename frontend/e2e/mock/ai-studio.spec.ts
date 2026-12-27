import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { parseAiStudio } from "../../customer/src/config/aiStudio";
import { submitLogin, openStudio } from "../lib/ui";
import { CUSTOMER, json, memberSession } from "./lib";

test("열림 설정: 적지 않은 서비스와 모르는 이름·값은 닫힌다", () => {
  expect(parseAiStudio(undefined)).toEqual({});
  expect(parseAiStudio("off")).toEqual({});
  expect(parseAiStudio("find=demo, style=open")).toEqual({ find: "demo", style: "open" });
  expect(parseAiStudio("find,size=on,photo=OPEN,robot=open,voice=open=x,toString=open")).toEqual({});
});

// 배포 설정으로 빌드한 판은 as-deployed.spec.ts가 본다
test.beforeEach(() => test.skip(["off", "find=demo"].includes(process.env.MOCK_AI_STUDIO ?? ""), "다섯 서비스를 연 판에서만"));

test("메뉴는 한 번만 보인다: PC는 분류 줄의 끝, 휴대폰은 메뉴를 열지 않아도 보이는 오른쪽 위", async ({ page }, info) => {
  await memberSession(page);
  await page.goto(CUSTOMER);
  const link = page.getByRole("link", { name: "AI STUDIO", exact: true });
  await expect(link).toHaveCount(1);
  const mobile = info.project.name.endsWith("mobile");
  await expect(page.getByRole("navigation", { name: mobile ? "Account and bag" : "Main" }).getByRole("link", { name: "AI STUDIO" })).toBeVisible();
  if (mobile) {
    await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();
    await page.setViewportSize({ width: 360, height: 740 });
    const row = await page.getByRole("navigation", { name: "Account and bag" }).evaluate((e) => ({ left: e.getBoundingClientRect().left, tall: e.getBoundingClientRect().height, over: document.documentElement.scrollWidth - innerWidth }));
    expect(row.left).toBeGreaterThanOrEqual(0);
    expect(row.tall).toBeLessThan(30);   // 한 줄
    expect(row.over).toBeLessThanOrEqual(0);
  }
  await link.click();
  await expect(page).toHaveURL(`${CUSTOMER}/ai-studio`);
  await expect(link).toHaveAttribute("aria-current", "page");
});

test("로그인했던 브라우저: 로그인 확인이 끝나도 휴대폰의 AI STUDIO가 밀리지 않고, 확인하는 동안 눌러도 옮겨 간다", async ({ page }, info) => {
  test.skip(!info.project.name.endsWith("mobile"), "PC의 AI STUDIO는 분류 줄에 있어 밀리지 않는다");
  await memberSession(page);
  await page.goto(CUSTOMER);
  const out = page.getByRole("button", { name: "Sign out" }), link = page.getByRole("link", { name: "AI STUDIO", exact: true });
  await expect(out).toBeVisible();
  let release = () => {};
  const held = new Promise<void>((ok) => (release = ok));
  await page.route("**/api/members/token/refresh", async (r) => (await held, await json(r, { accessToken: "t", identityReverificationRequired: false })));
  const asked = page.waitForRequest("**/api/members/token/refresh");
  await page.reload();
  await asked;                                             // 화면이 붙었고 로그인 확인은 아직 끝나지 않음
  await expect(out).toHaveCount(0);
  await page.evaluate(() => document.fonts.ready.then(() => new Promise((ok) => requestAnimationFrame(() => requestAnimationFrame(ok)))));
  const before = (await link.boundingBox())!.x;
  release();
  await expect(out).toBeVisible();
  expect(Math.abs((await link.boundingBox())!.x - before)).toBeLessThan(1);

  await page.unroute("**/api/members/token/refresh");
  await page.route("**/api/members/token/refresh", async (r) => { await new Promise((ok) => setTimeout(ok, 1_500)); await json(r, { accessToken: "t", identityReverificationRequired: false }); });
  const again = page.waitForRequest("**/api/members/token/refresh");
  await page.reload();
  await again;
  await link.click();
  await expect(page).toHaveURL(`${CUSTOMER}/ai-studio`);
});

test("허브: 다섯 서비스와 시험용 답 표시를 보이고, 서버가 열지 않은 서비스에는 단추가 없다. 접근성 위반 0, 넘침 0", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER", fake: true }]));
  await page.goto(`${CUSTOMER}/ai-studio`);
  const card = (name: string) => page.getByRole("main").getByRole("listitem").filter({ has: page.getByRole("heading", { name }) });
  await expect(card("AI Product Finder").getByRole("button", { name: "Find products" })).toBeEnabled();
  await expect(page.getByText("Sign in to use AI services.", { exact: false })).toHaveCount(0);
  await expect(card("AI Product Finder")).toContainText("Demo");
  await expect(card("AI Size Advisor").getByRole("link", { name: "Choose a product" })).toHaveAttribute("href", "/category");
  await expect(card("AI Size Advisor")).toContainText("Your numbers aren’t sent to AI.");
  for (const name of ["AI Stylist", "AI Visual Search", "AI Voice Shopping"]) {
    await expect(card(name)).toContainText("Coming soon");
    await expect(card(name)).toContainText("Not available yet");
    await expect(card(name).getByRole("button")).toHaveCount(0);
  }
  await expect(page.getByText("Demo: Test model answers. No external AI is called.")).toBeVisible();
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  expect((await new AxeBuilder({ page }).include("main").include("header").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
});

const TEST_MODEL = /Test model|No external AI/;
for (const [name, agents] of [
  ["실제 모델", [{ agentCd: "PRODUCT_FINDER", fake: false }, { agentCd: "VOICE_SHOPPING", fake: false }]],
  ["값이 없음", [{ agentCd: "PRODUCT_FINDER" }, { agentCd: "VOICE_SHOPPING" }]],
  ["하나만 테스트 모델", [{ agentCd: "PRODUCT_FINDER", fake: false }, { agentCd: "VOICE_SHOPPING", fake: true }]],
] as const)
  test(`외부 AI를 부르지 않는다는 말은 서버가 그렇다고 할 때만 쓴다: ${name}`, async ({ page }) => {
    await page.addInitScript(() => { for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(window, k, { configurable: true, value: undefined }); });
    await memberSession(page);
    await page.route("**/api/members/ai/agents", (r) => json(r, agents));
    await page.goto(`${CUSTOMER}/ai-studio`);
    const start = page.getByRole("main").getByRole("button", { name: "Start talking", exact: true });
    await expect(start).toBeEnabled();
    await expect(page.getByRole("main").getByText(TEST_MODEL)).toHaveCount(0);
    await start.click();
    const d = page.getByRole("dialog", { name: "AI Studio" }), count = agents[1] && "fake" in agents[1] && agents[1].fake ? 1 : 0;
    await expect(d.getByRole("button", { name: "Type instead" })).toBeVisible();
    await expect(d.getByText(TEST_MODEL)).toHaveCount(count);
    await d.getByRole("button", { name: "Type instead" }).click();
    const dock = page.getByRole("dialog", { name: "Voice shopping" });
    await expect(dock).toBeVisible();
    await expect(dock.getByText(TEST_MODEL)).toHaveCount(count);
  });

test("로그인 전에는 테스트 모델이라고 적지 않는다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.goto(`${CUSTOMER}/ai-studio`);
  await expect(page.getByText("Sign in to use AI services.", { exact: false })).toBeVisible();
  await expect(page.getByText(TEST_MODEL)).toHaveCount(0);
});

test("화면은 다섯을 열었지만 서버가 사이즈와 스타일을 숨긴 동안: 치수 비교는 되고 AI 물음과 스타일 단추는 없다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, ["PRODUCT_FINDER", "VOICE_SHOPPING", "IMAGE_PRODUCT_FINDER"].map((agentCd) => ({ agentCd, fake: false }))));
  await page.route("**/api/products/MOCK001", (r) => json(r, { styleNo: "MOCK001", styleNm: "Mock Wool Coat", colors: [], sizeMeasurementJson: JSON.stringify({ M: { CHEST_WIDTH: 57 } }) }));
  await page.goto(`${CUSTOMER}/ai-studio`);
  const card = (name: string) => page.getByRole("main").getByRole("listitem").filter({ has: page.getByRole("heading", { name }) });
  await expect(card("AI Product Finder").getByRole("button")).toBeEnabled();   // 목록을 읽은 뒤
  await expect(card("AI Stylist")).toContainText("Not available yet");
  await expect(card("AI Stylist").getByRole("button")).toHaveCount(0);
  await expect(card("AI Size Advisor").getByRole("link", { name: "Choose a product" })).toBeVisible();
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await page.getByRole("button", { name: "Find my size" }).click();
  const d = page.getByRole("dialog", { name: "AI Studio" });
  await expect(d.getByRole("tab", { name: "Find products" })).toBeVisible();
  await expect(d.getByRole("tab", { name: "Style me" })).toHaveCount(0);
  await expect(d.getByRole("radio", { name: "Clothes I own, laid flat" })).toBeVisible();
  await expect(d.getByRole("heading", { name: "About this item" })).toHaveCount(0);
  await expect(d.getByLabel("Or ask in your own words")).toHaveCount(0);
  await page.keyboard.press("Escape");
  await expect(page.getByRole("button", { name: "Find my size" })).toBeVisible();
  await expect(page.getByRole("button", { name: /Style this item/ })).toHaveCount(0);
});

test("서버 목록을 읽지 못하면 알리고 AI 단추를 모두 뺀다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, {}, 503));
  await page.goto(`${CUSTOMER}/ai-studio`);
  await expect(page.getByRole("main").getByRole("alert")).toContainText("can't load AI services");
  await expect(page.getByRole("main").getByRole("button")).toHaveCount(0);
});

test("카드마다 맞는 화면이 열리고, 닫으면 누른 단추로 초점이 돌아온다", async ({ page }) => {
  // 시험용 Chromium은 음성 언어 묶음을 물으면 스스로 꺼진다. 음성은 voice-ui 시험이 따로 본다
  await page.addInitScript(() => { for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(window, k, { configurable: true, value: undefined }); });
  await memberSession(page);
  await page.goto(`${CUSTOMER}/ai-studio`);
  const d = page.getByRole("dialog", { name: "AI Studio" });
  for (const [action, tab] of [["Find products", "Find products"], ["Style an outfit", "Style me"], ["Search with a photo", "Find products"], ["Start talking", "Shop by voice"]]) {
    const b = page.getByRole("main").getByRole("button", { name: action, exact: true });
    await b.click();
    await expect(d.getByRole("tab", { name: tab })).toHaveAttribute("aria-selected", "true");
    await page.keyboard.press("Escape");
    await expect(d).toBeHidden();
    await expect(b).toBeFocused();
  }
});

test("로그인하지 않고 누르면 로그인한 뒤 고른 서비스가 열리고, 새로고침해도 다시 열리지 않는다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.route("**/api/members/login", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.goto(CUSTOMER);
  await openStudio(page, "Style an outfit");
  await submitLogin(page, "a@example.com", "Test1234!", page.locator("dialog[open]"));
  const d = page.getByRole("dialog", { name: "AI Studio" });
  await expect(d.getByRole("tab", { name: "Style me" })).toHaveAttribute("aria-selected", "true");
  await expect(page).toHaveURL(`${CUSTOMER}/ai-studio`);
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.reload();
  await expect(page.getByRole("main").getByRole("button", { name: "Style an outfit" })).toBeEnabled();
  await expect(d).toBeHidden();
});

// 화면 사진 (검토용)
if (process.env.SHOTS)
  test("화면 사진", async ({ page }, info) => {
    await memberSession(page);
    const shot = (name: string, fullPage = true) => page.screenshot({ path: `${process.env.SHOTS}/${name}_${info.project.name}.png`, fullPage });
    await page.goto(CUSTOMER);
    await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();
    await shot("AI_STUDIO_1_메인", false);
    await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }]));
    await page.goto(`${CUSTOMER}/ai-studio`);
    await expect(page.getByRole("button", { name: "Find products" })).toBeEnabled();
    await shot("AI_STUDIO_2_허브");
  });
