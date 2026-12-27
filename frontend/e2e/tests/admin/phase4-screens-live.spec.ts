import { randomUUID } from "node:crypto";
import { evidencePdf } from "../../evidence";
import { Admin, pickStyle } from "../../lib/admin";
import { choose, dialog, expect, mdAdmin, test } from "../../lib/adminFixtures";
import { ADMIN, ADMIN_STATE, MD_STATE } from "../../lib/env";
import { xlsx } from "../../lib/xlsx";

// 화면 시험이 없던 4차 관리자 화면 11개를 실제 서버로 본다 : 목록 → 상세 → 처리 하나씩 하고, 저장된 값을 서버에서 다시 읽는다.
const kst = (days = 0, length = 10) => new Date(Date.now() + 9 * 3_600_000 + days * 86_400_000).toISOString().slice(0, length);
const PDF = { name: "proof.pdf", mimeType: "application/pdf", buffer: evidencePdf() };
const PNG = { name: "defect.png", mimeType: "image/png", buffer: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64") };
const XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

test("환율: 넣은 사람은 확인하지 못하고, 다른 사람이 고시 숫자를 다시 적어야 쓸 수 있다", async ({ admin, page }) => {
  const md = await mdAdmin();
  try {
    // 다른 시험이 쓰는 오늘 환율과 겹치지 않게 지난날에서 고른다
    const dt = kst(-60 - Math.floor(Math.random() * 600)), path = "/api/admin/exchange-rates";
    type Rate = { exchangeRateId: number; stateCd: string; exchangeRateVal: number };
    const made = await md.call<Rate>("POST", path, { currencyCd: "EUR", exchangeRateTypeCd: "BASE_RATE", applyStartDt: dt, applyEndDt: dt, rateNoticeDt: dt, exchangeRateVal: 1512.34 });
    await expect(md.call("POST", `${path}/${made.exchangeRateId}/verify`, {})).rejects.toThrow(/: 4\d\d/);
    const read = async () => (await admin.call<{ items: Rate[] }>("GET", `${path}?currencyCd=EUR&typeCd=BASE_RATE&from=${dt}&to=${dt}`)).items.find((x) => x.exchangeRateId === made.exchangeRateId)!;
    expect((await read()).stateCd).toBe("UNVERIFIED");

    await page.goto(`/exchange-rates?currencyCd=EUR&from=${dt}&to=${dt}`);
    const row = page.getByRole("region", { name: "환율 목록" }).getByRole("row").filter({ hasText: "1,512.34" });
    await expect(row).toContainText("확인 전, 쓸 수 없음");
    await row.getByRole("button", { name: /확인$/ }).click();
    const d = dialog(page, "환율 확인"), ok = d.getByRole("button", { name: "확인", exact: true });
    await d.getByLabel(/고시를 직접 보고/).fill("1512.35");
    await expect(d.getByText(/넣은 값\(1,512.34\)과 다릅니다/)).toBeVisible();
    await expect(ok).toBeDisabled();
    await d.getByLabel(/고시를 직접 보고/).fill("1512.34");
    await ok.click();
    await expect(d).toBeHidden();
    await expect(row).toContainText("사용 중");
    expect((await read()).stateCd).toBe("IN_USE");
  } finally { await md.close(); }
});

test("기준 견본: 등록 → 색 확인 → 폐기", async ({ admin, page }) => {
  const no = `E2E-${randomUUID().slice(0, 8).toUpperCase()}`;
  type Swatch = { swatchNo: string; swatchStatusCd: string; nextVerificationDueDt: string | null; disposalReasonCn: string | null };
  const read = async () => (await admin.call<Swatch[]>("GET", "/api/admin/color-swatches")).find((x) => x.swatchNo === no);
  await page.goto("/color-swatches");
  await page.getByRole("button", { name: "견본 등록", exact: true }).click();
  const made = dialog(page, "견본 등록");
  await made.getByLabel(/^견본 번호/).fill(no.toLowerCase());   // 소문자로 적어도 대문자로 저장
  await choose(made.getByRole("combobox", { name: "컬러" }), { index: 1 });
  await made.getByLabel("보관 위치").fill("시험 서랍");
  await made.getByRole("button", { name: "등록", exact: true }).click();
  await expect(made).toBeHidden();
  const row = page.getByRole("region", { name: "기준 견본 목록" }).getByRole("row").filter({ hasText: no });
  await expect(row).toContainText("시험 서랍");

  await page.getByRole("button", { name: `${no} 색 확인` }).click();
  const check = dialog(page, "색 확인 적기"), save = check.getByRole("button", { name: "저장", exact: true });
  await check.getByLabel("다음 색 확인 (있으면)").fill(kst(-1));
  await expect(check.getByRole("alert")).toContainText("확인한 날보다 뒤");
  await expect(save).toBeDisabled();
  await check.getByLabel("다음 색 확인 (있으면)").fill(kst(90));
  await save.click();
  await expect(check).toBeHidden();
  expect((await read())?.nextVerificationDueDt?.slice(0, 10)).toBe(kst(90));

  await page.getByRole("button", { name: `${no} 폐기` }).click();
  const gone = dialog(page, "견본 폐기");
  await gone.getByLabel(/^까닭/).fill("시험 견본 정리");
  await gone.getByRole("button", { name: "폐기", exact: true }).click();
  await expect(gone).toBeHidden();
  await page.reload();
  await expect(row).toContainText("시험 견본 정리");
  await expect(row.getByRole("button")).toHaveCount(0);   // 폐기한 견본은 더 처리하지 못한다
  expect(await read()).toMatchObject({ swatchStatusCd: "DISPOSED", disposalReasonCn: "시험 견본 정리" });
});

test("정산 대사: 은행 파일 → 거래 → 대사 실행 → 차이 건을 맡아 처리하고 조정은 다른 사람이 반려", async ({ admin, page, browser }) => {
  test.setTimeout(120_000);
  const no = `E2E${randomUUID().replaceAll("-", "").slice(0, 14).toUpperCase()}`, today = kst();
  const head = ["회사 계좌", "은행 거래번호", "거래 일시", "입출금", "거래 금액", "거래 후 잔액", "적요", "상대 계좌", "이체 참조 번호"];
  const line = (kind: string) => ["OPERATING", no, `${today} 00:00:01`, kind, "12345", "", "화면 시험", "국민 000000-00-123456", ""];
  const file = (name: string, rows: string[][]) => ({ name, mimeType: XLSX, buffer: xlsx([head, ...rows]) });

  // 파일 올리기: 틀린 줄이 있으면 아무것도 받지 않는다
  await page.goto("/settlement-files");
  await page.getByRole("button", { name: "파일 올리기", exact: true }).click();
  const up = dialog(page, "파일 올리기"), send = up.getByRole("button", { name: "올리기", exact: true });
  await choose(up.getByRole("combobox", { name: "종류" }), "BANK_STATEMENT");
  await up.getByLabel("기간 시작").fill(today);
  await up.getByLabel("기간 끝").fill(today);
  await up.locator("input[type=file]").setInputFiles(file(`${no}-bad.xlsx`, [line("이체")]));
  await send.click();
  await expect(up.getByRole("region", { name: "틀린 줄" })).toContainText("입출금은 입금이나 출금입니다.");
  type Bank = { items: { bankTransactionId: number; bankSummaryCn: string; counterpartAccountMaskedVal: string; unidentified: boolean; transactionAmt: number }[] };
  const bank = async () => (await admin.call<Bank>("GET", `/api/admin/bank-transactions?direction=WITHDRAWAL&from=${today}&to=${today}&size=100`)).items.filter((x) => x.transactionAmt === 12345);
  const before = (await bank()).map((x) => x.bankTransactionId);
  await up.locator("input[type=file]").setInputFiles(file(`${no}.xlsx`, [line("출금")]));
  await send.click();
  await expect(up).toBeHidden();
  await expect(page.getByText("파일을 받았습니다. 1줄입니다.")).toBeVisible();
  await expect(page.getByRole("region", { name: "받은 파일 목록" }).getByRole("row").filter({ hasText: `${no}.xlsx` })).toContainText("읽음");
  await expect(page.getByText(`${no}-bad.xlsx`)).toHaveCount(0);

  // 은행 거래: 우리 기록이 없는 출금이고 상대 계좌는 가린 값만
  const t = (await bank()).find((x) => !before.includes(x.bankTransactionId))!;
  expect(t).toMatchObject({ unidentified: true, counterpartAccountMaskedVal: expect.stringMatching(/\*.*456$/) });
  expect(JSON.stringify(t)).not.toContain("123456");
  await page.goto(`/bank-transactions?direction=WITHDRAWAL&from=${today}&to=${today}&unidentified=true`);
  await expect(page.getByRole("region", { name: "은행 거래 목록" }).getByRole("row").filter({ hasText: "12,345원" }).first()).toContainText("우리 기록 없음");

  // 대사 실행: 파일을 받은 뒤 출금 대사가 끝나 있다
  await page.goto(`/settlement-runs?kind=BANK_WITHDRAWAL&from=${today}&to=${today}`);
  await expect(page.getByRole("region", { name: "대사 실행 목록" }).getByRole("row").nth(1)).toContainText("끝남");

  // 차이 건: 맡고 처리한다
  type Diff = { reconciliationDifferenceId: number; targetText: string; differenceStatusCd: string; handlingMemoCn: string | null };
  const list = await admin.call<{ items: Diff[] }>("GET", "/api/admin/settlement-differences?kind=BANK_WITHDRAWAL&type=UNIDENTIFIED_WITHDRAWAL&size=100");
  const diff = list.items.find((x) => x.targetText.includes(no) || x.targetText.endsWith(` ${t.bankTransactionId}`))!;
  expect(diff, "은행에만 있는 출금은 차이 건으로 남아야 한다").toBeTruthy();
  const one = `/api/admin/settlement-differences/${diff.reconciliationDifferenceId}`;

  // 손실·조정: 김하늘이 이 차이로 요청하고, 요청하지 않은 최고 관리자가 화면에서 반려한다
  const open = (await admin.call<{ openYm: string | null }>("GET", "/api/admin/settlement-adjustments/options")).openYm;
  if (open) {
    const md = await mdAdmin(), ctx = await browser.newContext({ storageState: MD_STATE, baseURL: ADMIN });
    try {
      const f = await ctx.newPage();
      await f.goto(`/settlement-adjustments?differenceId=${diff.reconciliationDifferenceId}`);
      const ask = dialog(f, "조정 요청"), send2 = ask.getByRole("button", { name: "요청", exact: true });
      await choose(ask.getByRole("combobox", { name: "유형" }), "OTHER");
      await choose(ask.getByRole("combobox", { name: "비용인가 돌려받은 돈인가" }), "COST");
      await ask.getByLabel("금액 (원)").fill("12345");
      await choose(ask.getByRole("combobox", { name: "계정", exact: true }), { index: 1 });
      await ask.getByLabel("원래 달 (일이 생긴 달)").fill(open);
      await ask.getByLabel("일이 생긴 일시").fill(`${today}T00:00`);
      await ask.getByLabel("까닭 (필수)").fill(`화면 시험 ${no}`);
      await expect(send2).toBeDisabled();   // 상대 계정이 없으면 서버가 받지 않는다
      await choose(ask.getByRole("combobox", { name: "상대 계정", exact: true }), { index: 1 });
      await send2.click();
      await expect(ask).toBeHidden();
      const a = (await admin.call<{ items: { adjustmentRequestId: number; adjustmentRequestNo: string; reasonCn: string; accountCd: string; counterAccountCd: string }[] }>("GET", "/api/admin/settlement-adjustments?status=REQUESTED")).items.find((x) => x.reasonCn.includes(no))!;
      expect(a.counterAccountCd).toBeTruthy();
      expect(a.counterAccountCd).not.toBe(a.accountCd);
      await expect(md.call("POST", `/api/admin/settlement-adjustments/${a.adjustmentRequestId}/reject`, { rowVer: 0, reasonCn: "본인" })).rejects.toThrow(/: 4\d\d/);
      await page.goto("/settlement-adjustments");
      await page.getByRole("button", { name: `${a.adjustmentRequestNo} 보기` }).click();
      const req = dialog(page, new RegExp(a.adjustmentRequestNo));
      await req.getByRole("button", { name: "반려", exact: true }).click();
      await req.getByLabel("까닭 (필수)").fill("시험 요청이라 반려");
      await req.getByRole("button", { name: "반려", exact: true }).click();
      await expect(req).toBeHidden();
      expect(await admin.call("GET", `/api/admin/settlement-adjustments/${a.adjustmentRequestId}`)).toMatchObject({ adjustmentRequestStatusCd: "REJECTED", adjustmentLedgerId: null });
    } finally { await ctx.close(); await md.close(); }
  } else {
    // 열린 정산 달이 없는 시험 DB: 요청을 막고 까닭을 말한다
    test.info().annotations.push({ type: "일부만", description: "열린 정산 달이 없어 조정 요청과 반려는 보지 못함" });
    await page.goto("/settlement-adjustments");
    await page.getByRole("button", { name: "조정 요청", exact: true }).click();
    const ask = dialog(page, "조정 요청");
    await expect(ask.getByRole("alert")).toContainText("지금 열린 달이 없어");
    await expect(ask.getByRole("button", { name: "요청", exact: true })).toBeDisabled();
  }

  await page.goto("/settlement-differences?kind=BANK_WITHDRAWAL&type=UNIDENTIFIED_WITHDRAWAL");
  await page.getByRole("button", { name: `${diff.targetText} 차이 보기` }).click();
  const d = dialog(page, "차이 건");
  await d.getByRole("button", { name: "내가 맡기", exact: true }).click();
  await choose(d.getByRole("combobox", { name: "어떻게 처리했나" }), "ACCEPTED");
  await d.getByLabel(/^처리 내용/).fill(`화면 시험 ${no}`);
  await d.getByRole("button", { name: "처리", exact: true }).click();
  await expect(d).toBeHidden();
  expect(await admin.call<Diff>("GET", one)).toMatchObject({ differenceStatusCd: "RESOLVED", handlingMemoCn: `화면 시험 ${no}` });
  await expect(page.getByRole("button", { name: `${diff.targetText} 차이 보기` })).toHaveCount(0);
  await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);
});

