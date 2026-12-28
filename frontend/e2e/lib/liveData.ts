import { request, type APIRequestContext, type TestInfo } from "@playwright/test";
import { execFileSync } from "node:child_process";
import { resolve } from "node:path";
import { ADMIN_STATE, BACKEND } from "./env";
import { Admin, type StockRow } from "./admin";
import { H } from "./member";
import { liveOrigin } from "./liveGuard.mjs";

/**
 * 화면 시험이 쓸 인증 설정과 데모 자료. 관리자 화면이 쓰는 API로만 만들고 DB에 바로 쓰지 않는다.
 * CI에서 db.sh가 방금 만든 시험 DB일 때만 돈다: 켜는 값 E2E_PREPARE_LIVE_DATA=true. 운영과 시연 서버에는 이 준비도, 이 값을 읽는 코드도 없다.
 * 인증번호는 가짜 업체(FakeNotificationVendorClient, 운영 환경에서는 켜지지 않음)가 서버 기록에 남긴 것만 읽는다.
 */
const DOMAIN = "monowave-e2e";
const HIDDEN = "MW26FWDP106", CONTROL = "MW26FWCT101";   // 옛 시험 자리에서 쓰던 두 상품
const wait = (ms: number) => new Promise((r) => setTimeout(r, ms));
type Row = Record<string, unknown>;

export async function prepareLiveData() {
  if (process.env.E2E_PREPARE_LIVE_DATA !== "true") return;
  const container = process.env.E2E_DB_CONTAINER;
  if (process.env.CI !== "true" || !container || process.env.BACKEND_URL !== BACKEND || new URL(BACKEND).hostname !== "127.0.0.1")
    throw new Error("시험 자료 준비는 CI의 새 시험 DB에서만 허용됩니다.");
  if (execFileSync("docker", ["inspect", "--format", '{{ index .Config.Labels "com.monowave.e2e" }}', container], { encoding: "utf8" }).trim() !== "fresh")
    throw new Error("db.sh가 만든 시험 컨테이너가 아닙니다.");
  const root = await Admin.open(), shop = await request.newContext({ baseURL: BACKEND });
  try {
    await domains(root);
    await outsideBrand(root);
    await cheapSku(root, shop);
    await hideColors(root, shop);
    const busan = await Admin.as("wh.bsn");   // 데모에 있는 부산만 맡은 관리자
    const me = await busan.call<{ superAdmin: boolean; warehouseScopes: number[] }>("GET", "/api/admin/me");
    await busan.close();
    if (me.superAdmin || me.warehouseScopes.join() !== "2") throw new Error("자료: wh.bsn은 부산 창고만 맡아야 합니다.");
  } finally {
    await root.close();
    await shop.dispose();
  }
  Object.assign(process.env, {
    E2E_BUSAN_ADMIN: "wh.bsn", E2E_ALL_COLORS_HIDDEN_STYLE: HIDDEN, E2E_VISIBLE_CONTROL_STYLE: CONTROL,
    C36_FAKE_LOG: resolve(__dirname, "../.logs/backend.log"), PREP_TRANSPORT: resolve(__dirname, "../scripts/live-data/transport.mjs"),
    E2E_ADMIN_STATE_DIR: resolve(ADMIN_STATE, ".."), E2E_LIVE_DATA_READY: "true",
  });
}

export const liveDataReady = () => liveOrigin() !== null;

/** 임직원으로 인정하는 회사 이메일 주소를 공통코드 화면의 API로 더한다. 가짜 업체 기록에는 받는 곳의 끝 네 자리만 남아, 함께 도는 시험이 서로의 번호를 읽지 않게 끝을 다르게 둔다 */
async function domains(root: Admin) {
  for (const p of [0, 1]) for (const retry of [0, 1]) for (const slot of [0, 1]) {
    const key = `${p}${retry}${slot}`;
    await root.call("POST", "/api/admin/codes/groups/EMPLOYEE_EMAIL_DOMAIN/values", { codeCd: `E2E_${key}`, codeNm: `${DOMAIN}.q${key}`, codeEnglishNm: `E2E company ${key}`, codeDesc: "화면 시험 전용" });
  }
}

