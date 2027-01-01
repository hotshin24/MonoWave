// Offline privacy classifier, copied from the maintained local gateway. No network or paid execution.
const strings = (x, out = [], key = "") => { if (typeof x === "string") { if (!["id", "tool_use_id", "signature"].includes(key)) out.push(x); } else if (x && typeof x === "object") for (const [k, v] of Object.entries(x)) strings(v, out, k); return out; };
const luhn = (n) => [...n].reverse().reduce((s, c, i) => { let d = +c; if (i % 2 && (d *= 2) > 9) d -= 9; return s + d; }, 0) % 10 === 0;
export const WON = new Set("sameQtySalesAmt sameQtyDiffAmt sameQtyAfterCostAmt sameQtyAfterCostDiffAmt afterCostAmt afterCostDiffAmt afterCostFromFirstAmt amount leftAmt perOrderAmt previousPerOrderAmt perOrderDiff discountDiff paidDiff assumedNetSalesAmt assumedCostAmt assumedProfitAmt assumedProfitDiffAmt cutAmt setPriceAmt targetAmt fromFirstPlanAmt baseAfterCostAmt baseAmt baseFee basePrice bestNetSales cancelPart canceled canceledAmt canceledDiff currentPrice dailyNetSales discount discountGivenAmt freeFrom listPrice lowestIn20Days netSales netSalesDiff newPrice orderPart paidAmt paymentAmt perOrderPart previousCanceled previousDailyNetSales previousNetSales previousPaidAmt previousSalesAmt price priceChangeAmt projectedSalesAmt refundAmt returnPrice salesAmt salesAmtDiff salesDiffAmt sellOutAmt shownPrice stockLimitedAmt deliveryFeeAmt".split(" "));
const counted = (name, src) => (WON.has(name) || /(?:Amt|Qty|Cnt|Count|Price)$/.test(name)) && Math.abs(Number(src)) < 1e12;
export class Num { constructor(src) { this.src = src; } }
const TOKEN = /"(?:[^"\\]|\\.)*"|[{}[\]:]/g;
export function twice(raw) {
  const open = []; let last = null;
  for (const [x] of raw.matchAll(TOKEN)) { if (x === "{" || x === "[") open.push(new Set()); else if (x === "}" || x === "]") open.pop(); else if (x === ":") { const name = JSON.parse(last), seen = open.at(-1); if (seen.has(name)) return name; seen.add(name); } else last = x; }
  return null;
}
export const parse = (s) => { try { const x = JSON.parse(s, (k, v, c) => typeof v === "number" ? new Num(c.source) : v); return x && typeof x === "object" && twice(s) === null ? x : null; } catch { return null; } };
export const shapes = (s) => { const all = [s]; for (let i = 0; i < 4 && all.at(-1).includes("\\"); i++) all.push(all.at(-1).replace(/\\(?:u([0-9a-fA-F]{4})|([^]))/g, (m, h, c) => h ? String.fromCharCode(parseInt(h, 16)) : { n: "\n", r: "\n", t: " " }[c] ?? c));
  return [...new Set(all.flatMap((x) => [x, x.normalize("NFKC").replace(/\p{Cf}/gu, "").replace(/[\p{Pd}\u2212\u00B7\u30FB\u318D\u119E\u2022]/gu, "-").replace(/[^\S\n]/g, " ")]))]; };
const token = (name, v) => ["id", "tool_use_id"].includes(name) && /^toolu_[A-Za-z0-9]{20,}$/.test(v) || name === "signature" && /^[A-Za-z0-9+/=_-]{40,}$/.test(v) || name === "data" && /^[A-Za-z0-9+/]{200,}={0,2}$/.test(v);
function texts(body) {
  const out = [], data = (x, name) => { if (typeof x === "string") out.push(x); else if (x instanceof Num || typeof x === "number") { const src = x.src ?? String(x); if (!counted(name, src)) out.push(src); } else if (Array.isArray(x)) for (const y of x) data(y, name); else if (x && typeof x === "object") for (const [k, v] of Object.entries(x)) { out.push(k); data(v, k); } };
  const rest = (x, name) => { if (typeof x === "string") { if (!token(name, x)) out.push(x); } else if (typeof x === "number") out.push(String(x)); else if (x && typeof x === "object") for (const [k, v] of Object.entries(x)) { if (!Array.isArray(x)) out.push(k); rest(v, k); } };
  const said = (s) => { const at = s.startsWith("[단계: 모으기]\n") ? s.lastIndexOf("\n[부분별 답]\n") : -1, json = at < 0 ? null : parse(s.slice(at + 9)); if (json) { out.push(s.slice(0, at)); data(json, ""); } else out.push(s); };
  const { messages, max_tokens, ...more } = body ?? {}; rest(more);
  for (const m of Array.isArray(messages) ? messages : []) { if (typeof m?.content === "string") said(m.content); else for (const c of Array.isArray(m?.content) ? m.content : []) {
    if (c?.type === "text" && typeof c.text === "string") said(c.text); else if (c?.type === "tool_use") { data(c.input, ""); rest(c.id, "id"); } else if (c?.type === "tool_result" && typeof c.content === "string") { const j = parse(c.content); if (j) data(j, ""); else out.push(c.content); rest(c.tool_use_id, "tool_use_id"); } else rest(c); } }
  return out;
}
export function personal(body) {
  const t = texts(body).flatMap(shapes).join("\n\n"), f = new Set();
  if (/(?<![\p{L}\p{N}._%+-])[\p{L}\p{N}._%+-]+@[\p{L}\p{N}-]+(\.[\p{L}\p{N}-]+)+/u.test(t)) f.add("이메일");
  if (/(?<!\d)(?:\+?82[ .-]?)?0?1[016789][ .-]?\d{3,4}[ .-]?\d{4}(?!\d)/.test(t)) f.add("전화번호");
  if (/(?<!\d)(?<!\d\.)(?:0|\+[^\p{L}\p{N}",\n]{0,3}82[^\p{L}\p{N}",\n]{0,3}0?[^\p{L}\p{N}",\n]{0,3})1[016789](?:[^\p{L}\p{N}",\n]{0,3}\d){7,8}(?!\d)/u.test(t)) f.add("전화번호");
  for (const m of t.matchAll(/(?<!\d)\d(?:[ -]?\d){12,18}(?!\d)/g)) { const n = m[0].replace(/\D/g, ""); if (luhn(n)) f.add("카드번호"); }
  return [...f];
}