test("늦은 공정 → 불량 1장 입고 → 업체 반품 작성·승인 → 창고 반출 → 대금 원장에서 깎임", async ({ admin, page, browser, browserName }) => {
  test.setTimeout(240_000);
  const md = await mdAdmin(), mdCtx = await browser.newContext({ storageState: MD_STATE, baseURL: ADMIN });
  try {
    const code = `R${randomUUID().replaceAll("-", "").slice(0, 16).toUpperCase()}`, supplierNm = `반품시험 ${code}`;
    type Style = { styleNo: string; manufacturingCountry: string[]; skus: { skuId: number; skuNo: string }[] };
    let style: Style | undefined;
    for (let slot = 20 + ["chromium", "firefox", "webkit"].indexOf(browserName); slot < 50 && !style; slot += 3) {
      const s = await admin.call<Style>("GET", `/api/admin/purchase-orders/styles/${(await pickStyle(admin, slot)).STYLE_NO}`);
      if (s.manufacturingCountry?.length && s.skus.length) style = s;
    }
    if (!style) throw new Error("고시 제조국이 있는 상품이 필요함");
    const sku = style.skus[0], country = style.manufacturingCountry[0];
    const warehouseId = (await admin.call<{ warehouseId: number; warehouseNm: string }[]>("GET", "/api/admin/warehouses")).find((x) => x.warehouseNm.includes("이천"))!.warehouseId;
    type Stock = { WAREHOUSE_ID: number; NORMAL_QTY: number; DEFECTIVE_QTY: number };
    const defective = async () => (await admin.call<{ items: Stock[] }>("GET", `/api/admin/stocks?skuNo=${encodeURIComponent(sku.skuNo)}&size=10`)).items.find((x) => Number(x.WAREHOUSE_ID) === warehouseId)!.DEFECTIVE_QTY;
    const before = await defective();

    // 앞 단계는 API로: 대기업 협력사(하도급법 대상이 아니라 감액 서면이 없음), 원화 발주 1장
    type Ver = { rowVer: number };
    const supplier = await md.call<Ver & { externalVendorId: number }>("POST", "/api/admin/suppliers", {
      externalVendorId: null, vendor: { vendorCd: code, vendorNm: supplierNm, businessRegistrationNo: null, contractStartDt: null, contractEndDt: null },
      terms: { sewing: false, fabric: false, trim: false, fullPackage: true, productionCountryCd: country, paymentTermCd: "MONTH_END", paymentDayCnt: 30, defaultProductionMethodCd: "FOB", representativeNm: null, taxInvoiceAgreedDayNo: null, companySizeCd: "LARGE", companySizeConfirmedDt: kst(), priorYearRevenueAmt: 9000000000000, agreedLeadDayCnt: null, defaultMoqPerColorQty: null, defaultMoqPerOrderQty: null, tradeCurrencyCd: "KRW", incotermsCd: null }, contacts: [],
    });
    await md.call("POST", `/api/admin/suppliers/${supplier.externalVendorId}/trade-status`, { rowVer: supplier.rowVer, tradeStatusCd: "ACTIVE", reason: "실서버 시험", tradeEndDt: null });
    const plan = await md.call<Ver & { productionPlanId: number }>("POST", "/api/admin/production-plans", { styleNo: style.styleNo, plan: { plannedQty: 1, targetInboundDt: kst(20), reorder: false, planReasonCn: "업체 반품 시험" } });
    await admin.call("POST", `/api/admin/production-plans/${plan.productionPlanId}/approve`, { rowVer: plan.rowVer });
    let order = await md.call<Ver & { purchaseOrderNo: string }>("POST", "/api/admin/purchase-orders", {
      supplierVendorId: supplier.externalVendorId, styleNo: style.styleNo, productionMethodCd: "FOB", manufacturingCountryCd: country, supplierStyleNo: null, dueDt: kst(20), deliveryWarehouseId: warehouseId, paymentTermCd: "MONTH_END", paymentDayCnt: 30, currencyCd: "KRW", incotermsCd: null, productionPlanId: plan.productionPlanId,
      lines: [{ skuId: sku.skuId, supplierItemNo: null, orderQty: 1, unitPriceAmt: 38000 }],
      terms: { inspectionMethodCn: "입고 전수 검사", paymentMethodCn: "월말 계좌 이체", deductions: [], priceLinkageCd: "NOT_LINKED_AGREED", priceLinkageReasonCn: "시험 계약 미연동 합의", priceLinkage: null, issueMethodCd: "EMAIL", signMethodCd: "SEAL" },
    });
    const orderNo = order.purchaseOrderNo, op = `/api/admin/purchase-orders/${orderNo}`;
    order = await md.upload(`${op}/document`, { file: PDF });
    order = await md.call("POST", `${op}/submit`, { rowVer: order.rowVer });
    await admin.call("POST", `${op}/confirm`, { rowVer: order.rowVer });

    // 생산 진행: 예정일이 지난 공정이 있는 발주가 목록에 나오고 발주로 이어진다
    const track = `/api/admin/production-tracking/${orderNo}`;
    const { scheduleVer, defaultSteps } = await admin.call<{ scheduleVer: number | null; defaultSteps: string[] }>("GET", track);
    const step = (productionStepCd: string, plannedDt: string, actualDt: string | null) => ({ productionStepCd, stepSupplierVendorId: null, plannedDt, actualDt, completedQty: null, delayReasonCd: null, memoCn: null });
    await admin.call("PUT", `${track}/schedule`, { scheduleVer, steps: defaultSteps.map((s) => step(s, kst(-3), null)) });
    await page.goto("/production-progress");
    const late = page.getByRole("region", { name: "늦은 발주" }).getByRole("row").filter({ hasText: orderNo });
    await expect(late).toContainText("3일 지남");
    await late.getByRole("link", { name: orderNo }).click();
    await expect(page).toHaveURL(new RegExp(`/purchase-orders/${orderNo}$`));
    const ver = (await admin.call<{ scheduleVer: number }>("GET", track)).scheduleVer;
    await admin.call("PUT", `${track}/schedule`, { scheduleVer: ver, steps: defaultSteps.map((s) => step(s, kst(-3), kst())) });
    await page.goto("/production-progress");
    await expect(page.getByText(/확인할 발주/)).toBeVisible();
    await expect(late).toHaveCount(0);   // 실적을 적으면 목록에서 빠진다

    // 입고 1장, 검수 불량 1장, 협력사에 통지
    const expected = await admin.call<{ inboundPlanId: number }[]>("GET", `/api/admin/receipts/expected?orderNo=${orderNo}`);
    const inboundPlanId = expected[0].inboundPlanId;
    let receipt = await admin.call<Ver & { receiptNo: string; lines: { receiptLineId: number }[] }>("POST", "/api/admin/receipts", { warehouseId, inboundPlanIds: [inboundPlanId], expectedArrivalDt: kst(), targetAt: null, responsibleAdminUserId: null });
    const rp = `/api/admin/receipts/${receipt.receiptNo}`;
    receipt = await admin.call("POST", `${rp}/arrive`, { rowVer: receipt.rowVer, arrivedAt: kst(0, 19), arrivedBoxCnt: 1, incomingWaybillNo: null });
    receipt = await admin.call("PUT", `${rp}/count`, { rowVer: receipt.rowVer, lines: [{ receiptLineId: receipt.lines[0].receiptLineId, countedQty: 1 }], extras: [] });
    await admin.upload(`${rp}/complete?rowVer=${receipt.rowVer}&certificateIssuedAt=${encodeURIComponent(kst(0, 19))}`, { certificate: PDF });
    type Inspection = Ver & { inspectionNo: string; lines: { receiptInspectionLineId: number }[] };
    const started = await admin.call<Record<string, unknown>>("POST", `${rp}/inspections`, { targetAt: null, responsibleAdminUserId: null });
    const ip = `/api/admin/receipt-inspections/${started.receiptInspectionNo ?? started.inspectionNo}`;
    let checked = await admin.call<Inspection>("PUT", ip, { rowVer: started.rowVer, lines: [{ inboundPlanId, manufacturedYm: kst(0, 7).replace("-", ""), normalQty: 0, defectiveQty: 1, defectReasons: { STAIN: 1 }, labelScannedQty: 0, labelFailedQty: 0 }] });
    await admin.upload(`${ip}/lines/${checked.lines[0].receiptInspectionLineId}/photos?defectReasonCd=STAIN`, { file: PNG });
    checked = await admin.call<Inspection>("GET", ip);
    await admin.call("POST", `${ip}/complete`, { rowVer: checked.rowVer });
    await page.waitForTimeout(1100);   // 통지 일시는 초 단위라 검수를 마친 순간보다 뒤여야 한다
    await admin.upload(`${rp}/inspection-notice?notifiedAt=${encodeURIComponent(kst(0, 19))}`, { file: PDF });
    expect(await defective()).toBe(before + 1);

    // 업체 반품 작성 (김하늘)
    const w = await mdCtx.newPage();
    await w.goto("/vendor-returns/new");
    await w.getByLabel("발주 번호").fill(orderNo);
    await w.getByRole("button", { name: "찾기", exact: true }).click();
    await w.getByRole("radio").check();
    const f = w.getByRole("form", { name: "업체 반품" }), save = f.getByRole("button", { name: "저장", exact: true });
    await choose(f.getByRole("combobox", { name: "종류" }), "RETURN_DEDUCT");
    await choose(f.getByRole("combobox", { name: "누구 책임" }), "SUPPLIER");
    await f.getByLabel("돌려보낼 수량").fill("2");
    await f.getByLabel(/^깎을 금액/).fill("38000");
    await f.getByLabel("까닭 (필수)").fill("오염 1장");
    await f.getByLabel(/^협력사와 합의한 일시/).fill(kst(0, 16));
    await expect(f.getByRole("alert")).toContainText("돌려보낼 수 있는 수량은 1장입니다.");
    await expect(save).toBeDisabled();
    await f.getByLabel("돌려보낼 수량").fill("1");
    await save.click();
    await expect(w).toHaveURL(/\/vendor-returns\/(?!new)[^/]+$/);
    const returnNo = decodeURIComponent(new URL(w.url()).pathname.split("/").pop()!);
    await expect(w.getByText("업체 반품을 작성하고 합의 일시를 적었습니다.")).toBeVisible();
    await expect(w.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);   // 쓴 사람은 승인하지 못한다

    // 목록 → 상세 → 승인 (최고 관리자). 승인만으로는 재고가 줄지 않는다
    await page.goto(`/vendor-returns?purchaseOrderNo=${orderNo}`);
    await page.getByRole("region", { name: "업체 반품 목록" }).getByRole("link", { name: returnNo }).click();
    await page.getByRole("button", { name: "승인", exact: true }).click();
    const ap = dialog(page, "업체 반품 승인");
    await expect(ap).toContainText("38,000원");
    await ap.getByRole("button", { name: "승인", exact: true }).click();
    await expect(ap).toBeHidden();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("승인");
    expect(await defective()).toBe(before + 1);

    // 창고 반출: 금액이 보이지 않고, 인계 확인 PDF가 있어야 한다
    await page.goto("/vendor-return-carry-outs");
    await page.getByRole("region", { name: "내보낼 업체 반품" }).getByRole("link", { name: returnNo }).click();
    await expect(page.getByRole("heading", { level: 1 })).toContainText(`${returnNo} 내보내기`);
    await expect(page.locator("main")).not.toContainText("38,000");
    const place = page.getByRole("combobox", { name: "꺼낸 자리" });
    if ((await place.textContent())?.includes("고르세요")) await choose(place, { index: 1 });
    const go = page.getByRole("button", { name: "내보냈습니다", exact: true });
    await expect(go).toBeDisabled();
    await page.locator("input[type=file]").setInputFiles(PDF);
    await go.click();
    await dialog(page, "내보내기 확인").getByRole("button", { name: "내보냈습니다", exact: true }).click();
    await expect(page.getByText(new RegExp(`${returnNo}을 내보냈습니다`))).toBeVisible();
    expect(await defective()).toBe(before);

    // 협력사가 받은 수량을 적으면 끝난다
    await page.waitForTimeout(1100);
    await page.goto(`/vendor-returns/${returnNo}`);
    await page.getByRole("button", { name: "협력사가 받은 수량 적기", exact: true }).click();
    const got = dialog(page, "협력사가 받은 수량 적기");
    await got.getByRole("button", { name: "저장", exact: true }).click();
    await expect(got).toBeHidden();
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("완료");
    const saved = await admin.call<{ vendorReturnStatusCd: string; supplierReceivedQty: number; ledgers: { purchaseLedgerEventCd: string; krwAmt: number }[] }>("GET", `/api/admin/vendor-returns/${returnNo}`);
    expect(saved).toMatchObject({ vendorReturnStatusCd: "COMPLETED", supplierReceivedQty: 1 });
    expect(saved.ledgers.map((x) => [x.purchaseLedgerEventCd, Math.abs(x.krwAmt)])).toEqual([["DEDUCTION", 38000]]);

    // 대금 원장: 산 줄과 깎은 줄이 함께 남고 갚을 돈은 0원이다
    await page.goto(`/purchase-ledger?supplierId=${supplier.externalVendorId}&purchaseOrderNo=${orderNo}`);
    const ledger = page.getByRole("region", { name: "대금 원장", exact: true });
    await expect(ledger.getByRole("row").filter({ hasText: "매입 확정" })).toContainText("38,000원");
    await expect(ledger.getByRole("row").filter({ hasText: "차감" })).toContainText("38,000원");
    await expect(page.getByRole("region", { name: "발주 줄마다의 수량과 금액" }).getByRole("row").filter({ hasText: orderNo }).getByRole("cell").last()).toHaveText("0원");
    await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);
  } finally { await mdCtx.close(); await md.close(); }
});

