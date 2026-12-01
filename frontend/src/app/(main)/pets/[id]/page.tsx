import { PetDetail } from "@/features/pet/PetDetail";
import { getStaff } from "@/features/auth/staff";
import { RegisteredNotice } from "@/features/customer/register/RegisteredNotice";

// S-07 아이 상세 (#149). 모든 역할이 읽는다. 미용사는 화면이 줄어든다 (POL-ACC-011, 서버도 막는다).
// ?registered=1: S-08 저장 뒤 온 경우 등록 안내를 띄운다 (SCR-S08-07, #318)
export default async function PetPage({
  params,
  searchParams,
}: {
  params: Promise<{ id: string }>;
  searchParams: Promise<{ registered?: string }>;
}) {
  const { id } = await params;
  const { registered } = await searchParams;
  const staff = await getStaff();
  return (
    <>
      {registered === "1" && <RegisteredNotice />}
      <PetDetail petId={Number(id)} role={staff?.role ?? "GROOMER"} />
    </>
  );
}
