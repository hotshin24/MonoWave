import { expect, test } from "../../lib/fixtures";

 
test("대화 창: 열기 → 글 보내기 → Esc로 닫으면 단추로 초점", async ({ page }) => {
  await page.goto("/");
  const open = page.getByRole("button", { name: "Open chat" });
  await open.click();
  const panel = page.getByRole("dialog", { name: "Chat with us" });
  await expect(panel).toBeVisible();
  const sent: string[] = [];
  page.on("request", (r) => r.method() === "POST" && sent.push(r.url()));
  await panel.getByLabel("Message", { exact: true }).fill("Do you have a black coat?");
  await panel.getByRole("button", { name: "Send" }).click();
  await expect(panel.getByRole("log")).toContainText("Do you have a black coat?");
  await expect(panel.getByRole("log")).toContainText("Live chat is opening soon.");
  expect(sent).toEqual([]);
  await page.keyboard.press("Escape");
  await expect(panel).toBeHidden();
  await expect(open).toBeFocused();
});
