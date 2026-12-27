const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const css = readFileSync(resolve(__dirname, '../src/components/ai/VoiceDock.module.css'), 'utf8');
function declarations(selector) {
  const start = css.indexOf(selector + ' {');
  assert.ok(start >= 0, selector);
  return Object.fromEntries(css.slice(start + selector.length + 2, css.indexOf('}', start))
    .trim().split(';').filter(s => s.trim()).map(s => s.trim().split(/:\s*/)));
}
test('음성 상품 선택 표지는 오른쪽 위에서 찜 단추 자리를 비운다', () => {
  const rule = declarations('.products article[data-ai-focus]::after');
  assert.equal(rule.top, 'var(--sp05)');
  assert.equal(rule.right, 'var(--sp05)');
  assert.equal(rule.left, 'auto');
  assert.equal(rule['pointer-events'], 'none');
});
test('음성 상품의 모바일 사진 칸은 정사각형을 유지한다', () => {
  const rule = declarations('.products article > a');
  assert.equal(rule.height, 'auto');
  assert.equal(rule['aspect-ratio'], '1 / 1');
});
