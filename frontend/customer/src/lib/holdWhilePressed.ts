/** 누름이 사라졌을 때(클릭이 오지 않음) 붙잡은 것을 놓는 시간. 휴대폰은 손가락을 뗀 뒤에 초점이 옮겨지고 클릭이 온다 */
const LOST_CLICK_MS = 500;

/**
 * 글 쓰는 동안 내려가 있던 막대(position: static)를, 누름이 끝날 때까지 그 자리에 붙잡는다 (F-268).
 * 단추를 누르는 순간 칸의 초점이 풀려 막대가 되올라오면 단추를 덮어 누름이 사라진다. data-held가 있는 동안 CSS가 내려간 모양을 지킨다.
 * 클릭이 끝나거나, 누름이 취소되거나(화면을 끌 때), 창을 떠나거나, 클릭이 오지 않으면 놓는다. ref에 넘긴다.
 */
export function holdWhilePressed(el: HTMLElement | null) {
  if (!el) return;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const release = () => {
    clearTimeout(timer);
    delete el.dataset.held;
  };
  const press = () => {
    clearTimeout(timer);
    if (getComputedStyle(el).position === "static") el.dataset.held = "";
  };
  const lift = () => {
    clearTimeout(timer);
    timer = setTimeout(release, LOST_CLICK_MS);
  };
  const on = [["pointerdown", press], ["pointerup", lift], ["click", release], ["pointercancel", release], ["blur", release]] as const;
  // 창 자신의 blur만: 칸의 blur도 capture로 지나가므로 가린다
  const heard = on.map(([type, f]) => [type, (e: Event) => { if (type !== "blur" || e.target === window) f(); }] as const);
  for (const [type, f] of heard) window.addEventListener(type, f, true);
  return () => {
    for (const [type, f] of heard) window.removeEventListener(type, f, true);
    release();
  };
}
