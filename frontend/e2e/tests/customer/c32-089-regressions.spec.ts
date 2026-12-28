import { existsSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { basename, dirname, resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { expect, test, type Page } from "@playwright/test";

// 실제 화면 컴포넌트를 격리 렌더한다. 서버·DB·모델 대신 경계만 대체하며,
// 번역 함수·소재 선택·담기/되돌리기 핸들러는 제품 소스 그대로 번들한다.
// 기존 관리자 의존성만 사용한다(설치 없음). 공용 e2e/lib는 변경하지 않는다.
const frontend = resolve(__dirname, "../../..");
const req = createRequire(resolve(frontend, "admin/package.json"));
const mocks: Record<string, string> = {
  "next/navigation": `export const usePathname=()=>'/products/TEST'; export const useRouter=()=>({push(){}});`,
  "next/link": `import React from 'react'; export default ({children,...p})=>React.createElement('a',p,children);`,
  "next/image": `import React from 'react'; export default ({fill,unoptimized,priority,...p})=>React.createElement('img',p);`,
  "@/components/layout/session": `export const useSession=()=>({status:'signedIn'}),withToken=x=>x,memberOf=()=>null,accessToken=()=>null;`,
  "@/components/layout/ShellProvider": `export const useShell=()=>({openAi(){},setBagOpen(){}});`,
  "@/lib/ai": `export const MEASUREMENT_BLOCKED="blocked",NAME_BLOCKED="blocked"; export const VOICE_ENABLED=true,SIZE_ENABLED=false,AGENT={voice:'VOICE_SHOPPING',style:'STYLIST'},aiApi={},TEST_MODEL_TEXT=""; export const useAgents=()=>[],useTestModel=()=>false;`,
  "@/components/layout/bag": `
    export const BAG_MAX_QTY=99,BAG_MAX_LINES=50;
    export const readBag=()=>window.__bag;
    export const qtyInBag=id=>window.__bag.find(x=>x.skuId===id)?.qty??0;
    export const readMemberBag=readBag;
    export const bagIsEmpty=()=>window.__bag.length===0;
    export const clearBag=()=>{window.__bag=[];};
    export const usesMemberBag=()=>false;
    export const useBagState=()=>({status:'ready',items:window.__bag});
    export async function addToBag(id,qty){if(window.__problem)return window.__problem;window.__bag=[{skuId:id,qty}];return '';}
    export async function setBagQty(id,qty){if(window.__problem)return window.__problem;window.__bag=[{skuId:id,qty}];return '';}
    export async function removeFromBag(){if(window.__problem)return window.__problem;window.__bag=[];return '';}
  `,
  "@/lib/voice": `
    export const micAllowed=()=>true,stopSpeaking=()=>{},hasLongNumber=()=>false,localVoices=()=>[],isStopWord=()=>false,readCommand=()=>null;
    export const speak=(text)=>{window.__spoken.push(text);return false;};
    export const listen=()=>()=>{},micName=async()=>'';
  `,
  "@/lib/aiRun": `
    import {useState} from 'react';
    export const readAnswer=x=>x, isDone=r=>r?.status==='SUCCEEDED';
    export function useAiConversation(){const [turns,setTurns]=useState([]);return {turns,busy:false,cancel(){},retry(){},ask(question){
      const key='turn-1';setTurns([{key,question,fresh:true,run:{runNo:key,status:'SUCCEEDED',answer:{text:'확인해 주세요.',products:[],actions:[{type:'ADD_TO_BAG',skuId:1,qty:1,needs:['QTY']}]}}}]);return key;
    }};}
  `,
};
let bundle: string;
test.beforeAll(async () => {
  const { rolldown } = await import(pathToFileURL(req.resolve("rolldown")).href);
  const build = await rolldown({
    input: "screen-fixture", platform: "browser", cwd: resolve(frontend, "customer"),
    transform: { define: { "process.env": JSON.stringify({ NODE_ENV: "test" }) }, jsx: { runtime: "automatic" } },
    plugins: [{
      name: "screen-boundaries",
      resolveId(id: string, importer?: string) {
        if (id.startsWith(".") && importer && !importer.startsWith("\0")) {
          const absolute = resolve(dirname(importer), id).replace(/\.(tsx?|jsx?)$/, "");
          const alias = "@/" + absolute.slice(resolve(frontend, "customer/src").length + 1);
          if (alias in mocks) return `\0${alias}`;
        }
        if (id === "screen-fixture" || id in mocks) return `\0${id}`;
        if (id === "./AiConversation" && importer?.endsWith("VoiceDock.tsx")) return "\0turn-state";
        if (id.startsWith("@/")) {
          const base = resolve(frontend, "customer/src", id.slice(2));
          return [base, base+".ts", base+".tsx"].find(existsSync);
        }
        if (/^react(?:-dom)?(?:\/|$)/.test(id)) return req.resolve(id);
      },
      load(id: string) {
        if (id === "\0turn-state") return "export const TurnState=()=>null;";
        if (id.slice(1) in mocks) return mocks[id.slice(1)];
        if (id.endsWith(".css")) {
          // 제품 빌드처럼 이름을 파일마다 나눈다. 나누지 않으면 상품 상세의.check 장식이 음성 창의 체크 상자를 덮는다
          const file = basename(id).replace(/\W/g, "_"), names = new Set<string>();
          const css = readFileSync(id, "utf8").replace(/\/\*[\s\S]*?\*\//g, "").replace(/composes:[^;]+;/g, "")
            .replace(/\.([a-zA-Z_][\w-]*)(?=[^{};]*\{)/g, (_, n: string) => (names.add(n), `.${file}_${n}`));
          return { moduleType: "js", code: `const s=document.createElement('style');s.textContent=${JSON.stringify(css)};document.head.append(s);export default ${JSON.stringify(Object.fromEntries([...names].map(n => [n, `${file}_${n}`])))};` };
        }
        if (id === "\0screen-fixture") return `
          import React from 'react';import {createRoot} from 'react-dom/client';
          import {ProductView} from '@/components/detail/ProductView';
          import {VoiceDock} from '@/components/ai/VoiceDock';
          import {openDock} from '@/lib/voiceStore';
          window.__bag=[];window.__spoken=[];window.__problem='';
          const root=createRoot(document.getElementById('root'));
          window.mountMaterial=(notice,legacy)=>root.render(React.createElement(ProductView,{product:{styleNo:'TEST',styleNm:'Test',colors:[],media:[],itemNotice:JSON.stringify({'소재':notice}),itemNoticeJson:JSON.stringify({'소재':legacy})},initialColorCd:null}));
          window.mountVoice=()=>{openDock('type');root.render(React.createElement(VoiceDock));};
        `;
      },
    }],
  });
  try { bundle = (await build.generate({ format: "iife" })).output[0].code; }
  finally { await build.close(); }
});

async function mount(page: Page) {
  // 앱·API·유료 모델로 나가는 요청이 있으면 실패시킨다.
  const unexpected: string[] = [];
  await page.route("**/*", async route => {
    if (route.request().url() === "http://screen.test/") {
      await route.fulfill({ contentType: "text/html", body: '<main id="root"></main>' });
    } else if (new URL(route.request().url()).pathname === "/api/products/skus") {
      await route.fulfill({ json: [{skuId:1,styleNo:'TEST',styleNm:'시험 상품',colorDisplayNm:'검정',sizeCd:'M',purchasable:true,salePriceAmt:10000}] });
    } else { unexpected.push(route.request().url()); await route.abort(); }
  });
  await page.goto("http://screen.test/");
  await page.addScriptTag({ content: bundle });
  return unexpected;
}

for (const [name, notice, legacy, expected] of [
  ["확인 소재 우선", "면 100%", "폴리에스터 100%", "면 100%"],
  ["고시 소재 누락 대체", null, "울 100%", "울 100%"],
  ["공백 소재 숨김", "  ", null, null],
  ["긴 소재 보존", "면".repeat(180)+"\n울 20%", "옛 소재", "면".repeat(180)+"\n울 20%"],
] as const) test(`C32-088 소재: ${name}`, async ({page}) => {
  const unexpected = await mount(page);
  await page.evaluate(([a,b]) => (window as any).mountMaterial(a,b), [notice,legacy]);
  await page.locator("summary").filter({hasText:/^Details$/}).click();   // 상품 이야기에도 같은 제목이 있다
  const composition = page.locator('dt').filter({hasText:/^Composition$/});
  if (expected === null) await expect(composition).toHaveCount(0);
  else {
    await expect(composition.locator('+ dd')).toHaveText(expected);
    // ProductView → ProductStory 소재 요약도 같은 확인 소재를 사용해야 한다.
    await expect(page.getByRole("region", {name:"Product summary",exact:true}).locator("dt").filter({hasText:/^Fabric$/}).locator("+ dd")).toHaveText(expected);
    if (legacy && legacy !== expected) await expect(page.getByText(legacy, {exact:true})).toHaveCount(0);
  }
  expect(unexpected).toEqual([]);
});

for (const operation of ["담기", "되돌리기"] as const) {
  for (const [problem, korean, english] of [
    ["Your bag can hold up to 50 items.", "장바구니가 가득 찼어요. 상품을 뺀 뒤 다시 담아 주세요.", "Your bag is full. Remove something first, then try again."],
    ["You can have up to 3 of this item in your bag.", "한 번에 살 수 있는 수량을 넘어요.", "That's more than you can buy at once."],
    ["This item isn't available right now.", "지금은 살 수 없는 사이즈예요.", "That size isn't available right now."],
    ["We're handling a lot of orders right now. Please try again in a moment.", "지금 주문이 많아요. 잠시 뒤 다시 시도해 주세요.", "We're handling a lot of orders right now. Please try again in a moment."],
    ["Unknown cart error", "장바구니를 변경하지 못했어요. 장바구니를 확인한 뒤 다시 시도해 주세요.", "We couldn't change your bag. Please check it and try again."],
  ]) test(`C32-088 음성 ${operation}: ${problem}`, async ({page}) => {
    const unexpected = await mount(page);
    await page.evaluate(() => (window as any).mountVoice());
    const dock = page.getByRole('dialog', {name:'Voice shopping'});
    await dock.getByRole('checkbox', {name:'Read answers aloud'}).check();
    await dock.getByRole('textbox', {name:'What are you looking for?'}).fill('이 상품 하나 담아 줘');
    await dock.getByRole('button', {name:'Send',exact:true}).click();
    const add = dock.getByRole('button', {name:'Add',exact:true});
    await expect(add).toBeVisible();
    if (operation === '되돌리기') {
      await add.click();
      await expect(dock.getByRole('button', {name:'Undo',exact:true})).toBeVisible();
    }
    await page.evaluate(p => { (window as any).__problem=p; }, problem);
    await dock.getByRole('button', {name:operation === '담기' ? 'Add' : 'Undo',exact:true}).click();
    await expect(dock.getByRole('alert')).toHaveText(english);
    await expect.poll(() => page.evaluate(() => (window as any).__spoken.at(-1))).toBe(korean);
    // 주문이 몰렸다는 안내만 공용 글과 같다. 나머지 공용 글은 그대로 보이지 않는다
    if (problem !== english) await expect(dock).not.toContainText(problem);
    expect(await page.evaluate(() => (window as any).__bag)).toEqual(operation === '담기' ? [] : [{skuId:1,qty:1}]);
    expect(unexpected).toEqual([]);
  });
}
