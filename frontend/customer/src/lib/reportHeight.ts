/** 화면 아래에 붙는 것의 높이를 CSS 변수로 알린다. 같은 자리의 다른 것이 이만큼 비켜 서로 가리지 않는다. ref에 넘기고, 사라지면 변수도 지운다 */
export const reportHeight = (name: `--${string}`) => (el: HTMLElement | null) => {
  if (!el) return;
  const root = document.documentElement;
  const o = new ResizeObserver(() => root.style.setProperty(name, `${el.offsetHeight}px`));
  o.observe(el, { box: "border-box" });
  return () => {
    o.disconnect();
    root.style.removeProperty(name);
  };
};
