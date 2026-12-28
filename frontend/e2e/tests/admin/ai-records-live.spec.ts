import fs from "node:fs";
import path from "node:path";
import { AI_SERVICES } from "../../../admin/src/config/aiCenter";
import { expect, test } from "../../lib/adminFixtures";

// 읽기 전용 화면은 서버 기록을 읽어 값과 상세 연결을 대조한다. 외부 AI 실행을 만들지 않는다.
test("AI 서비스: 서버 운영 중·중지 수를 재조회한 화면과 대조", async ({ page, admin }) => {
  const d = await admin.call<{ services: { running: boolean }[] }>("GET", "/api/admin/ai/services");
  await page.goto("/ai/services");
  await expect(page.getByRole("status").filter({ hasText: "운영 중" })).toContainText(`운영 중 ${d.services.filter(x => x.running).length}`);
  await expect(page.getByRole("status").filter({ hasText: "운영 중" })).toContainText(`중지 ${d.services.filter(x => !x.running).length}`);
  await page.reload();
  await expect(page.getByRole("heading", { level: 3 })).toHaveCount(15);
});

test("모델·비용: 기간을 바꿔 조회하고 서버의 실행 수와 예산을 대조", async ({ page, admin }) => {
  const to = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
  const d = await admin.call<{ runs: { totalCnt: number }; budgets: { remainingUsd: number }[] }>("GET", `/api/admin/ai/usage?from=${to}&to=${to}`);
  await page.goto(`/ai/usage?from=${to}&to=${to}`);
  await expect(page.getByRole("list", { name: "실행 수", exact: true }).getByRole("listitem").first().locator("b")).toHaveText(d.runs.totalCnt.toLocaleString("ko-KR"));
  await expect(page.getByRole("heading", { name: `기간 합계 · ${to} ~ ${to}` })).toBeVisible();
  expect(d.budgets.every(x => Number.isFinite(x.remainingUsd))).toBe(true);
});

test("AI 품질: 서버의 독립 검증 상태가 서비스 카드에 반영", async ({ page, admin }) => {
  type Verification = { agentCd: string; state: "VERIFIED_REAL" | "VERIFIED_TEST" | "RECHECK" | "UNVERIFIED"; result: string | null };
  const d = await admin.call<{ items: Verification[] }>("GET", "/api/admin/ai/verifications");
  const states = await admin.call<{ services: { agentCd: string; running: boolean }[] }>("GET", "/api/admin/ai/services");
  await page.goto("/ai/services");
  const text = { VERIFIED_REAL: "검증 완료 (실제 AI)", VERIFIED_TEST: "검증 완료 (테스트 모델)", RECHECK: "재검증 대기", UNVERIFIED: "미검증" };
  for (const service of AI_SERVICES.flatMap(g => g.items)) {
    const card = page.getByRole("listitem").filter({ has: page.getByRole("heading", { level: 3, name: service.name, exact: !service.en }) });
    // 켜기 전에는 등록되지 않는 서비스(보안 분석)는 서버가 알려 줄 때만 카드가 있다. 알려 주지 않았으면 카드가 없는 것을 본다
    if (service.whenListed && !states.services.some(x => x.agentCd === service.agentCd)) {
      await expect(card).toHaveCount(0);
      continue;
    }
    const v = d.items.find(x => x.agentCd === service.agentCd);
    const st = states.services.find(x => x.agentCd === service.agentCd);
    const status = v?.state ?? "UNVERIFIED";
    const paused = !!st && !st.running && status.startsWith("VERIFIED");
    await expect(card.locator("dd").nth(1)).toContainText(paused ? "검증 기록 있음 (중지 상태)" : text[status]);
    if (v?.result) {
      await card.getByText("검증 내역", { exact: true }).click();
      await expect(card).toContainText(v.result);
    }
  }

});

test("쇼핑 대회: 실제 저장 기록의 상세 결과를 다시 읽어 대조", async ({ page, admin }) => {
  const d = await admin.call<{ items: { id: string; contestNo: string | null }[]; unreadableCnt: number }>("GET", "/api/admin/ai/contests");
  await page.goto("/ai/contests");
  if (!d.items.length) {
    await expect(page.getByText("아직 저장된 대회 기록이 없습니다.")).toBeVisible();
    await page.reload();
    await expect(page.getByRole("link", { name: /^CONTEST/ })).toHaveCount(0);
    return;
  }
  const r = d.items[0];
  const detail = await admin.call<{ customers: { personaNm: string }[] }>("GET", `/api/admin/ai/contests/${encodeURIComponent(r.id)}`);
  await page.getByRole("link", { name: r.contestNo ?? r.id, exact: true }).click();
  for (const c of detail.customers) await expect(page.locator("main")).toContainText(c.personaNm);
  await page.reload();
  for (const c of detail.customers) await expect(page.locator("main")).toContainText(c.personaNm);
});

