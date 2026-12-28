"use client";

import { useEffect, useState } from "react";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import { AGENT, TEST_MODEL_TEXT, useTestModel } from "@/lib/ai";
import { installVoice, voiceSupport, type VoiceSupport } from "@/lib/voice";
import { openDock, useDock } from "@/lib/voiceStore";
import { clearConversation } from "@/lib/aiRun";
import styles from "./Ai.module.css";

/** AI Studio 서랍의 "Shop by voice" 탭: 이 브라우저에서 되는지 알리고 음성 쇼핑 화면을 연다. 여기서는 마이크를 켜지 않는다 */
export function VoiceStart() {
  const dock = useDock();
  const { closeAi } = useShell();
  const testModel = useTestModel(AGENT.voice);
  const [support, setSupport] = useState<VoiceSupport | null>(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let alive = true;
    void voiceSupport("ko-KR").then((s) => alive && setSupport(s));
    return () => {
      alive = false;
    };
  }, []);

   
  function start(how: "voice" | "type") {
    closeAi();
    if (!dock) clearConversation(AGENT.voice);
    openDock(how);
  }
  async function download() {
    setLoading(true);
    setFailed(!(await installVoice("ko-KR")));
    setSupport(await voiceSupport("ko-KR"));
    setLoading(false);
  }

  return (
    <section className={styles.conversation} aria-label="Shop by voice">
      <p>Voice shopping fills the screen. When it opens a page for you, it folds into a microphone button in the corner.</p>
      <p>Find products, pick a size and fill your bag by speaking in Korean. The assistant answers in Korean. You always confirm and pay yourself.</p>
      <p className={form.notice}>We ask your browser to turn your voice into text on this device. We don&apos;t record or upload audio.</p>
      {testModel && <p className={form.notice}>{TEST_MODEL_TEXT}</p>}
      {support === null && <p role="status">Checking this browser…</p>}
      {support === "ready" && (
        <button type="button" className={styles.send} onClick={() => start("voice")}>
          Start shopping by voice
        </button>
      )}
      {support === "download" && (
        <>
          <p>Your browser needs a Korean language pack first.</p>
          <button type="button" className={styles.send} onClick={() => void download()} disabled={loading} aria-busy={loading}>
            {loading ? "Downloading…" : "Download language pack"}
          </button>
          {failed && (
            <p className={form.alert} role="alert">
              The download didn&apos;t finish. Try again, or type instead.
            </p>
          )}
        </>
      )}
      {support === "unsupported" && <p>Voice isn&apos;t available in this browser. You can type instead.</p>}
      {support !== null && (
        <button type="button" className={styles.link} onClick={() => start("type")}>
          Type instead
        </button>
      )}
    </section>
  );
}
