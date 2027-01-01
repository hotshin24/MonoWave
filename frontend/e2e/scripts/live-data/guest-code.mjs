#!/usr/bin/env node
// 가짜 업체가 시험 서버의 기록에 남긴 비회원 인증번호를 읽는다. 인자: 휴대폰, 번호 ID(쓰지 않음), 용도(SUBMIT|VIEW). 출력은 여섯 자리뿐.
// 휴대폰은 시험마다 새것이라 첫 번째가 접수, 두 번째가 조회의 번호다. 앞의 번호를 다시 읽지 않는다.
import { readFileSync } from 'node:fs';
import { liveOrigin } from '../../lib/liveGuard.cjs';
const [mobile, , purpose] = process.argv.slice(2), log = process.env.C36_FAKE_LOG;
if (!liveOrigin() || !log || !/^010\d{8}$/.test(mobile ?? '') || !['SUBMIT', 'VIEW'].includes(purpose)) process.exit(2);
const line = new RegExp(`\\[가짜 알림\\] SMS \\*{4}${mobile.slice(-4)} (\\d{6})\\s*$`, 'gm'), nth = purpose === 'SUBMIT' ? 0 : 1;
for (const until = Date.now() + 8_000; Date.now() < until;) {
  const codes = [...readFileSync(log, 'utf8').matchAll(line)].map(m => m[1]);
  if (codes.length > nth) { process.stdout.write(codes[nth]); process.exit(0); }
  await new Promise(r => setTimeout(r, 200));
}
process.exit(1);
