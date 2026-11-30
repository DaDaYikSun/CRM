import { ReportView } from "@/features/report/ReportView";

// S-10 아이 일정 요약 리포트 (#177). 메인 레이아웃 밖이라 사이드바 · 상단 바 없이 연다 (SCR-COM-01).
// 관리자 · 데스크만 (POL-ACC-011): 미들웨어(canOpen '/report')와 서버(RoleAccessRules 기본 규칙)가 막는다.
export default async function ReportPage({ params }: { params: Promise<{ petId: string }> }) {
  const { petId } = await params;
  return <ReportView petId={Number(petId)} />;
}
