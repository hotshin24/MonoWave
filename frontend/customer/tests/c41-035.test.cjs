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

test('음성 상품 사진은 태블릿·데스크톱 덮어쓰기에서도 정사각형을 유지한다', () => {
  const rules = [...css.matchAll(/(?:^|\n)\s*\.products article > a\s*\{([^}]*)\}/g)];
  assert.ok(rules.length > 0, '음성 사진 규칙이 있어야 한다');
  for (const [index, match] of rules.entries()) {
    const values = Object.fromEntries(match[1].trim().split(';').filter(s => s.trim()).map(s => s.trim().split(/:\s*/)));
    if (Object.hasOwn(values, 'aspect-ratio')) assert.equal(values['aspect-ratio'], '1 / 1', `사진 규칙 ${index + 1}의 비율`);
    if (Object.hasOwn(values, 'height')) assert.equal(values.height, 'auto', `사진 규칙 ${index + 1}의 높이`);
  }
});

test('음성 결과는 모바일 2열·태블릿 3열·데스크톱 4열 토큰을 사용한다', () => {
  assert.equal(declarations('.voiceAnswer ul.products')['grid-template-columns'], 'repeat(var(--grid-cols), minmax(0, 1fr))');
  const tokens = readFileSync(resolve(__dirname, '../src/styles/tokens.css'), 'utf8');
  const base = tokens.slice(0, tokens.indexOf('@media'));
  assert.match(base, /--grid-cols:\s*2\s*;/);
  assert.match(tokens, /@media\s*\(min-width:\s*768px\)\s*\{\s*:root\s*\{[^}]*--grid-cols:\s*3\s*;/);
  assert.match(tokens, /@media\s*\(min-width:\s*1024px\)\s*\{\s*:root\s*\{[^}]*--grid-cols:\s*4\s*;/);
});
