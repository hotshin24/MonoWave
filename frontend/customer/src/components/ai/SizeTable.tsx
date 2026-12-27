import table from "@/components/ui/Table.module.css";
import { partLabel, type SizeResult } from "@/lib/sizeCheck";
import styles from "./Size.module.css";

const cm = (n: number) => `${Math.abs(n)} cm`;
const difference = (n: number | null) => (n === null ? "-" : n === 0 ? "Same" : `${cm(n)} ${n > 0 ? "larger" : "smaller"}`);
const room = (n: number | null) => (n === null ? "-" : n === 0 ? "No room" : n > 0 ? `${cm(n)} of room` : `${cm(n)} smaller than you`);

/** 서버가 견준 표. 치수 칸(SizeCheck)과 글로 물은 답(SizeTalk)이 함께 쓴다. "맞는다"고 말하지 않는다 */
export function SizeTable({ result }: { result: SizeResult }) {
  const body = result.measuredOn === "BODY";
  return (
    <>
      <p>{body ? "This shows how much room there is" : "Closest first. This shows the difference"} in cm, not whether it will fit you.</p>
      <table className={table.table}>
        <caption>
          {partLabel(result.part)}, compared with {body ? "your body" : "your clothes"}
        </caption>
        <thead>
          <tr>
            <th scope="col">Size</th>
            <th scope="col">This item</th>
            <th scope="col">{body ? "Room" : "Difference"}</th>
            <th scope="col">Stock</th>
          </tr>
        </thead>
        <tbody>
          {result.rows.map((r) => (
            <tr key={`${r.piece ?? ""}.${r.size}`}>
              <th scope="row">
                {r.size}
                {r.piece !== null && <small> Piece {r.piece}</small>}
              </th>
              <td>{r.garmentCm} cm</td>
              <td>{body ? room(r.roomCm) : difference(r.differenceCm)}</td>
              <td>{r.inStock ? "In stock" : "Sold out"}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {body && result.part !== "FOOT_LENGTH" && <p className={styles.small}>This item is measured laid flat. We doubled it to compare with a measurement around your body.</p>}
    </>
  );
}
