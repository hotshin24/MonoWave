import { forgetAccessReasonOwner } from "./accessReason";
// 관리자 API 호출 한 곳.
// 세션은 HttpOnly 쿠키 SHOP_ADMIN_SESSION(경로 /api/admin), 쓰기 요청은 쿠키 SHOP_ADMIN_CSRF 값을 머리글 X-CSRF-Token으로 (이중 제출).
// 오류는 ApiError로 던진다. 세션 만료(401)는 lib/queryClient가 로그인 쪽으로 보낸다.

import { activityHeaders } from "./activity";
import { once } from "./once";

/** body: 서버 오류 본문 전체 (예: 가격 겹침 409의 overlaps, 관리자) */
export type ApiError = { status: number; code?: string; detail?: string; body?: Record<string, unknown> };

export function isApiError(e: unknown): e is ApiError {
  return typeof e === "object" && e !== null && "status" in e;
}

function csrfToken(): string | null {
  const m = document.cookie.match(/(?:^|;\s*)SHOP_ADMIN_CSRF=([^;]+)/);
  return m ? decodeURIComponent(m[1]) : null;
}

export function adminCall<T>(path: string, init: RequestInit = {}): Promise<T> {
  if (path === "/api/admin/auth/logout") forgetAccessReasonOwner();
  return once(path, init, () => send<T>(path, init));
}

async function send<T>(path: string, init: RequestInit): Promise<T> {
  const method = (init.method ?? "GET").toUpperCase();
  const token = method === "GET" ? null : csrfToken();
  const res = await fetch(path, {
    ...init,
    credentials: "same-origin",
    headers: {
      ...(method === "GET" ? activityHeaders() : {}),   // 화면이 스스로 다시 읽은 것이면 표시: 비활동 만료를 미루지 않게
      ...(init.body && !(init.body instanceof FormData) ? { "Content-Type": "application/json" } : {}),   // 파일 올리기(FormData)는 브라우저가 경계를 붙임 (관리자)
      ...(token ? { "X-CSRF-Token": token } : {}),
      ...init.headers,
    },
  });
  if (!res.ok) {
    if (res.status === 401) window.dispatchEvent(new Event("admin-session-expired"));
    let body: { code?: string; detail?: string } & Record<string, unknown> = {};
    try {
      body = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw { status: res.status, code: body.code, detail: body.detail, body } satisfies ApiError;
  }
  const text = await res.text();   // 저장은 됐는데 본문이 빈 답(200·204)도 있다. 비었다고 연결 실패로 보이면 안 된다
  return (text === "" ? undefined : JSON.parse(text)) as T;
}

/** 파일 내려받기 (관리자 엑셀, 관리자 개인정보 다운로드는 POST 본문): 오류는 adminCall과 같은 ApiError, 성공이면 서버가 준 파일 이름으로 저장하고 그 이름을 돌려줌 */
export function adminDownload(path: string, init: RequestInit = {}): Promise<string> {
  return once(path, init, () => download(path, init));
}

async function download(path: string, init: RequestInit): Promise<string> {
  const method = (init.method ?? "GET").toUpperCase();
  const token = method === "GET" ? null : csrfToken();
  const res = await fetch(path, {
    ...init,
    credentials: "same-origin",
    headers: { ...(init.body ? { "Content-Type": "application/json" } : {}), ...(token ? { "X-CSRF-Token": token } : {}), ...init.headers },
  });
  if (!res.ok) {
    const body = (await res.json().catch(() => ({}))) as { code?: string; detail?: string } & Record<string, unknown>;
    throw { status: res.status, code: body.code, detail: body.detail, body } satisfies ApiError;
  }
  const cd = res.headers.get("Content-Disposition") ?? "";
  const star = cd.match(/filename\*=UTF-8''([^;]+)/);
  const plain = cd.match(/filename="([^"]+)"/);
  const name = star ? decodeURIComponent(star[1]) : plain ? plain[1] : "download.xlsx";
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  a.click();
  URL.revokeObjectURL(url);
  return name;
}
