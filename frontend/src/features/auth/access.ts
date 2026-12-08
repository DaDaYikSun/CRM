import {
  CalendarDays,
  ChartColumn,
  Clock9,
  Dog,
  FileText,
  MessageCircleMore,
  Phone,
  Scissors,
  Settings,
  Syringe,
  Users,
  type LucideIcon,
} from "lucide-react";
import { createElement } from "react";
// 역할별 화면 접근 · 첫 화면 · 메뉴 (화면 설계 7장 · SCR-COM-02, POL-ACC-007 · 011, T2).
// 화면에서 막는 것은 안내용이다. 서버가 API를 따로 막는다 (NFR-SEC-002, backend RoleAccessRules).
import type { SidebarItem } from "@/components/layout/Sidebar";
import type { Role } from "@/types/common";

/** middleware.ts가 로그인한 직원을 서버 컴포넌트에 넘기는 요청 헤더 (staff.ts) */
export const STAFF_ROLE_HEADER = "x-crm-staff-role";
export const STAFF_NAME_HEADER = "x-crm-staff-name";

/** 정책 4-2 '권한 없음 (모든 역할 공통)' */
export const FORBIDDEN_MESSAGE = "이 작업을 할 권한이 없습니다. 필요하면 관리자에게 문의해 주세요.";

/** 없는 주소 (#693). 정책 4장에 아직 없는 문구라 정책 담당(이종민)이 정할 때까지 제안 문구다 (#706) */
export const NOT_FOUND_MESSAGE = "없는 화면입니다. 주소를 확인해 주세요.";

export const ROLE_LABEL: Record<Role, string> = { ADMIN: "관리자", DESK: "데스크", GROOMER: "미용사" };

/** 로그인 뒤 첫 화면: 관리자 · 데스크 S-02 대시보드, 미용사 S-11 미용 (FR-AUTH-001, POL-ACC-007, T2) */
export const HOME_PATH: Record<Role, string> = { ADMIN: "/dashboard", DESK: "/dashboard", GROOMER: "/grooming" };

const ALL: Role[] = ["ADMIN", "DESK", "GROOMER"];
const STAFF_ONLY: Role[] = ["ADMIN", "DESK"];

/** 주소 앞부분 → 열 수 있는 역할. 표에 없는 주소는 관리자 · 데스크만 (서버 기본과 같음) */
const ROUTES: [prefix: string, roles: Role[]][] = [
  ["/forbidden", ALL],
  ["/pets", ALL],
  ["/grooming", ALL],
  ["/reservations", ALL], // 예약관리: 미용사도 보기 (POL-RSV-003, #433)
  ["/admin", ["ADMIN"]],
  ["/dashboard", STAFF_ONLY],
  ["/targets", STAFF_ONLY],
  ["/register", STAFF_ONLY],
  ["/guardians", STAFF_ONLY],
  ["/report", STAFF_ONLY],
];

export function canOpen(role: Role, pathname: string): boolean {
  const found = ROUTES.find(([prefix]) => pathname === prefix || pathname.startsWith(`${prefix}/`));
  return (found ? found[1] : STAFF_ONLY).includes(role);
}

// 메뉴 아이콘 (#543): Lucide 아이콘, PR #555 이종민 리뷰. 꾸밈이라 화면 읽기는 이름만 읽는다
const MENU: (Omit<SidebarItem, "icon"> & { icon: LucideIcon; roles: Role[] })[] = [
  { href: "/dashboard", label: "대시보드", icon: ChartColumn, roles: STAFF_ONLY },
  { href: "/targets", label: "고객관리", icon: Phone, roles: STAFF_ONLY }, // 예전 '연락 대상' (#463)
  { href: "/reservations", label: "예약관리", icon: CalendarDays, roles: ALL }, // 검색 자리 (#464)
  { href: "/register", label: "새로 등록", icon: Dog, roles: STAFF_ONLY },
  { href: "/grooming", label: "미용", icon: Scissors, roles: ALL },
  // 관리자 구역 B-01~B-06 (팀 결정 T8)
  { href: "/admin/staff", label: "직원 관리", icon: Users, roles: ["ADMIN"], section: "관리자" },
  { href: "/admin/rules", label: "주기 규칙", icon: Syringe, roles: ["ADMIN"], section: "관리자" },
  { href: "/admin/settings", label: "기준값 · 선택지", icon: Settings, roles: ["ADMIN"], section: "관리자" },
  { href: "/admin/message-templates", label: "문자 문구", icon: MessageCircleMore, roles: ["ADMIN"], section: "관리자" },
  { href: "/admin/report-template", label: "리포트 양식", icon: FileText, roles: ["ADMIN"], section: "관리자" },
  { href: "/admin/history", label: "변경 이력", icon: Clock9, roles: ["ADMIN"], section: "관리자" },
];

export function menuFor(role: Role): SidebarItem[] {
  return MENU.filter((item) => item.roles.includes(role)).map(({ href, label, icon, section }) => ({
    href,
    label,
    // 서버 레이아웃 → 클라이언트 Sidebar로 넘기므로 컴포넌트(함수)가 아니라 그린 SVG를 넘긴다 (PR #555 리뷰)
    icon: createElement(icon, { size: 18 }),
    section,
  }));
}
