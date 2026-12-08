# CRM

동물병원 재방문 관리 CRM 프로젝트 저장소입니다. (팀 다다익선 · 프로젝트 돌아올개)

- 기술: 프론트엔드 TypeScript + Next.js, 백엔드 Spring + MySQL 8.0
- 일정: 스프린트 1 마감 11/27 · 시연 12/10 (배포하지 않고 로컬 시연, K28)
- 작업 규칙: [CONTRIBUTING.md](CONTRIBUTING.md) (이슈 · 브랜치 · 커밋 · PR)
- Claude Code 규칙: [CLAUDE.md](CLAUDE.md), [.claude/skills/](.claude/skills/)
- CI: [![CI](https://github.com/DaDaYikSun/CRM/actions/workflows/ci.yml/badge.svg)](https://github.com/DaDaYikSun/CRM/actions/workflows/ci.yml) PR · main push마다 [.github/workflows/ci.yml](.github/workflows/ci.yml)이 프론트(lint · 타입 검사 · 테스트 · 빌드)와 백엔드(`./gradlew test`, 실제 MySQL DB 테스트 포함)를 돌린다. main은 `frontend` · `backend` 체크가 통과해야 머지된다

## 폴더 구조

```
CRM/
├─ README.md               이 파일 (폴더 지도)
├─ CONTRIBUTING.md         깃 관리 규칙
├─ CLAUDE.md               Claude Code가 읽는 프로젝트 규칙
├─ .coderabbit.yaml        CodeRabbit(AI 리뷰) 설정
├─ .github/
│  ├─ ISSUE_TEMPLATE/      이슈 템플릿 (기능 · 버그 · 문서·설정)
│  ├─ workflows/ci.yml     CI (빌드 · 테스트)
│  ├─ CODEOWNERS           문서 담당자 (리뷰 요청 자동 지정)
│  ├─ dependabot.yml       의존성 알림 (시연 뒤까지 꺼 둠)
│  └─ pull_request_template.md
├─ .claude/skills/         팀 공용 Claude 스킬 (이슈 쪼개기, 이슈 구현)
├─ docs/
│  ├─ planning/            기획 문서: 무엇을, 왜, 어떤 규칙으로
│  │  └─ images/
│  ├─ design/              설계 문서: 어떻게 (DB · DDL · API · 화면)
│  ├─ issues/              이슈 초안 md와 작업분배표
│  ├─ test/                테스트 기록 (사용성 테스트 · 시연 대본)
│  └─ study/               스터디 정리 (측정 결과 · 제안)
├─ frontend/               Next.js 앱 (구조는 frontend/README.md)
└─ backend/                Spring 앱 (구조는 backend/README.md)
```

## 문서 위치

| 폴더 | 넣는 문서 | 지금 있는 문서 |
| --- | --- | --- |
| [docs/planning/](docs/planning/) | 기획 문서: 무엇을, 왜, 어떤 규칙으로 만드는지 | 프로젝트 소개, 시장 조사, 유사 프로그램 분석, 브레인스토밍, 이벤트 스토밍, 업무 분석, 요구사항 명세서, 정책 정의서, 팀 결정 기록, 접종 규칙 표, 더미 데이터 작성 매뉴얼, 기획안 |
| [docs/design/](docs/design/) | 설계 문서: 어떻게 만드는지 | 시스템 설계, DB 설계, DDL, API 설계, 화면 설계, 컴포넌트 설계 |
| [docs/issues/](docs/issues/) | 이슈로 올리기 전 초안, 작업분배표 | 업무별 이슈 초안 38개(01~38)와 작업분배표 |
| [docs/test/](docs/test/) | 테스트 기록: 사용성 테스트, 시연 대본 | 사용성 테스트, 시연 대본 |
| [docs/study/](docs/study/) | 스터디 정리: 팀 스터디 가이드 영역별 측정 결과와 거기서 나온 제안 | 프론트엔드 개선 스터디 정리, 백엔드 · 데이터베이스 개선 스터디 정리 |

## 문서 위치 규칙

1. **기획 문서는 `docs/planning/`에 넣는다.** 요구사항·정책·업무 분석처럼 "무엇을 만들지"를 정하는 문서다.
2. **설계 문서는 `docs/design/`에 넣는다.** DB 설계, DDL, API 설계, 화면 설계처럼 "어떻게 만들지"를 정하는 문서다.
3. **테스트 기록(사용성 테스트 · 시연 대본)은 `docs/test/`에 넣는다.**
4. **문서에 딸린 그림은 그 문서가 있는 폴더의 `images/`에 넣는다.** 예: 기획 문서 그림은 `docs/planning/images/`.
5. **파일 이름은 `문서 이름(YYYY-MM-DD).확장자`로 쓴다.** 예: `DB 설계(2026-11-23).md`. 폴더 안내용 `README.md`는 예외로 날짜 없이 쓴다 (`docs/issues/README.md`, `docs/study/README.md`).
6. **어느 쪽인지 애매하면** PR 본문에 적고 리뷰에서 정한다. 새 종류의 폴더가 필요하면 이 표와 규칙을 같은 PR에서 고친다.

## ID 체계 (문서 · 이슈 · 코드가 같이 쓰는 이름)

| ID | 뜻 | 정의된 곳 |
| --- | --- | --- |
| `FR-업무-번호` | 기능 요구사항 (예: `FR-CNT-001`) | 요구사항 명세서 2장 |
| `NFR-종류-번호` | 비기능 요구사항 (예: `NFR-PERF-001`) | 요구사항 명세서 3장 |
| `POL-영역-번호` | 정책 (예: `POL-TGT-006`) | 정책 정의서 |
| `S-01`~`S-13` | 직원 화면 (S-12 예약관리 · S-13 예약 모달, K26) | 업무 분석 - 사용자, 피그마 |
| `B-01`~`B-06` | 백오피스 화면 | 업무 분석 - 백오피스 (팀 결정 T8) |

업무 코드: `AUTH` 로그인·권한 · `CUS` 보호자·반려동물 · `SRCH` 검색 · `VIS` 방문 기록 · `CYC` 주기 계산 · `TGT` 연락 대상 · `CNT` 연락 기록 · `DASH` 대시보드 · `RPT` 리포트 · `ADM` 백오피스 · `COM` 공통 화면 · `DATA` 시연·기본 데이터
