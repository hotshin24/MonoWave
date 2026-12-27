import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

 
// 글 칸은 서버의 도우미 목록에 typed: true가 있을 때만 보인다

const MARK = "57.3";   // 눈에 띄는 치수: 묻는 요청의 본문 말고는 어디에도 나오면 안 된다
const parts = [{ code: "CHEST_WIDTH", name: "Chest" }];
const compared = { part: "CHEST_WIDTH", measuredOn: "GARMENT", ask: null, rows: [{ size: "M", piece: null, garmentCm: 57, roomCm: null, differenceCm: -0.3, inStock: true }] };
type Reply = { status?: number; body: unknown };
const TOPIC = "Your words weren't sent to AI. We asked it only about: fit.";
const run = (n: number): Reply => ({ status: 202, body: { kind: "AI", message: TOPIC, facts: ["Laid flat: Chest width 52 cm (XS) to 64 cm (XL)."], run: { runNo: `Q${n}`, conversationNo: "C1", status: "ACCEPTED" } } });

async function open(page: Page, reply: (body: { question: string; conversationNo?: string }, n: number) => Reply) {
  const asked: { body: { question: string; conversationNo?: string }; key: string; url: string }[] = [], others: string[] = [];
  page.on("request", (r) => { if (!r.url().includes("/size-questions")) others.push(`${r.url()} ${r.postData() ?? ""}`); });
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "SIZE_HELPER", typed: true }]));
  await fakeAi(page, "members", [ok({ text: "It has a relaxed fit.", fake: true })]);
  await page.route("**/api/products/MOCK001", (r) => json(r, { styleNo: "MOCK001", styleNm: "Mock Wool Coat", colors: [], sizeMeasurementJson: JSON.stringify({ M: { CHEST_WIDTH: 57 } }) }));
  await page.route("**/api/members/ai/products/MOCK001/size-questions", (r) => {
    asked.push({ body: r.request().postDataJSON(), key: r.request().headers()["idempotency-key"], url: r.request().url() });
    const x = reply(asked.at(-1)!.body, asked.length);
    return json(r, x.body, x.status);
  });
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await page.getByRole("button", { name: "Find my size" }).click();
  const d = page.getByRole("dialog", { name: "AI Studio" });
  const box = d.getByLabel("Or ask in your own words");
  await expect(box).toBeVisible();
  return { d, box, asked, others, ask: async (q: string) => (await box.fill(q), await d.getByRole("button", { name: "Ask", exact: true }).click()) };
}
const left = (page: Page) => page.evaluate(() => JSON.stringify({ ...sessionStorage, ...localStorage }) + location.href + document.title);

for (const [name, agent] of [["꺼짐", { agentCd: "SIZE_HELPER", typed: false }], ["값이 없음", { agentCd: "SIZE_HELPER" }]] as const)
  test(`서버가 글로 묻기를 열지 않았으면(${name}) 칸과 그 안내가 없고, 나머지 설명은 그대로다`, async ({ page }) => {
    await memberSession(page);
    await page.route("**/api/members/ai/agents", (r) => json(r, [agent]));
    await page.route("**/api/products/MOCK001", (r) => json(r, { styleNo: "MOCK001", styleNm: "Mock Wool Coat", colors: [], sizeMeasurementJson: JSON.stringify({ M: { CHEST_WIDTH: 57 } }) }));
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    await page.getByRole("button", { name: "Find my size" }).click();
    const d = page.getByRole("dialog", { name: "AI Studio" });
    await expect(d.getByText(/^Written by AI/)).toBeVisible();
    await expect(d.getByLabel("Or ask in your own words")).toHaveCount(0);
    await expect(d.getByText(/Only our server reads/)).toHaveCount(0);
  });

test("AI에게 간 물음: 답을 보이고, 이어 물으면 같은 대화로, 글은 브라우저에 남지 않는다", async ({ page }) => {
  const { d, box, asked, ask } = await open(page, (_, n) => run(n));
  await d.getByRole("button", { name: "Ask", exact: true }).click();
  await expect(d.getByText("Type your question.")).toBeVisible();
  expect(asked).toHaveLength(0);
  await ask("Is the collar soft?");
  await expect(d.getByText("You asked: Is the collar soft?")).toBeVisible();
  await expect(d.getByRole("region", { name: "From the product details" })).toContainText("Chest width 52 cm (XS) to 64 cm (XL)");
  await expect(d.getByText(TOPIC)).toBeVisible();   // AI에 무엇을 물었는지 알린다
  await expect(d.getByText("It has a relaxed fit.")).toBeVisible();
  await expect(box).toHaveValue("");
  await ask("And the lining?");
  await expect(d.getByText("You asked: And the lining?")).toBeVisible();
  await expect.poll(() => asked.map((a) => a.body.conversationNo)).toEqual([undefined, "C1"]);
  expect(asked.every((a) => /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(a.key))).toBe(true);
  expect(await left(page)).not.toMatch(/collar|lining/);
});

