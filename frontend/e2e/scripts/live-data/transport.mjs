// 시험이 전역 준비가 로그인해 둔 관리자 세션으로 시험 서버의 API를 부른다 (identityLive.ts, sideLive.ts의 전송기). 응답을 꾸미지 않는다.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { liveOrigin } from '../../lib/liveGuard.cjs';
const FILES = { admin: 'admin.json', 'wh.bsn': 'as-wh.bsn.json' };
export async function request(role, method, url, body, headers = {}) {
  if (!FILES[role] || new URL(url).origin !== liveOrigin()) throw Error('시험 서버 전용');
  const { cookies } = JSON.parse(readFileSync(join(process.env.E2E_ADMIN_STATE_DIR, FILES[role]), 'utf8'));
  const csrf = cookies.find(c => c.name === 'SHOP_ADMIN_CSRF');
  const r = await fetch(url, {
    method, redirect: 'error', signal: AbortSignal.timeout(30_000), body: body === undefined ? undefined : JSON.stringify(body),
    headers: { ...headers, Cookie: cookies.map(c => `${c.name}=${c.value}`).join('; '), ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...(method === 'GET' || !csrf ? {} : { 'X-CSRF-Token': decodeURIComponent(csrf.value) }) },
  });
  const text = await r.text();
  return { status: r.status, body: text ? JSON.parse(text) : null };
}
