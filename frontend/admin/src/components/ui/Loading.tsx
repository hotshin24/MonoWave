import { useEffect, useState } from "react";
import table from "./Table.module.css";
import styles from "./Loading.module.css";

// 관리자 앱 공용 불러오는 중 표시 : 쪽마다 따로 쓰던 "불러오는 중…" 글자를 하나로.
// role="status"라 화면 읽기 프로그램에도 알린다. 글 줄 안(표 빈 칸·설명 글자)에서는 inline으로 span을 쓴다.
function useLoadingText() {
  const [long, setLong] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => setLong(true), 6000);
    return () => clearTimeout(timer);
  }, []);
  return long ? "계속 불러오는 중입니다. 잠시만 기다려 주세요." : "불러오는 중…";
}

export function Loading({ inline = false }: { inline?: boolean }) {
  const text = useLoadingText();
  const spinner = <span className={styles.spinner} aria-hidden="true" />;
  return inline ? (
    <span role="status">{spinner}{text}</span>
  ) : (
    <p className={styles.loading} role="status">
      {spinner}{text}
    </p>
  );
}

/** 표 본문의 불러오는 중 한 줄 (공용 Table.module.css.empty 칸) */
export function LoadingRow({ cols }: { cols: number }) {
  const text = useLoadingText();
  return (
    <tr>
      <td colSpan={cols} className={table.empty} role="status">
        <span className={styles.spinner} aria-hidden="true" />{text}
      </td>
    </tr>
  );
}
