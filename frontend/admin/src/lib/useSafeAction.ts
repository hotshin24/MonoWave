import { useEffect, useRef } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useLocation } from "react-router";
import { isApiError } from "./api";

/**
 * 처리 창의 저장 공통.
 * 성공하면 keys를 다시 읽고 onDone. 409면 창은 연 채 최신 값을 다시 읽음(쓴 글은 창에 남고, 자동으로 다시 보내지 않음).
 * onDone이 navigate(…)를 돌려주면 새 주소가 그려질 때까지 잠가 둔다. 저장 뒤 화면이 넘어가기 전에 두 번째로 누르면 같은 것이 둘 생긴다.
 */
export function useSafeAction<V, R = unknown>(keys: string[], fn: (v: V) => Promise<R>, onDone: (r: R) => unknown) {
  const qc = useQueryClient();
  const reload = () => keys.forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
  // isPending은 다음 그리기 때 바뀌어, 빠르게 두 번 누르면 요청이 두 번 나간다. 누른 그 순간 잠근다
  const locked = useRef(false);
  const leaving = useRef(false);
  const release = () => {
    leaving.current = false;
    locked.current = false;
  };
  const at = useLocation().key;
  // 이 화면이 새 주소에서도 이어 쓰이면(새 글 → 고쳐 쓰기) 그때 푼다
  useEffect(() => {
    if (leaving.current) release();
  }, [at]);
  const m = useMutation({
    mutationFn: fn,
    onSettled: () => {
      if (!leaving.current) locked.current = false;
    },
    onSuccess: (r) => {
      reload();
      const going = onDone(r);
      if (!(going instanceof Promise)) return;
      leaving.current = true;
      // 이동이 막히거나 실패하면 이 화면에 남으므로 잠시 뒤 푼다
      const free = () => window.setTimeout(release, 1000);
      going.then(free, free);
    },
    onError: (e) => {
      // 409는 남이 먼저 바꾼 것, 5xx와 끊긴 연결은 됐는지 모르는 것이라 모두 최신 값을 보인다
      if (!isApiError(e) || e.status === 409 || e.status >= 500) reload();
    },
  });
  const mutate = (v: V) => {
    if (locked.current) return;
    locked.current = true;
    m.mutate(v);
  };
  return { mutate, isPending: m.isPending, error: m.error };
}
