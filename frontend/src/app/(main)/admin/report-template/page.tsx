import { ReportTemplateSettings } from "@/features/admin/report-template/ReportTemplateSettings";

// B-05 리포트 양식 (FR-ADM-009, #181). 관리자만: admin/layout.tsx와 middleware.ts가 막고, 서버도 막는다 (NFR-SEC-002).
export default function ReportTemplatePage() {
  return <ReportTemplateSettings />;
}
