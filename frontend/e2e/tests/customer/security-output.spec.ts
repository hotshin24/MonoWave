import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { join, resolve } from "node:path";
import type { APIResponse, BrowserContext, Page } from "@playwright/test";
import { expect, test } from "../../lib/fixtures";
import { mdAdmin } from "../../lib/adminFixtures";
import { Admin, pickStyle } from "../../lib/admin";
import { ADDRESS, buyableSku, H, newMember, signedIn } from "../../lib/member";
import { ADMIN, ADMIN_STATE, BACKEND, CUSTOMER } from "../../lib/env";
import { seedAccessReason } from "../../lib/accessReason.mjs";

// 보안 I2·E3 : 누군가 적은 글이 다른 화면에서 코드로 실행되지 않는지, 화면 파일에 서버의 비밀 값이 들어 있지 않은지.
// 표식은 실행되면 window.__s23에 남는다. 밖으로 나가는 요청은 없다.
const mark = (where: string) => `S23${where}</script><img src=x onerror="window.__s23='${where}'"><svg onload="window.__s23='${where}'">`;

/** 이 창의 모든 쪽에서 표식이 실행됐는지 본다 */
function watch(context: BrowserContext) {
  const dialogs: string[] = [];
  const add = (p: Page) => p.on("dialog", (d) => { dialogs.push(d.message()); void d.dismiss(); });
  context.pages().forEach(add);
  context.on("page", add);
  return async (page: Page, what: string) => {
    await page.waitForLoadState("load");
    await page.waitForTimeout(500);   // onerror는 뒤늦게 불린다
    expect(await page.evaluate(() => (window as unknown as { __s23?: string }).__s23 ?? null), what).toBeNull();
    expect(await page.locator("img[src='x'], svg[onload]").count(), what + ": 태그로 들어감").toBe(0);
    expect(dialogs, what).toEqual([]);
  };
}

