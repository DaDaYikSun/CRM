import { defineConfig } from "vitest/config";
import path from "node:path";

export default defineConfig({
  resolve: { alias: { "@": path.resolve(__dirname, "src") } },
  // tsconfig는 jsx: "preserve"(Next.js가 변환)라 테스트에서는 esbuild가 React 17+ 방식으로 JSX를 바꾸게 한다 (#368)
  esbuild: { jsx: "automatic" },
  // 렌더 테스트(*.test.tsx)는 파일 머리 `// @vitest-environment jsdom`으로 jsdom을 쓴다. 나머지는 node (#368, frontend/README.md)
  test: { include: ["src/**/*.test.{ts,tsx}"] },
});
