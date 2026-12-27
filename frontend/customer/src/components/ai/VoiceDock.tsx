"use client";

import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { addToBag, bagIsEmpty, qtyInBag, removeFromBag, setBagQty } from "@/components/layout/bag";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import { AGENT, aiApi, SIZE_ENABLED, TEST_MODEL_TEXT, useAgents, useTestModel, VOICE_ENABLED } from "@/lib/ai";
import { addProblem, certain, createActionGate, type AiAction } from "@/lib/aiActions";
import { isDone, readAnswer, useAiConversation, type AiContext, type AiFollow, type AiTurn } from "@/lib/aiRun";
import { channelFromUserAgent } from "@/lib/channel";
import { formatPrice } from "@/lib/format";
import { productHref, type ProductCardData } from "@/lib/product";
import { hasLongNumber, isStopWord, listen, localVoices, micAllowed, micName, readCommand, speak, stopSpeaking, type VoiceError } from "@/lib/voice";
import { closeDock, markVoiceCheckout, readChosen, setAiFocus, useAiFocus, useDock } from "@/lib/voiceStore";
import { foundText, voiceAnswerText, voiceBagAnswer } from "@/lib/voiceAnswer";
import { MIC_ERRORS, NOTHING_TO_ORDER, PAY_YOURSELF, UNFINISHED } from "@/lib/voiceText";
import { RepeatBag } from "@/lib/voiceRepeat";
import { TurnState } from "./AiConversation";
import { MicIcon } from "./MicIcon";
import styles from "./VoiceDock.module.css";

 
// 고객은 한국어로 말한다(ko-KR 인식). 화면의 글은 영어, 도우미의 말(답과 읽어 주는 소리)은 한국어다
// 지키는 것: 마이크는 단추를 누를 때만 켜짐 · 막는 화면에서는 단추가 없음 · 담기는 상품·색·사이즈·수량이 모두 확실할 때만 바로, 나머지는 단추로 · 주문과 결제는 이 화면에 없음 · 도우미나 고객이 쪽을 열면 접혀서 그 쪽을 가리지 않음
const SILENCE_MS = 15_000, MAX_SPOKEN = 300, READ_AT_ONCE = 3;
type Sku = { skuId: number; styleNo: string; styleNm: string; colorCd: string; colorDisplayNm: string; sizeCd: string; salePriceAmt: number | null; purchasable: boolean; perOrderLimitQty?: number };
type Done = { text: string; undo?: { skuId: number; qty: number; turnKey?: string } };
 
type Trouble = { en: string; ko: string };
const LIMIT: Trouble = { en: "That's more than you can buy at once.", ko: "한 번에 살 수 있는 수량을 넘어요." };
const GONE: Trouble = { en: "That size isn't available right now.", ko: "지금은 살 수 없는 사이즈예요." };
const NO_BAG: Trouble = { en: "We couldn't check your bag.", ko: "장바구니를 확인하지 못했어요." };
const NOT_ADDED: Trouble = { en: "We couldn't add it. Please try again.", ko: "담지 못했어요. 다시 시도해 주세요." };
const NOT_UNDONE: Trouble = { en: "We couldn't undo that. Please try again.", ko: "되돌리지 못했어요. 다시 시도해 주세요." };
// 공용 장바구니의 안내 가운데 아는 것만 짝을 짓고, 모르는 것은 그대로 보이지 않는다
const bagTrouble = (problem: string): Trouble => {
  if (problem.startsWith("Your bag is full.") || problem.startsWith("Your bag can hold up to")) return { en: "Your bag is full. Remove something first, then try again.", ko: "장바구니가 가득 찼어요. 상품을 뺀 뒤 다시 담아 주세요." };
  if (problem.startsWith("You can add up to") || problem.startsWith("You can have up to")) return LIMIT;
  if (problem === "This item isn't available right now.") return GONE;
  if (problem === "We're handling a lot of orders right now. Please try again in a moment.") return { en: problem, ko: "지금 주문이 많아요. 잠시 뒤 다시 시도해 주세요." };
  return { en: "We couldn't change your bag. Please check it and try again.", ko: "장바구니를 변경하지 못했어요. 장바구니를 확인한 뒤 다시 시도해 주세요." };
};
const cardsOf = (t?: AiTurn) => readAnswer<ProductCardData>(t?.run?.answer)?.products ?? [];

