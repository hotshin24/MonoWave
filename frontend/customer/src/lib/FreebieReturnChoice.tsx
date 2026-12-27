"use client";
import type { OrderFreebie } from "./orderFreebies";
/** control: 고르는 칸의 모양. 공용 CSS가 앱마다 달라 부르는 쪽이 준다 */
export function FreebieReturnChoice({ gift, max, value, onChange, control }: { gift: OrderFreebie; max: number; value: string; onChange: (value: string) => void; control?: string }) {
  const known = typeof gift.unitValueAmt === "number" && Number.isFinite(gift.unitValueAmt);
  return <fieldset>
    <legend>Return your complimentary gift</legend>
    <p>{gift.name} · Issued: {gift.qty} · Remaining to return: {max}</p>
    <p>{known ? `Value per gift: KRW ${gift.unitValueAmt!.toLocaleString()}. Any gifts you do not send back when returning all items will be deducted from your refund at this value.` : "The gift value is unavailable. Please reload before requesting this return."}</p>
    <label>Gifts you will send with this return
      <select className={control} required value={value} onChange={e => onChange(e.target.value)} disabled={!known}>
        <option value="">Choose an option</option>
        <option value="0">I will not send the gift back</option>
        {Array.from({ length: max }, (_, i) => <option key={i + 1} value={i + 1}>Send back {i + 1}</option>)}
      </select>
    </label>
    {known && value !== "" && <p>Gift value deducted if not returned: KRW {((max - Number(value)) * gift.unitValueAmt!).toLocaleString()}</p>}
  </fieldset>;
}
