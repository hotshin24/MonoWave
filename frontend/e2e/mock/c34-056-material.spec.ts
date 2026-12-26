import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { expect, test } from "@playwright/test";

// 독립 기대값: 시험을 참조하지 않는다.
// 화면/DB 시험이 아닌 소재 선택식 시험. 제품 소스에서 식을 읽어 기대값 복제를 피한다.
// 통합판 검사: C34_SOURCE_ROOT=/통합판/경로 MOCK_NO_SERVER=1...
const root = process.env.C34_SOURCE_ROOT ?? resolve(import.meta.dirname, "../../..");
function source(file: string): string {
  return readFileSync(resolve(root, "frontend/customer/src/components", file), "utf8");
}
// TS 7 패키지는 컴파일러 API를 제공하지 않아, 필요한 순수 함수만 한정해 읽는다.
// 추출 모양이 달라지면 성공으로 간주하지 않고 시험 자체가 실패한다.
function story(value: unknown) {
  const text = source("detail/ProductView.tsx");
  const body = text.match(/function materialOf\(product: ProductDetailData\): string \| null \{([\s\S]*?)\n\}/)?.[1];
  if (!body) throw new Error("materialOf 추출부 점검 필요");
  const js = body.replace(/\(v: unknown\): Record<string, unknown> \| null/g, "(v)")
    .replace(/ as Record<string, unknown>/g, "");
  return new Function("product", js)(value) as unknown;
}
function information(value: unknown) {
  const text = source("detail/ProductInfo.tsx");
  const body = text.match(/function asObject\(v: unknown\): Json \| null \{([\s\S]*?)\n\}/)?.[1];
  const declarations = text.split("\n").filter((line) => /^  const (notice|rawMaterial|material) =/.test(line));
  if (!body || !declarations.some((line) => line.startsWith("  const material ="))) throw new Error("ProductInfo 소재 추출부 점검 필요");
  return new Function("product", `function asObject(v) {${body.replace(/ as Json/g, "")}}\n${declarations.join("\n")}\nreturn material;`)(value) as unknown;
}

for (const [name, read] of [["상품 이야기", story], ["상세 정보", information]] as const) {
   
  test(`${name}: 확인된 소재가 예전 고시보다 우선하며 재조회 때 새 값을 읽는다`, () => {
    const product = { itemNotice: { 소재: "겉감: 울 70% 나일론 30%" }, itemNoticeJson: { 소재: "면 100%" } };
    expect(read(product)).toBe("겉감: 울 70% 나일론 30%");
    product.itemNotice = { 소재: "겉감: 울 65% 나일론 35%" };
    expect(read(product)).toBe("겉감: 울 65% 나일론 35%");
  });
   
  test(`${name}: 확인 소재가 없으면 기존 소재를 유지한다`, () => {
    for (const itemNotice of [null, {}, { 소재: null }]) {
      expect(read({ itemNotice, itemNoticeJson: { 소재: "면 100%" } })).toBe("면 100%");
    }
  });
   
  test(`${name}: 여러 소재와 제조 연월을 생략하지 않는다`, () => {
    const material = "2026-10: 울 70% 나일론 30%\n2026-12: 울 65% 나일론 35%";
    for (const encode of [(v: object) => v, JSON.stringify]) {
      expect(read({ itemNotice: encode({ 소재: material }), itemNoticeJson: { 소재: "면 100%" } })).toBe(material);
    }
  });
}

 
test("음성: 담기·되돌리기 오류의 알려진 영어와 모르는 오류를 한국어로 안내한다", () => {
  const text = source("ai/VoiceDock.tsx");
  const constants = text.match(/^const LIMIT = .*;$/m)?.[0];
  const body = text.match(/const voiceBagProblem = \(problem: string\): string => \{([\s\S]*?)\n\};/)?.[1];
  if (!constants || !body) throw new Error("음성 오류 추출부 점검 필요");
  const translate = new Function("problem", `${constants}\n${body}`);
  for (const problem of ["Your bag is full.", "Your bag can hold up to 20 items.", "You can add up to 2 items.", "You can have up to 2 items.", "This item isn't available right now.", "We're handling a lot of orders right now. Please try again in a moment.", "Unknown failure"]) {
    const result = translate(problem) as string;
    expect(result, problem).toMatch(/[가-힣]/);
    expect(result, problem).not.toMatch(/[A-Za-z]/);
  }
});
