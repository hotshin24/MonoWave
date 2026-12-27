import { test, expect } from "@playwright/test";
import { ADMIN, CUSTOMER, adminSession, memberSession, json } from "./lib";
import { seedAccessReason } from "../lib/accessReason.mjs";

// : 고객·관리자 화면을 하나의 합성 상태로 잇는 화면 계약 시험이다.
// 실제 서버, 은행, DB 원장·감사 기록의 정합성이나 송금 횟수를 입증하지 않는다.
// 실행 환경은 고객 NEXT_PUBLIC_POINTS=view 또는 on, 고객·관리자 모의 앱 모두 필요하다.
for (const outcome of ["COMPLETED", "FAILED", "TRANSFERRING"] as const) {
  test(`F069 고객 신청부터 원장·감사 재조회까지: ${outcome}`, async ({ page, context }) => {
    let actor = 1, submitted = false, approvals = 0, sends = 0, inquiries = 0;
    let balance = 10000, ledgerReads = 0, auditReads = 0;
    const at = "2026-12-27T12:00:00";
    const row = { id: 5, memberId: 7, amount: 1000, status: "REQUESTED", requestedAt: at,
      canceledAt: null, completedAt: null as string | null, failedAt: null as string | null,
      transferRequestedByAdminUserId: null as number | null, transferRequestedAt: null as string | null,
      approvedByAdminUserId: null as number | null, approvedAt: null as string | null,
      transferReferenceNo: null as string | null, inquiryCount: 0, retryCount: 0,
      manualCheckRequired: false, failureReason: null as string | null, rejectionReason: null };
    const ledger = [{ depositLedgerId: 1, transactionTypeCd: "CREDIT", creditReasonCd: "REFUND_CREDIT",
      amt: 10000, description: "합성 환불", orderNo: null, createdAt: at }];
    const audit: Record<string, unknown>[] = [];
    const record = (actionTypeCd: string) => audit.push({ adminActionLogId: audit.length + 1,
      adminUserId: actor, adminNm: `시험 관리자 ${actor}`, actionTypeCd, screenFunctionCd: "PAY_DEPOSIT",
      targetTableNm: "PAY_DEPOSIT_PAYOUT_REQUEST", targetRowId: 5, resultCd: "SUCCESS", loggedAt: at,
      referenceJson: JSON.stringify({ requester: row.transferRequestedByAdminUserId,
        approver: row.approvedByAdminUserId, amount: row.amount, status: row.status, reference: row.transferReferenceNo }), dataChanges: [] });
    await memberSession(page);
    await page.route("**/api/members/me", r => json(r, { name: "합성 회원", nickname: "payout", memberStatusCd: "ACTIVE" }));
    await page.route("**/api/members/me/points", r => json(r, { balanceAmt: 0, scheduledAmt: 0, expiringAmt: 0, hasHistory: false }));
    await page.route("**/api/members/me/deposits", r => json(r, { balanceAmt: balance, payoutableAmt: balance, hasHistory: true }));
    await page.route("**/api/members/me/deposits/history?**", r => { ledgerReads++; return json(r, { items: [...ledger].reverse(), nextCursor: null }); });
    await page.route("**/api/members/me/deposits/payouts**", async r => {
      if (r.request().method() === "GET") return json(r, submitted ? [row] : []);
      expect(submitted, "고객 중복 신청 없음").toBe(false);
      const body = r.request().postDataJSON();
      expect(body.amount).toBe(1000); expect(body.requestKey).toMatch(/^[A-Za-z0-9_-]+$/);
      submitted = true; balance -= 1000;
      ledger.push({ ...ledger[0], depositLedgerId: 2, transactionTypeCd: "PAYOUT", amt: -1000, description: "출금 신청" });
      return json(r, row);
    });
    await page.goto(`${CUSTOMER}/account/points?tab=credit`);
    const credit = page.getByRole("tabpanel", { name: "Store credit" });
    const withdrawals = page.getByRole("region", { name: "Credit withdrawals" });
    await withdrawals.getByLabel("Withdrawal amount (KRW)").fill("1000");
    await withdrawals.getByRole("button", { name: "Request withdrawal", exact: true }).click();
    await expect(withdrawals.getByRole("status")).toHaveText("Withdrawal requested.");
    await expect(credit).toContainText("Available₩9,000");
    await expect(credit.getByRole("listitem").filter({ hasText: "Withdrawn" })).toContainText("−₩1,000");

    // 관리자 두 화면의 합성 응답 주체를 각각 고정한다. 실제 인증 세션 분리 검증은 아니다.
    const writer = await context.newPage(), reviewer = await context.newPage();
    const permissions = ["PAY_DEPOSIT:READ", "PAY_DEPOSIT:WRITE", "PAY_DEPOSIT:APPROVE", "SYS_ADMIN_ACTION_LOG:READ"];
    for (const [admin, id] of [[writer, 1], [reviewer, 2]] as const) {
      await adminSession(admin, permissions, []);
      await seedAccessReason(admin, id, "SYSTEM_OPERATION");
      await admin.route("**/api/admin/me", r => json(r, { adminUserId: id, loginId: `mock${id}`, adminNm: `시험 관리자 ${id}`, stage: "ACTIVE", permissions, warehouseScopes: [] }));
      await admin.route("**/api/admin/deposit-payouts**", async r => {
        actor = id;
        const path = new URL(r.request().url()).pathname;
        if (r.request().method() === "GET") return json(r, path.endsWith("/5") ? row : [row]);
        if (path.endsWith("/transfer-request") && row.transferRequestedByAdminUserId == null) {
          row.transferRequestedByAdminUserId = id; row.transferRequestedAt = at; record("CREATE");
        } else if (path.endsWith("/approve")) {
          if (row.transferRequestedByAdminUserId === id) return json(r, { code: "ADMIN_PERMISSION_DENIED" }, 403);
          if (row.approvedByAdminUserId != null) return json(r, row);
          approvals++; sends++; row.approvedByAdminUserId = id; row.approvedAt = at;
          row.transferReferenceNo = "DW2026-5"; row.status = "TRANSFERRING"; record("APPROVE");
          row.status = outcome;
          if (outcome === "COMPLETED") row.completedAt = at;
          if (outcome === "FAILED") {
            row.failedAt = at; row.failureReason = "은행이 최종 실패를 확인함"; balance += 1000;
            ledger.push({ ...ledger[0], depositLedgerId: 3, transactionTypeCd: "PAYOUT_CANCEL", amt: 1000, description: "출금 복원" });
          }
          if (outcome === "TRANSFERRING") row.failureReason = "은행 이체 결과 확인 대기";
          record("UPDATE");
        } else if (path.endsWith("/inquire") && row.status === "TRANSFERRING") {
          inquiries++; row.inquiryCount++; record("UPDATE");
        } else return json(r, { code: "ROW_VERSION_CONFLICT" }, 409);
        return json(r, row);
      });
      await admin.route("**/api/admin/admin-action-logs**", r => {
        auditReads++;
        const path = new URL(r.request().url()).pathname;
        const id = Number(path.split("/").at(-1));
        return json(r, Number.isFinite(id) ? audit.find(x => x.adminActionLogId === id) : { items: audit, totalCnt: audit.length, page: 1, size: 20, from: "2026-12-27", to: "2026-12-27" });
      });
    }
    const actions = (p: typeof writer) => p.getByRole("region", { name: "출금 처리" });
    await writer.goto(`${ADMIN}/deposit-payouts?id=5`);
    await actions(writer).getByRole("button", { name: "이체 요청", exact: true }).click();
    await expect(writer.getByTestId("deposit-payout-detail")).toContainText("승인 대기");
    await expect(actions(writer).getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    await expect(actions(writer)).toContainText("본인이 이체 요청한 출금은 승인할 수 없습니다");
    expect(approvals).toBe(0); expect(sends).toBe(0);
    await reviewer.goto(`${ADMIN}/deposit-payouts?id=5`);
    await actions(reviewer).getByRole("button", { name: "승인", exact: true }).click();
    await expect(reviewer.getByTestId("deposit-payout-detail")).toContainText("DW2026-5");
    await expect(actions(reviewer).getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    if (outcome === "TRANSFERRING") {
      await expect(actions(reviewer).getByRole("button", { name: "이체 요청", exact: true })).toBeDisabled();
      await actions(reviewer).getByRole("button", { name: "결과 조회", exact: true }).click();
      await expect.poll(() => inquiries).toBe(1);
    }
    await reviewer.reload();
    const detail = reviewer.getByTestId("deposit-payout-detail");
    const state = detail.locator("dl > div").filter({ has: reviewer.getByText("상태", { exact: true }) });
    await expect(state).toContainText({ COMPLETED: "완료", FAILED: "실패", TRANSFERRING: "이체 중" }[outcome]);
    expect(approvals).toBe(1); expect(sends).toBe(1);
    const priorLedgerReads = ledgerReads;
    await page.reload();
    await expect(withdrawals.getByRole("listitem")).toContainText({ COMPLETED: "Completed", FAILED: "Failed", TRANSFERRING: "Processing" }[outcome]);
    await expect(credit).toContainText(outcome === "FAILED" ? "Available₩10,000" : "Available₩9,000");
    await expect(credit.getByRole("listitem").filter({ hasText: "Withdrawn" })).toHaveCount(1);
    await expect(credit.getByRole("listitem").filter({ hasText: "Withdrawal canceled" })).toHaveCount(outcome === "FAILED" ? 1 : 0);
    expect(ledgerReads).toBeGreaterThan(priorLedgerReads);
    const beforeAudit = auditReads;
    await reviewer.goto(`${ADMIN}/action-logs?targetTableNm=PAY_DEPOSIT_PAYOUT_REQUEST&targetId=5&id=${audit.length}`);
    await expect(reviewer.getByRole("heading", { name: "작업", exact: true })).toBeVisible();
    await expect(reviewer.locator("main")).toContainText("DW2026-5");
    await expect(reviewer.locator("main")).toContainText("시험 관리자 2");
    const reference = reviewer.locator("main table").filter({ has: reviewer.getByRole("rowheader", { name: "reference", exact: true }) });
    for (const [key, value] of [["requester", "1"], ["approver", "2"], ["amount", "1000"], ["status", outcome]]) {
      await expect(reference.getByRole("row").filter({ has: reviewer.getByRole("rowheader", { name: key, exact: true }) }).getByRole("cell")).toHaveText(value);
    }
    expect(auditReads).toBeGreaterThan(beforeAudit);
    await reviewer.reload();
    await expect(reviewer.locator("main")).toContainText("DW2026-5");
  });
}
