import { expect, test } from "../../lib/fixtures";
import { effectiveDates, privacySections, termsSections } from "../../../customer/src/config/legal";
import { outside } from "../../lib/outside";

test("안내에서 약관과 처리방침으로 이동하고 재조회해 시행일·모든 절을 대조", async ({ page, baseURL }) => {
  const external = outside(page, baseURL!);
  await page.goto("/shipping-returns");
  for (const [path, title, date, sections] of [
    ["/terms", "Terms & Conditions", effectiveDates.terms, termsSections],
    ["/privacy", "Privacy & Cookies Policy", effectiveDates.privacy, privacySections],
  ] as const) {
    const link = page.getByRole("navigation", { name: "Customer Service", exact: true }).getByRole("link", { name: title, exact: true });
    // 1024px 미만은 메뉴가 단추 안에 있다. 화면이 준비되기 전의 누름은 반응이 없어 펴질 때까지 누른다
    const toggle = page.getByRole("button", { name: "Customer Service", exact: true });
    if (page.viewportSize()!.width < 1024) await expect(async () => {
      if (await toggle.getAttribute("aria-expanded") === "false") await toggle.click();
      await expect(link).toBeVisible({ timeout: 1000 });
    }).toPass({ timeout: 15_000 });
    await link.click();
    await expect(page).toHaveURL(new RegExp(`${path}$`));
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(title);
    await expect(page.getByText(`Effective date: ${date}`, { exact: true })).toBeVisible();
    for (const section of sections) await expect(page.getByRole("heading", { level: 2, name: section.heading, exact: true })).toBeAttached();
  }
  expect([...external].filter(host => /doubleclick|google-analytics|facebook/.test(host))).toEqual([]);
});