test("치수가 든 물음: 서버가 견준 표를 보이고, 치수는 묻는 요청 말고는 어디에도 없으며, AI 대화는 이어진다", async ({ page }) => {
  const logs: string[] = [];
  page.on("console", (m) => logs.push(m.text()));
  const { d, asked, others, ask } = await open(page, (b, n) => (b.question.includes(MARK) ? { body: { kind: "COMPARED", message: "It wasn't sent to AI or saved.", results: [compared], parts } } : run(n)));
  await ask("Is it stretchy?");
  await expect(d.getByText("It has a relaxed fit.")).toBeVisible();
  await ask(`My coat is ${MARK} cm across the chest`);
  await expect(d.getByText("It wasn't sent to AI or saved.")).toBeVisible();
  await expect(d.getByRole("table")).toContainText("0.3 cm smaller");
  await expect(d.getByText(MARK, { exact: false })).toHaveCount(0);   // 받은 값을 되적지 않는다
  await expect(d.getByLabel("Measurement", { exact: true })).toHaveValue("");   // 치수 칸에 미리 채우지 않는다
  await expect(d.getByRole("button", { name: /Try again|Ask again/ })).toHaveCount(0);
  await ask("What about the sleeves?");
  await expect(d.getByRole("table")).toHaveCount(0);
  await expect.poll(() => asked.at(-1)!.body.conversationNo).toBe("C1");
  expect(asked[1].url).not.toContain("57");
  expect(others.filter((o) => o.includes(MARK))).toEqual([]);
  expect(await left(page)).not.toContain(MARK);
  expect(logs.join("\n")).not.toContain(MARK);
});

for (const kind of ["MEASURE", "BODY"])
  test(`모자라거나 몸을 말한 물음(${kind}): 보내지 않았다고 알리고 치수 칸으로 잇는다`, async ({ page }) => {
    const { d, ask } = await open(page, () => ({ body: { kind, message: "We don't send that to AI.", results: [], parts } }));
    await ask("I have broad shoulders");
    await expect(d.getByText("We don't send that to AI.")).toBeVisible();
    expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
    expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
    await d.getByRole("button", { name: "Go to Compare measurements" }).click();
    await expect(d.getByRole("radio", { name: "Clothes I own, laid flat" })).toBeFocused();
  });

test("무엇을 물었는지 모르면 고를 것을 보이고, 고르면 그 물음을 보낸다", async ({ page }) => {
  const { d, asked, ask } = await open(page, () => ({ body: { kind: "BODY", message: "Here is what we can tell you.", results: [], parts, choices: ["What is it made of?", "모델 키와 사이즈가 어떻게 돼요?"] } }));
  await ask("tell me a joke");
  const group = d.getByRole("group", { name: "Questions we can answer" });
  await expect(group.getByRole("button")).toHaveCount(2);
  await expect(group.getByRole("button", { name: "모델 키와 사이즈가 어떻게 돼요?" })).toHaveAttribute("lang", "ko");
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
  expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
  await group.getByRole("button", { name: "What is it made of?" }).click();
  await expect.poll(() => asked.map((a) => a.body.question)).toEqual(["tell me a joke", "What is it made of?"]);
});

test("꺼져 있으면 알리고, 모르는 답은 AI의 답처럼 보이지 않으며, 쪽을 떠나면 비운다", async ({ page }) => {
  const { d, box, ask } = await open(page, (_, n) => (n === 1 ? { status: 503, body: { code: "AI_UNAVAILABLE" } } : { body: { kind: "NEW" } }));
  await ask("Is it warm?");
  await expect(d.getByRole("alert")).toBeVisible();
  await ask("Is it heavy?");
  await expect(d.getByRole("alert")).toBeVisible();
  await expect(d.getByRole("article", { name: "AI answer" })).toHaveCount(0);
  await box.fill("My chest is wide");
  await page.evaluate(() => window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true })));
  await expect(box).toHaveValue("");
  await expect(d.getByText(/You asked/)).toHaveCount(0);
});
