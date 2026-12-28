/**
 * 새 시험 DB의 서버로 관리자 요청을 보내도 되는 자리인지 본다.
 * 준비가 꺼져 있으면 null(옛 자리의 막음을 그대로 씀). 켜져 있으면 CI이고 127.0.0.1의 시험 서버 포트(E2E_BACKEND_PORT, 기본 8189)일 때만 그 주소를 주고, 하나라도 아니면 요청 전에 멈춘다.
 * .cjs인 까닭: 시험 파일(CJS로 바뀜)과 전송기(ESM)가 함께 쓴다. .mjs이면 Playwright가 바꿔 둔 것을 전송기가 읽지 못한다.
 * E2E_LIVE_DATA_READY를 사람이 손으로 켜서 다른 서버로 쓰기 요청을 보내는 일을 막는다.
 */
exports.liveOrigin = function liveOrigin(env = process.env) {
  if (env.E2E_LIVE_DATA_READY === undefined) return null;
  let url;
  try { url = new URL(env.BACKEND_URL ?? ''); } catch { url = null; }
  if (env.E2E_LIVE_DATA_READY !== 'true' || env.CI !== 'true' || url?.protocol !== 'http:' || url.hostname !== '127.0.0.1' || url.port !== (env.E2E_BACKEND_PORT || '8189') || url.origin !== env.BACKEND_URL)
    throw new Error('환경: 시험 자료의 관리자 요청은 CI의 127.0.0.1 시험 서버에서만 허용됩니다.');
  return url.origin;
};
