import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { PointsPage } from "@/components/points/PointsPage";
import { POINTS } from "@/config/points";

export const metadata: Metadata = { title: "Points & Credit" };

// 적립금과 예치금 (: 한 쪽에 탭 둘). 보는 것만 있고 쓰는 것과 출금은 다음
export default function Page() {
  if (POINTS === "off") notFound();
  return (
    <Suspense>
      <PointsPage />
    </Suspense>
  );
}
