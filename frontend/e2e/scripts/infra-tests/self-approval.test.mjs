// HTTP·브라우저 없이 실제 공통 단언을 검사한다.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { stripTypeScriptTypes } from 'node:module';
const source = readFileSync(new URL('../../lib/selfApproval.ts', import.meta.url), 'utf8');
const exports = {};
new Function('exports', stripTypeScriptTypes(source, { mode: 'transform' }).replace(/^export /gm, '') + '\nexports.check = expectStyleSelfApproval;')(exports);
const denial = (http, code, status = http) => Promise.reject(new Error(`POST /api/admin/fabrics/1/verify: ${http} ${JSON.stringify({ status, code })}`));
test('정확한 409/STYLE_SELF_APPROVAL만 인정', async () => {
  await exports.check(denial(409, 'STYLE_SELF_APPROVAL'));
});
for (const [http, code, status] of [[403, 'CSRF_INVALID', 403], [401, 'UNAUTHORIZED', 401], [403, 'ADMIN_PERMISSION_DENIED', 403], [400, 'VALIDATION_FAILED', 400], [409, 'ROW_VERSION_CONFLICT', 409], [409, 'STYLE_STATE_CONFLICT', 409], [409, 'STYLE_SELF_APPROVAL', 403], [409, 'STYLE_SELF_APPROVAL', '409']]) {
  test(`다른 거절은 실패: ${http}/${code}/body=${status}`, async () => {
    await assert.rejects(exports.check(denial(http, code, status)), /409 \/ STYLE_SELF_APPROVAL/);
  });
}
test('성공 응답은 자기 승인 거절로 인정하지 않음', async () => {
  await assert.rejects(exports.check(Promise.resolve({ status: 200 })), /409 \/ STYLE_SELF_APPROVAL/);
});
test('깨진 JSON·상태 누락·통신 오류는 원문 없이 실패', async () => {
  for (const message of ['POST /api/admin/fabrics/1/verify: 409 {synthetic-private-text}', 'POST /api/admin/fabrics/1/verify: 409 {"code":"STYLE_SELF_APPROVAL"}', 'synthetic-private-text']) {
    await assert.rejects(exports.check(Promise.reject(new Error(message))), error => {
      assert.equal(error.message, '자기 승인 거절은 HTTP 409 / STYLE_SELF_APPROVAL이어야 합니다.');
      return true;
    });
  }
});
