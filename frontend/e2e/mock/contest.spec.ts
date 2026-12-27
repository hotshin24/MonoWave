import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

 
const shot = (page: Page, name: string) => (process.env.SHOTS ? page.screenshot({ path: `${process.env.SHOTS}/${name}_${page.viewportSize()!.width}.png`, fullPage: true }) : undefined);
const step = (stepNo: number, error: string | null = null) => ({ stepNo, at: "2026-12-25T00:41:14", path: stepNo > 2 ? "/checkout" : "/", action: `행동 ${stepNo}`, reason: "까닭", result: null, elapsedMs: 5849, error });
const customer = (personaCd: string, o = {}) => ({ personaCd, personaNm: `고객 ${personaCd}`, goalNm: `${personaCd}의 과제`, fake: true, modelNm: "fake", started: true, success: false, verdictCd: "MODEL_MISTAKE", verdictNote: "주문이 0건 (1건이어야 함)",
  used: { steps: 3, costUsd: 0.00045 }, limit: { steps: 40 }, elapsedMs: 102000, route: [{ path: "/", steps: 2, elapsedMs: 11698 }, { path: "/checkout", steps: 1, elapsedMs: 5849 }], steps: [step(1), step(2), step(3, "눌리지 않음")], problems: [{ kind: "모델 실수", where: "/", note: "끝나지 않았는데 끝났다고 함" }], ...o });
const head = { id: "r97_20261225-114544", contestNo: "r97", openedAt: "2026-12-25T00:41:05", closedAt: "2026-12-25T00:41:22", modelNm: "fake", fake: true, commit: "39076711", environmentNm: "가상 고객 shop-vc" };
const four = [customer("P1"), customer("P4", { success: true, verdictNote: null, steps: [step(1)] }), customer("P5", { started: false, success: null, used: null, elapsedMs: null, route: [], steps: [], problems: [], verdictNote: null }), customer("P7", { success: null })];

