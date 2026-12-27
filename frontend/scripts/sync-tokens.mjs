// 두 앱이 함께 쓰는 파일의 사본이 원본과 같은지 본다. 각 앱의 predev·prebuild가 부른다.
// frontend/tokens.css → src/styles/tokens.css, frontend/shared/의 파일 → src/lib/ (AI 실행, 새 답 칸, 두 번 누르기 막기, 음성, 사은품)
// 사본이 없으면 만들고, 다르면 덮어쓰지 않고 멈춘다: 말없이 덮어써서 관리자 앱의 고침이 사라질 뻔했다.
// 원본을 고친 뒤에는 node frontend/scripts/sync-tokens.mjs --write 로 옮기고 사본도 함께 커밋한다.
import { copyFileSync, existsSync, readFileSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..'), write = process.argv.includes('--write'), differ = [];
const shared = ['aiRun.ts', 'aiExtras.ts', 'once.ts', 'voice.ts', 'orderFreebies.ts', 'FreebieReturnChoice.tsx'];
for (const app of ['customer', 'admin']) {
  for (const [from, to] of [[join(root, 'tokens.css'), join(root, app, 'src', 'styles', 'tokens.css')], ...shared.map((f) => [join(root, 'shared', f), join(root, app, 'src', 'lib', f)])]) {
    if (write || !existsSync(to)) copyFileSync(from, to);
    else if (!readFileSync(from).equals(readFileSync(to))) differ.push(`  원본 ${relative(root, from)}  사본 ${relative(root, to)}`);
  }
}
if (differ.length) {
  console.error(`원본과 사본이 다릅니다 (frontend/ 기준):\n${differ.join('\n')}\n원본을 고쳤으면: node frontend/scripts/sync-tokens.mjs --write 를 돌리고 사본도 커밋하세요.\n사본을 고쳤으면: 그 고침을 먼저 원본에 옮기세요. --write는 사본을 덮어씁니다.`);
  process.exit(1);
}
