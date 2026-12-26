/** 배송 추적과 택배 회수의 스위치. 빌드할 때 NEXT_PUBLIC_TRACKING=on일 때만 보임 */
export const TRACKING_ENABLED = process.env.NEXT_PUBLIC_TRACKING === "on";