/** MD(MONOWAVE와 그 라인만 맡음)의 담당 밖인 브랜드 */
async function outsideBrand(root: Admin) {
  const base = "/api/admin/product-masters/brands";
  const b = await root.call<Row>("POST", base, {
    brandCd: "EB", brandTypeCd: "BRAND", brandNm: "시험 브랜드", brandEnglishNm: "E2E Brand", sortSn: 90,
    qualityAssuranceStandardCn: "소비자분쟁해결기준(고시)에 따름", afterServiceManagerNm: "시험 고객센터", afterServicePhoneNo: "1588-0000",
  });
  await root.call("POST", `${base}/${b.brandId}/resume`, { expectUpdatedAt: b.updatedAt ?? null });
}

const local = (at: number) => new Date(at + 9 * 3600_000).toISOString().slice(0, 19);

/** 출고 센터에 재고가 있고 10만 원 이하인 상품: MD가 가격 변경을 요청하고 최고 관리자가 승인한 뒤 가격 반영 작업을 돌린다 */
async function cheapSku(root: Admin, shop: APIRequestContext) {
  const stocks = await root.call<{ items: (StockRow & { AVAILABLE_QTY: number; SKU_SALE_STATUS_CD: string })[] }>("GET", "/api/admin/stocks?warehouseId=1&size=500");
  const usable = new Set(stocks.items.slice(250).filter((r) => r.STYLE_COMPOSITION_TYPE_CD === "SINGLE" && r.SKU_SALE_STATUS_CD === "ON_SALE" && r.AVAILABLE_QTY >= 5).map((r) => r.SKU_ID));   // orderSkuCandidates와 같은 조건
  type Sku = { skuId: number; purchasable: boolean; soldOut: boolean; salePriceAmt: number };
  const detail = async (no: string) => {
    const r = await shop.get(`/api/products/${no}`, { headers: H });
    if (!r.ok()) throw new Error(`상품 상세 ${no}: ${r.status()}`);
    return ((await r.json()).colors as { skus: Sku[] }[]).flatMap((c) => c.skus).filter((k) => usable.has(k.skuId) && k.purchasable && !k.soldOut && k.salePriceAmt > 0);
  };
  const list = await (await shop.get("/api/products?size=100&sort=NEW", { headers: H })).json() as { items: { styleNo: string }[] };
  const found: { no: string; price: number }[] = [];
  for (const { styleNo } of list.items) {
    if ([HIDDEN, CONTROL, "MW26FWKN101", "MW26FWKN103", "MW26FWJK104"].includes(styleNo)) continue;   // 다른 시험의 데모 사례
    const price = Math.min(...(await detail(styleNo)).map((k) => k.salePriceAmt));
    if (price <= 100_000) return;   // 이미 있음
    if (Number.isFinite(price)) found.push({ no: styleNo, price });
  }
  found.sort((a, b) => a.price - b.price);
  if (!found.length) throw new Error("자료: 가격을 내릴 출고 센터 상품이 없음");
  const { no, price } = found[0], amount = 98_000;
  const styles = await root.call<{ items: { STYLE_ID: number; STYLE_NO: string }[] }>("GET", `/api/admin/styles?keyword=${no}&size=20`);
  const styleId = styles.items.find((s) => s.STYLE_NO === no)!.STYLE_ID;
  const { mdAdmin, raiseLimit } = await import("./adminFixtures");
  const need = Math.ceil((1 - amount / price) * 100) + 5;
  if (need > 40) await raiseLimit(styleId, Math.min(need, 90));   // 기본 한도 40%를 넘으면 한도를 요청하고 다른 관리자가 승인한다
  const md = await mdAdmin();
  try {
    const at = Date.now() + 5_000;
    const q = await md.call<{ requestNo: string; approvalRequired: boolean }>("POST", "/api/admin/price-change-requests", {
      title: "화면 시험: 10만 원 이하 상품", desc: null, endChanges: [], overlapChoices: { [styleId]: "WITHDRAW_EXISTING" },
      lines: [{ priceRowTypeCd: "SALE_PRICE", styleId, styleColorId: null, skuId: null, amount, applyStartAt: local(at), applyEndAt: null, priceChangeReasonCd: "MARKDOWN" }],
    });
    if (q.approvalRequired) await root.call("POST", `/api/admin/price-change-requests/${q.requestNo}/approve`, { comment: "화면 시험 자료" });
    await wait(Math.max(0, at + 1_000 - Date.now()));
  } finally { await md.close(); }
  for (let i = 0; i < 20; i++) {
    if (i % 5 === 0) await root.runJob("PRD_PRICE_APPLY");
    await wait(1_000);
    if ((await detail(no)).some((k) => k.salePriceAmt <= 100_000)) return;
  }
  throw new Error(`자료: ${no}의 가격이 반영되지 않음`);
}

