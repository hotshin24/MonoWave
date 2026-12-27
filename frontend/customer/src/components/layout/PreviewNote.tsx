import { PREVIEW_ENABLED } from "@/config/preview";
import styles from "./PreviewNote.module.css";

/** 어느 모델이 답하는지는 여기 적지 않는다: 빌드한 뒤에 서버가 바꿀 수 있다. 답마다의 표지가 알린다 */
export function PreviewNote() {
  if (!PREVIEW_ENABLED) return null;
  return <aside className={styles.note} aria-label="Preview environment notice">Integrated preview · Test database</aside>;
}
