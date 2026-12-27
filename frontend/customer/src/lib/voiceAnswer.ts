/** : 음성 모델 답은 주문·결제의 확인 자료가 아니다. 실제 결과는 화면의 주문 API로만 확인한다. */
export const VOICE_CHECKOUT_NOTICE = "주문과 결제는 화면에서 직접 눌러 주세요.";

export function voiceAnswerText(text: string, raw: unknown): string {
  const actions = raw && typeof raw === "object" ? (raw as { actions?: unknown }).actions : undefined;
  const blocked = Array.isArray(actions) && actions.some((a: unknown) =>
    a !== null && typeof a === "object" && /^(PLACE_ORDER|PAY)$/.test(String((a as { type?: unknown }).type)),
  );
  // 표현별 완료 주장 판별 대신 거래 관련 모델 글 전체를 안내로 바꾼다. 실행 성공도 거래 성공의 근거가 아니다.
  return blocked || /주문|결제|구매|지불|\b(order(?:ed|ing|s)?|pay(?:ment|ments|ing)?|paid|purchas(?:e|ed|ing))\b/i.test(text.normalize("NFKC"))
    ? VOICE_CHECKOUT_NOTICE : text;
}

/** 서버의 조회 근거를 보존하면서 현재 화면에서 확인한 담기 결과만 안내에 반영한다. */
export function voiceBagAnswer<T extends { text: string; execution?: { text: string } }>(answer: T, raw: unknown, receipt?: string): T {
  const actions = raw && typeof raw === "object" ? (raw as { actions?: unknown }).actions : undefined;
  const adds = Array.isArray(actions) ? actions.filter((a: unknown) => a !== null && typeof a === "object" && (a as { type?: unknown }).type === "ADD_TO_BAG") : [];
  const qty = adds.length === 1 ? adds[0].qty : undefined;
  const text = answer.text === "몇 개 담을까요?" && Number.isInteger(qty) && qty > 0
    ? `${qty}개 담을까요?` : answer.text;
  return { ...answer, text, ...(receipt && answer.execution ? { execution: { ...answer.execution, text: receipt } } : {}) };
}

/** 서버의 정해진 문장(VoiceWords의 HIGHLIGHT)에는 무엇을 찾았는지가 없다. 화면의 상품으로 몇 개인지와 첫 상품의 이름, 가격을 읽는다. 그 밖의 글은 그대로 읽는다 */
export function foundText(text: string, cards: { styleNm?: string; salePriceAmt?: number | null }[]): string {
  const first = cards[0];
  if (text !== "고른 상품을 표시할게요." || !first?.styleNm) return text;
  return `상품 ${cards.length}개를 보여 드릴게요. 첫 번째는 ${first.styleNm}${first.salePriceAmt == null ? "" : `, ${first.salePriceAmt.toLocaleString("ko-KR")}원`}이에요.`;
}