async function readSku(skuId: number): Promise<Sku | undefined> {
  try {
    const r = await fetch(`/api/products/skus?ids=${skuId}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
    return r.ok ? ((await r.json()) as Sku[]).find((k) => k.skuId === skuId) : undefined;
  } catch {
    return undefined;
  }
}
const inBag = qtyInBag;

/** 마이크를 막는 쪽의 안내 줄 높이를 쪽에 알린다. 아래에 붙는 결제 막대가 이만큼 올라가 가려지지 않는다 (Checkout.module.css.payDock) */
function reportHeight(el: HTMLElement | null) {
  if (!el) return;
  const root = document.documentElement;
  const o = new ResizeObserver(() => root.style.setProperty("--voice-dock-h", `${el.offsetHeight}px`));
  o.observe(el, { box: "border-box" });
  return () => {
    o.disconnect();
    root.style.removeProperty("--voice-dock-h");
  };
}

export function VoiceDock() {
  const dock = useDock();
  const { status } = useSession();
  // 로그아웃하면 닫는다. 대화 글은 로그아웃 처리(clearAiStorage)가 지운다
  useEffect(() => {
    if (status === "signedOut") closeDock();
  }, [status]);
  return VOICE_ENABLED && dock && status === "signedIn" ? <Dock mode={dock} /> : null;
}

function Dock({ mode }: { mode: "voice" | "type" }) {
  const router = useRouter();
  const path = usePathname();
  const allowed = micAllowed(path);
  const c = useAiConversation(aiApi, AGENT.voice, AGENT.voice);
  const [gate] = useState(createActionGate);
  const [repeatBag] = useState(() => new RepeatBag());
  const adding = useRef(false);
  const offerRequest = useRef(0);
  const [text, setText] = useState("");
  const [interim, setInterim] = useState("");
  const [listening, setListening] = useState(false);
  const [speaking, setSpeaking] = useState(false);
  const [readAloud, setReadAloud] = useState(mode === "voice");
  const [showAll, setShowAll] = useState(false);
  const [folded, setFolded] = useState(false);
  const [at, setAt] = useState(path);
  const screen = useRef<HTMLDialogElement>(null);
  const corner = useRef<HTMLButtonElement>(null);
  const [error, setError] = useState<string | null>(null);
  const [offer, setOffer] = useState<{ sku: Sku; qty: number } | null>(null);
  const [done, setDone] = useState<Done | null>(null);
  const [bagReceipts, setBagReceipts] = useState<Record<string, string>>({});
  const [mic, setMic] = useState<string | null>(null);   // 소리가 들어오지 않았을 때만: 지금 골라진 마이크 이름
  const off = useRef<(() => void) | null>(null);
  const heard = useRef(false);
  const { openAi } = useShell();
  const agents = useAgents();
  const testModel = useTestModel(AGENT.voice);
  const silence = useRef<ReturnType<typeof setTimeout>>(undefined);
  const heading = useRef<HTMLHeadingElement>(null);
  const goingTo = useRef<string | null>(null);
  const seen = useRef<number | null>(null);   // 마지막 질문을 할 때 화면에 골라져 있던 사이즈
  const hearing = useRef(false);   // 듣는 중에는 읽지 않는다: 읽은 말을 고객의 말로 듣지 않게
  const stopped = useRef<string | null>(null);   // "그만"이라고 한 질문. 답이 먼저 끝나도 읽지 않는다
  const said = useRef("");   // 방금 읽은 것 ("다시 읽어 줘")
  const readUpTo = useRef(1);   // 상품을 몇 번째까지 읽었는지 ("더 읽어 줘")
  const last = c.turns[c.turns.length - 1];

  const micOff = useCallback(() => {
    clearTimeout(silence.current);
    hearing.current = false;   // 먼저: 우리가 끈 것과 인식기가 스스로 끝난 것을 onEnd가 가린다
    off.current?.();
    off.current = null;
  }, []);
  /** 켜 두었고 듣는 중이 아닐 때만 읽는다. 한글이 없는 답은 영어 목소리로 읽고, 그 목소리가 없으면 읽지 않는다 */
  const read = useCallback(
    (what: string) => {
      const say = what.slice(0, MAX_SPOKEN);
      if (!say) return;
      said.current = say;
      if (readAloud && !hearing.current) setSpeaking(speak(say, /[가-힣]/.test(say) ? "ko-KR" : "en-US", () => setSpeaking(false)));
    },
    [readAloud],
  );
  const quiet = useCallback(() => {
    stopSpeaking();
    setSpeaking(false);
  }, []);

  // 목소리 목록은 처음 물은 뒤에야 채워진다. 미리 물어 두지 않으면 첫 답을 읽지 못한다
  useEffect(() => void localVoices("ko-KR"), []);

  // 쪽이 바뀌면(도우미가 열었든 고객이 눌렀든) 접어서 그 쪽을 보인다
  if (at !== path) {
    setAt(path);
    setFolded(true);
  }
  // 펼치면 뒤 쪽은 누를 수도 초점이 갈 수도 없고(showModal), 접으면 바로 풀린다
  useEffect(() => {
    const d = screen.current;
    if (!d) return;
    if (folded) d.close();
    else if (!d.open) {
      d.showModal();
      heading.current?.focus();
    }
  }, [folded, allowed]);
  // 쪽이 바뀌면 마이크를 끈다. 도우미가 옮긴 것이 아니면(고객이 직접 이동) 도는 답의 동작도 버린다
  useEffect(() => {
    micOff();
    if (goingTo.current !== path) gate.disarm();
    goingTo.current = null;
  }, [path, micOff, gate]);
  useEffect(() => {
    const hide = () => {
      if (document.hidden) micOff();
    };
    document.addEventListener("visibilitychange", hide);
    return () => {
      document.removeEventListener("visibilitychange", hide);
      micOff();
      stopSpeaking();
      setAiFocus(null);
      gate.disarm();
    };
  }, [micOff, gate]);

  // 가리킨 것을 보이는 자리까지 굴린다: 펼쳐져 있으면 결과 안의 카드, 접혀 있으면 쪽의 상품·색·사이즈. 옮겨 간 쪽이 그려질 때까지 잠깐 기다린다
  const focus = useAiFocus();
  useEffect(() => {
    if (!focus) return;
    let left = 20;
    const t = setInterval(() => {
      const el = document.querySelector(folded ? "main [data-ai-focus]" : "[data-voice-dock] [data-ai-focus]");
      if (el) el.scrollIntoView({ block: folded ? "center" : "nearest", behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
      if (el || !--left) clearInterval(t);
    }, 150);
    return () => clearInterval(t);
  }, [focus, path, folded]);

  /** 뒤의 쪽을 보인다. 접힌 동안에는 마이크를 켜 두지 않는다 */
  const showPage = useCallback(() => {
    micOff();
    setFolded(true);
  }, [micOff]);
  /** 고객이 알아야 하는 문제: 접혀 있었으면 다시 펼쳐 영어로 보이고 한국어로 읽는다 */
  const problem = useCallback((why: Trouble) => {
    setError(why.en);
    setFolded(false);
    read(why.ko);
  }, [read]);
  const go = useCallback(
    (href: string) => {
      showPage();
      goingTo.current = href.split("?")[0];
      router.push(href);
    },
    [router, showPage],
  );

  const checkedQty = useCallback((skuId: number): number | null => {
    try {
      return inBag(skuId);
    } catch {
      problem(NO_BAG);
      return null;
    }
  }, [problem]);

  /** 담는 순간의 판매 가능과 한도를 다시 보고 담는다 */
  const add = useCallback(
    async (skuId: number, qty: number) => {
      if (adding.current) return;
      adding.current = true;
      const turnKey = last?.key;
      repeatBag.clear();
      try {
        const now = await readSku(skuId), before = checkedQty(skuId);
        if (before === null) return;
        const bad = addProblem(now, qty, before);
        const refused = bad ? "" : await addToBag(skuId, qty);
        if (bad || refused) return problem(bad === "limit" ? LIMIT : bad ? GONE : bagTrouble(refused));
        setAiFocus({ styleNo: now!.styleNo, skuId });
        const text = `${now!.styleNm}, ${now!.colorDisplayNm}, ${now!.sizeCd} 사이즈 ${qty}개를 담았어요.`;
        setDone({ text, undo: { skuId, qty, turnKey } });
        if (turnKey) setBagReceipts((receipts) => ({ ...receipts, [turnKey]: text }));
        repeatBag.succeeded(skuId);
        read(text);
      } catch {
        problem(NOT_ADDED);
      } finally {
        adding.current = false;
      }
    },
    [read, problem, repeatBag, last?.key, checkedQty],
  );

  const perform = useCallback(
    async (actions: AiAction[]) => {
      for (const a of actions) {
        if (a.type === "HIGHLIGHT") setAiFocus({ styleNo: a.styleNo, colorCd: a.colorCd });
        else if (a.type === "OPEN_PRODUCT") {
          setAiFocus({ styleNo: a.styleNo, colorCd: a.colorCd });
          go(productHref(a.styleNo, a.colorCd));
        } else if (a.type === "SELECT_COLOR" || a.type === "SELECT_SIZE") {
          setAiFocus(a.type === "SELECT_COLOR" ? { styleNo: a.styleNo, colorCd: a.colorCd } : { styleNo: a.styleNo, skuId: a.skuId });
          if (!window.location.pathname.endsWith(`/products/${a.styleNo}`)) go(productHref(a.styleNo));
          else showPage();
        } else if (a.type === "ADD_TO_BAG") {
          const sku = await readSku(a.skuId);
          const before = checkedQty(a.skuId);
          if (before === null) continue;
          const bad = addProblem(sku, a.qty, before), now = readChosen()?.skuId ?? null;
          if (bad) problem(bad === "limit" ? LIMIT : GONE);
          else if (certain(a.needs, a.skuId, seen.current, now)) await add(a.skuId, a.qty);
          else {
            setOffer({ sku: sku!, qty: a.qty });   // 무엇을 담는지 보이고 고객이 누른다. 서버가 되묻는 말은 이미 읽었다
            setFolded(false);
            if (!a.needs.length) read("화면에서 고른 것과 달라요. 맞으면 Add 단추를 눌러 주세요.");
          }
        } else if (a.type === "OPEN_BAG") go("/bag");
        else {
          // 결제는 하지 않는다. 담은 것이 있으면 주문 화면까지만 가고, 그 말을 옮겨 간 쪽의 안내 줄에도 남긴다
          let empty = false;
          try {
            empty = bagIsEmpty();
          } catch {
            // 아직 읽지 못했으면 비었다고 말하지 않는다. 주문 화면이 다시 읽는다
          }
          const say = empty ? NOTHING_TO_ORDER : PAY_YOURSELF;
          setDone({ text: say });
          read(say);
          if (empty) setFolded(false);
          else {
            markVoiceCheckout(true);
            go("/checkout");
          }
        }
      }
    },
    [go, showPage, add, read, problem, checkedQty],
  );

  // 끝난 답: 읽어 주고, 동작은 한 번만 (createActionGate)
  const spoken = useRef<string | null>(null);
  useEffect(() => {
    if (!last?.run || !isDone(last.run) || spoken.current === last.key) return;
    const actions = gate.take(last.key, last.run);
    const fresh = spoken.current !== null;
    spoken.current = last.key;
    void Promise.resolve().then(() => {
      if (fresh && stopped.current !== last.key && last.run?.status !== "CANCELED") {
        if (cardsOf(last).length) readUpTo.current = 1;   // 서버의 답이 첫 상품까지 말한다
        // 바로 담을 때는 담겠다는 말이 아니라 담은 결과를, 주문을 부탁했을 때는 perform이 장바구니를 보고 고른 말을 읽는다
        if (!actions.some((a) => a.type === "OPEN_CHECKOUT" || (a.type === "ADD_TO_BAG" && !a.needs.length))) read(foundText(voiceAnswerText(voiceBagAnswer({ text: readAnswer(last.run?.answer)?.text ?? "" }, last.run?.answer).text, last.run?.answer), cardsOf(last)) + (readAnswer(last.run?.answer)?.note ? ` ${readAnswer(last.run?.answer)!.note}` : ""));
      }
      return perform(actions);
    });
  }, [last, gate, perform, read]);
  // "그만"이라고 했는데 접수 응답이 그 뒤에 왔으면 그때 취소를 보낸다
  const cancel = c.cancel;
  useEffect(() => {
    if (last && last.key === stopped.current && last.runNo && !last.canceling && !isDone(last.run)) cancel();
  }, [last, cancel]);

  /** 도는 답을 멈춘다. 늦게 와도 읽거나 동작하지 않는다 */
  function stop() {
    offerRequest.current++;
    repeatBag.clear();
    quiet();
    setOffer(null);
    gate.disarm();
    if (last && c.busy) {
      stopped.current = last.key;
      c.cancel();
    }
  }
  /** 앞의 질문과 조건을 잊고 새로 시작한다. 장바구니는 그대로다 */
  function startOver() {
    micOff();
    stop();
    c.reset();
    setText("");
    setError(null);
    setDone(null);
    setShowAll(false);
    setBagReceipts({});
    setAiFocus(null);
    said.current = "";
    readUpTo.current = 1;
    heading.current?.focus();
  }
  function end() {
    stop();
    closeDock();
  }

  /** 고른 SKU를 함께 보낸다. 서버는 이 대화의 답에 보인 상품만 받으므로 아니면 보내지 않고, 담기는 단추로 확인한다 */
  function selected(): AiFollow | undefined {
    const now = readChosen();
    const from = c.turns.map((t) => !!t.fresh).lastIndexOf(true);
    const talk = c.turns.slice(Math.max(0, from)).filter((t) => t.run?.status === "SUCCEEDED" || t.run?.status === "PARTIALLY_SUCCEEDED");
    return now && talk.some((t) => cardsOf(t).some((p) => p.styleNo === now.styleNo)) ? { selected: { runNo: talk[talk.length - 1].run!.runNo, skuId: now.skuId } } : undefined;
  }

  function readMore() {
    const cards = cardsOf([...c.turns].reverse().find((t) => cardsOf(t).length));
    const next = cards.slice(readUpTo.current, readUpTo.current + READ_AT_ONCE);
    readUpTo.current += next.length;
    const text = next.length ? next.map((p, i) => `${readUpTo.current - next.length + i + 1}번, ${p.styleNm}, ${(p.salePriceAmt ?? 0).toLocaleString("ko-KR")}원`).join(". ") + "." : "더 읽을 상품이 없어요.";
    setDone({ text });
    read(text);
  }

  function send(raw: string) {
    const q = raw.trim();
    if (!q) return;
    quiet();
    setInterim("");
    setError(null);
    if (isStopWord(q)) {
      setText("");
      stop();
      setDone({ text: "멈췄어요." });
      return;
    }
    if (hasLongNumber(q)) {
      setText("");
      setError("For your safety, please don't say long numbers such as card or phone numbers. We didn't send it.");
      return;
    }
    const command = readCommand(q);
    if (command && !c.busy) {
      setText("");
      if (command === "more") readMore();
      else read(said.current);
      return;
    }
    if (c.busy || adding.current) {
      setText(q);   // 버리지 않고 글 칸에 둔다. 아무 말이 없으면 보낸 줄 안다
      setError("Still working on your last request. Your words are in the box below, so press Send when it's done.");
      return;
    }
    const request = ++offerRequest.current;
    const repeatSku = repeatBag.request(q);
    if (repeatSku !== undefined) {
      setText("");
      setOffer(null);
      setDone(null);
      const before = repeatSku === null ? 0 : checkedQty(repeatSku);
      if (before === null) return;
      if (repeatSku === null || !before) {
        repeatBag.clear();
        const question = "어떤 상품을 더 담을까요? 상품과 색, 사이즈를 골라 주세요.";
        setDone({ text: question });
        read(question);
      } else void (async () => {
        const sku = await readSku(repeatSku);
        if (request !== offerRequest.current) return;
        const current = checkedQty(repeatSku);
        if (current === null) return;
        const bad = addProblem(sku, 1, current);
        if (bad) {
          repeatBag.clear();
          problem(bad === "limit" ? LIMIT : GONE);
        } else {
          setOffer({ sku: sku!, qty: 1 });
          read(`${sku!.styleNm}, ${sku!.colorDisplayNm}, ${sku!.sizeCd} 사이즈 1개 더 담을까요?`);
        }
      })();
      return;
    }
    repeatBag.clear();
    setDone(null);
    setOffer(null);
    seen.current = readChosen()?.skuId ?? null;
    const follow = selected();
    setAiFocus(null);
    const styleNo = /^\/products\/([A-Z0-9]+)$/.exec(path)?.[1];
    const context: AiContext = styleNo ? { screenCd: "VOICE_PRODUCT", targetNo: styleNo } : { screenCd: path === "/bag" ? "VOICE_BAG" : "VOICE_LIST" };
    spoken.current ??= "";
    const key = c.ask(q, context, follow);
    if (key) {
      gate.arm(key);
      setText("");
    }
  }

  // 듣는 동안 답이 끝나거나 쪽이 바뀌어도 지금의 상태로 보낸다
  const latest = useRef(send);
  useEffect(() => {
    latest.current = send;
  });

  /** 소리가 들어오지 않은 것과 알아듣지 못한 것을 구분한다. 앞의 것은 입력 장치가 다른 때가 많아 지금 마이크 이름을 함께 알린다 */
  function micFailed(e: VoiceError) {
    const why = e === "no-speech" && heard.current ? "not-understood" : e;
    setError(MIC_ERRORS[why]);
    if (why === "no-speech") void micName().then((n) => setMic(n ?? ""));
  }

  function startMic() {
    quiet();
    heard.current = false;
    setMic(null);
    setError(null);
    setInterim("");
    setListening(true);
    hearing.current = true;
    let part = "", settled = false;   // 아직 확정되지 않은 글 · 확정된 글이나 오류를 이미 받았는지
    const rest = () => {
      clearTimeout(silence.current);
      // 인식기가 오류도 결과도 주지 않는 때가 실제로 있다(Chrome 159에서 봄). 말없이 꺼지지 않게 알린다
      silence.current = setTimeout(() => {
        micOff();
        if (!part) micFailed("no-speech");
      }, SILENCE_MS);
    };
    rest();
    off.current = listen("ko-KR", {
      onInterim: (t) => (rest(), setInterim((part = t))),
      // 알아들은 글은 입력칸에 넣고 보낸다. "그만"과 긴 숫자는 여기서 걸러진다
      onFinal: (t) => {
        settled = true;
        hearing.current = false;   // 한마디가 끝났다. 곧바로 읽어도 된다
        setText(t);
        latest.current(t);
      },
      onSpeech: () => (heard.current = true),
      onError: (e) => {
        if (part) return;   // 들은 말이 있으면 끝날 때 그 말을 남긴다
        settled = true;
        micFailed(e);
      },
      onEnd: () => {
        clearTimeout(silence.current);
        const byItself = hearing.current;
        setListening(false);
        setInterim("");
        hearing.current = false;
        if (settled) return;
        // 확정되기 전에 끝났다(인식기가 멈추거나 고객이 끔): 덜 들은 말을 저절로 보내지도, 말없이 버리지도 않는다
        if (part && (isStopWord(part) || hasLongNumber(part))) latest.current(part);   // 이 둘은 send가 보내지 않고 처리한다
        else if (part) {
          setText(part);
          setError(UNFINISHED);
        } else if (byItself) micFailed("no-speech");
      },
    });
  }

  /** 담은 만큼만 뺀다. 그사이 고객이 수량을 바꿨으면 바꾼 것을 지키지 않고 옛 수량으로 돌리지 않게 */
  function undo(u: NonNullable<Done["undo"]>) {
    if (adding.current) return;
    const before = checkedQty(u.skuId);
    if (before === null) return;
    adding.current = true;
    offerRequest.current++;
    repeatBag.clear();
    setError(null);
    void (async () => {
      try {
        const left = before - u.qty;
        const refused = await (left > 0 ? setBagQty(u.skuId, left) : removeFromBag(u.skuId));
        if (refused) return problem(bagTrouble(refused));
        const text = "담은 것을 되돌렸어요.";
        if (u.turnKey) setBagReceipts((receipts) => ({ ...receipts, [u.turnKey!]: text }));
        setOffer(null);
        setDone({ text });
        read(text);
      } catch {
        problem(NOT_UNDONE);
      } finally {
        adding.current = false;
      }
    })();
  }

  const endButton = (
    <button type="button" className={form.textLink} onClick={end}>
      End
    </button>
  );
  if (!allowed)
    return (
      <section ref={reportHeight} className={styles.strip} aria-label="Voice shopping" data-voice-dock="small">
        {path === "/checkout" && done?.text === PAY_YOURSELF && (
          <p role="status" lang="ko">
            <b>{done.text}</b>
          </p>
        )}
        <p className={styles.row} role="status">
          The microphone stays off on this page. Please fill it in yourself. {endButton}
        </p>
      </section>
    );

  // 다른 도우미로는 고객이 단추를 눌러 넘어간다. 어느 상품인지 분명할 때만 보인다: 보고 있는 상품이거나 답의 상품이 하나일 때
  const cards = cardsOf(last), here = /^\/products\/([A-Z0-9]+)$/.exec(path)?.[1];
  const about = cards.find((p) => p.styleNo === here) ?? (cards.length === 1 ? cards[0] : undefined);
  const handOver = (tab: "size" | "style") => (micOff(), quiet(), openAi(tab, about!.styleNo!, about!.styleNm));
  const turns = showAll ? c.turns : c.turns.slice(-1);
  const waiting = last && !isDone(last.run) && !last.error;
  const state = listening ? interim || "Listening…" : speaking ? "Reading aloud…" : waiting ? "" : mode === "voice" ? "Microphone off" : "";
  function unfold() {
    quiet();
    setFolded(false);
  }
  /** 고객이 직접 접음: 초점을 다시 열 단추로 옮긴다 */
  function minimize() {
    flushSync(showPage);
    corner.current?.focus();
  }
  return (
    <>
      {folded && (
        <button ref={corner} type="button" className={styles.corner} aria-label="Open voice shopping" aria-haspopup="dialog" data-voice-dock="corner" onClick={unfold}>
          <MicIcon />
        </button>
      )}
      {folded && done && (
        <p role="status" className={form.srOnly} lang="ko">
          {done.text}
        </p>
      )}
      <dialog ref={screen} className={styles.screen} aria-label="Voice shopping" data-voice-dock="full" onCancel={(e) => {
          if (e.target !== e.currentTarget) return;
          e.preventDefault();
          minimize();
        }}>
        <header className={styles.head}>
          <h2 ref={heading} tabIndex={-1}>
            Voice shopping
          </h2>
          {c.turns.length > 1 && (
            <button type="button" className={form.textLink} aria-expanded={showAll} aria-controls="voice-log" onClick={() => setShowAll(!showAll)}>
              {showAll ? "Show last answer" : "Show whole chat"}
            </button>
          )}
          {c.turns.length > 0 && !c.busy && (
            <button type="button" className={form.textLink} onClick={startOver}>
              Start over
            </button>
          )}
          <label className={form.check}>
            <input
              type="checkbox"
              checked={readAloud}
              onChange={(e) => {
                setReadAloud(e.target.checked);
                if (!e.target.checked) quiet();
              }}
            />
            <span>Read answers aloud</span>
          </label>
          <button type="button" className={form.textLink} onClick={minimize}>
            Minimize
          </button>
          {endButton}
        </header>
        {/* 상품이나 링크를 누르면 접어서 연 쪽을 보인다. 지금 보고 있는 상품을 눌러 주소가 그대로일 때도 */}
        <div
          id="voice-log"
          className={`${styles.log} ${c.turns.length ? "" : styles.start}`}
          role="log"
          aria-label="Questions and answers"
          tabIndex={0}
          onClickCapture={(e) => {
            if (!e.metaKey && !e.ctrlKey && !e.shiftKey && (e.target as Element).closest("a[href]")) showPage();
          }}
        >
          {testModel && c.turns.length === 0 && <p>{TEST_MODEL_TEXT}</p>}
          {c.turns.length === 0 && <p>Speak in Korean, or type in Korean or English. Try <span lang="ko">“검은색 코트 보여 줘”</span> or <span lang="ko">“30만 원 이하 티셔츠 찾아 줘”</span>.</p>}
          {turns.map((t) => (
            <div key={t.key}>
              <p className={styles.question} lang={/[가-힣]/.test(t.question) ? "ko" : undefined}>
                {t.question || "Loading your question…"}
              </p>
              <TurnState
                turn={t}
                busy={c.busy}
                numbered
                bagReceipt={bagReceipts[t.key]}
                onRetry={() => {
                  offerRequest.current++;
                  repeatBag.clear();
                  setOffer(null);
                  seen.current = readChosen()?.skuId ?? null;
                  const key = c.retry(t);
                  if (key) gate.arm(key);
                }}
                onCancel={stop}
              />
            </div>
          ))}
          {about && !c.busy && (
            <div className={styles.row} role="group" aria-label={`More about ${about.styleNm}`}>
              {SIZE_ENABLED && (
                <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={() => handOver("size")}>
                  Compare sizes
                </button>
              )}
              {agents.includes(AGENT.style) && (
                <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={() => handOver("style")}>
                  Style this item
                </button>
              )}
            </div>
          )}
          {error && (
            <p className={form.alert} role="alert">
              {error}
              {mic !== null && error === MIC_ERRORS["no-speech"] && (
                <>
                  <br />
                  {mic ? `Your current microphone is “${mic}”. ` : ""}If that isn&apos;t the one you&apos;re speaking into, choose another input in your computer&apos;s sound settings and start again.
                </>
              )}
            </p>
          )}
          {offer && (
            <div className={styles.row} role="group" aria-label="Add to bag?">
              <p>
                {offer.sku.styleNm} · {offer.sku.colorDisplayNm} · Size {offer.sku.sizeCd} · Qty {offer.qty}
                {offer.sku.salePriceAmt != null && ` · ${formatPrice(offer.sku.salePriceAmt * offer.qty)}`}
              </p>
              <button type="button" className={styles.small} onClick={() => {
                  setOffer(null);
                  void add(offer.sku.skuId, offer.qty);
                }}>
                Add
              </button>
              <button type="button" className={form.textLink} onClick={() => setOffer(null)}>
                Don&apos;t add
              </button>
            </div>
          )}
          {done && (
            <p role="status">
              <span lang="ko">{done.text}</span>{" "}
              {done.undo && (
                <button type="button" className={form.textLink} onClick={() => undo(done.undo!)}>
                  Undo
                </button>
              )}
            </p>
          )}
        </div>
        <div className={styles.talk}>
          <p className={styles.state} role="status" lang={listening && interim ? "ko" : undefined}>
            {state}
          </p>
          {mode === "voice" && (
            <button type="button" className={styles.mic} data-listening={listening || undefined} aria-label={listening ? "Stop listening" : "Start talking"} onClick={listening ? micOff : startMic}>
              <MicIcon on={listening} />
            </button>
          )}
          <form
            className={styles.ask}
            onSubmit={(e) => {
              e.preventDefault();
              micOff();
              send(text);
            }}
          >
            <label>
              <span className={form.srOnly}>What are you looking for?</span>
              <input type="text" maxLength={1000} placeholder="Or type what you're looking for" value={text} onChange={(e) => setText(e.target.value)} autoComplete="off" />
            </label>
            <button type="submit" className={styles.small} disabled={c.busy || !text.trim()}>
              Send
            </button>
          </form>
        </div>
      </dialog>
    </>
  );
}
