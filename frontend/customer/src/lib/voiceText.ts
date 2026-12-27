import type { VoiceError } from "./voice";

 
export const MIC_ERRORS: Record<VoiceError, string> = {
  denied: "Your microphone is blocked. Allow it in your browser settings, or type below.",
  "no-mic": "We couldn't find a microphone. You can type below.",
  "no-speech": "We didn't hear anything. Try again, or type below.",
  "not-understood": "We heard you but couldn't make out the words. Try again, or type below.",
  failed: "Listening stopped. You can type below.",
};
