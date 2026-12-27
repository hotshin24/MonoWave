import { expect, test } from "@playwright/test";
import { CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { signedIn } from "../../lib/member";
import { openStudio } from "../../lib/ui";

// AI의 말 칸 L2 (실제 백엔드·DB + 테스트 모델). 서버를 SHOP_AI_MODEL_NOTE=PRODUCT_FINDER로 켰을 때만 등록한다. 자연어를 이해하는지는 보지 못한다: 답은 fake-l2.json의 대본이다
if (process.env.AI_L2?.includes("PRODUCT_FINDER") && process.env.SHOP_AI_MODEL_NOTE?.split(",").includes("PRODUCT_FINDER")) {
  test.beforeAll(() => startAgents("PRODUCT_FINDER"));
  test("L2 AI의 말: 한국어로 물으면 서버의 글도 한국어이고, 의견만 따로 보이며 값과 재고를 말한 문장은 빠진다. 이어서 보인 것 가운데서만 찾는다", async ({ page }) => {
    test.setTimeout(180_000);
    await signedIn(page);
    await page.goto(CUSTOMER);
    await openStudio(page);
    const d = page.getByRole("dialog", { name: "AI Studio" });
    const ask = async (q: string, n: number) => {
      await d.getByRole("textbox", { name: "Your question" }).fill(q);
      await d.getByRole("button", { name: "Send" }).click();
      const art = d.getByRole("article", { name: "AI answer" }).nth(n);
      await expect(art).toBeVisible({ timeout: 60_000 });
      return art;
    };
    const note = (a: Awaited<ReturnType<typeof ask>>) => a.getByRole("note", { name: "AI's note" });
    const shown = (a: Awaited<ReturnType<typeof ask>>) => a.locator("ol h3 a").evaluateAll((l) => l.map((x) => x.getAttribute("href")!.split(/[/?]/)[2]));

    // 고른 둘은 코트다: 서버가 준 분류가 받쳐 주는 "코트"는 남고, 종류가 틀린 "니트"와 값은 빠진다
    const first = await ask("가을 산책할 때 걸칠 옷을 골라 줘", 0);
    await expect(note(first).locator("p")).toHaveText("산책할 때 걸치기 좋은 분위기라 골랐어요. 단정한 코트예요.");
    await expect(first.locator('p[lang="ko"]').first()).toBeVisible();
    const seen = await shown(first);
    expect(seen.length).toBeGreaterThan(1);

    const second = await ask("방금 보여 준 것 중에서 다시 보여 줘", 1);
    const again = await shown(second);
    expect(again.length).toBeGreaterThan(0);
    expect(seen).toEqual(expect.arrayContaining(again));
    await expect(second.getByRole("status").first()).toHaveText(new RegExp(`^${again.length} match(es)? `));
    await expect(note(second)).not.toContainText("재고");

    const third = await ask("뭐가 좋을지 모르겠어요", 2);
    await expect(note(third).locator("p")).toHaveText("어떤 자리에 입으실 예정이세요?");
  });
}
