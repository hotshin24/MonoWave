/** Admin.call의 실패를 HTTP·Problem status·code까지 대조한다. 원문/자격을 오류에 다시 싣지 않는다. */
export async function expectStyleSelfApproval(action: Promise<unknown>): Promise<void> {
  const failure: unknown = await action.then(() => null, error => error);
  const mismatch = () => new Error("자기 승인 거절은 HTTP 409 / STYLE_SELF_APPROVAL이어야 합니다.");
  if (!(failure instanceof Error)) throw mismatch();
  const match = /^POST \/api\/admin\/[^\s]+: (\d{3}) (\{[\s\S]*\})$/.exec(failure.message);
  if (!match || Number(match[1]) !== 409) throw mismatch();
  let problem: unknown;
  try { problem = JSON.parse(match[2]); } catch { throw mismatch(); }
  if (!problem || typeof problem !== "object" || Array.isArray(problem)) throw mismatch();
  const body = problem as { status?: unknown; code?: unknown };
  if (body.status !== 409 || body.code !== "STYLE_SELF_APPROVAL") throw mismatch();
}