const SCREENS: [string, string][] = [
  ["/production-progress", "/api/admin/production-tracking/overdue"], ["/color-swatches", "/api/admin/color-swatches"], ["/purchase-ledger", "/api/admin/purchase-ledger/payable-suppliers"],
  ["/exchange-rates", "/api/admin/exchange-rates"], ["/vendor-returns", "/api/admin/vendor-returns"], ["/vendor-return-carry-outs", "/api/admin/vendor-return-carry-outs"],
  ["/settlement-differences", "/api/admin/settlement-differences"], ["/settlement-runs", "/api/admin/settlement-runs"], ["/settlement-files", "/api/admin/settlement-files"],
  ["/bank-transactions", "/api/admin/bank-transactions"], ["/settlement-adjustments", "/api/admin/settlement-adjustments"],
];

test("권한이 없는 관리자(이정민, 가격 결재)는 11개 화면과 서버 모두에서 막힌다", async ({ admin, browser }) => {
  test.setTimeout(180_000);
  const plan = await Admin.as("plan.lee");
  const ctx = await browser.newContext({ storageState: ADMIN_STATE.replace(/[^/]+$/, "as-plan.lee.json"), baseURL: ADMIN });
  try {
    const page = await ctx.newPage();
    for (const [path, api] of SCREENS) {
      await admin.call("GET", api);   // 최고 관리자에게는 열린다. 아래 403이 없는 주소 때문이 아님을 가른다
      await expect(plan.call("GET", api), api).rejects.toThrow(/: 403\b/);
      await page.goto(path);
      await expect(page.getByText("권한이 없습니다", { exact: true }), path).toBeVisible();
    }
  } finally { await ctx.close(); await plan.close(); }
});
