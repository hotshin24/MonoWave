import { Loading } from "./Loading";
import styles from "./LoadingPlaceholder.module.css";

/** 실제 수치나 권한별 항목을 추측하지 않고 자료가 들어갈 자리만 먼저 보인다. */
export function LoadingPlaceholder({ chart = false, slots = 4 }: { chart?: boolean; slots?: number }) {
  return <div className={styles.placeholder} data-testid="loading-placeholder" aria-busy="true">
    <Loading />
    <div className={chart ? styles.chart : styles.slots} aria-hidden="true">
      {Array.from({ length: slots }, (_, i) => i).map(i => <span key={i} />)}
    </div>
  </div>;
}
