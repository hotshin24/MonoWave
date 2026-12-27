import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 4차 정산: 월 마감과 대사 차이 (30번, 1606 A). 서버가 아직 없어 가짜 응답으로 화면만 본다.
const C = "SCM_SETTLEMENT_CLOSING", R = "SCM_SETTLEMENT_RECONCILIATION";
const FINANCE = [`${C}:READ`, `${C}:WRITE`, `${R}:READ`, `${R}:WRITE`], APPROVER = [`${C}:READ`, `${C}:APPROVE`, `${R}:READ`];
const row = (over = {}) => ({ closingYm: "2026-11", settlementClosingStatusCd: "PRE_CLOSED", preClosedAt: "2026-12-01T05:40:00", preClosedByAdminNm: "정재무", openDifferenceCnt: 1, blockCnt: 2, closeCancelCnt: 0, ...over });
const detail = (over = {}) => ({
  dataSourceCd: "MOCK", ...row(), rowVer: 3, calculatedAt: "2026-12-01T05:40:00", openDifferenceAmt: 70000, unknownCostItemCnt: 2, provisionalReceiptCnt: 3, estimatedCostItemCnt: 1, pendingAdjustmentCnt: 1, pendingOpeningBalanceCnt: 0,
  checks: [
    { checkCd: "STOCK_CLOSED", levelCd: "OK", messageCn: "11월 재고 월 마감이 끝났습니다." },
    { checkCd: "DIFFERENCE", levelCd: "MEMO", messageCn: "풀리지 않은 차이 1건이 있어 마감하려면 까닭을 적어야 합니다." },
    { checkCd: "PROVISIONAL", levelCd: "FINALIZE", messageCn: "임시 원가로 들어온 입고가 3건입니다." },
    { checkCd: "UNKNOWN_COST", levelCd: "CLOSE", messageCn: "원가를 모르는 품목이 2개입니다." },
  ],
  revenues: [{ salesChannelCd: "APP", brandNm: "모노웨이브", taxationTypeCd: "TAXABLE", salesAmt: 1100000, discountAmt: 100000, pointAmt: 0, netSalesAmt: 909091, vatAmt: 90909, returnAmt: 0, costOfGoodsSoldAmt: null, unknownCostItemCnt: 2, freightAmt: 25000 }],
  balances: [{ balanceTypeCd: "DEPOSIT", openingBalanceAmt: 50000, earnedAmt: 30000, restoredAmt: 0, usedAmt: 10000, withdrawnAmt: 0, revokedAmt: 0, expiredAmt: 0, adjustedAmt: 0, closingBalanceAmt: 70000, ledgerVerifiedAt: "2026-12-01T05:41:00" }],
  vats: [{ vatEvidenceTypeCd: "NONE", vatLineKindCd: "FREE_SUPPLY", taxationTypeCd: "TAXABLE", supplyAmt: 40000, vatAmt: 4000, transactionCnt: 2, includedInTotalYn: "N" }],
  journals: [{ journalSummaryId: 1, accountCd: "A", accountNm: "외상매출금", debitCreditCd: "DEBIT", journalAmt: 1000000 }, { journalSummaryId: 2, accountCd: "B", accountNm: "상품 매출", debitCreditCd: "CREDIT", journalAmt: 1000000 }],
  debitTotalAmt: 1000000, creditTotalAmt: 1000000, history: [{ changedAt: "2026-12-01T05:40:00", beforeStatusCd: "OPEN", afterStatusCd: "PRE_CLOSED", adminNm: "정재무" }], actions: {}, ...over,
});
const ITEM = { itemMonthlyCostId: 1, itemKindCd: "SKU", itemNo: "SKU-1", itemNm: "울 코트 블랙 M", costBasisStatusCd: "UNKNOWN", openingQty: 10, openingAmt: null, inboundQty: 0, inboundAmt: 0, averageUnitCostAmt: null, soldQty: 2, costOfGoodsSoldAmt: null, closingQty: 8, closingAmt: null };
const diff = (over = {}) => ({
  reconciliationDifferenceId: 41, reconciliationKindCd: "COURIER_BILL", counterpartNm: "시연 택배", differenceTypeCd: "BOX_SIZE_MISMATCH", differenceStatusCd: "OPEN", targetText: "운송장 5612-0000-7802", ourAmt: 2500, counterpartAmt: 2800, ourVal: "소형", counterpartVal: "중형", differenceAmt: 300,
  firstOurAmt: 2500, firstCounterpartAmt: 2800, firstDetectedAt: "2026-12-02T06:00:00", lastDetectedAt: "2026-12-05T06:00:00", detectedCnt: 2, recurrenceSn: 2, previousReconciliationDifferenceId: 31, responsibleAdminNm: null, rowVer: 1, ...over,
});
const one = (over = {}) => ({ dataSourceCd: "MOCK", ...diff(), periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", runSn: 2, resolutionCds: ["OUR_RECORD_FIXED", "COUNTERPART_CORRECTED", "ACCEPTED", "NEXT_PERIOD_MATCHED"], actions: { assign: null, resolve: null }, ...over });
const clean = async (page: Page) => {
  // 단추의 색이 바뀌는 0.35초 사이의 중간 색(잴 때마다 다름)이 아니라 바뀐 뒤의 색을 잰다. 기준은 그대로다
  await page.addStyleTag({ content: "*, *::before, *::after { transition: none !important; }" });
  // 단추 색이 바뀌는 도중을 재면 색 대비가 잘못 잡힌다. 바뀜이 끝난 뒤에 재고, 걸리면 어느 요소인지 남긴다
  await page.evaluate(() => Promise.allSettled(document.getAnimations().filter((a) => a.effect?.getComputedTiming().iterations !== Infinity).map((a) => a.finished)));
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};

async function closing(page: Page, perms: string[], d: Record<string, unknown>) {
  const s = { d, sent: [] as { step: string; body: unknown }[], fail: null as unknown };
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/settlement-closings(\?.*)?$/, (r) => json(r, { dataSourceCd: "MOCK", years: ["2026"], items: [row()] }));
  await page.route("**/api/admin/settlement-closings/2026-11", (r) => json(r, s.d));
  await page.route("**/api/admin/settlement-closings/2026-11/item-costs?*", (r) => json(r, { dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: 1, items: [ITEM] }));
  await page.route(/settlement-closings\/2026-11\/(pre-close|close|hand-over|cancel-close|finalize)$/, (r) => {
    s.sent.push({ step: r.request().url().split("/").pop()!, body: r.request().postDataJSON() });
    return s.fail ? json(r, s.fail, 409) : json(r, {});
  });
  return s;
}
const goClosing = async (page: Page) => { await page.goto(`${ADMIN}/settlement-closings/2026-11`); await expect(page.getByRole("heading", { level: 1 })).toContainText("2026년 11월"); };

test("월 마감: 막는 것이 맨 위에 보이고, 모르는 원가는 0원이 아니며, 가짜 자료라고 밝힌다", async ({ page }) => {
  await closing(page, APPROVER, detail({ actions: { close: "원가를 모르는 품목이 2개라 마감할 수 없습니다." } }));
  await page.goto(`${ADMIN}/settlement-closings`);
  await expect(page.getByText("시험용 가짜 자료")).toBeVisible();
  await expect(page.getByRole("region", { name: "월 마감 목록" })).toContainText("2개");
  await clean(page);
  await page.getByRole("link", { name: "2026년 11월" }).click();
  await expect(page.getByText("회계 검토 전, 제출 금지")).toBeVisible();
  await expect(page.getByText("1건, 70,000원")).toBeVisible();
  await expect(page.getByText("모르는 품목 2개, 임시 원가로 들어온 입고 3건, 추정한 품목 1개")).toBeVisible();
  await expect(page.getByText("손실·조정 요청 1건, 처음 값 0건")).toBeVisible();
  const rows = page.getByRole("region", { name: "마감 확인" }).getByRole("row");
  await expect(rows.nth(1)).toContainText("마감 막음");   // 서버가 준 차례와 달리 막는 것이 먼저
  await expect(rows.nth(2)).toContainText("결산 확정 막음");
  await expect(page.getByRole("region", { name: "매출과 원가" })).toContainText("미확인");
  await expect(page.getByRole("region", { name: "품목 월 원가" }).getByText("미확인")).toHaveCount(5);
  await expect(page.getByRole("region", { name: "부가세" })).toContainText("넣지 않음");
  await expect(page.getByRole("button", { name: "마감", exact: true })).toBeDisabled();
  await expect(page.getByText("원가를 모르는 품목이 2개라 마감할 수 없습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "가마감 계산" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "1건, 70,000원" })).toHaveAttribute("href", "/settlement-differences?from=2026-11-01&to=2026-11-30");
  await clean(page);
});

test("장부의 숫자라도 가짜 업체의 줄이 있으면 실제로 오간 돈이 아니라고 알린다", async ({ page }) => {
  const s = await closing(page, FINANCE, detail({ dataSourceCd: "DB" }));   // 서버가 밝히지 않아도 알린다
  await goClosing(page);
  await expect(page.getByText("실제로 오간 돈이 아닙니다.")).toBeVisible();
  await expect(page.getByText("시험용 가짜 자료")).toHaveCount(0);
  s.d = detail({ dataSourceCd: "DB", fakeVendorYn: "N" });
  await page.reload();
  await expect(page.getByText("장부에서 읽은 숫자입니다.")).toBeVisible();
  await expect(page.getByText("실제로 오간 돈이 아닙니다.")).toHaveCount(0);
});

test("마감: 차이가 남으면 까닭을 적어야 하고, 두 번 눌러도 한 번이며, 서버가 막으면 글이 남는다", async ({ page }) => {
  // 까닭이 필요한지는 서버가 정한다. 차이가 남으면 서버는 언제나 MEMO를 준다 (SettlementQueryService)
  const s = await closing(page, APPROVER, detail({ unknownCostItemCnt: 0, checks: [{ checkCd: "OPEN_DIFFERENCE", levelCd: "MEMO", messageCn: "풀리지 않은 대사 차이가 1건 있습니다. 마감하려면 까닭을 적어야 합니다." }], actions: { close: null } }));
  await goClosing(page);
  await page.getByRole("button", { name: "마감", exact: true }).click();
  const d = page.getByRole("dialog", { name: "2026년 11월 마감" }), go = d.getByRole("button", { name: "마감", exact: true });
  await expect(go).toBeDisabled();
  await d.getByLabel("남은 것이 있는 채 마감하는 까닭 (필수)").fill("택배사가 12월에 고침");
  await clean(page);
  s.fail = { code: "SETTLEMENT_SAME_ADMIN", detail: "가마감한 사람은 마감할 수 없습니다." };
  await go.click();
  await expect(d.getByRole("alert")).toContainText("가마감한 사람은 마감할 수 없습니다.");
  await expect(d.getByLabel("남은 것이 있는 채 마감하는 까닭 (필수)")).toHaveValue("택배사가 12월에 고침");
  s.fail = null;
  s.d = detail({ settlementClosingStatusCd: "CLOSED", closedAt: "2026-12-05T10:00:00", closedByAdminNm: "윤승인" });
  await go.evaluate((b: HTMLButtonElement) => { b.click(); b.click(); });
  await expect(page.getByRole("status").filter({ hasText: "마감했습니다." })).toBeVisible();
  expect(s.sent).toHaveLength(2);
  expect(s.sent[1]).toEqual({ step: "close", body: { rowVer: 3, noteCn: "택배사가 12월에 고침" } });
});

test("결산 확정: 달을 적어야 하고, 마감 취소는 까닭을 적어야 한다", async ({ page }) => {
  const s = await closing(page, APPROVER, detail({ settlementClosingStatusCd: "CLOSED", closedAt: "2026-12-05T10:00:00", openDifferenceCnt: 0, openDifferenceAmt: 0, actions: { cancelClose: null, finalize: null } }));
  await goClosing(page);
  await page.getByRole("button", { name: "마감 취소" }).click();
  const x = page.getByRole("dialog", { name: "2026년 11월 마감 취소" });
  await expect(x.getByRole("button", { name: "마감 취소" })).toBeDisabled();
  await x.getByRole("button", { name: "취소", exact: true }).click();
  await page.getByRole("button", { name: "결산 확정" }).click();
  const d = page.getByRole("dialog", { name: "2026년 11월 결산 확정" }), go = d.getByRole("button", { name: "결산 확정" });
  await d.getByLabel("확인을 위해 2026-11을 적으세요").fill("2026-10");
  await expect(go).toBeDisabled();
  await d.getByLabel("확인을 위해 2026-11을 적으세요").fill("2026-11");
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "결산을 확정했습니다." })).toBeVisible();
  expect(s.sent).toEqual([{ step: "finalize", body: { rowVer: 3 } }]);
});

