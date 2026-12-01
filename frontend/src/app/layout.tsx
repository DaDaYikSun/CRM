import type { Metadata } from "next";
import type { ReactNode } from "react";
import { Noto_Sans_KR } from "next/font/google";
import "@/styles/globals.css";

// 글꼴 Noto Sans KR (컴포넌트 설계 TKN-P02). 빌드 때 받아 함께 내보내 화면에서 Google에 따로 요청하지 않는다
const notoSansKr = Noto_Sans_KR({ subsets: ["latin"], weight: ["400", "500", "600", "700"], display: "swap", variable: "--font-noto-sans-kr" });

export const metadata: Metadata = {
  title: "돌아올개",
  description: "동물병원 재방문 관리 CRM",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="ko" className={notoSansKr.variable}>
      <body>{children}</body>
    </html>
  );
}