test("AI 품질 검증: 시험 차례·고객 기록을 서버와 대조", async ({ page, admin }) => {
  const list = await admin.call<{ items: { runNo: string }[] }>("GET", "/api/admin/ai/test-runs?page=1&size=50");
  await page.goto("/ai/test-runs");
  if (!list.items.length) {
    await expect(page.getByText("아직 돌린 시험이 없습니다.")).toBeVisible();
    await page.reload(); await expect(page.getByText("아직 돌린 시험이 없습니다.")).toBeVisible();
    return;
  }
  const r = list.items[0];
  const detail = await admin.call<{ customers: { personaNm: string }[] }>("GET", `/api/admin/ai/test-runs/${encodeURIComponent(r.runNo)}`);
  await page.getByRole("link", { name: r.runNo, exact: true }).click();
  for (const customer of detail.customers) await expect(page.locator("main")).toContainText(customer.personaNm);
  await page.reload(); await expect(page.locator("main")).toContainText(r.runNo);
});

// 위의 대회 시험은 기록이 없어도 통과한다. 여기서는 기록 파일을 실제로 놓고 서버가 읽는 것부터 본다. 기록은 연결을 보는 테스트 모델의 것으로 적고 끝나면 지운다
test("쇼핑 대회: 놓은 기록 파일을 실제 서버가 읽고, 도는 동안 파일이 늘면 화면의 단계도 늘고 끝나면 결과로 바뀐다", async ({ page, admin }, info) => {
  const root = process.env.SHOP_AI_TEST_RECORDS_DIR;
  test.skip(!root, "기록 폴더를 정하지 않은 자리(l2.sh가 아님)");
  const dir = path.join(root!, "contests"), at = (ms: number) => new Date(Date.now() + ms + 9 * 3600_000).toISOString().slice(0, 19);
  const no = `r${String(10 + info.parallelIndex + info.project.name.length % 80).padStart(2, "0")}`, t0 = at(-20_000), id = `${no}_${at(0).slice(0, 10).replaceAll("-", "")}-${at(0).slice(11).replaceAll(":", "")}`, file = path.join(dir, `${id}.json`);
  const step = (n: number) => ({ stepNo: n, at: at(0), path: "/", action: `실제 서버로 읽은 행동 ${n}`, reason: "테스트 모델", result: null, elapsedMs: 800, error: null });
  const put = (n: number, done: boolean) => {
    const c = { testNo: `${no}-P8-S90-1`, personaCd: "P8-1", personaNm: "말로 받은 과제", scenarioCd: "S90", goalNm: "겨울에 드릴 것 하나 골라서 사 줘", modelNm: "fake", fake: true, commit: "e2e", started: true, status: done ? "SUCCEEDED" : "RUNNING", failure: null, success: done ? true : null, verdictCd: done ? "PASSED" : null,
      verdictNote: done ? "DB로 확인한 것: 주문 1건" : null, used: { steps: n, costUsd: 0 }, limit: { steps: 40 }, elapsedMs: done ? 20_000 : null, route: [{ path: "/", steps: n, elapsedMs: 800 * n }], steps: Array.from({ length: n }, (_, i) => step(i + 1)), problems: [], startedAt: t0, finishedAt: done ? at(0) : null };
    fs.writeFileSync(`${file}.tmp`, JSON.stringify({ contestNo: no, openedAt: t0, closedAt: done ? at(0) : null, modelNm: "fake", fake: true, commit: "e2e", environmentNm: "화면 시험", notes: ["실제 AI의 기록이 아님"], total: { costUsd: 0 }, customers: [c] }));
    fs.renameSync(`${file}.tmp`, file);
  };
  fs.mkdirSync(dir, { recursive: true });
  try {
    put(1, false);
    const d = await admin.call<{ items: { id: string; customerCnt: number; fake: boolean; closedAt: string | null }[]; unreadableCnt: number }>("GET", "/api/admin/ai/contests");
    expect(d.items.find((x) => x.id === id), "서버가 놓은 기록을 읽지 못함").toMatchObject({ customerCnt: 1, fake: true, closedAt: null });
    await page.goto("/ai/contests");
    await page.locator(`a[href="/ai/contests/${id}"]`).click();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("테스트 모델 · 실제 AI 결과가 아님");
    const cell = page.getByRole("table", { name: "고객마다의 결과" }).getByRole("row", { name: /^결과/ }).getByRole("cell");
    await expect(cell).toHaveText("진행 중");
    await page.getByRole("button", { name: /행동 보기$/ }).click();
    await expect(page.getByText("실제 서버로 읽은 행동 1", { exact: true })).toBeVisible();
    put(2, false);
    await expect(page.getByText("실제 서버로 읽은 행동 2", { exact: true })).toBeVisible({ timeout: 15_000 });
    put(3, true);
    await expect(cell).toHaveText("성공", { timeout: 15_000 });
    await expect(page.getByText("DB로 확인한 것: 주문 1건")).toBeVisible();
    fs.writeFileSync(file, "{ 끊긴 파일");
    await page.goto("/ai/contests");
    await expect(page.getByRole("alert")).toContainText("읽지 못한 대회 기록이");
    await expect(page.locator(`a[href="/ai/contests/${id}"]`)).toHaveCount(0);
  } finally { fs.rmSync(file, { force: true }); fs.rmSync(`${file}.tmp`, { force: true }); }
});
