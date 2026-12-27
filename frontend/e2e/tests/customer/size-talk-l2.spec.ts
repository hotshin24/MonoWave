import { readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { signedIn } from "../../lib/member";

// Find my size의 글 칸 (실제 백엔드·DB + 테스트 모델). 서버의 스위치 SHOP_AI_SIZE_TYPED로 열린다 (scripts/l2.sh).
// 옷을 물은 글만 AI로 가고, 수나 몸 이야기가 든 글은 실행도 기록도 남지 않는다. 실제 모델의 말은 보지 않는다
if (process.env.AI_L2?.includes("SIZE_HELPER") && process.env.SHOP_AI_SIZE_TYPED === "true") {
  const STYLE = "MW26FWCT101";
  const runs = () => Number(sql("SELECT COUNT(*) FROM SYS_AI_RUN")[0][0]);
  const calls = () => Number(sql("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")[0][0]);
  const log = () => readFileSync(join(process.env.E2E_DIR!, ".logs/backend.log"), "utf8");
  const ask = async (page: Page, text: string) => {
    const f = page.getByRole("form", { name: "Ask in your own words" });
    await f.getByLabel("Or ask in your own words").fill(text);
    await f.getByRole("button", { name: "Ask", exact: true }).click();
  };

  test("글로 묻기: 옷 질문은 AI가 답하고 이어지며, 수나 몸이 든 글은 서버가 답하고 어디에도 남지 않는다", async ({ page }) => {
    test.setTimeout(180_000);
    await startAgents("SIZE_HELPER");
    await signedIn(page);
    await page.goto(`${CUSTOMER}/products/${STYLE}`);
    await page.getByRole("button", { name: "Find my size" }).first().click();
    const d = page.getByRole("dialog", { name: "AI Studio" });
    await expect(d.getByRole("form", { name: "Ask in your own words" })).toBeVisible();
    const before = runs();

    // 막히는 글: 견준 표, 살 수 있는 사이즈, 안내. 어느 것도 실행이나 모델 호출을 만들지 않는다
    const called = calls();
    await ask(page, "My chest is 97.3 cm");
    await expect(d.getByRole("status").getByText("Here is how your measurement compares with this garment.")).toBeVisible();
    await expect(d.getByRole("status").locator("tbody tr").first()).toBeVisible();
    for (const [q, answer] of [
      ["Is size 27 in stock?", "We don't send questions with numbers to AI."],
      ["My shoulders are broad", "We don't send anything about your body to AI."],
      ["Would a corpulent build suit it?", "We don't send anything about your body to AI."],
    ]) {
      await ask(page, q);
      await expect(d.getByRole("status").getByText(answer)).toBeVisible();
      await expect(d.getByRole("button", { name: "Go to Compare measurements" })).toBeVisible();
    }
    // 무엇을 물었는지 모르면 고를 것을 준다. 고르면 서버가 답한다(세탁)
    await ask(page, "tell me a joke");
    await expect(d.getByRole("status")).toContainText("Here is what we can tell you.");
    await d.getByRole("group", { name: "Questions we can answer" }).getByRole("button", { name: "How do I wash it?" }).click();
    await expect(d.getByRole("status")).toContainText("This comes from the product's care labels, not from AI.");
    // 세탁은 상품의 기호로 서버가 답한다
    await ask(page, "Can I machine wash it?");
    await expect(d.getByRole("status")).toContainText("This comes from the product's care labels, not from AI.");
    await expect(d.getByRole("group", { name: "Ask about this item" }).getByRole("button")).toHaveCount(4);
    expect(runs()).toBe(before);
    expect(calls()).toBe(called);
    expect(log()).not.toMatch(/97\.3|corpulent|shoulders are broad/);

    // 옷 질문: AI의 답, 테스트 모델 표시, 이어 묻기는 같은 대화
    await ask(page, "Is it warm enough for winter?");
    await expect(d.getByText("You asked: Is it warm enough for winter?")).toBeVisible();
    await expect(d.getByText("Your words weren't sent to AI. We asked it only about: warmth and thickness.")).toBeVisible();
    await expect(d.getByRole("region", { name: "From the product details" })).toContainText("Materials: ");
    await expect(d.getByRole("article", { name: "AI answer" })).toBeVisible({ timeout: 60_000 });
    await expect(d.getByText("Test model answer (no external AI is called)")).toBeVisible();
    await ask(page, "How long are the sleeves?");
    await expect(d.getByText("You asked: How long are the sleeves?")).toBeVisible();
    await expect(d.getByRole("region", { name: "From the product details" })).toContainText(/Sleeve length [0-9.]+ cm/);
    await expect(d.getByRole("article", { name: "AI answer" })).toBeVisible({ timeout: 60_000 });
    expect(runs()).toBe(before + 2);
    expect(log()).not.toMatch(/enough for winter|long are the sleeves|tell me a joke/);
    expect(sql("SELECT COUNT(DISTINCT AI_CONVERSATION_ID) FROM (SELECT AI_CONVERSATION_ID FROM SYS_AI_RUN ORDER BY AI_RUN_ID DESC LIMIT 2) x")[0][0]).toBe("1");
    await d.getByRole("region", { name: "From the product details" }).scrollIntoViewIfNeeded();
    await page.screenshot({ path: test.info().outputPath(`size_talk_${page.viewportSize()!.width}.png`) });
  });
}
