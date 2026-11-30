import { MessageTemplateSettings } from "@/features/admin/message-templates/MessageTemplateSettings";

// B-04 문자 문구 · 병원 정보 (FR-ADM-008, #180). 관리자만: admin/layout.tsx와 middleware.ts가 막고, 서버도 막는다 (NFR-SEC-002).
export default function MessageTemplatesPage() {
  return <MessageTemplateSettings />;
}
