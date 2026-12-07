import { GuardianDetail } from "@/features/customer/guardian/GuardianDetail";
import { ResavedNotice } from "@/features/customer/register/ResavedNotice";

// S-06 보호자 상세 (#151). 관리자 · 데스크만 (POL-ACC-011). 미용사 403은 서버가 막는다 (#143 역할 검사).
// ?resaved=1: S-08 등록이 이미 끝난 뒤 고쳐 다시 저장해 온 경우 안내를 띄운다 (#635)
export default async function GuardianPage({
  params,
  searchParams,
}: {
  params: Promise<{ id: string }>;
  searchParams: Promise<{ resaved?: string }>;
}) {
  const { id } = await params;
  const { resaved } = await searchParams;
  return (
    <>
      {resaved === "1" && <ResavedNotice />}
      <GuardianDetail guardianId={Number(id)} />
    </>
  );
}
