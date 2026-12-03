import { getStaff } from "@/features/auth/staff";
import { ReservationScreen } from "@/features/reservation/ReservationScreen";

// 예약관리 (#433, FR-RSV-001 · 002). 관리자 · 데스크 · 미용사 모두 열고, 미용사는 보기만 한다 (POL-RSV-002 · 003, 서버도 역할을 본다).
export default async function ReservationsPage() {
  const staff = await getStaff();
  return <ReservationScreen role={staff?.role ?? "GROOMER"} />;
}
