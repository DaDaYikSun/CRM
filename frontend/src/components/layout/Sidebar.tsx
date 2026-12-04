"use client";

import Image from "next/image";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Fragment, type ReactNode } from "react";
import styles from "./Sidebar.module.css";

// CMP-L01 Sidebar (컴포넌트 설계 3-1). 왼쪽 주 메뉴.
// #142는 틀과 '메뉴 자리'만 둔다. 역할별 메뉴 목록은 #143(로그인 · 역할), 미용사 메뉴는 #155가 items로 채운다.
// 메뉴를 숨겨도 서버는 따로 막는다 (NFR-SEC-002).
export interface SidebarItem {
  href: string;
  label: string;
  /** 메뉴 이름 앞 아이콘 (#543). 서버 레이아웃에서 넘어오므로 컴포넌트가 아니라 그린 결과를 받는다. 꾸밈이라 화면 읽기에서는 뺀다 */
  icon?: ReactNode;
  /** 연락 대상 수처럼 메뉴 옆에 붙는 숫자 */
  count?: number;
  /** 메뉴 묶음 제목 ('관리자' 구역, SCR-COM-02). 앞 메뉴와 다르면 이 메뉴 위에 제목을 그린다 */
  section?: string;
}

export interface SidebarProps {
  items?: SidebarItem[];
  /** 로고를 누르면 갈 그 역할의 첫 화면 (#416). 없으면 로고는 링크가 아니다 */
  homeHref?: string;
}

export function Sidebar({ items = [], homeHref }: SidebarProps) {
  const pathname = usePathname();
  const brand = (
    <>
      {/* 마크가 흰 선이라 흰 사이드바에서 보이도록 로그인처럼 파란 원 안에 둔다 (#381) */}
      <span className={styles.mark}>
        <Image src="/brand/dolaolgae-mark.png" alt="" width={28} height={28} priority />
      </span>
      돌아올개 CRM
    </>
  );
  return (
    <aside className={styles.sidebar}>
      {homeHref ? (
        <Link href={homeHref} className={styles.brand}>{brand}</Link>
      ) : (
        <div className={styles.brand}>{brand}</div>
      )}
      <nav aria-label="주 메뉴">
        <ul className={styles.menu}>
          {items.map((item, i) => {
            const current = pathname === item.href || pathname.startsWith(`${item.href}/`);
            return (
              <Fragment key={item.href}>
                {item.section && item.section !== items[i - 1]?.section && (
                  <li role="presentation" className={styles.section}>
                    {item.section}
                  </li>
                )}
                <li>
                  <Link href={item.href} className={styles.link} aria-current={current ? "page" : undefined}>
                    <span>
                      {item.icon && (
                        <span className={styles.icon} aria-hidden="true">
                          {item.icon}
                        </span>
                      )}
                      {item.label}
                    </span>
                    {item.count !== undefined && <span className={styles.count}>{item.count}</span>}
                  </Link>
                </li>
              </Fragment>
            );
          })}
        </ul>
      </nav>
    </aside>
  );
}