async function differences(page: Page, perms: string[], d: Record<string, unknown>) {
  const s = { d, sent: [] as unknown[], fail: false };
  await adminSession(page, perms);
  await page.route("**/api/admin/settlement-differences?*", (r) => json(r, { dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: 1, openCnt: 1, items: [diff()] }));
  await page.route("**/api/admin/settlement-differences/41", (r) => json(r, s.d));
  await page.route("**/api/admin/settlement-differences/41/*", (r) => {
    s.sent.push(r.request().postDataJSON());
    if (!s.fail) return json(r, {});
    s.fail = false;
    s.d = one({ counterpartAmt: 3000, differenceAmt: 500, rowVer: 2 });
    return json(r, { code: "ROW_VERSION_CONFLICT", detail: "행 버전" }, 409);
  });
  await page.goto(`${ADMIN}/settlement-differences`);
  await page.getByRole("button", { name: /차이 보기$/ }).click();
  return s;
}

test("차이 처리: 그사이 금액이 바뀌면 새 금액을 확인해야 다시 보내고, 쓴 글은 남는다", async ({ page }) => {
  const s = await differences(page, FINANCE, one());
  const d = page.getByRole("dialog", { name: "차이 건" }), go = d.getByRole("button", { name: "처리", exact: true });
  await expect(d).toContainText("해결 뒤 다시 나옴, 2번째");
  await expect(d).toContainText("우리 소형, 2,500원 / 상대 중형, 2,800원 / 차이 +300원");
  await expect(go).toBeDisabled();
  await d.getByRole("combobox", { name: "어떻게 처리했나" }).click();
  await expect(page.getByRole("option", { name: "손실로 처리" })).toHaveCount(0);   // 서버가 열지 않은 방법은 보이지 않는다
  await page.getByRole("option", { name: "차이를 인정" }).click();
  await d.getByLabel("처리 내용 (필수)").fill("규격을 다시 재니 중형이 맞음");
  await clean(page);
  s.fail = true;
  await go.click();
  await expect(d).toContainText("그사이 금액이 바뀌었습니다. +300원 → +500원");
  await expect(go).toBeDisabled();
  await expect(d.getByLabel("처리 내용 (필수)")).toHaveValue("규격을 다시 재니 중형이 맞음");
  await d.getByRole("button", { name: "새 금액을 확인했습니다" }).click();
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "차이를 처리했습니다." })).toBeVisible();
  expect(s.sent).toEqual([1, 2].map((rowVer) => ({ differenceResolutionCd: "ACCEPTED", handlingMemoCn: "규격을 다시 재니 중형이 맞음", rowVer })));
});

