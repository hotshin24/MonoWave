// 시험 자료의 관리자 요청이 CI의 127.0.0.1이 아닌 곳으로 나가지 않는지. 막힌 경우 서버에 닿은 요청이 0건이어야 한다.
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { liveOrigin } from '../../lib/liveGuard.mjs';
import { request } from '../live-data/transport.mjs';
import { adminQuery } from '../../lib/identityLive.ts';

const KEYS = ['E2E_LIVE_DATA_READY', 'CI', 'BACKEND_URL', 'E2E_BACKEND_PORT', 'E2E_ADMIN_STATE_DIR', 'PREP_TRANSPORT'];
const lib = name => fileURLToPath(new URL(`../../${name}`, import.meta.url));

test('꺼져 있으면 옛 자리의 막음을 그대로 쓴다', () => assert.equal(liveOrigin({ CI: 'true', BACKEND_URL: 'http://127.0.0.1:8189' }), null));

test('CI의 127.0.0.1일 때만 보내고, 아니면 요청 전에 멈춘다', async () => {
  const before = Object.fromEntries(KEYS.map(k => [k, process.env[k]])), dir = mkdtempSync(join(tmpdir(), 'live-guard-'));
  let hits = 0;
  const server = createServer((q, r) => { hits++; r.setHeader('content-type', 'application/json').end('{"ok":true}'); });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const port = server.address().port, good = `http://127.0.0.1:${port}`;
  try {
    writeFileSync(join(dir, 'admin.json'), '{"cookies":[]}');
    const set = o => { for (const k of KEYS) delete process.env[k]; Object.assign(process.env, { E2E_BACKEND_PORT: String(port), E2E_ADMIN_STATE_DIR: dir, PREP_TRANSPORT: lib('scripts/live-data/transport.mjs'), ...o }); };
    const bad = [
      { E2E_LIVE_DATA_READY: 'true', BACKEND_URL: good },                                        // 손으로 켬: CI가 아님
      { E2E_LIVE_DATA_READY: 'true', CI: 'false', BACKEND_URL: good },
      { E2E_LIVE_DATA_READY: 'true', CI: 'true', BACKEND_URL: `http://localhost:${port}` },      // 127.0.0.1이 아님
      { E2E_LIVE_DATA_READY: 'true', CI: 'true', BACKEND_URL: 'https://shop.example' },
      { E2E_LIVE_DATA_READY: 'true', CI: 'true', BACKEND_URL: `http://127.0.0.1.example:${port}` },
      { E2E_LIVE_DATA_READY: 'true', CI: 'true' },
      { E2E_LIVE_DATA_READY: '1', CI: 'true', BACKEND_URL: good },
      { E2E_LIVE_DATA_READY: 'true', CI: 'true', BACKEND_URL: good, E2E_BACKEND_PORT: '8189' },   // 같은 컴퓨터의 다른 서버
    ];
    for (const env of bad) {
      set(env);
      assert.throws(() => liveOrigin(), /127\.0\.0\.1/, JSON.stringify(env));
      await assert.rejects(request('admin', 'POST', `${env.BACKEND_URL ?? good}/api/admin/x`, {}));
      await assert.rejects(adminQuery('GET', '/api/admin/x'));
    }
    assert.equal(hits, 0, '막힌 요청은 서버에 닿지 않는다');
    set({ E2E_LIVE_DATA_READY: 'true', CI: 'true', BACKEND_URL: good });
    await assert.rejects(request('admin', 'GET', 'http://127.0.0.1:1/api/admin/x'), /시험 서버 전용/);   // 준비한 서버가 아닌 주소
    assert.equal((await request('admin', 'GET', `${good}/api/admin/x`)).status, 200);
    assert.equal(hits, 1);
    assert.deepEqual(await adminQuery('GET', '/api/admin/x'), { ok: true });   // 같은 호출이 켜진 자리에서는 실제로 닿는다
    assert.equal(hits, 2);
  } finally {
    for (const k of KEYS) if (before[k] === undefined) delete process.env[k]; else process.env[k] = before[k];
    server.close(); rmSync(dir, { recursive: true, force: true });
  }
});

test('sideLive, liveData도 같은 막음을 거친다', () => {
  for (const f of ['lib/sideLive.ts', 'lib/identityLive.ts', 'scripts/live-data/transport.mjs', 'scripts/live-data/guest-code.mjs']) {
    const s = readFileSync(lib(f), 'utf8');
    assert.match(s, /liveOrigin\(\)/, f);
    assert.doesNotMatch(s, /E2E_LIVE_DATA_READY/, `${f}: 켜는 값을 따로 읽지 않는다`);
  }
});
