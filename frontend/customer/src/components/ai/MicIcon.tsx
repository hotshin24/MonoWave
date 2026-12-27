/** 음성 쇼핑의 마이크 그림. on: 듣는 중이면 누르면 멈춘다는 뜻의 네모 */
export function MicIcon({ on = false }: { on?: boolean }) {
  return (
    <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false">
      {on ? (
        <rect x="6" y="6" width="12" height="12" />
      ) : (
        <>
          <rect x="9" y="3" width="6" height="11" rx="3" />
          <path d="M5 11h2a5 5 0 0 0 10 0h2a7 7 0 0 1-6 6.93V21h-2v-3.07A7 7 0 0 1 5 11z" />
        </>
      )}
    </svg>
  );
}
