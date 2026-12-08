import Link from "next/link";
import { buttonClassName } from "@/components/ui/Button";

// 없는 주소 화면 (#693). 정책 4장에 없는 주소 문구가 없어 문구는 임시이고, 정책 담당이 정해야 한다.
export default function NotFound() {
  return (
    <div style={{ maxWidth: 480, margin: "80px auto", display: "grid", gap: 16, justifyItems: "start" }}>
      <h1>페이지를 찾을 수 없습니다.</h1>
      <Link href="/" className={buttonClassName("primary")}>
        처음으로 가기
      </Link>
    </div>
  );
}
