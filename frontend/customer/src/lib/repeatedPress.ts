/** 한 번의 빠른 두 번 누름으로 보는 시간과 거리 */
const WITHIN_MS = 700, WITHIN_PX = 40;
export type Press = { at: number; x: number; y: number };
type Click = { timeStamp: number; clientX: number; clientY: number; detail: number };

export const pressOf = (e: Click): Press => ({ at: e.timeStamp, x: e.clientX, y: e.clientY });

/**
 * 앞 단추를 누른 자리에 뒤 단추가 바로 나타났을 때, 이어서 누른 둘째인지 (F-268).
 * detail만으로는 모자란다: 휴대폰은 빠르게 두 번 눌러도 1로 알릴 수 있다. 자판(detail 0)은 세지 않는다.
 */
export const isRepeat = (before: Press | null, e: Click): boolean =>
  e.detail > 1 || (e.detail === 1 && before !== null && e.timeStamp - before.at < WITHIN_MS && Math.hypot(e.clientX - before.x, e.clientY - before.y) < WITHIN_PX);
