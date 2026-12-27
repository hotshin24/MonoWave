import { BiDataTable } from "./BiDataTable";
import { useChartWidth } from "./useChartWidth";
import s from "./BiCharts.module.css";
export type WaterStep = { key: string; name: string; value: number; total?: boolean };

const TOP = 26, FOOT = 44, H = 320;

/** 단계별 증감. 실제 칸의 폭으로 그려 좁은 화면에서도 글자 크기가 그대로다. short는 막대 위의 짧은 금액이고, 정확한 값은 title과 표에 있다 */
export function WaterfallChart({ label, steps, format, short = format, showTable = true }: { label: string; steps: WaterStep[]; format: (n: number) => string; short?: (n: number) => string; showTable?: boolean }) {
  const { ref, width: W } = useChartWidth();
  const bars = steps.reduce<(WaterStep & { start: number; end: number })[]>((out, step) => {
    const start = step.total ? 0 : (out.at(-1)?.end ?? 0);
    return [...out, { ...step, start, end: start + step.value }];
  }, []);
  const lo = Math.min(0, ...bars.flatMap((b) => [b.start, b.end])), hi = Math.max(1, ...bars.flatMap((b) => [b.start, b.end]));
  const y = (n: number) => H - FOOT - ((n - lo) / (hi - lo)) * (H - FOOT - TOP), slot = W / Math.max(1, bars.length), w = Math.min(90, slot * 0.65);
  const x = (i: number) => slot * i + (slot - w) / 2;
  return (
    <figure className={s.chart}>
      <figcaption>{label}</figcaption>
      <div ref={ref}>
        {!steps.length ? <p>자료 없음</p> : (
          <svg className={s.plot} style={{ height: H }} width={W} height={H} viewBox={`0 0 ${W} ${H}`} role="img" aria-label={label}>
            <line x1="0" x2={W} y1={y(0)} y2={y(0)} stroke="var(--c-line)" />
            {bars.map((b, i) => (
              <g key={b.key} tabIndex={0}>
                <title>{`${b.name}: ${format(b.value)}, 누계 ${format(b.end)}`}</title>
                <rect x={x(i)} y={Math.min(y(b.start), y(b.end))} width={w} height={Math.max(1, Math.abs(y(b.start) - y(b.end)))} fill={b.total ? "var(--c-bi-neutral)" : b.value < 0 ? "var(--c-bi-down)" : "var(--c-bi-up)"} />
                {i < bars.length - 1 && <line x1={x(i) + w} x2={x(i + 1)} y1={y(b.end)} y2={y(b.end)} stroke="var(--c-text-muted)" strokeDasharray="4 3" />}
                <text x={x(i) + w / 2} y={Math.min(y(b.start), y(b.end)) - 8} textAnchor="middle">{short(b.value)}</text>
                {/* 좁으면 이름을 띄어쓰기나 가운뎃점에서 두 줄로 */}
                {(slot < 80 ? b.name.split(/ |(?<=·)/) : [b.name]).map((t, k) => <text key={k} x={x(i) + w / 2} y={H - FOOT + 20 + k * 16} textAnchor="middle">{t}</text>)}
              </g>
            ))}
          </svg>
        )}
      </div>
      {showTable && <BiDataTable label={label} heads={["단계", "증감/합계", "누계"]} rows={bars.map((b) => [b.name, format(b.value), format(b.end)])} />}
    </figure>
  );
}
