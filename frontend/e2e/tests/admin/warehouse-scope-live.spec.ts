import { seedAccessReason } from "../../lib/accessReason.mjs";
import { expect, test } from "../../lib/adminFixtures";
import { Admin } from "../../lib/admin";
import { ADMIN_STATE } from "../../lib/env";

 
// (ShipmentRequestService, NonOrderShipmentService, WaybillShortageService가 모두 고객 출고를 하는 창고 하나로만 만든다). 부산에서 고객 출고를 여는 날 다시 볼 자리.
// 기한 지난 출고는 데모 주문(DemoOrders.supplyCases)이 화면과 같은 주문·결제 서비스로 만든다: 시계만 다섯 영업일 전으로 옮겨 놓고 불러, 법정 기한이 저절로 지난다. 날짜 칸을 고치지 않는다.
type Row = { SHIPMENT_REQUEST_ID: number; WAREHOUSE_ID: number; ORDER_NO: string };
type List = { totalCnt: number; items: Row[] };

test("창고 담당 범위: 이천의 기한 지난 출고 하나가 이천과 전체 담당에게는 보이고 부산 담당에게는 목록, 대시보드, 직접 주소 모두 막힘 (1차 규칙에서는 고객 출고가 이천에서만 나간다. 부산 출고는 만들 수 없어 보지 않음)", async ({ admin, browser, baseURL }) => {
  test.setTimeout(150_000);
  const ich = await Admin.as("wh.ich"), bsn = await Admin.as("wh.bsn");
  const list = (a: Admin, q: string) => a.call<List>("GET", `/api/admin/shipments?${q}&size=100`, undefined, a.reason);
  /** 끝 쪽까지 넘겨 모은 기한 지난 출고. 쪽마다 겹치거나 빠지지 않아야 목록의 수와 같다 */
  const overdueAll = async (a: Admin) => {
    const ids = new Set<number>();
    let total = 0;
    for (let page = 1; ; page++) {
      const r = await list(a, `overdue=true&page=${page}`);
      total = r.totalCnt;
      for (const x of r.items) ids.add(x.SHIPMENT_REQUEST_ID);
      if (!r.items.length || page * 100 >= total) break;
    }
    expect(ids.size, "쪽을 끝까지 넘긴 출고의 수").toBe(total);
    return ids;
  };
  const overdue = async (a: Admin) => (await a.call<{ sections: { todo: { OVERDUE: number } } }>("GET", "/api/admin/dashboards/inventory")).sections.todo.OVERDUE;
  try {
    for (const [a, id] of [[ich, 1], [bsn, 2]] as const) {
      const me = await a.call<{ superAdmin: boolean; warehouseScopes: number[] }>("GET", "/api/admin/me");
      expect(me, "자료: 한 창고만 맡은 관리자").toMatchObject({ superAdmin: false, warehouseScopes: [id] });
    }
    const target = (await list(ich, "overdue=true")).items[0];
    expect(target, "자료: 이천의 기한 지난 출고가 한 건은 있어야 함").toBeDefined();
    expect(target.WAREHOUSE_ID).toBe(1);

    // ① 이천, ③ 전체: 같은 출고가 목록에 있고, 목록의 수와 대시보드의 수가 같다. ② 부산: 0건이고 그 출고가 없다
    for (const [name, a, state] of [["이천", ich, "as-wh.ich.json"], ["전체", admin, "admin.json"], ["부산", bsn, "as-wh.bsn.json"]] as const) {
      const sees = name !== "부산";
      let count = -1;
      await expect(async () => {   // 함께 도는 시험이 출고를 내보내는 사이면 다시 읽는다
        const before = await overdueAll(a);
        expect(await overdue(a), `${name}: 대시보드와 목록`).toBe(before.size);
        expect((await overdueAll(a)).size).toBe(before.size);
        expect(before.has(target.SHIPMENT_REQUEST_ID), `${name}: 그 출고`).toBe(sees);
        count = before.size;
      }).toPass({ timeout: 20_000 });
      if (sees) expect(count, name).toBeGreaterThan(0); else expect(count, name).toBe(0);
      const byNo = await list(a, `orderNo=${target.ORDER_NO}`);
      expect(byNo.items.some((r) => r.SHIPMENT_REQUEST_ID === target.SHIPMENT_REQUEST_ID), `${name}: 주문번호로 찾기`).toBe(sees);

      const context = await browser.newContext({ baseURL, storageState: ADMIN_STATE.replace(/[^/]+$/, state) });
      try {
        const direct = await context.request.get(`/api/admin/shipments/${target.SHIPMENT_REQUEST_ID}`, { headers: a.reason });
        expect(direct.status(), `${name}: 번호로 직접`).toBe(sees ? 200 : 403);
        if (!sees) {
          expect(await direct.json()).toMatchObject({ code: "ADMIN_SCOPE_DENIED" });
          expect(await direct.text()).not.toContain(target.ORDER_NO);
        }
        const page = await context.newPage();
        await seedAccessReason(page, (await a.call<{ adminUserId: number }>("GET", "/api/admin/me")).adminUserId, "ORDER_DELIVERY");
        await page.goto("/dashboards/inventory");
        const item = page.getByRole("list", { name: "재고와 출고의 지금" }).getByRole("listitem").filter({ hasText: "출고 기한 지남" });
        await expect(item).toContainText(sees ? /[1-9][\d,]*건/ : /(^|\D)0건/);
        await page.goto(`/shipments?orderNo=${target.ORDER_NO}`);
        const row = page.locator(`tbody a[href^="/shipments/${target.SHIPMENT_REQUEST_ID}"]`);
        await expect(page.getByRole("region", { name: "출고 요청 목록 결과" }).locator("p").first()).toContainText(sees ? /목록 [1-9]/ : /목록 0건/);
        await expect(row).toHaveCount(sees ? 1 : 0);
        await page.goto(`/shipments/${target.SHIPMENT_REQUEST_ID}`);
        if (sees) await expect(page.locator("main")).toContainText(target.ORDER_NO);
        else {
          await expect(page.getByRole("alert").filter({ hasText: "이 작업을 할 권한이 없습니다" })).toBeVisible();   // 이 화면은 담당 창고가 아닌 것도 같은 글로 알린다
          await expect(page.locator("body")).not.toContainText(target.ORDER_NO);
        }
      } finally { await context.close(); }
    }
  } finally { await ich.close(); await bsn.close(); }
});
