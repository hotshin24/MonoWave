import type { Metadata } from "next";
import { CheckoutPage } from "@/components/checkout/CheckoutPage";

// 고객 체크아웃 (시안 checkout.html, 설계 주문서 화면). 줄은 브라우저 장바구니,
// 금액은 서버 미리 보기, 로그인이 필요하다. 서버는 껍데기만 그린다.
export const metadata: Metadata = { title: "Checkout" };

export default function Page() {
  return <CheckoutPage />;
}