test("끝난 차이는 까닭을 적어 다시 올리고, 응답으로 온 새 건이 열린다", async ({ page }) => {
  const sent: unknown[] = [];
  await differences(page, FINANCE, one({ differenceStatusCd: "RESOLVED", differenceResolutionCd: "ACCEPTED", resolvedAt: "2026-12-06T10:00:00", handlingMemoCn: "인정함", actions: { assign: "이미 끝난 차이입니다.", resolve: "이미 끝난 차이입니다.", reraise: null } }));
  const next = one({ reconciliationDifferenceId: 42, recurrenceSn: 3, previousReconciliationDifferenceId: 41, handlingMemoCn: null });
  await page.route("**/api/admin/settlement-differences/41/reraise", (r) => { sent.push(r.request().postDataJSON()); return json(r, next); });
  await page.route("**/api/admin/settlement-differences/42", (r) => json(r, next));
  const d = page.getByRole("dialog", { name: "차이 건" });
  await expect(d.getByRole("button", { name: "내가 맡기" })).toHaveCount(0);
  await expect(d.getByRole("button", { name: "다시 올리기" })).toBeDisabled();
  await d.getByLabel("다시 올리는 까닭").fill("택배사가 다시 청구함");
  await clean(page);
  await d.getByRole("button", { name: "다시 올리기" }).click();
  await expect(d).toContainText("해결 뒤 다시 나옴, 3번째");
  await expect(d.getByRole("button", { name: "앞서 해결한 건 보기" })).toBeVisible();
  expect(sent).toEqual([{ reasonCn: "택배사가 다시 청구함", rowVer: 1 }]);
});

