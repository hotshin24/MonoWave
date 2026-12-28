// 켜 둔 화면이 스스로 다시 읽는 요청이 관리자의 비활동 만료(30분)를 미루지 않게 한다.
// 앞의 요청 뒤로 사람이 누르거나 굴리거나 글자를 친 적이 없으면 스스로 읽은 요청이고, 머리글로 표시한다. 서버는 표시된 요청으로 마지막 활동 시각을 고치지 않는다.
// 화면마다 표시하지 않고 여기서 가리므로, 새로 만든 자동 읽기도 따로 적지 않아도 표시된다. 표시가 빠지면 전과 같고, 붙으면 로그인 시간이 줄 뿐 늘지 않는다.
export const AUTO_REFRESH = "X-Auto-Refresh";

let acted = true;   // 쪽을 연 것도 사람이 한 일
// click과 input: 화면 낭독기와 음성 입력은 누름이나 자판 없이 이 둘만 올 수 있다. 코드가 부른 click은 isTrusted가 아니라 세지 않는다
for (const type of ["pointerdown", "keydown", "wheel", "touchstart", "click", "input"]) {
  window.addEventListener(type, (e) => {
    if (e.isTrusted && !(e as KeyboardEvent).repeat) acted = true;   // 눌린 채 놓인 자판의 되풀이는 세지 않는다
  }, { capture: true, passive: true });
}

/** 이 조회에 붙일 머리글. 부를 때마다 사람이 움직인 표시를 쓰고 지운다 */
export function activityHeaders(): Record<string, string> {
  if (acted) {
    acted = false;
    return {};
  }
  return { [AUTO_REFRESH]: "1" };
}
