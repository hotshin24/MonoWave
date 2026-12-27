"use client";

import { useRef, useState } from "react";
import form from "@/components/ui/Form.module.css";
import button from "@/components/ui/Button.module.css";
import { AGENT, PHOTO_AGENT, useAgents } from "@/lib/ai";
import type { AiTurn } from "@/lib/aiRun";
import { readImageFeatures } from "@/lib/aiExtras";
import { dropPhoto, photoApi, photoTurns, startPhoto, usePhotoKept } from "@/lib/photoKept";
import { fileProblem, PHOTO_TYPES, type PhotoProblem } from "@/lib/photo";
import { AiConversation } from "./AiConversation";
import { PHOTO_PROBLEMS, PhotoSearch } from "./PhotoSearch";
import ai from "./Ai.module.css";
import styles from "./PhotoSearch.module.css";

 
export function FindPanel({ photoFirst = false }: { photoFirst?: boolean }) {
  const agents = useAgents();
  const input = useRef<HTMLInputElement>(null);
  const opener = useRef<HTMLButtonElement>(null);
  const [view, setView] = useState<"words" | "photo">(photoFirst ? "photo" : "words");
  const [file, setFile] = useState<File | null>(null);
  const [problem, setProblem] = useState<PhotoProblem | null>(null);
  const kept = usePhotoKept();   // 보낸 사진과 그 결과

  const choose = () => input.current?.click();
  function picked(f?: File) {
    if (!f) return;
    const bad = fileProblem(f);
    setProblem(bad);
    if (bad) return;
    setFile(f);
    setView("photo");
  }
  const picker = (
    <input
      ref={input} type="file" accept={PHOTO_TYPES.join(",")} hidden tabIndex={-1} aria-label="Photo to search with"
      onChange={(e) => {
        picked(e.target.files?.[0]);
        e.target.value = "";   // 같은 사진을 다시 골라도 열리게
      }}
    />
  );
  const alert = problem && (
    <p className={form.alert} role="alert">
      {PHOTO_PROBLEMS[problem]}
    </p>
  );
  if (view === "words" || !agents.includes(PHOTO_AGENT))   // 서버가 사진 검색을 열지 않았으면 글로 찾는다
    return (
      <>
        {agents.includes(PHOTO_AGENT) && (
          <div className={styles.entry}>
            {picker}
            <button ref={opener} type="button" className={`${button.btn} ${button.line}`} onClick={choose}>
              Search with a photo
            </button>
            {kept.url && (
              <button type="button" className={ai.link} onClick={() => setView("photo")}>
                See your last photo search
              </button>
            )}
            {alert}
          </div>
        )}
        <AiConversation key="find" agentCd={AGENT.find} label="Find products" placeholder="A warm wool coat under ₩2,000,000" examples={["A warm wool coat under ₩2,000,000", "A bag that goes with a black dress"]} />
      </>
    );
  const close = () => {
    setFile(null);
    if (!kept.url) setView("words");
    requestAnimationFrame(() => opener.current?.focus());
  };
  /** 사진과 결과를 모두 지우고 사진 고르기부터 */
  const startOver = () => {
    dropPhoto();
    choose();
  };
  return (
    // data-wide: 넓은 화면에서 서랍을 넓힌다 (BagDrawer.module.css)
    <div data-wide="">
      {picker}
      {!file && (
        <div className={styles.entry}>
          <button type="button" className={`${button.btn} ${button.line}`} onClick={kept.url ? startOver : choose}>
            {kept.url ? "New search" : "Choose a photo"}
          </button>
          <button type="button" className={ai.link} onClick={() => setView("words")}>
            Search with words
          </button>
        </div>
      )}
      {alert}
      {file ? (
        <PhotoSearch
          key={`${file.name}.${file.size}.${file.lastModified}`}
          file={file}
          onCancel={close}
          onSend={(question, image, url) => {
            startPhoto(question, image, url);
            setFile(null);
          }}
        />
      ) : (
        <AiConversation
          key={kept.seq}
          agentCd={PHOTO_AGENT}
          api={photoApi}
          store={photoTurns}
          label="Search with a photo"
          placeholder="Cheaper? Another color?"
          intro={() => <p>Choose a photo to start.</p>}
          onReset={startOver}
          lead={(t) => <PhotoLead turn={t} url={kept.url} />}
        />
      )}
    </div>
  );
}

const words = (code: string) => code.charAt(0) + code.slice(1).toLowerCase().replace(/_/g, " ");

function PhotoLead({ turn: t, url }: { turn: AiTurn; url: string | null }) {
  const seen = readImageFeatures((t.run?.answer as { imageFeatures?: unknown } | null)?.imageFeatures);
  if (!t.photo || !url) return null;
  const line = (name: string, code: string | null, unused = false) =>
    code && (
      <>
        <dt>{name}</dt>
        <dd>
          {words(code)}
          {unused && <small> (not used to search)</small>}
        </dd>
      </>
    );
  return (
    <div className={styles.lead}>
      {/* eslint-disable-next-line @next/next/no-img-element -- 브라우저 메모리의 사진(blob:)은 next/image가 다루지 못한다 */}
      <img src={url} alt="Your photo, selected area" />
      <h3>Your photo</h3>
      {seen && (
        <dl aria-label="What we saw">
          {line("Type", seen.type)}
          {line("Color", seen.color)}
          {line("Fit", seen.fit, true)}
          {line("Pattern", seen.pattern, true)}
        </dl>
      )}
    </div>
  );
}
