const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const root = resolve(__dirname, '../..');
const script = readFileSync(resolve(root, 'scripts/sync-tokens.mjs'), 'utf8');
const files = [...script.match(/for \(const f of \[([^\]]+)\]/)[1].matchAll(/'([^']+)'/g)].map((m) => m[1]);
// 빌드 직전에 frontend/shared의 원본이 두 앱의 src/lib를 덮어쓴다. 사본만 고치면 맥북에서는 통과하고 빌드에서 사라진다
for (const f of files) for (const app of ['customer', 'admin'])
  test(`두 앱이 함께 쓰는 ${f}: ${app}의 사본이 frontend/shared의 원본과 같다`, () => {
    assert.ok(readFileSync(resolve(root, 'shared', f), 'utf8') === readFileSync(resolve(root, app, 'src/lib', f), 'utf8'), 'shared의 원본을 고치고 node scripts/sync-tokens.mjs를 돌린다');
  });