async function open(page: Page, body: object) {
  await adminSession(page, ["SYS_AI:READ"], []);
  await page.route("**/api/admin/ai/contests", (r) => json(r, { items: [{ ...head, customerCnt: 4, successCnt: 1, costUsd: 0.0018 }], unreadableCnt: 1 }));
  await page.route(`**/api/admin/ai/contests/${head.id}`, (r) => json(r, { ...head, comparable: true, differ: [], notes: ["실제 AI의 기록이 아님"], customers: four, ...body }));
  await page.goto(`${ADMIN}/ai/contests`);
  await expect(page.getByRole("alert")).toContainText("읽지 못한 대회 기록이 1개");
  await expect(page.getByRole("row", { name: /r97/ })).toContainText("테스트 모델");
  await expect(page.getByText("회차끼리 성적을 견주는 표가 아닙니다")).toBeVisible();
  await page.getByRole("link", { name: "r97" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("테스트 모델 · 실제 AI 결과가 아님");
}

test("나란히: 고객은 번호 차례 그대로이고 순위가 없으며, 시작하지 않은 고객은 실패로 세지 않는다. 행동은 주소에 남는다", async ({ page }) => {
  await open(page, {});
  await expect(page.getByRole("note").first()).toContainText("실제 AI의 실력이나 비용으로 읽지 마세요");
  const t = page.getByRole("table", { name: "고객마다의 결과" });
  await expect(t.getByRole("columnheader")).toHaveText(["항목", "P1 고객 P1", "P4 고객 P4", "P5 고객 P5", "P7 고객 P7"]);
  await expect(t.getByRole("row", { name: /^결과/ }).getByRole("cell")).toHaveText(["실패", "성공", "시작하지 않음", "판정 안 됨"]);
  await expect(t.getByRole("row", { name: /^막힌 곳/ }).getByRole("cell")).toHaveText(["3단계, /checkout", "없음", "-", "3단계, /checkout"]);
  await expect(t.getByRole("row", { name: /^걸린 시간/ }).getByRole("cell").first()).toHaveText("1분 42초");
  await expect(t.getByRole("row", { name: /^비용/ })).toContainText("계산값, 실제로 낸 돈 아님");
  await expect(page.getByText(/[1-4]위|우승|점수/)).toHaveCount(0);
  await shot(page, "contest_1_compare");
  await page.getByRole("button", { name: "P1 고객 P1 행동 보기" }).click();
  await expect(page).toHaveURL(/who=P1/);
  await expect(page.getByRole("heading", { name: "P1 고객 P1: 지나간 길" })).toBeVisible();
  await expect(page.getByText("모델 실수 · / · 끝나지 않았는데 끝났다고 함")).toBeVisible();
  await expect(page.getByText("오류: 눌리지 않음")).toBeVisible();
  await shot(page, "contest_2_steps");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("조건이 다르면 나란히 놓지 않고 한 명씩만 보인다", async ({ page }) => {
  await open(page, { comparable: false, differ: ["테스트 모델과 실제 모델이 섞임"], customers: [customer("P1"), customer("P4", { fake: false, modelNm: "실제", success: true })] });
  await expect(page.getByText("조건이 서로 달라 나란히 견주지 않습니다: 테스트 모델과 실제 모델이 섞임")).toBeVisible();
  const t = page.getByRole("table", { name: "고객마다의 결과" });
  await expect(t.getByRole("columnheader")).toHaveText(["항목", "P1 고객 P1"]);
  await page.getByRole("button", { name: "P4 고객 P4" }).click();
  await expect(t.getByRole("columnheader")).toHaveText(["항목", "P4 고객 P4"]);
  await expect(t.getByRole("row", { name: /^비용/ })).not.toContainText("계산값");
});

test("도는 중인 대회: 진행 중으로 보이고, 새로 고치지 않아도 단계가 늘고 끝나면 결과로 바뀐다. 오래된 것은 도는 중이라고 하지 않는다", async ({ page }) => {
  const kst = (msAgo: number) => new Date(Date.now() - msAgo + 9 * 3600_000).toISOString().slice(0, 19);
  const live = { ...head, openedAt: kst(60_000), closedAt: null as string | null }, old = { ...head, id: "r96_20261225-100000", contestNo: "r96", openedAt: kst(3 * 3600_000), closedAt: null };
  const said = (o: object) => customer("P8-1", { personaNm: "말로 받은 과제", goalNm: "부모님께 드릴 것 하나 골라서 사 줘", verdictCd: null, verdictNote: null, success: null, problems: [], elapsedMs: null, ...o });
  let now: object = said({ status: "RUNNING", steps: [step(1)], used: { steps: 1, costUsd: 0 } }), ended = false;
  await adminSession(page, ["SYS_AI:READ"], []);
  await page.route("**/api/admin/ai/contests", (r) => json(r, { items: [live, old].map((h) => ({ ...h, customerCnt: 1, successCnt: 0, costUsd: 0 })), unreadableCnt: 0 }));
  await page.route(`**/api/admin/ai/contests/${head.id}`, (r) => json(r, { ...live, closedAt: ended ? kst(0) : null, comparable: true, differ: [], notes: [], customers: [now] }));
  await page.goto(`${ADMIN}/ai/contests`);
  await expect(page.getByRole("row", { name: /r97/ })).toContainText("지금 도는 중");
  await expect(page.getByRole("row", { name: /r96/ })).toContainText("끝나지 않은 기록");
  await page.getByRole("link", { name: "r97" }).click();
  await expect(page.getByText("지금 도는 중")).toBeVisible();
  const t = page.getByRole("table", { name: "고객마다의 결과" });
  await expect(t.getByRole("row", { name: /^과제/ })).toContainText("부모님께 드릴 것 하나 골라서 사 줘");
  await expect(t.getByRole("row", { name: /^결과/ }).getByRole("cell")).toHaveText(["진행 중"]);
  await page.getByRole("button", { name: /행동 보기$/ }).click();
  await expect(page.getByText("행동 1", { exact: true })).toBeVisible();
  now = said({ status: "RUNNING", steps: [step(1), step(2)], used: { steps: 2, costUsd: 0 } });
  await expect(page.getByText("행동 2", { exact: true })).toBeVisible();
  await shot(page, "contest_3_live");
  now = said({ status: "SUCCEEDED", success: true, verdictCd: "PASSED", elapsedMs: 61_000, steps: [step(1), step(2)] }); ended = true;
  await expect(t.getByRole("row", { name: /^결과/ }).getByRole("cell")).toHaveText(["성공"]);
  await expect(page.getByText("돌려 둔 결과")).toBeVisible();
});

test("한도와 환경: 한도에 닿은 것은 실패가 아니라 멈춤이고 어느 한도인지 보인다. 끊긴 기록은 진행 중이라고 하지 않으며, 자리표시는 사람 말로 바꾼다", async ({ page }) => {
  await open(page, { openedAt: "2026-12-25T00:41:05", closedAt: null, notes: [], customers: [
    customer("P8-1", { goalNm: "선물 하나 사고 {{email}}로 알려 줘. 전화는 {{phone}}", verdictCd: "LIMITED", failure: { code: "TIMEOUT" }, verdictNote: "업무 결과: 주문이 0건 (1건이어야 함)" }),
    customer("P8-2", { success: null, verdictCd: "ENVIRONMENT", failure: { code: "MODEL_ERROR" }, verdictNote: "MODEL_ERROR" }),
    customer("P8-3", { success: null, verdictCd: null, verdictNote: null, status: "RUNNING", problems: [] }),
    customer("P8-4", { success: true, verdictCd: "PASSED", verdictNote: null, steps: [step(1, "눌리지 않음"), step(2)] }),
  ] });
  const t = page.getByRole("table", { name: "고객마다의 결과" }), row = (n: string) => t.getByRole("row", { name: new RegExp(`^${n}`) }).getByRole("cell");
  await expect(row("결과")).toHaveText(["한도에 닿아 멈춤", "판정 안 됨", "끝나지 않음", "성공"]);
  await expect(row("까닭")).toHaveText(["시간 초과. 업무 결과: 주문이 0건 (1건이어야 함)", "모델 업체 오류", "-", "-"]);
  await expect(row("막힌 곳").last()).toHaveText("1단계, / (다시 해서 지나감)");
  await expect(row("과제").first()).toHaveText("선물 하나 사고 (가린 이메일)로 알려 줘. 전화는 (가린 전화번호)");
  await expect(page.getByText(/끝나지 않은 기록/)).toBeVisible();
  await expect(page.getByText(/MODEL_ERROR|LIMITED|TIMEOUT|\{\{/)).toHaveCount(0);
  await shot(page, "contest_4_limit");
});

test("한 명만 돈 기록: 나란히 보기라고 하지 않고, 키보드로 행동을 열고 닫으며, 휴대폰 폭에서도 쪽이 옆으로 밀리지 않는다", async ({ page }) => {
  await open(page, { notes: [], commit: "5ff8150aaa454eb22177db8643e2eeaf7161d564", toolCommit: "b4f32af28c0ffee0c0ffee0c0ffee0c0ffee0c0f", customers: [customer("P8-1", { goalNm: "부모님께 드릴 따뜻한 것 하나를 골라서 사 줘. ".repeat(12), success: true, verdictCd: "PASSED", verdictNote: "DB로 확인한 것: 주문 1건, 결제, 재고, 출고 요청" })] });
  await expect(page.getByRole("heading", { level: 2, name: "결과" })).toBeVisible();
  await expect(page.getByText("순위를 매기지 않습니다")).toHaveCount(0);
  await expect(page.getByText(/서버 커밋 5ff8150aa · 도구 커밋 b4f32af28 ·/)).toBeVisible();
  const b = page.getByRole("button", { name: /행동 보기$/ });
  await b.focus();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("heading", { name: /지나간 길$/ })).toBeVisible();
  await expect(b).toHaveAttribute("aria-pressed", "true");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  await page.keyboard.press("Enter");
  await expect(page.getByRole("heading", { name: /지나간 길$/ })).toHaveCount(0);
  await shot(page, "contest_5_one");
});

test("스스로 포기한 고객은 판정 안 됨으로 흐리지 않고, 포기한 화면을 함께 보인다", async ({ page }) => {
  await open(page, { notes: [], customers: [
    customer("P8-1", { success: null, verdictCd: "UNDECIDED", steps: [step(1), step(2, "눌리지 않음"), { ...step(3), path: "/bag", action: "give_up give up" }] }),
    customer("P8-2", { success: null, verdictCd: "UNDECIDED", steps: [step(1, "눌리지 않음"), step(2)], elapsedMs: 299700 }),
    customer("P8-3", { elapsedMs: 59970 }),
    customer("P8-4", { success: false, verdictCd: "LIMITED", verdictNote: "업무 결과는 맞음", failure: { code: "CALL_LIMIT" }, status: "FAILED", steps: [step(1)] }),
    customer("P8-5", { success: false, verdictCd: "LIMITED", verdictNote: "업무 결과: 승인 결제가 1건이 아니거나 금액이 주문과 다름; 주문 상태 PAYMENT_PENDING; 재고 할당이 주문 수량과 다름", failure: { code: "CALL_LIMIT" }, status: "FAILED", steps: [step(1)] }),
    customer("P8-6", { verdictCd: "LIMITED", failure: { code: "TOKEN_LIMIT" }, status: "FAILED", steps: [step(1)], used: { steps: 37, costUsd: 0.0127, inputTokens: 115181, outputTokens: 2386 }, limit: { steps: 60, inputTokens: 120000, outputTokens: 8000 } }),
  ] });
  const t = page.getByRole("table", { name: "고객마다의 결과" });
  await expect(t.getByRole("row", { name: /^결과/ }).getByRole("cell")).toHaveText(["스스로 포기함", "판정 안 됨", "실패", "한도에 닿아 멈춤", "한도에 닿아 멈춤", "한도에 닿아 멈춤"]);
  await expect(t.getByRole("row", { name: /^까닭/ }).getByRole("cell").nth(3)).toHaveText("호출 수 상한. 과제대로 된 것은 DB로 확인했지만, 끝났다고 알리기 전에 한도에 닿아 성공으로 세지 않음");
  await expect(t.getByRole("row", { name: /^까닭/ }).getByRole("cell").nth(4)).toHaveText("호출 수 상한. 주문은 만들었지만 결제를 마치지 못함(결제 대기). 산 것이 아님");
  await expect(t.getByRole("row", { name: /^까닭/ }).getByRole("cell").nth(5)).toHaveText("AI가 읽을 수 있는 글의 한도(120,000토큰)에 닿음. 주문이 0건 (1건이어야 함)");
  await expect(t.getByRole("row", { name: /^걸린 시간/ }).getByRole("cell")).toHaveText(["1분 42초", "5분 0초", "1분 0초", "1분 42초", "1분 42초", "1분 42초"]);
  await expect(t.getByRole("row", { name: /^막힌 곳/ }).getByRole("cell")).toHaveText(["3단계, /bag (여기서 포기)", "1단계, / (다시 해서 지나감)", "3단계, /checkout", "없음", "없음", "없음"]);
});