test.describe("보안: 화면 출력", () => {
  test("상품 이름과 설명에 든 태그는 상세, 구조화 데이터, 목록에서 글자로만 보인다", async ({ page }) => {
    test.setTimeout(120_000);
    const root = await Admin.open(), md = await mdAdmin();
    const s = await pickStyle(root, 40);
    const detail = await root.call<{ content: { ROW_VER: number; SUMMARY_DESC: string | null } }>("GET", `/api/admin/styles/${s.STYLE_ID}`);
    const change = async (styleNm: string, summary: string | null, rowVer: number) => {
      await md.call("PUT", `/api/admin/styles/${s.STYLE_ID}/revision`, { styleNm, content: { SUMMARY_DESC: summary }, contentRowVersionNo: rowVer });
      await root.call("POST", `/api/admin/styles/${s.STYLE_ID}/revision/approve`, { comment: "보안 시험" });
    };
    await change(`S23NAME</script><img src=x onerror="window.__s23='N'">`, `<svg onload="window.__s23='D'">S23DESC`, detail.content.ROW_VER);
    try {
      const safe = watch(page.context());
      await page.goto(`/products/${s.STYLE_NO}`);
      await expect(page.getByRole("heading", { level: 1 })).toContainText("S23NAME</script><img");   // 글자로 보임: 정말 이 값을 그린 쪽이다
      await safe(page, "상품 상세");
      const ld = await page.locator('script[type="application/ld+json"]').allTextContents();
      expect(ld.map((t) => JSON.parse(t)).some((j) => String(j.name).startsWith("S23NAME</script>")), "구조화 데이터가 끊기지 않음").toBe(true);
      const html = await (await page.request.get(`/products/${s.STYLE_NO}`)).text();
      expect(html).not.toContain("<img src=x onerror");
      expect(html).not.toContain("<svg onload");
      await page.goto("/category?sort=NEW");
      await safe(page, "상품 목록");
      await page.goto("/search?q=S23NAME");
      await safe(page, "검색 결과");
    } finally {
      const now = await root.call<{ content: { ROW_VER: number } }>("GET", `/api/admin/styles/${s.STYLE_ID}`);
      await change(s.STYLE_NM, detail.content.SUMMARY_DESC, now.content.ROW_VER);
    }
  });

  test("고객이 적은 주소, 주문의 받는 사람, 문의는 고객 화면과 관리자 화면에서 글자로만 보인다", async ({ page, browser }) => {
    test.setTimeout(120_000);
    const m = await signedIn(page), auth = { ...H, Authorization: `Bearer ${m.token}` }, safe = watch(page.context());
    const name = `<img src=x onerror="window.__s23='N'">`;   // 받는 사람 칸은 짧다
    const saved = await page.request.post("/api/members/me/addresses", { headers: auth, data: { ...ADDRESS, aliasNm: "<svg onload=1>", recipientNm: name, detailAddress: mark("ADDR").slice(0, 90), makeDefault: true } });
    expect(saved.status(), await saved.text()).toBe(201);
    await page.goto("/account/addresses");
    await expect(page.getByText(name).first()).toBeVisible();
    await safe(page, "주소록");

    const sku = await buyableSku(page.request, 3);
    // I3: 소수 수량은 버리지 않고 거절한다. 수량만 다르고 나머지는 같은 요청이 1개로는 되어야 까닭이 수량이다
    const lines = (qty: number) => ({ orderEntryPath: "CART", items: [{ skuId: sku.skuId, qty }] });
    const orders = async () => await (await page.request.get("/api/members/orders", { headers: auth })).text();
    const refused = async (r: APIResponse) => {
      expect(r.status(), await r.text()).toBe(400);
      expect((await r.json()).code).toBe("INVALID_REQUEST");
    };
    await refused(await page.request.post("/api/members/orders/quote", { headers: auth, data: lines(1.5) }));
    const quoted = await page.request.post("/api/members/orders/quote", { headers: auth, data: lines(1) });
    expect(quoted.status(), await quoted.text()).toBe(200);
    const q = await quoted.json();
    const place = (qty: number) => page.request.post("/api/members/orders", { headers: { ...auth, "Idempotency-Key": crypto.randomUUID() },
      data: { ...lines(qty), expectedPaymentAmt: q.paymentAmt, appliedTermsVer: q.appliedTermsVer, address: { ...ADDRESS, recipientNm: name, detailAddress: mark("ORD").slice(0, 90) } } });
    const before = await orders();
    await refused(await place(1.5));
    expect(await orders(), "거절된 주문이 남지 않는다").toBe(before);
    const order = await place(1);
    expect(order.status(), await order.text()).toBe(201);
    const orderNo = (await order.json()).orderNo as string;
    await page.goto(`/account/orders/${orderNo}`);
    await expect(page.getByText(name).first()).toBeVisible();
    await safe(page, "고객 주문 상세");

    const made = await page.request.post("/api/members/me/inquiries", { headers: { ...auth, "Idempotency-Key": crypto.randomUUID() },
      multipart: { inquiry: { name: "inquiry.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify({ type: "ACCOUNT", title: `S23T</script><img src=x onerror="window.__s23='T'">`, body: mark("BODY") })) } } });
    expect(made.status(), await made.text()).toBe(201);
    const inquiryNo = (await made.json()).inquiryNo as string;
    await page.goto(`/account/inquiries/${inquiryNo}`);
    await expect(page.getByText("S23BODY</script>").first()).toBeVisible();
    await safe(page, "고객 문의");

    const root = await Admin.open();
    const list = await root.call<{ items: { inquiryId: number }[] }>("GET", `/api/admin/inquiries?inquiryNo=${inquiryNo}`, undefined, { "X-Access-Reason": "CUSTOMER_INQUIRY" });
    expect(list.items).toHaveLength(1);
    const desk = await browser.newContext({ storageState: ADMIN_STATE, baseURL: ADMIN, viewport: { width: 1280, height: 800 } });
    try {
      const a = await desk.newPage(), adminSafe = watch(desk);
      const me = await (await a.request.get(`${BACKEND}/api/admin/me`)).json();
      await seedAccessReason(a, me.adminUserId, "CUSTOMER_INQUIRY");
      await a.goto("/inquiries");
      await adminSafe(a, "관리자 문의 목록");
      await a.goto(`/inquiries/${list.items[0].inquiryId}`);
      await expect(a.getByText("S23BODY</script>").first()).toBeVisible();
      await adminSafe(a, "관리자 문의 상세");
      await a.goto(`/orders/${orderNo}`);
      await expect(a.getByText(orderNo).first()).toBeVisible();
      await adminSafe(a, "관리자 주문 상세");
    } finally { await desk.close(); }
  });

  test("주소에 적은 글은 실행되지 않고, 로그인 뒤 돌아갈 곳은 이 사이트 안뿐이다", async ({ page }) => {
    test.setTimeout(120_000);
    const m = await newMember(page.request);
    const safe = watch(page.context()), u = encodeURIComponent;
    await page.goto(`/search?q=${u(mark("Q"))}`);
    await safe(page, "검색어");
    await page.goto(`/products/${u(mark("PATH"))}`);
    await safe(page, "없는 상품 주소");
    for (const next of ["javascript:window.__s23=1", "//evil.example/x", "https://evil.example/x", "/\\evil.example", "/%09/evil.example"]) {
      await page.context().clearCookies();
      const left: string[] = [];
      const off = (r: import("@playwright/test").Request) => { if (r.isNavigationRequest() && new URL(r.url()).origin !== CUSTOMER) left.push(r.url()); };
      page.on("request", off);
      await page.goto(`/login?next=${u(next)}`);
      await page.getByLabel(/email/i).first().fill(m.email);
      await page.getByLabel(/^password/i).first().fill(m.password);
      await page.locator("form button[type=submit]").first().click();
      await expect(page).not.toHaveURL(/\/login/);
      await safe(page, "next=" + next);
      expect(new URL(page.url()).origin, next).toBe(CUSTOMER);
      expect(left, next).toEqual([]);
      page.off("request", off);
    }
  });
});

test("보안 E3: 브라우저가 받는 파일에 서버의 비밀 값과 비밀 이름이 없다", () => {
  const roots = [resolve(__dirname, "../../../customer/.next-e2e/static"), resolve(__dirname, "../../../admin/dist-e2e")];
  const files: string[] = [];
  const walk = (d: string) => { for (const f of readdirSync(d)) { const p = join(d, f); if (statSync(p).isDirectory()) walk(p); else if (/\.(js|css|html|json|map|txt)$/.test(f)) files.push(p); } };
  for (const r of roots) { expect(existsSync(r), r).toBe(true); walk(r); }
  expect(files.length).toBeGreaterThan(20);
  // 빌드할 때 환경에 정말 들어 있던 값으로 찾는다
  const secrets = Object.entries(process.env).filter(([k, v]) => /^(SHOP|MYSQL)_.*(KEY|PASSWORD|SECRET)/.test(k) && (v ?? "").length >= 7) as [string, string][];
  expect(secrets.map(([k]) => k)).toEqual(expect.arrayContaining(["SHOP_CRYPTO_ENC_KEY_1", "SHOP_JWT_MEMBER_KEY", "MYSQL_PASSWORD"]));
  const found: string[] = [];
  for (const f of files) {
    const t = readFileSync(f, "utf8");
    for (const [k, v] of secrets) if (t.includes(v)) found.push(`${f}: ${k}의 값`);
    for (const p of [/SHOP_CRYPTO_|SHOP_JWT_|MYSQL_(OWNER_)?PASSWORD|SHOP_AI_ANTHROPIC/, /sk-ant-[a-z0-9]/i, /-----BEGIN [A-Z ]*PRIVATE KEY/]) if (p.test(t)) found.push(`${f}: ${p}`);
  }
  expect(found).toEqual([]);
});
