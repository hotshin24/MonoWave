import { evidencePdf } from "../../evidence";
import { test, expect, secondAdmin } from "./c34-057-support";
import { memoryState } from "./c34-057-support";
import { readFileSync } from "node:fs";
import { CUSTOMER } from "../../lib/env";
import { H } from "../../lib/member";
import { expectStyleSelfApproval } from "../../lib/selfApproval";

type Row = { styleFabricId: number; rowVersion: number; state: string; part: string; piece: number; colorId: number | null };
type View = { rows: Row[]; textNow: string | null; textAfter: string | null; pieces: unknown[] };
 
test("원단 연결: 타인 확인→CURRENT→고객 소재→연결 끝내기", async ({ admin, shop, browser }) => {
  const other = await secondAdmin();
  const list = await shop.customer.get("/api/products?size=40", { headers: H });
  expect(list.ok()).toBe(true);
  const cards = (await list.json()).items as { styleNo: string }[];
  let styleId = 0, styleNo = "";
  const slot = { colorId: null, piece: 1, part: "LINING" }, shell = { ...slot, part: "SHELL" }, isolated = process.env.C34_057_COPY === "shop_try";
  let bare: { id: number; no: string } | null = null;
  try {
    for (const card of cards) {
      const styles = await admin.call<{ items: { STYLE_ID: number; STYLE_NO: string }[] }>("GET", `/api/admin/styles?keyword=${card.styleNo}`);
      const style = styles.items.find(s => s.STYLE_NO === card.styleNo);
      if (!style) continue;
      const view = await admin.call<View>("GET", `/api/admin/styles/${style.STYLE_ID}/fabrics`);
      if (!view.rows.some(r => r.part === slot.part && r.piece === 1 && r.colorId === null && r.state !== "ENDED")) {
        // 겉감이 확인되지 않은 상품은 안감을 연결해도 소재 글이 만들어지지 않는다(MaterialText). 겉감까지 확인된 상품을 먼저 고른다
        if (view.textNow) { styleId = style.STYLE_ID; styleNo = card.styleNo; break; }
        if (!bare && !view.pieces.length && !view.rows.some(r => r.state !== "ENDED")) bare = { id: style.STYLE_ID, no: card.styleNo };
      }
    }
    if (!styleId && bare && !isolated) ({ id: styleId, no: styleNo } = bare);   // 버리는 시험 DB에서만: 아래에서 겉감을 연결한다. 겉감은 끝낼 수 없어 남는다
    expect(styleId, "자료의 잘못: 겉감이 확인되고 안감 연결이 없는 고객 공개 상품 필요").toBeGreaterThan(0);
    const options = await admin.call<Record<string, { code: string; name: string }[]>>("GET", "/api/admin/fabrics/options");
    const base = `/api/admin/styles/${styleId}/fabrics`;
    let shellText = (await admin.call<View>("GET", base)).textNow;
    if (!shellText) {
      const shellCode = `S${Date.now().toString(36)}`.toUpperCase();
      const made = await admin.call<{ fabricId: number; rowVersion: number }>("POST", "/api/admin/fabrics", { code: shellCode, name: shellCode, structure: options.FABRIC_STRUCTURE[0].code, composition: [{ fiber: options.FIBER[1].code, rate: 100 }] });
      const proved = await admin.upload<{ rowVersion: number }>(`/api/admin/fabrics/${made.fabricId}/evidence`, { rowVersion: String(made.rowVersion), file: { name: "C34-038-shell.pdf", mimeType: "application/pdf", buffer: evidencePdf() } });
      await other.call("POST", `/api/admin/fabrics/${made.fabricId}/verify`, { rowVersion: proved.rowVersion });
      await admin.call("PUT", base, { slot: shell, seen: [], rows: [{ fabricId: made.fabricId }] });
      const waiting = (await admin.call<View>("GET", base)).rows.filter(r => r.state === "PENDING" && r.part === shell.part);
      await other.call("POST", `${base}/verify`, { slot: shell, seen: waiting.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion })) });
      shellText = (await admin.call<View>("GET", base)).textNow;
      expect(shellText).toContain(`${options.FIBER[1].name} 100%`);
    }
    // 겉감에 없는 섬유로 해야 안감이 소재 글에 더해진 것을 볼 수 있다
    const fiber = isolated ? options.FIBER.find(x => x.code === process.env.PREP_FIBER)! : options.FIBER.find(x => !shellText!.includes(x.name))!;
    expect(fiber, "자료: 준비기의 PREP_FIBER 코드 필요").toBeTruthy();
    const code = `V${Date.now().toString(36)}`.toUpperCase();
    const prepared = process.env.C34_057_COPY === "shop_try"
      ? JSON.parse(readFileSync(process.env.C36_SCREEN_MANIFEST!, "utf8")) : null;
    if (prepared) {
      expect(prepared.status).toBe("PREPARED_NOT_VERIFIED");
      const writer = await admin.call<{ adminUserId: number }>("GET", "/api/admin/me");
      const approver = await other.call<typeof writer>("GET", "/api/admin/me");
      expect(prepared.F088.writer).toBe(writer.adminUserId);
      expect(approver.adminUserId).not.toBe(writer.adminUserId);
    }
    const fabric = prepared ? await admin.call<{ fabricId: number; rowVersion: number; hasEvidence: boolean; verifiedAt: string | null; changedByAdminUserId: number; composition: { fiber: string; rate: number }[] }>("GET", `/api/admin/fabrics/${prepared.F088.fabricId}`) : await admin.call<{ fabricId: number; rowVersion: number }>("POST", "/api/admin/fabrics", {
      code, name: code, structure: options.FABRIC_STRUCTURE[0].code, composition: [{ fiber: fiber.code, rate: 100 }],
    });
    const attached = prepared ? fabric : await admin.upload<{ rowVersion: number }>(`/api/admin/fabrics/${fabric.fabricId}/evidence`, {
      rowVersion: String(fabric.rowVersion), file: { name: "C34-038.pdf", mimeType: "application/pdf", buffer: evidencePdf() },
    });
    if (prepared) {
      expect(prepared.F088.hasEvidence).toBe(true);
      expect(fabric.rowVersion).toBe(prepared.F088.rowVersion);
      // 두 분기의 공통 필드는 좁은 생성 응답형이므로 준비 원단을 별도로 재조회한다.
      const initial = await admin.call<{ verifiedAt: string | null; hasEvidence: boolean; changedByAdminUserId: number; composition: { fiber: string; rate: number }[] }>("GET", `/api/admin/fabrics/${fabric.fabricId}`);
      expect(initial.hasEvidence).toBe(true);
      expect(initial.verifiedAt).toBeNull();
      expect(initial.changedByAdminUserId).toBe(prepared.F088.writer);
      expect(initial.composition).toEqual([{ fiber: fiber.code, rate: 100 }]);
      await expect(admin.call("POST", `/api/admin/fabrics/${fabric.fabricId}/verify`, { rowVersion: attached.rowVersion })).rejects.toThrow(/: 4\d\d/);
      const reviewer = await browser.newContext({ baseURL: process.env.C34_ADMIN_URL, storageState: memoryState("C34_APPROVE_COOKIE") });
      try {
        const page = await reviewer.newPage();
        await page.goto(`/products/fabrics?id=${fabric.fabricId}`);
        await page.getByRole("button", { name: "혼용률 확인", exact: true }).click();
        const d = page.getByRole("dialog", { name: "혼용률 확인", exact: true });
        await d.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
        await d.getByRole("button", { name: "확인 처리", exact: true }).click();
        await expect(d).toBeHidden();
        await page.reload();
        const saved = await other.call<{ verifiedAt: string | null; composition: { fiber: string; rate: number }[] }>("GET", `/api/admin/fabrics/${fabric.fabricId}`);
        expect(saved.verifiedAt).toBeTruthy();
        expect(saved.composition).toEqual([{ fiber: fiber.code, rate: 100 }]);
      } finally { await reviewer.close(); }
    } else await other.call("POST", `/api/admin/fabrics/${fabric.fabricId}/verify`, { rowVersion: attached.rowVersion });
    const before = await shop.customer.get(`/api/products/${styleNo}`, { headers: H });
    expect(before.ok()).toBe(true);
    const oldNotice = (await before.json()).itemNotice;
    await admin.call("PUT", base, { slot, seen: [], rows: [{ fabricId: fabric.fabricId }] });
    let view = await admin.call<View>("GET", base);
    const pending = view.rows.filter(r => r.state === "PENDING" && r.part === slot.part);
    expect(pending).toHaveLength(1);
    const seen = pending.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion }));
    const notYet = await shop.customer.get(`/api/products/${styleNo}`, { headers: H });
    expect(notYet.ok()).toBe(true);
    expect((await notYet.json()).itemNotice).toEqual(oldNotice);
    try {
      const denialBefore = await other.call<View>("GET", base);
      const targetBefore = denialBefore.rows.find(r => r.styleFabricId === pending[0].styleFabricId);
      expect(targetBefore).toMatchObject({ state: "PENDING", rowVersion: seen[0].rowVersion });
      await expectStyleSelfApproval(admin.call("POST", `${base}/verify`, { slot, seen }));
      const denialAfter = await other.call<View>("GET", base);
      expect(denialAfter.rows.find(r => r.styleFabricId === pending[0].styleFabricId)).toEqual(targetBefore);
      expect(denialAfter.textNow).toBe(denialBefore.textNow);
      expect(denialAfter.textAfter).toBe(denialBefore.textAfter);
      await other.call("POST", `${base}/verify`, { slot, seen });
      view = await admin.call<View>("GET", base);
      expect(view.rows.find(r => r.styleFabricId === pending[0].styleFabricId)?.state).toBe("CURRENT");
      expect(view.textNow).toContain(`${fiber.name} 100%`);
      expect(view.textNow, "안감이 겉감의 글에 더해져야 함").not.toBe(shellText);
      await expect.poll(async () => {
        const r = await shop.customer.get(`/api/products/${styleNo}`, { headers: H });
        expect(r.ok()).toBe(true);
        return (await r.json()).itemNotice?.["소재"];
      }).toBe(view.textNow);
      const customer = await browser.newContext({ baseURL: CUSTOMER });
      try {
        const page = await customer.newPage();
        await page.goto(`/products/${styleNo}`);
        await expect(page.getByText("Composition", { exact: true }).locator("xpath=following-sibling::dd[1]")).toHaveText(view.textNow!);
        await page.reload();
        await expect(page.getByText("Composition", { exact: true }).locator("xpath=following-sibling::dd[1]")).toHaveText(view.textNow!);
      } finally { await customer.close(); }
      await expect(other.call("POST", `${base}/verify`, { slot, seen })).rejects.toThrow(/: 409/);
    } finally {
      view = await admin.call<View>("GET", base);
      const current = view.rows.filter(r => r.styleFabricId === pending[0].styleFabricId && r.state === "CURRENT");
      if (current.length) await other.call("POST", `${base}/end`, { slot, seen: current.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion })) });
      else await admin.call("PUT", base, { slot, seen, rows: [] });
      expect((await admin.call<View>("GET", base)).rows.filter(r => r.styleFabricId === pending[0].styleFabricId && r.state !== "ENDED")).toHaveLength(0);
    }
    // 안감을 끝내면 고객의 소재 글도 겉감만의 글로 돌아온다
    expect((await admin.call<View>("GET", base)).textNow).toBe(shellText);
    await expect.poll(async () => (await (await shop.customer.get(`/api/products/${styleNo}`, { headers: H })).json()).itemNotice?.["소재"]).toBe(shellText);
  } finally { await other.close(); }
});