test("조회 권한만 있으면 처리 칸이 없고, 월 마감 권한이 없으면 메뉴도 없다", async ({ page }) => {
  await differences(page, [`${R}:READ`], one({ actions: {} }));
  const d = page.getByRole("dialog", { name: "차이 건" });
  await expect(d).toContainText("처음 찾은 금액");
  await expect(d.getByRole("button", { name: /처리|맡기/ })).toHaveCount(0);
  await d.getByRole("button", { name: "닫기" }).last().click();
  await expect(page.getByRole("link", { name: "월 마감" })).toHaveCount(0);
  await clean(page);
});

const page1 = (items: unknown[]) => ({ dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: items.length, items });
const bank = (over = {}) => ({ bankTransactionId: 7, transactedAt: "2026-12-03T14:20:00", companyAccountCd: "MAIN", companyAccountNm: "주거래 계좌", bankDirectionCd: "WITHDRAWAL", transactionAmt: 1000000, bankSummaryCn: "SP2611-0001", counterpartAccountMaskedVal: "****1234", transferReferenceNo: "SP2611-0001", matchStatusCd: "UNMATCHED", bankMatchTargetCd: null, matchedText: null, unidentified: true, actions: { match: null }, ...over });
const payout = (over = {}) => ({ pgPayoutId: 11, externalVendorId: 71, vendorNm: "시연 PG", pgMidVal: "mw_card", payoutDt: "2026-12-03", transactionCnt: 9, approvedAmt: 1050000, canceledAmt: 20000, feeTotalAmt: 30000, carriedInAmt: 0, heldChangeAmt: 0, heldBalanceAmt: 0, expectedPayoutAmt: 1000000, shortfallAmt: 0, pgPayoutStatusCd: "EXPECTED", ...over });
const contract = (over = {}) => ({ pgFeeContractId: 5, externalVendorId: 71, paymentMethodCd: "CARD", cardCompanyCd: "SHINHAN", applyStartDt: "2026-01-01", feeRt: 2.2, fixedFeeAmt: 0, interestFreeShareJson: '{"3":1.5,"6":2}', rowVer: 4, ...over });
async function recon(page: Page, perms: string[]) {
  const s = { sent: [] as { path: string; body: unknown }[], fail: null as unknown, bank: [bank()], payouts: [payout()], contracts: [contract()] };
  await adminSession(page, perms);
  await page.route("**/api/admin/settlement-differences?*", (r) => json(r, { ...page1([]), openCnt: 3 }));
  await page.route(/\/api\/admin\/settlement-files(\?.*)?$/, (r) => {
    if (r.request().method() === "GET") return json(r, page1([{ externalFileId: 1, externalFileTypeCd: "COURIER_BILL", vendorNm: "시연 택배", periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", fileSn: 2, externalFileStatusCd: "FAILED", fileNm: "nov.csv", receivedAt: "2026-12-02T09:00:00", uploadedByAdminNm: "정재무", loadErrorCn: "합계가 줄의 합과 다릅니다." }]));
    s.sent.push({ path: "files", body: r.request().postData() });
    return s.fail ? json(r, s.fail, 400) : json(r, { lineCnt: 120 }, 201);
  });
  await page.route("**/api/admin/settlement-files/options", (r) => json(r, { uploadFileTypeCds: ["PG_SETTLEMENT", "BANK_STATEMENT", "COURIER_BILL"], vendors: [{ externalVendorId: 41, vendorNm: "시연 택배", fileTypeCds: ["COURIER_BILL"] }, { externalVendorId: 71, vendorNm: "시연 PG", fileTypeCds: ["PG_SETTLEMENT"] }] }));
  await page.route(/\/api\/admin\/settlement-runs(\?.*)?$/, (r) => {
    return json(r, page1([{ settlementRunId: 3, reconciliationKindCd: "COURIER_BILL", vendorNm: "시연 택배", periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", runSn: 1, settlementRunStatusCd: "COMPLETED", ourCnt: 100, ourAmt: 250000, counterpartCnt: 100, counterpartAmt: 250300, differenceCnt: 1, differenceAmt: 300, startedAt: "2026-12-02T09:10:00", superseded: true }]));
  });
  await page.route(/\/api\/admin\/bank-transactions(\?.*)?$/, (r) => json(r, page1(s.bank)));
  await page.route(/\/api\/admin\/settlement-(bank|pg)\//, (r) => {
    const u = new URL(r.request().url()), path = u.pathname.replace("/api/admin/", "");
    if (r.request().method() === "GET") return json(r, path === "settlement-pg/payouts" ? page1(s.payouts.filter((p) => !u.searchParams.get("status") || p.pgPayoutStatusCd === u.searchParams.get("status"))) : s.contracts);
    s.sent.push({ path, body: r.request().postDataJSON() });
    return s.fail ? json(r, s.fail, 409) : json(r, {}, 201);
  });
  return s;
}

test("파일 올리기: 틀린 줄이 있으면 그 줄을 보이고 받지 않으며, 세금계산서 칸은 짝을 맞춰야 한다", async ({ page, browserName }) => {
  const s = await recon(page, FINANCE);
  await page.goto(`${ADMIN}/settlement-files`);
  await expect(page.getByRole("region", { name: "받은 파일 목록" })).toContainText("합계가 줄의 합과 다릅니다.");
  await clean(page);
  await page.getByRole("button", { name: "파일 올리기" }).click();
  const d = page.getByRole("dialog", { name: "파일 올리기" }), go = d.getByRole("button", { name: "올리기", exact: true });
  const pick = async (name: string, option: string) => { await d.getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option }).click(); };
  await pick("종류", "은행 거래 내역");
  await expect(d.getByLabel("파일 (.xlsx)")).toHaveAttribute("accept", ".xlsx");
  await page.route("**/api/admin/settlement-bank/transactions/template", r => r.fulfill({
    status: 200, contentType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    headers: { "Content-Disposition": 'attachment; filename="bank-statement-template.xlsx"' },
    body: Buffer.from("모의 다운로드 응답: 실제 엑셀 해석 시험은 아님"),
  }));
  const downloading = page.waitForEvent("download");
  await d.getByRole("button", { name: "양식 받기", exact: true }).click();
  expect((await downloading).suggestedFilename()).toBe("bank-statement-template.xlsx");
  await page.route("**/api/admin/settlement-bank/transactions/template", r => json(r, { code: "ADMIN_PERMISSION_DENIED", detail: "양식을 받을 권한이 없습니다." }, 403));
  await d.getByRole("button", { name: "양식 받기", exact: true }).click();
  await expect(d.getByRole("alert").filter({ hasText: "이 작업을 할 권한이 없습니다." })).toBeVisible();   // 권한 없음은 서버 글이 아니라 공통 문장(lib/errors)으로 보인다
  await expect(d.getByRole("combobox", { name: "보낸 곳" })).toHaveCount(0);
  await expect(d).toContainText("상대 계좌번호는 가린 값만 저장합니다.");
  await pick("종류", "택배 청구서");
  await expect(d.getByRole("button", { name: "양식 받기", exact: true })).toHaveCount(0);
  await d.getByRole("combobox", { name: "보낸 곳" }).click();
  await expect(page.getByRole("option", { name: "시연 PG" })).toHaveCount(0);
  await page.getByRole("option", { name: "시연 택배" }).click();
  await d.getByLabel("기간 시작").fill("2026-11-01");
  await d.getByLabel("기간 끝").fill("2026-11-30");
  await d.getByLabel("파일 (.xlsx)").setInputFiles({ name: "nov.csv", mimeType: "text/csv", buffer: Buffer.from("a,b") });
  await expect(d.getByRole("alert").filter({ hasText: ".xlsx 파일만" })).toBeVisible();
  await expect(go).toBeDisabled();
  await d.getByLabel("파일 (.xlsx)").setInputFiles({ name: "nov.xlsx", mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buffer: Buffer.from("모의 업로드 응답용 자료") });
  await d.getByLabel("세금계산서 승인번호 (선택)").fill("DEMO-1");
  await expect(go).toBeDisabled();
  await d.getByLabel("세금계산서 작성 일자 (선택)").fill("2026-11-30");
  await d.getByLabel("청구 공급가액 (선택)").fill("250000");
  await d.getByLabel("청구 부가세 (선택)").fill("25000");
  await clean(page);
  s.fail = { code: "EXCEL_ROWS_INVALID", detail: "틀린 줄이 1개 있어 받지 않았습니다.", errors: [{ rowNo: 14, message: "송장번호가 비었습니다." }] };
  await go.click();
  await expect(d.getByRole("region", { name: "틀린 줄" })).toContainText("송장번호가 비었습니다.");
  s.fail = null;
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "120줄입니다." })).toBeVisible();
  // WebKit은 함께 보낸 JSON 조각의 내용을 시험 도구에 보여 주지 않는다. 보낸 값은 나머지 두 브라우저가 확인한다
  if (browserName !== "webkit") expect(s.sent[1].body).toContain('"externalVendorId":41');
});

const choose = async (page: Page, box: string, option: string | RegExp) => { await page.getByRole("dialog").getByRole("combobox", { name: box }).click(); await page.getByRole("option", { name: option }).click(); };

test("은행 거래: 입금은 금액이 같은 PG 지급이 먼저 나오고, 금액이 다르면 차이가 남는다고 알리며, 두 번 눌러도 한 번만 보낸다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  s.bank = [bank({ bankDirectionCd: "DEPOSIT", unidentified: false, transferReferenceNo: null })];
  s.payouts = [payout({ pgPayoutId: 12, payoutDt: "2026-12-02", expectedPayoutAmt: 990000 }), payout(), payout({ pgPayoutId: 13, payoutDt: "2026-12-04" })];
  await page.goto(`${ADMIN}/bank-transactions`);
  await expect(page.getByRole("navigation", { name: "대사" })).toContainText("차이 건3");
  await clean(page);
  await page.getByRole("button", { name: "맞추기", exact: true }).click();
  const d = page.getByRole("dialog", { name: "거래 맞추기" }), go = d.getByRole("button", { name: "맞추기" });
  await d.getByRole("combobox", { name: "무엇으로 맞추나" }).click();
  await expect(page.getByRole("option")).toHaveText(["고르세요", "PG 지급과 맞추기", "회사 계좌 간 이체(으)로 구분", "기타(으)로 구분"]);   // 업체 대금은 출금만
  await page.getByRole("option", { name: "PG 지급과 맞추기" }).click();
  await d.getByRole("combobox", { name: "PG 지급" }).click();
  await expect(page.getByRole("option")).toHaveText(["고르세요", /1,000,000원/, /990,000원/]);   // 지급일이 입금보다 늦은 13번은 없다
  await page.getByRole("option", { name: /990,000원/ }).click();
  await expect(d).toContainText("받을 돈은 990,000원인데 들어온 돈은 1,000,000원입니다.");
  await choose(page, "PG 지급", /1,000,000원/);
  await expect(d.getByText("다른 금액이 차이 건으로 남습니다.")).toHaveCount(0);
  await clean(page);
  await go.evaluate((b: HTMLButtonElement) => { b.click(); b.click(); });
  await expect(page.getByRole("status").filter({ hasText: "PG 지급과 맞췄습니다." })).toBeVisible();
  expect(s.sent).toEqual([{ path: "settlement-bank/transactions/7/pg-payout", body: { pgPayoutId: 11 } }]);
});

test("은행 거래: 맞춘 출금은 되돌아온 돈으로만 묶을 수 있고, 같은 계좌와 같은 금액만 후보다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  const back = { bankDirectionCd: "DEPOSIT", unidentified: false, transactedAt: "2026-12-04T09:00:00" };
  s.bank = [bank({ matchStatusCd: "MATCHED", bankMatchTargetCd: "SUPPLIER_PAYMENT", matchedText: "SP2611-0001", unidentified: false }), bank({ ...back, bankTransactionId: 8 }), bank({ ...back, bankTransactionId: 9, transactionAmt: 999999 }), bank({ ...back, bankTransactionId: 10, companyAccountCd: "SUB" })];
  await page.goto(`${ADMIN}/bank-transactions`);
  await page.getByRole("button", { name: "되돌아옴" }).click();
  const d = page.getByRole("dialog", { name: "거래 맞추기" });
  await d.getByRole("combobox", { name: "무엇으로 맞추나" }).click();
  await expect(page.getByRole("option")).toHaveText(["고르세요", "되돌아온 송금으로 묶기"]);
  await page.getByRole("option", { name: "되돌아온 송금으로 묶기" }).click();
  await d.getByRole("combobox", { name: "되돌아온 입금" }).click();
  await expect(page.getByRole("option")).toHaveCount(2);
  await page.getByRole("option").nth(1).click();
  s.fail = { code: "SETTLEMENT_STATE_CONFLICT", detail: "다른 처리가 먼저 끝난 거래입니다." };
  await d.getByRole("button", { name: "맞추기" }).click();
  await expect(d.getByRole("alert")).toContainText("다른 처리가 먼저 끝난 거래입니다.");
  s.fail = null;
  await d.getByRole("button", { name: "맞추기" }).click();
  await expect(page.getByRole("status").filter({ hasText: "묶었습니다." })).toBeVisible();
  expect(s.sent.at(-1)).toEqual({ path: "settlement-bank/transactions/7/returned", body: { depositBankTransactionId: 8 } });
});

