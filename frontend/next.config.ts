import type { NextConfig } from "next";

// 브라우저는 같은 출처의 /api/*를 부르고, Next.js가 Spring 서버로 넘긴다 (K2, API 설계 1-1).
// 세션 쿠키 · CSRF 쿠키가 같은 출처로 오가게 하기 위해서다.
const apiBaseUrl = process.env.API_BASE_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  // 보안 헤더 (#694 류다연 결정: 안 A만, CSP · next 업그레이드는 하지 않음). 값은 웹 일반 권장값이고 정책 값이 아니다.
  // 화면을 iframe으로 넣는 곳이 없어 프레임은 모두 막는다 (리포트는 새 탭으로 연다).
  poweredByHeader: false,
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
          { key: "X-Frame-Options", value: "DENY" },
        ],
      },
    ];
  },
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${apiBaseUrl}/api/:path*` }];
  },
};

export default nextConfig;
