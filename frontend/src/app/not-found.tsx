import { NotFoundNotice } from "@/features/auth/ForbiddenNotice";

// 없는 주소 (#693): Next 기본 영어 화면 대신 권한 없음과 같은 카드로 안내하고 역할의 첫 화면으로 보낸다
export default function NotFound() {
  return <NotFoundNotice />;
}
