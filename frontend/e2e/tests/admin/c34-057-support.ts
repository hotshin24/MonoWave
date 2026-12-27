 
import { test as normal, secondAdmin as normalSecond } from "../../lib/adminFixtures";
import { Admin } from "../../lib/admin";
import { CUSTOMER } from "../../lib/env";
import { request } from "@playwright/test";
import type { BrowserContextOptions } from "@playwright/test";
export { expect, dialog } from "../../lib/adminFixtures";
export function memoryState(key: string): Exclude<BrowserContextOptions["storageState"], string | undefined> {
  const cookie = process.env[key];
  if (!cookie) throw new Error(`환경: ${key} 정식 MFA 쿠키 필요`);
  const cookies = cookie.split(";").map(part => {
    const i = part.indexOf("=");
    if (i < 1) throw new Error("환경: Cookie 요청 헤더 형식 필요");
    return { name: part.slice(0, i).trim(), value: part.slice(i + 1).trim() };
  });
  // storageState는 URL 대신 domain/path를 받는다. 포트가 달라도 localhost 쿠키는 같다.
  return { cookies: cookies.map(({ name, value }) => ({ name, value, domain: "127.0.0.1", path: "/", expires: -1, httpOnly: false, secure: false, sameSite: "Lax" as const })), origins: [] };
}
export async function memoryAdmin(key: string) {
  // Admin.open은 문자열로 좁혀 선언했지만 Playwright는 메모리 storageState도 정식 지원한다.
  return Admin.open(memoryState(key) as unknown as string);
}
const isolated = process.env.C34_057_COPY === "shop_try";
export const test = isolated ? normal.extend({
  storageState: async ({}, use) => use(memoryState("C34_REQUEST_COOKIE")),
  shop: async ({}, use) => {
    const customer = await request.newContext({ baseURL: CUSTOMER });
    try {
      await use({ customer, member: { memberNo: process.env.PREP_CUSTOMER_A_MEMBER_NO!, token: process.env.PREP_CUSTOMER_A_TOKEN!, email: "", password: "" },
        order: async () => { throw new Error("C34-057은 주문을 준비하지 않습니다."); } });
    } finally { await customer.dispose(); }
  },
  admin: async ({}, use) => { const a = await memoryAdmin("C34_REQUEST_COOKIE"); try { await use(a); } finally { await a.close(); } },
}) : normal;
export const secondAdmin = () => isolated ? memoryAdmin("C34_APPROVE_COOKIE") : normalSecond();
