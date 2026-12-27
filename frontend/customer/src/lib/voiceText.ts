import type { VoiceError } from "./voice";

// 말로 주문이나 결제를 부탁했을 때 도우미의 말. 결제는 언제나 고객이 손으로 누른다
export const PAY_YOURSELF = "주문 화면을 열었어요. 결제는 화면에서 직접 눌러 주세요.";
export const NOTHING_TO_ORDER = "담은 상품이 없어서 주문 화면을 열지 않았어요. 먼저 상품을 담아 주세요. 결제는 화면에서 직접 누르셔야 해요.";

 
export const MIC_ERRORS: Record<VoiceError, string> = {
  denied: "Your microphone is blocked. Allow it in your browser settings, or type below.",
  "no-mic": "We couldn't find a microphone. You can type below.",
  "no-speech": "We didn't hear anything. Try again, or type below.",
  "not-understood": "We heard you but couldn't make out the words. Try again, or type below.",
  failed: "Listening stopped. You can type below.",
};
/** 말이 확정되기 전에 듣기가 끝났을 때. 들은 데까지는 글 칸에 있다 */
export const UNFINISHED = "Listening stopped before you finished. What we heard is in the box below. Check it, then press Send.";
