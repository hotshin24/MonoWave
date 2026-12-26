import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../lib/adminFixtures";

test.use({ viewport: { width: 390, height: 844 } });
// 기존 시험 관리자 세션을 사용하되 재고 응답은 고정한다. 저장 단추는 누르지 않는다.
async function inside(page: Page, target: Locator) {
  await expect(target).toBeVisible();
  const box = await target.boundingBox();
  expect(box).not.toBeNull();
  expect(box!.x).toBeGreaterThanOrEqual(-1);
  expect(box!.x + box!.width).toBeLessThanOrEqual(391);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(391);
}
async function lastColumn(page: Page) {
  const table = page.locator('main table').first();
  const wrap = table.locator('..');
  await inside(page, wrap);
  await wrap.evaluate(e => { e.scrollLeft=e.scrollWidth; });
  const box = await table.locator('th').last().boundingBox();
  const outer = await wrap.boundingBox();
  expect(box!.x + box!.width).toBeLessThanOrEqual(outer!.x + outer!.width + 1);
  expect(box!.x + box!.width).toBeGreaterThan(outer!.x);
}

test('390px 창고 이동: 검색·체크·마지막 표 열에 접근', async ({page}) => {
  await page.route('**/api/admin/stock-exceptions?*', r => r.fulfill({json:[]}));
  await page.route('**/api/admin/stock-transfers?*', r => r.fulfill({json:{page:1,size:20,totalCnt:0,items:[]}}));
  await page.goto('/stock-transfers');
  await expect(page.getByRole('region',{name:'창고 이동 목록 결과'})).toBeVisible();
  for (const label of ['도착 예정일 시작','도착 예정일 끝','도착 기한 지남','주문 확인을 기다림','분실 정리 대기'])
    await inside(page, page.getByLabel(label,{exact:true}));
  await inside(page, page.getByRole('button',{name:'검색',exact:true}));
  await lastColumn(page);
});

test('390px 실사: 긴 상품명과 두 증감 입력·취소 접근', async ({page}) => {
  await page.route('**/api/admin/stock-exceptions/900089', r => r.fulfill({json:{
    stockExceptionId:900089,stockExceptionTypeCd:'FIELD_DISCOVERY',stockExceptionStatusCd:'CHECKING',
    styleNm:'실사 확인용 긴 상품명'.repeat(12),colorDisplayNm:'검정',sizeCd:'M',warehouseNm:'시험 창고',
    normalQty:100,defectiveQty:2,reservedQty:0,allocatedQty:0,pickShortageQty:0,rowVer:1,
  }}));
  await page.route('**/api/admin/stocks/options', r => r.fulfill({json:{brands:[],seasons:[],categories:[],stocktakeApprovalQty:12}}));
  await page.goto('/stock-exceptions/900089');
  await page.getByRole('button',{name:'실사 조정',exact:true}).click();
  const d = page.getByRole('dialog',{name:'실사 조정',exact:true});
  for (const name of [/정상 증감/,/불량 증감/,/확인 내용/]) await inside(page,d.getByLabel(name));
  await d.getByLabel(/정상 증감/).fill('-1');
  await d.getByLabel(/확인 내용/).fill('화면 폭 시험: 저장하지 않음');
  await inside(page,d.getByRole('button',{name:'취소',exact:true}));
  await d.getByRole('button',{name:'취소',exact:true}).click();
  await expect(d).toBeHidden();
});

test('390px 등급: 목록 끝 열·긴 상세 사유 줄바꿈', async ({page}) => {
  const grade = {gradeStandardId:900089,standardGradeCd:'NONE',gradeNm:'등급 없음',versionStatus:'CURRENT',applyStartDt:'2026-01-01',applyEndDt:'9999-12-31',safetyQty:10,storageSafetyQty:10,reasonCn:'긴사유'.repeat(150)};
  await page.route('**/api/admin/stock-grade-standards**', r => {
    const path = new URL(r.request().url()).pathname;
    return r.fulfill({json:path.endsWith('/options')?{codes:{},reasons:[]}:path.endsWith('/900089')?grade:[grade]});
  });
  await page.goto('/stocks/grade-standards?id=900089');
  const detail = page.getByRole('region',{name:'상세',exact:true});
  await expect(detail.getByText(grade.reasonCn,{exact:false})).toBeVisible();
  await lastColumn(page);
  await inside(page,detail);
  await inside(page,detail.getByText(grade.reasonCn,{exact:false}));
});
