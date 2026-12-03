import type { Metadata } from "next";
import type { ReactNode } from "react";
// 글꼴 Noto Sans KR (컴포넌트 설계 TKN-P02). npm 패키지(@fontsource)에 든 파일을 함께 내보낸다: 빌드 때 Google에서 받지 않아
// 네트워크가 끊겨도 빌드가 깨지지 않고, 화면에서도 Google에 따로 요청하지 않는다 (#486)
import "@fontsource/noto-sans-kr/400.css";
import "@fontsource/noto-sans-kr/500.css";
import "@fontsource/noto-sans-kr/600.css";
import "@fontsource/noto-sans-kr/700.css";
import "@/styles/globals.css";

export const metadata: Metadata = {
  title: "돌아올개",
  description: "동물병원 재방문 관리 CRM",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="ko">
      <body>{children}</body>
    </html>
  );
}
