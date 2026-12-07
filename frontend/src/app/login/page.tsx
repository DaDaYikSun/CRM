import Image from "next/image";
import { LoginScreen } from "@/features/auth/LoginScreen";
import { EXPIRED_PARAM, NEXT_PARAM } from "@/features/auth/returnTo";
import styles from "@/features/auth/LoginForm.module.css";

// S-01 로그인 · 새 비밀번호. 사이드바 · 상단 바 없는 페이지 (SCR-COM-01, SCR-S01-02).
// /login?expired=1&next=… : 로그인 만료 안내와 다시 로그인한 뒤 돌아갈 주소 (#167)
type SearchParams = Promise<Record<string, string | string[] | undefined>>;

function first(value: string | string[] | undefined): string | null {
  return (Array.isArray(value) ? value[0] : value) ?? null;
}

export default async function LoginPage({ searchParams }: { searchParams: SearchParams }) {
  const params = await searchParams;
  return (
    <div className={styles.page}>
      <div className={styles.column}>
        {/* 디자인 캔버스 로그인: 파란 원 안 마크 + 서비스 이름 (#381). '직원 전용' 문구는 정책 4장에 없어 넣지 않는다 */}
        <div className={styles.brand}>
          <span className={styles.mark}>
            {/* #670: 흰 원 선(ring)만 돌리려고 마크를 선 / 얼굴 두 장으로 나눠 겹친다 */}
            <span className={styles.markStack}>
              <Image className={styles.markRing} src="/brand/dolaolgae-mark-ring.png" alt="" width={72} height={72} priority />
              <Image className={styles.markFace} src="/brand/dolaolgae-mark-face.png" alt="" width={72} height={72} priority />
            </span>
          </span>
          <span className={styles.brandName}>돌아올개</span>
        </div>
        <LoginScreen next={first(params[NEXT_PARAM])} expired={first(params[EXPIRED_PARAM]) === "1"} />
      </div>
    </div>
  );
}
