"use client";
import type { OrderFreebie } from "./orderFreebies";
const EN = {
  title: "Return your complimentary gift", issued: (name: string, qty: number, max: number) => `${name} · Issued: ${qty} · Remaining to return: ${max}`,
  value: (won: string) => `Value per gift: KRW ${won}. Any gifts you do not send back when returning all items will be deducted from your refund at this value.`,
  unknown: "The gift value is unavailable. Please reload before requesting this return.", label: "Gifts you will send with this return", empty: "Choose an option", none: "I will not send the gift back",
  send: (n: number) => `Send back ${n}`, deducted: (won: string) => `Gift value deducted if not returned: KRW ${won}`,
};
const KO: typeof EN = {
  title: "사은품 반환", issued: (name, qty, max) => `${name} · 지급 ${qty}개 · 돌려받을 수 있는 수량 ${max}개`,
  value: (won) => `사은품 1개의 가액은 ${won}원입니다. 상품을 모두 반품하면서 돌려보내지 않은 사은품은 이 가액만큼 환불금에서 뺍니다.`,
  unknown: "사은품의 가액을 읽지 못했습니다. 화면을 새로 고친 뒤 신청하세요.", label: "함께 돌려보낼 사은품", empty: "고르세요", none: "돌려보내지 않음",
  send: (n) => `${n}개 돌려보냄`, deducted: (won) => `돌려보내지 않아 환불금에서 빼는 금액: ${won}원`,
};
/** ko: 관리자 화면은 한글, 고객 화면은 영어. control: 고르는 칸의 모양. 공용 CSS가 앱마다 달라 부르는 쪽이 준다 */
export function FreebieReturnChoice({ gift, max, value, onChange, control, ko }: { gift: OrderFreebie; max: number; value: string; onChange: (value: string) => void; control?: string; ko?: boolean }) {
  const t = ko ? KO : EN;
  const known = typeof gift.unitValueAmt === "number" && Number.isFinite(gift.unitValueAmt);
  return <fieldset>
    <legend>{t.title}</legend>
    <p>{t.issued(gift.name, gift.qty, max)}</p>
    <p>{known ? t.value(gift.unitValueAmt!.toLocaleString()) : t.unknown}</p>
    <label>{t.label}
      <select className={control} required value={value} onChange={e => onChange(e.target.value)} disabled={!known}>
        <option value="">{t.empty}</option>
        <option value="0">{t.none}</option>
        {Array.from({ length: max }, (_, i) => <option key={i + 1} value={i + 1}>{t.send(i + 1)}</option>)}
      </select>
    </label>
    {known && value !== "" && <p>{t.deducted(((max - Number(value)) * gift.unitValueAmt!).toLocaleString())}</p>}
  </fieldset>;
}
