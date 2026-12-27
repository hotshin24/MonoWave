import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json, ok, running } from "./lib";

// 보안 분석 도우미 (계약 6장). 앞의 셋은 도우미 화면만 있으면 돌고, "대시보드"의 시험은 보안 대시보드가 <SecuritySignals />를 끼운 뒤에 통과한다.
const OPS = { agentCd: "OPERATIONS_ASSISTANT", agentNm: "운영 도우미" }, SEC = { agentCd: "SECURITY_ANALYST", agentNm: "보안 분석", examples: ["먼저 확인할 보안 기록을 정리해 주세요."] };
const LOGIN = { area: "ADMIN_ACCESS", areaNm: "관리자 로그인과 개인정보 접근" };
const line = (o: object) => ({ ...LOGIN, count: 0, unit: "건", basis: "센 기준", lastAt: null, action: null, screen: null, path: null, ...o });
const REPORT = {
  from: "2026-12-21", to: "2026-12-27", asOf: "2026-12-27T13:20:05", totals: { over: 1, within: 1, countOnly: 2, unchecked: 2 },
  lines: [
    line({ code: "ADMIN_LOGIN_FAILURE_STREAK", name: "관리자 로그인 연속 실패", verdict: "FOUND", count: 2, unit: "묶음", basis: "같은 아이디가 성공 없이 3번 이상 이어서 실패한 묶음", action: "접속 기록 점검에서 그 아이디와 시각을 보고 본인에게 확인합니다", screen: "접속 기록 점검", path: "/pii-access-logs/review" }),
    line({ code: "ADMIN_LOGIN_FAILURE", name: "관리자 로그인 실패 건수", verdict: "NO_STANDARD", count: 0, lastAt: null, screen: "바깥", path: "//evil.test" }),
    line({ code: "NEW_ONE", name: "화면이 모르는 판정", verdict: "SOMETHING_NEW", count: null }),
    line({ code: "GONE", name: "남기지 않는 기록", verdict: "NOT_RECORDED", count: null }),
    line({ code: "PII_BULK_DOWNLOAD", name: "개인정보 대량 다운로드", verdict: "NONE" }),
  ],
  unchecked: [{ area: "PAYMENT", areaNm: "결제", why: "NOT_PERMITTED" }, { area: "AI", areaNm: "AI 사용", why: "FAILED" }],
  notRecorded: [{ code: "MEMBER_LOGIN_FAILURE", name: "회원 로그인 실패의 날짜별 이력", basis: "지금의 연속 횟수만 남습니다" }],
};
const dashboard = async (page: Page, agents: unknown[], reply: [unknown, number] = [REPORT, 200], permissions = ["SYS_PII_ACCESS_LOG:READ"]) => {
  await adminSession(page, permissions, agents);
  const asked: string[] = [];
  await page.route("**/api/admin/dashboards/security*", (r) => json(r, { name: "security", baseAt: "2026-12-27T13:20:00", sections: {} }));
  await page.route("**/api/admin/security/signals*", (r) => { asked.push(new URL(r.request().url()).search); return json(r, ...reply); });
  await page.goto(`${ADMIN}/dashboards/security`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  return asked;
};

test("보안 대시보드에서 도우미를 열면 보안 분석이 골라져 있고, 답의 표지와 표와 화면 링크는 서버의 것 그대로다", async ({ page }) => {
  const log = await fakeAi(page, "admin", [ok({ text: "기준에 걸린 규칙이 1개 있습니다.", fake: true, tables: [{ title: "기준에 걸린 것", columns: ["대상", "건수"], rows: [["계정 A", "확인하지 못함"]] }],
    links: [{ label: "접속 기록 점검", path: "/pii-access-logs/review" }], checkPoints: ["본인의 시도였는지 확인"] })]);
  await dashboard(page, [OPS, SEC]);
  await page.getByRole("button", { name: "AI 도우미" }).click();
  const panel = page.getByRole("dialog", { name: "AI 도우미" });
  await expect(panel.getByRole("combobox", { name: "도우미" })).toContainText("보안 분석");
  await panel.getByRole("button", { name: "먼저 확인할 보안 기록을 정리해 주세요." }).click();
  const answer = panel.getByRole("article", { name: "AI 답" });
  await expect(answer).toContainText("테스트 모델 답");
  await expect(answer.getByRole("table")).toContainText("확인하지 못함");
  await expect(answer.getByRole("link", { name: "접속 기록 점검" })).toHaveAttribute("href", "/pii-access-logs/review");
  expect(log.starts[0].body).toMatchObject({ agentCd: "SECURITY_ANALYST" });
});

test("서버가 1:1을 열지 않았으면 보안 분석을 고를 수 없다", async ({ page }) => {
  await dashboard(page, [OPS]);
  await page.getByRole("button", { name: "AI 도우미" }).click();
  const pick = page.getByRole("dialog", { name: "AI 도우미" }).getByRole("combobox", { name: "도우미" });
  await expect(pick).toContainText("운영 도우미");
  await pick.click();
  await expect(page.getByRole("option", { name: "보안 분석" })).toHaveCount(0);
  await expect(page.getByRole("heading", { name: /보안 분석/ })).toHaveCount(0);
});

test("AI 서비스: 서버가 알려 준 때만 보안 분석 카드가 있다", async ({ page }) => {
  const st = (agentCd: string) => ({ agentCd, use: "ADMIN", agentVer: 1, useStartedAt: null, running: true, reasons: [], worksInMeeting: null, fake: true });
  let services = [st("PRICE_REVIEW")];
  await adminSession(page, ["SYS_AI:READ"], [OPS]);
  await page.route("**/api/admin/ai/services", (r) => json(r, { readAt: "2026-12-27T13:20:05", modelMode: "FAKE", services }));
  const card = page.getByRole("heading", { level: 3, name: "보안 분석" });
  await page.goto(`${ADMIN}/ai/services`);
  await expect(page.getByRole("heading", { level: 3, name: "가격 심사" })).toBeVisible();
  await expect(page.getByRole("status").filter({ hasText: "운영 중" })).toBeVisible();
  await expect(card).toHaveCount(0);
  services = [st("PRICE_REVIEW"), st("SECURITY_ANALYST")];
  await page.reload();
  await expect(card).toBeVisible();
});

test("대시보드: 네 판정을 다른 말로 보이고, 확인하지 못한 것과 기록이 없는 것은 0건으로 보이지 않는다", async ({ page }) => {
  const asked = await dashboard(page, [OPS, SEC]);
  const kpi = page.getByRole("list", { name: "보안 판정 요약" }), rows = page.getByRole("table", { name: "확인할 판정" }).getByRole("row");
  for (const [name, n] of [["기준에 걸림", "1개 규칙"], ["걸리지 않음", "1개 규칙"], ["승인된 기준 없음", "2개 규칙"], ["확인하지 못함", "2개 영역"]]) await expect(kpi.getByRole("listitem").filter({ hasText: name })).toContainText(n);
  const of = (name: string) => rows.filter({ hasText: name }), count = (name: string) => of(name).getByRole("cell").nth(2);
  await expect(count("관리자 로그인 연속 실패")).toHaveText("2묶음");
  await expect(of("관리자 로그인 연속 실패")).toContainText("3번 이상 이어서 실패한 묶음");
  await expect(of("관리자 로그인 연속 실패").getByRole("link")).toHaveAttribute("href", "/pii-access-logs/review");
  await expect(count("관리자 로그인 실패 건수"), "읽어서 0인 것만 0이다").toHaveText("0건");
  await expect(of("관리자 로그인 실패 건수")).toContainText("승인된 기준 없음");
  await expect(of("관리자 로그인 실패 건수").getByRole("link"), "바깥 주소는 링크가 아니다").toHaveCount(0);
  await expect(of("화면이 모르는 판정").getByRole("cell").first(), "모르는 판정을 걸리지 않음으로 보이지 않는다").toHaveText("확인하지 못함");
  await expect(count("화면이 모르는 판정")).toHaveText("확인하지 못함");
  await expect(count("남기지 않는 기록"), "기록이 없는 것은 0건이 아니다").toHaveText("기록 없음");
  await expect(rows.filter({ hasText: "개인정보 대량 다운로드" }), "걸리지 않은 것은 접힌 표에 있다").toHaveCount(0);
  await page.getByText("걸리지 않은 규칙 1개").click();
  await expect(page.getByRole("table", { name: "걸리지 않은 규칙" })).toContainText("개인정보 대량 다운로드");
  await expect(page.getByRole("listitem").filter({ hasText: "결제: 볼 권한이 없습니다. 0건을 뜻하지 않습니다." })).toBeVisible();
  await expect(page.getByRole("listitem").filter({ hasText: "AI 사용: 조회하지 못했습니다. 0건을 뜻하지 않습니다." })).toBeVisible();
  await expect(page.getByText("회원 로그인 실패의 날짜별 이력")).toBeVisible();
  await expect(page.getByRole("heading", { name: "기록 없음" })).toBeVisible();
  await expect(page.getByText("일어나지 않았다는 뜻이 아닙니다", { exact: false })).toBeVisible();
  await expect(page.locator("main")).not.toContainText(/위험도|높음|중간|null|undefined/);
  await expect(page.getByRole("heading", { name: "보안 분석 · 확정 전" })).toBeVisible();
  expect(asked).toEqual(["?days=7"]);
  await page.getByRole("combobox", { name: "기간" }).click();
  await page.getByRole("option", { name: "최근 30일" }).click();
  await expect.poll(() => asked.at(-1)).toBe("?days=30");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  expect((await new AxeBuilder({ page }).include("main").withTags(["wcag2a", "wcag2aa"]).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
});

test("대시보드: 항목의 AI에게 물어보기는 규칙 이름과 기간만 보내고, 앞 답이 도는 중이면 끝난 뒤 한 번만 보낸다", async ({ page }) => {
  const steps = [running], log = await fakeAi(page, "admin", steps);
  await dashboard(page, [OPS, SEC]);
  const ask = (name: string) => page.getByRole("button", { name: `${name} AI에게 물어보기` });
  await ask("관리자 로그인 연속 실패").click();
  await expect(page.getByRole("region", { name: "보안 분석 대화" })).toBeFocused();
  await expect.poll(() => log.starts.length).toBe(1);
  expect(log.starts[0].body).toEqual({ agentCd: "SECURITY_ANALYST", question: '최근 7일의 "관리자 로그인 연속 실패" 규칙을 근거와 확인할 일로 정리해 주세요.', context: { screenCd: "SECURITY_DASHBOARD" } });
  await ask("관리자 로그인 실패 건수").click();
  await expect(page.getByRole("status").filter({ hasText: "앞 답이 끝나면 이어서 묻습니다" })).toBeVisible();
  expect(log.starts).toHaveLength(1);
  steps[0] = ok({ text: "정리했습니다.", fake: true });
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body.question).toContain("관리자 로그인 실패 건수");
  await expect(page.getByText("앞 답이 끝나면 이어서 묻습니다", { exact: false })).toHaveCount(0);
  await page.waitForTimeout(1500);
  expect(log.starts).toHaveLength(2);
});

test("대시보드: 도우미가 닫혀 있어도 판정은 나오고, 읽지 못하면 0건이 아니라고 적는다", async ({ page }) => {
  await dashboard(page, [], [{ code: "INTERNAL" }, 500]);
  await expect(page.getByRole("alert").filter({ hasText: "0건을 뜻하지 않습니다" })).toBeVisible();
  await expect(page.getByRole("list", { name: "보안 판정 요약" })).toHaveCount(0);
  await page.unroute("**/api/admin/security/signals*");
  await page.route("**/api/admin/security/signals*", (r) => json(r, REPORT));
  await page.getByRole("button", { name: "다시 시도" }).click();
  await expect(page.getByRole("table", { name: "확인할 판정" })).toBeVisible();
  await expect(page.getByRole("button", { name: /AI에게 물어보기/ }), "도우미가 없으면 단추도 없다").toHaveCount(0);
  await expect(page.getByRole("heading", { name: /보안 분석/ })).toHaveCount(0);
});

test("대시보드: 접속 기록을 볼 권한이 없으면 판정을 부르지도 보이지도 않는다", async ({ page }) => {
  const asked = await dashboard(page, [OPS], [REPORT, 200], ["SYS_ADMIN_USER:READ"]);
  await expect(page.getByRole("heading", { name: "점검 기한" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "보안 판정" })).toHaveCount(0);
  expect(asked).toEqual([]);
});
