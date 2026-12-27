import type { VoiceError } from "./voice";

 
export const MIC_ERRORS: Record<VoiceError, string> = {
  denied: "Your microphone is blocked. Allow it in your browser settings, or type below.",
  "no-mic": "We couldn't find a microphone. You can type below.",
  "no-speech": "We didn't hear anything. Try again, or type below.",
  "not-understood": "We heard you but couldn't make out the words. Try again, or type below.",
  failed: "Listening stopped. You can type below.",
};
/** 말이 확정되기 전에 듣기가 끝났을 때. 들은 데까지는 글 칸에 있다 */
export const UNFINISHED = "Listening stopped before you finished. What we heard is in the box below. Check it, then press Send.";
