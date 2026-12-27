// 관측 계약: 실제 FakeDepositBankAdapter.send 진입 로그만 센다.
// 참조번호가 같아도 로그 두 줄이면 두 호출이다. 완료 행·재시도 수로 추정하지 않는다.
export function bankSendEvidence(log: string, reference: string): { amount: number }[] {
  const calls: { amount: number }[] = [];
  for (const line of log.split(/\r?\n/)) {
    const at = line.indexOf("[가짜 은행] send 참조번호");
    if (at < 0) continue;
    const match = /^\[가짜 은행\] send 참조번호\s*[=:]?\s*([^\s,]+)[,\s]+금액\s*[=:]?\s*(\d+)\s*$/.exec(line.slice(at));
    if (!match || !Number.isSafeInteger(Number(match[2])))
      throw new Error("환경: C41-037 모의 은행 로그 형식 불일치 (원문 비기록)");
    if (match[1] === reference) calls.push({ amount: Number(match[2]) });
  }
  return calls;
}