test("다시 맞추기: 은행은 기간을 정해, PG 파일은 줄에서 바로 다시 맞춘다. 앞 실행은 남는다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  await page.goto(`${ADMIN}/bank-transactions`);
  await page.getByRole("button", { name: "기간을 정해 다시 맞추기" }).click();
  const d = page.getByRole("dialog", { name: "기간을 정해 다시 맞추기" }), go = d.getByRole("button", { name: "다시 맞추기" });
  await d.getByLabel("기간 시작").fill("2026-12-05");
  await d.getByLabel("기간 끝").fill("2026-12-01");
  await expect(go).toBeDisabled();
  await d.getByLabel("기간 시작").fill("2026-12-01");
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "다시 맞췄습니다." })).toBeVisible();
  await page.route(/\/api\/admin\/settlement-files(\?.*)?$/, (r) => json(r, page1([{ externalFileId: 21, externalFileTypeCd: "PG_SETTLEMENT", vendorNm: "시연 PG", periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", fileSn: 1, externalFileStatusCd: "LOADED", fileNm: "pg.xlsx", receivedAt: "2026-12-02T09:00:00" }])));
  await page.goto(`${ADMIN}/settlement-files`);
  await expect(page.getByRole("button", { name: "원본" })).toHaveCount(0);   // 내려받기 권한이 따로다
  await page.getByRole("button", { name: "다시 맞추기" }).click();
  await expect(page.getByRole("status").filter({ hasText: "우리 결제와 다시 맞췄습니다." })).toBeVisible();
  expect(s.sent).toEqual([{ path: "settlement-bank/reconcile", body: { start: "2026-12-01", end: "2026-12-01" } }, { path: "settlement-pg/files/21/reconcile", body: null }]);
  await page.goto(`${ADMIN}/settlement-runs`);
  await expect(page.getByRole("region", { name: "대사 실행 목록" })).toContainText("다시 돌림");
  await clean(page);
});

test("PG 지급: 모자란 날은 받을 돈 0원과 모자란 금액을 나눠 보이고, 처리 방식은 정하지 않음으로 둔다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  s.payouts = [payout({ approvedAmt: 10000, canceledAmt: 130000, feeTotalAmt: 0, expectedPayoutAmt: 0, shortfallAmt: -120000, negativeSettlementMethodCd: "UNDECIDED" }), payout({ pgPayoutId: 12, pgPayoutStatusCd: "MISMATCHED", depositedAmt: 999000 })];
  await page.goto(`${ADMIN}/pg-payouts`);
  const rows = page.getByRole("region", { name: "PG 지급 목록" }).getByRole("row");
  await expect(rows.nth(1)).toContainText(/모자란 금액 [-−]120,000원/);
  await expect(rows.nth(1)).toContainText("모자란 금액: 정하지 않음");
  await expect(rows.nth(2)).toContainText("999,000원");
  await expect(rows.nth(2)).toContainText("금액 다름");
  await expect(page.getByText("시험용 가짜 자료")).toBeVisible();
  await clean(page);
});

test("수수료 계약: 간편결제는 제공사가 필수이고, 겹치면 까닭을 보이며, 끝낼 때 본 판의 번호를 보낸다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  await page.goto(`${ADMIN}/pg-fee-contracts`);
  await expect(page.getByRole("region", { name: "PG 수수료 계약 목록" })).toContainText("3개월 1.5%, 6개월 2%");
  await clean(page);
  await page.getByRole("button", { name: "계약 등록" }).click();
  const d = page.getByRole("dialog", { name: "수수료 계약 등록" }), go = d.getByRole("button", { name: "등록" });
  await choose(page, "결제 수단", "간편결제");
  await d.getByLabel("시작하는 날").fill("2027-01-01");
  await d.getByLabel("수수료율 (%)").fill("1.8");
  await expect(go).toBeDisabled();
  await choose(page, "간편결제 제공사", "카카오페이");
  await d.getByLabel("무이자 할부에서 우리가 부담하는 율 (선택)").fill("1:2");
  await expect(d.getByRole("alert")).toContainText("개월은 2~60");
  await expect(go).toBeDisabled();
  await d.getByLabel("무이자 할부에서 우리가 부담하는 율 (선택)").fill("");
  await clean(page);
  s.fail = { code: "SETTLEMENT_STATE_CONFLICT", detail: "적용 기간이 겹치는 계약이 있습니다: 2026-01-01 ~ . 앞 계약을 먼저 끝내세요." };
  await go.click();
  await expect(d.getByRole("alert")).toContainText("겹치는 계약");
  s.fail = null;
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "계약을 등록했습니다." })).toBeVisible();
  expect(s.sent.at(-1)!.body).toEqual({ externalVendorId: 71, paymentMethodCd: "EASY_PAY", cardCompanyCd: null, easyPayProviderCd: "KAKAO_PAY", applyStartDt: "2027-01-01", applyEndDt: null, feeRt: 1.8, fixedFeeAmt: 0, interestFreeShare: null, contractMemoCn: null });
  await page.getByRole("button", { name: "끝내기" }).click();
  const e = page.getByRole("dialog", { name: "계약 끝내기" });
  await e.getByLabel(/끝나는 날/).fill("2026-12-31");
  await e.getByRole("button", { name: "끝내기" }).click();
  await expect(page.getByRole("status").filter({ hasText: "계약을 끝냈습니다." })).toBeVisible();
  expect(s.sent.at(-1)).toEqual({ path: "settlement-pg/fee-contracts/5/end", body: { applyEndDt: "2026-12-31", rowVer: 4 } });
});

test("대사 메뉴: 조회 권한만 있으면 맞추기, 다시 맞추기, 올리기, 계약 단추가 없다", async ({ page }) => {
  await recon(page, APPROVER);
  for (const [path, region] of [["bank-transactions", "은행 거래 목록"], ["settlement-files", "받은 파일 목록"], ["pg-fee-contracts", "PG 수수료 계약 목록"], ["pg-payouts", "PG 지급 목록"]]) {
    await page.goto(`${ADMIN}/${path}`);
    await expect(page.getByRole("region", { name: region })).toBeVisible();
    await expect(page.getByRole("main").getByRole("button", { name: /맞추기|올리기|등록|끝내기|원본/ })).toHaveCount(0);
  }
});
