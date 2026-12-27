/** 날짜들을 이어진 것끼리 묶어 "01-01~11-21, 12-03" 꼴로. 묶음이 max개를 넘으면 나머지는 날 수만 */
export function dateRanges(input: readonly string[], max = 3): string {
  const dates = [...new Set(input)].sort(), groups: string[][] = [];
  for (const date of dates) {
    const last = groups.at(-1), previous = last?.at(-1);
    if (previous && Date.parse(`${date}T00:00:00Z`) - Date.parse(`${previous}T00:00:00Z`) === 86_400_000) last!.push(date);
    else groups.push([date]);
  }
  const shown = groups.slice(0, max), more = dates.length - shown.reduce((n, group) => n + group.length, 0);
  return shown.map((group) => (group.length === 1 ? group[0].slice(5) : `${group[0].slice(5)}~${group.at(-1)!.slice(5)}`)).join(", ") + (more > 0 ? ` 외 ${more}일` : "");
}
