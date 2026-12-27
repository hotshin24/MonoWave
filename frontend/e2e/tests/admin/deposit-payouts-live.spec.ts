import { readFileSync } from "node:fs";
import { test, expect, secondAdmin, memoryState, memoryAdmin } from "./c34-057-support";
import { ADMIN, BACKEND } from "../../lib/env";
import { bankSendEvidence } from "../../lib/bankSendEvidence";

 
test("준비 출금: 이체 요청→본인·무권한 차단→타인 승인→재조회", async ({ page, admin, browser }) => {
  test.skip(process.env.C34_057_COPY !== "shop_try", "1번의 shop_try 전용 실행 설정과 준비 자료 필요");
  expect(process.env.C34_057_COPY, "환경: shop_try 전용 설정 필요").toBe("shop_try");
  const manifest = JSON.parse(readFileSync(process.env.C36_SCREEN_MANIFEST!, "utf8"));
  expect(manifest.status).toBe("PREPARED_NOT_VERIFIED");
  const supplied = manifest.F069 as { id: number; memberId: number; amount: number; status: string };
  expect(Number.isSafeInteger(supplied.id) && supplied.id > 0).toBe(true);
  expect(supplied.amount).toBe(1000);
  const path = `/api/admin/deposit-payouts/${supplied.id}`;
  type Row = typeof supplied & { transferRequestedByAdminUserId: number | null; approvedByAdminUserId: number | null; transferReferenceNo: string | null; approvedAt: string | null };
  const read = () => admin.call<Row>("GET", path);
  const token = process.env.PREP_CUSTOMER_A_TOKEN;
  expect(token, "자료: 합성 A 정식 토큰 필요").toBeTruthy();
  const customerRead = async (suffix: string) => {
    const response = await page.request.get(`${BACKEND}/api/members/${suffix}`, { headers: { Authorization: `Bearer ${token}`, "X-Sales-Channel": "PC" } });
    expect(response.ok()).toBe(true);
    return response.json();
  };
  expect((await customerRead("me")).memberNo).toBe(process.env.PREP_CUSTOMER_A_MEMBER_NO);
   
  const balanceBefore = await customerRead("me/deposits");
  expect(balanceBefore.balanceAmt).toBe(9000);
  expect(balanceBefore.payoutableAmt).toBe(9000);
  const before = await read();
  expect(before).toMatchObject(supplied);
  expect(before.status).toBe("REQUESTED");
  expect(before.transferRequestedByAdminUserId).toBeNull();
   
  const bankLog = process.env.C34_FAKE_BANK_LOG;
  expect(bankLog, "환경: 41번 send 로그를 실시간 수집한 기존 파일 경로 필요").toBeTruthy();
  const calls = (reference: string) => bankSendEvidence(readFileSync(bankLog!, "utf8"), reference);
  const writer = await admin.call<{ adminUserId: number }>("GET", "/api/admin/me");
  const other = await secondAdmin();
  const denied = await memoryAdmin("C34_DENIED_COOKIE");
  const reviewer = await browser.newContext({ baseURL: ADMIN, storageState: memoryState("C34_APPROVE_COOKIE") });
  try {
    const approver = await other.call<typeof writer>("GET", "/api/admin/me");
    expect(writer.adminUserId).not.toBe(approver.adminUserId);
    const no = await denied.call<{ adminUserId: number; superAdmin: boolean; permissions: string[] }>("GET", "/api/admin/me");
    expect(no.superAdmin).toBe(false);
    expect(no.permissions).not.toContain("PAY_DEPOSIT:APPROVE");
    const actions = page.getByRole("region", { name: "출금 처리" });
    await page.goto(`/deposit-payouts?id=${supplied.id}`);
    await actions.getByRole("button", { name: "이체 요청", exact: true }).click();
    await expect.poll(async () => (await read()).transferRequestedByAdminUserId).toBe(writer.adminUserId);
    await expect(actions.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    const waiting = await read();
    await admin.call("POST", `${path}/transfer-request`);
    expect(await read()).toEqual(waiting);
    await expect(admin.call("POST", `${path}/approve`)).rejects.toThrow(/: 403/);
    await expect(denied.call("POST", `${path}/approve`)).rejects.toThrow(/: 403/);
    expect(await read()).toEqual(waiting);
    await page.reload();
    await expect(actions.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    const approvalPage = await reviewer.newPage();
    await approvalPage.goto(`/deposit-payouts?id=${supplied.id}`);
    await approvalPage.getByRole("region", { name: "출금 처리" }).getByRole("button", { name: "승인", exact: true }).click();
    // FAKE 은행의 성공 시나리오를 공급한다. 실패·불명 응답을 성공으로 간주하지 않는다.
    await expect.poll(async () => (await read()).status).toBe("COMPLETED");
    const saved = await read();
    expect(saved.approvedByAdminUserId).toBe(approver.adminUserId);
    expect(saved.approvedAt).toBeTruthy();
    expect(saved.transferReferenceNo).toBeTruthy();
    await expect.poll(() => calls(saved.transferReferenceNo!).length).toBe(1);
    expect(calls(saved.transferReferenceNo!)).toEqual([{ amount: 1000 }]);
    expect(saved.amount).toBe(before.amount);
    expect(saved.memberId).toBe(before.memberId);
    await approvalPage.reload();
    await expect(approvalPage.getByTestId("deposit-payout-detail")).toContainText(saved.transferReferenceNo!);
    await expect(approvalPage.getByRole("region", { name: "출금 처리" }).getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    // 중복 승인은 응답 상태보다 승인자·참조번호·금액 불변으로 판단한다(멱등 응답 또는 충돌).
    await other.call("POST", `${path}/approve`).catch(e => { expect(String(e)).toMatch(/: 409/); });
    expect(await read()).toEqual(saved);
    expect(calls(saved.transferReferenceNo!)).toEqual([{ amount: 1000 }]);
    expect(await customerRead("me/deposits")).toEqual(balanceBefore);
    const invalid = await page.request.get(`${BACKEND}/api/admin/deposit-payouts/0`);
    expect(invalid.ok()).toBe(false);
    expect([400, 404]).toContain(invalid.status());
    expect(await read()).toEqual(saved);
  } finally { await reviewer.close(); await other.close(); await denied.close(); }
});