/** 공개된 상품의 모든 컬러를 관리자 화면의 "노출" 칸으로 숨긴다 */
async function hideColors(root: Admin, shop: APIRequestContext) {
  const get = async (no: string) => (await shop.get(`/api/products/${no}`, { headers: H })).status();
  if (await get(HIDDEN) !== 200 || await get(CONTROL) !== 200) throw new Error("자료: 숨길 상품과 대조 상품이 처음에는 모두 보여야 합니다.");
  const styles = await root.call<{ items: { STYLE_ID: number; STYLE_NO: string }[] }>("GET", `/api/admin/styles?keyword=${HIDDEN}&size=20`);
  const { colors } = await root.call<{ colors: Row[] }>("GET", `/api/admin/styles/${styles.items.find((s) => s.STYLE_NO === HIDDEN)!.STYLE_ID}`);
  for (const c of colors) if (c.DISPLAY_YN === "Y") await root.call("PUT", `/api/admin/style-colors/${c.STYLE_COLOR_ID}`, {
    rowVer: c.ROW_VER, displayYn: "N", sortSn: c.SORT_SN, colorDisplayNm: c.COLOR_DISPLAY_NM, saleStartAt: c.SALE_START_AT ?? null, saleEndAt: c.SALE_END_AT ?? null,
    displayStartAt: c.DISPLAY_START_AT ?? null, displayEndAt: c.DISPLAY_END_AT ?? null, colorSwatchHexVal: c.COLOR_SWATCH_HEX_VAL ?? null,
    preorderYn: c.PREORDER_YN, preorderStartAt: c.PREORDER_START_AT ?? null, preorderEndAt: c.PREORDER_END_AT ?? null,
    shipmentExpectedStartDt: c.SHIPMENT_EXPECTED_START_DT ?? null, shipmentExpectedEndDt: c.SHIPMENT_EXPECTED_END_DT ?? null,
    fittingModelHeightCmVal: c.FITTING_MODEL_HEIGHT_CM_VAL ?? null, fittingModelWeightKgVal: c.FITTING_MODEL_WEIGHT_KG_VAL ?? null, fittingSizeCd: c.FITTING_SIZE_CD ?? null,
  });
  if (await get(HIDDEN) !== 404) throw new Error("자료: 모든 컬러를 숨긴 상품이 아직 보입니다.");
}

/**
 * 시험마다 다른 가짜 휴대폰, 회사 주소, 접속 주소를 준다. 서버의 재발송 간격(60초)과 접속 주소당 발송 한도는 그대로 두고, 손님이 서로 다른 것처럼 나눈다.
 * 준비가 꺼져 있으면 아무것도 하지 않는다. 돌려주는 값은 화면 요청에 붙일 머리글
 */
export function liveIdentity(info: TestInfo): Record<string, string> {
  if (!liveDataReady()) return {};
  const p = info.project.name.includes("mobile") ? 1 : 0, retry = info.retry % 2;
  const round = info.file.includes("verification-roundtrip") ? 1 : 0;
  const mid = String(Math.floor(Math.random() * 9000) + 1000);
  const phone = (slot: number) => `010${mid}${1000 + p * 200 + retry * 100 + round * 50 + slot}`;
  const domain = `${DOMAIN}.q${p}${retry}${round}`;
  Object.assign(process.env, {
    C36_EMPLOYEE_DOMAIN: domain, E2E_EMPLOYEE_COMPANY_DOMAIN: domain, C36_EMPLOYEE_TERMS_VER: process.env.E2E_EMPLOYEE_TERMS_VER ?? "2026-12-01",
    C36_GUEST_MOBILE: phone(1), C36_PRIVACY_VIEW_MOBILE: phone(2), C36_PRIVACY_CORRECTION_MOBILE: phone(3), C36_PRIVACY_DELETION_MOBILE: phone(4),
    E2E_GUEST_MOBILE: phone(5), E2E_GUEST_CODE_RUNNER: resolve(__dirname, "../scripts/live-data/guest-code.mjs"),
  });
  return { "X-Forwarded-For": `198.51.100.${1 + Math.floor(Math.random() * 250)}` };   // 문서용 주소 대역 (RFC 5737)
}
