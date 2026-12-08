# backend

Spring Boot 3.4 (Java 21) + MySQL 8.0. 패키지는 요구사항 명세서의 업무 코드와 1:1로 맞춘다. 구조를 바꾸려면 이 파일을 같은 PR에서 고친다.

```
backend/
├─ src/main/java/com/dadayiksun/crm/
│  ├─ auth/          AUTH 로그인 · 역할 · 권한 검사
│  ├─ customer/      CUS  보호자 · 반려동물 · 주의 태그 · 무지개다리
│  ├─ search/        SRCH 통합 검색
│  ├─ visit/         VIS  방문 기록 (접종 · 미용)
│  ├─ cycle/         CYC  예정일 계산 (접종 규칙 · 미용 개인 주기)
│  ├─ target/        TGT  연락 대상 목록 (오늘 · 이번 주 · 누락)
│  ├─ contact/       CNT  연락 기록 · 모의 문자
│  ├─ reservation/   RSV  예약 · 노쇼 (K26)
│  ├─ dashboard/     DASH 지표 · 기간 계산
│  ├─ report/        RPT  일정 요약 리포트
│  ├─ admin/         ADM  백오피스 화면 · Controller (저장 규칙은 값의 주인 서비스, API 설계 4-2)
│  ├─ data/          DATA 시연용 더미 데이터 적재 (local · demo 프로필만, #147). 여러 도메인 테이블에 바로 쓰는 K17 예외
│  ├─ view/          조립 자리 [제안, #142]: 여러 도메인을 합치는 화면 응답 (아래 '조립 자리')
│  └─ common/        COM  공통 응답 · 예외 · 시간(Asia/Seoul) · 감사 컬럼 (아래 'common에 두는 것')
│     (업무 패키지 안은 controller / service / repository / domain / dto)
├─ src/main/resources/
│  ├─ application.yml              공통 설정 (비밀값 없음)
│  ├─ application-prod.yml         배포(Railway) 프로필: PHOTO_DIR 필수 (#316, 아래 '배포 체크리스트')
│  ├─ application-local.yml        각자 PC용, 커밋 금지 (.gitignore)
│  ├─ db/migration/                V1__init.sql(= docs/design/DDL), V2__seed_base.sql(기본 데이터), 그 뒤는 번호를 올린 새 파일 (머지된 파일은 고치지 않음)
│  └─ db/dummy/                    시연 더미 CSV (README에 만들기 · 다시 넣기 순서)
├─ scripts/dummy/                  더미 생성기 · 점검기 · 초기화 SQL (node)
├─ src/test/java/...               업무 패키지와 같은 구조
└─ .env.example
```

## 실행

```bash
cp .env.example .env          # DB 접속 · 시드 계정 비밀번호를 채운다 (커밋 금지)
./gradlew bootRun             # 빈 DB면 Flyway가 V1부터 마지막 번호까지 넣고, 시드 계정을 만든다
./gradlew test
```

- MySQL 8.0, 스키마 `vet_crm`을 utf8mb4 / utf8mb4_0900_ai_ci로 먼저 만든다. 테이블은 Flyway가 만든다.
- 시드 계정: `admin`(관리자) · `desk`(데스크) · `groomer`(미용사). 비밀번호는 `SEED_*_PASSWORD` 환경 변수에서 읽어 BCrypt로 저장한다. 비우면 그 계정은 만들지 않는다.

### 실제 DB 통합 테스트 (#234)

다른 테스트는 메모리 Fake라 SQL · 트랜잭션 경계를 보지 못한다. `@Tag("db")` 테스트(`ContactTransactionDbTest`)는 실제 MySQL 8.0에 Flyway V1부터 마지막 파일까지 넣고 연락 저장 · 모의 발송 · 방문 전환의 되돌림을 확인한다 (K13 · K21). DB는 둘 중 하나다 (`src/test/.../support/TestDatabase`).

```bash
# 1) 도커가 있으면: Testcontainers가 mysql:8.0 컨테이너를 띄우고 끝나면 지운다
./gradlew test --tests "*DbTest" --rerun

# 2) 도커가 없으면: 로컬 MySQL에 테스트 전용 스키마를 먼저 만든다 (이름은 _test로 끝나야 한다. vet_crm은 거부)
#    CREATE DATABASE vet_crm_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
TEST_DB_URL="jdbc:mysql://localhost:3306/vet_crm_test" TEST_DB_USERNAME=crm TEST_DB_PASSWORD=비밀번호 \
  ./gradlew test --tests "*DbTest" --rerun
```

- **도커 없는 PC의 `./gradlew test` 통과는 SQL 검증이 아니다 (#700).** 조회 SQL 조건을 틀리게 바꿔도 `BUILD SUCCESSFUL`이 나올 수 있다(연락 대상 쿼리의 `status='OPEN'`을 바꿔 본 실험). SQL · DB를 건드린 변경은 위 1) 또는 2)로 `*DbTest`를 직접 돌린 뒤 PR을 올린다. CI는 도커가 있어 `*DbTest`를 돌리지만, 그때서야 알면 늦다.
- 둘 다 없으면 이 테스트는 건너뛴다(skipped). 그래서 `./gradlew test`는 도커 없는 PC에서도 통과한다. 결과에 skipped로 보이면 실제로 돈 것이 아니다. 도커가 켜져 있는데도 `*DbTest`가 skipped면 Docker Desktop이 켜졌는지 · `TEST_DB_URL`이 맞는지 본다 (Testcontainers는 1.21.4로 고정, 새 도커 29 이상에서도 붙는다, #376).
- 잠금 순서 테스트(`ContactTransactionDbTest`)는 `information_schema.processlist`로 다른 트랜잭션의 대기를 본다. 대기하는 연결과 보는 연결이 같은 계정이라 `PROCESS` 권한 없이 보인다 (MySQL은 권한이 없으면 자기 계정의 스레드만 보여 준다). 전역 권한(`GRANT PROCESS ON *.*`)은 주지 않는다 (#326).
- 테스트는 행을 지우지 않고, 테스트마다 새 보호자 · 아이 · 주기를 만들어 그 ID로만 확인한다. 로컬 스키마에는 테스트 행이 쌓이니 가끔 지우고 다시 만든다.
- `--rerun`: 환경 변수만 바꾸면 Gradle이 지난 결과를 다시 쓰므로 붙인다.
- `*DbTest` 조회 테스트(#325)는 `support/RealDbTest`를 상속해 같은 앱 설정 · 행 만들기 도움 함수를 쓴다: 번호 오류 모음(`WrongNumberQueryDbTest`), 대상 후보의 오늘 처리(`TargetCandidateQueryDbTest`), 전환 지우기 · 같은 집 주기 · 연락 수정 잠금(`ContactRepositoryDbTest`), 문자 문구 잠금 읽기(`MessageTemplateServiceDbTest`). 잠금은 다른 연결에서 `FOR UPDATE NOWAIT`로 잠가 보아 확인한다.

## 배포 체크리스트 (Railway, #316 · K1 · K11)

> **K28 (2026-12-03): 배포하지 않고 로컬에서 시연한다.** 아래 배포 체크리스트와 배포 순서는 쓰지 않지만, 나중을 위해 지우지 않고 둔다. 시연 노트북은 위 '실행' 순서를 따르되 local 프로필을 켠다 (`SPRING_PROFILES_ACTIVE=local ./gradlew bootRun`, 위 명령만으로는 프로필이 켜지지 않는다). 시연 더미 데이터는 local · demo 프로필에서만 들어간다 (#147).

배포는 `prod` 프로필로 켠다. 시연이면 `prod,demo`다 (더미 적재, #147). Railway 서비스를 만드는 순서는 아래 '배포 순서'다.
**비밀값은 Railway 변수에만 넣는다.** 이 파일 · 이슈 · PR에 값을 적지 않는다 (CLAUDE.md 8번).

1. **사진 볼륨 (K11).** Spring 서비스에 Railway 볼륨을 붙이고, 마운트 경로(예: `/data/photos`)를 그대로 `PHOTO_DIR`에 넣는다.
   - `prod`에서는 기본 폴더(`./data/photos`)를 쓰지 않는다 (`application-prod.yml`). 아래면 `PhotoDirGuard`가 이유를 적은 오류로 시작을 막는다: `PHOTO_DIR` 없음 · 빈 값, 절대 경로가 아님, 폴더가 없음(볼륨이 안 붙음), 쓸 수 없음.
   - 볼륨 없이 컨테이너 안에 저장하면 다시 배포할 때 사진 파일이 사라지고, DB `pet.photo_url`에는 이름만 남아 사진이 404가 된다.
2. **Spring 서비스 환경 변수**

   | 변수 | 값 | 근거 |
   | --- | --- | --- |
   | `SPRING_PROFILES_ACTIVE` | `prod` (시연이면 `prod,demo`) | #316, #147 |
   | `DB_URL` | Railway MySQL 주소 (`jdbc:mysql://…/vet_crm?characterEncoding=UTF-8&serverTimezone=Asia/Seoul`) | K1 |
   | `DB_USERNAME` · `DB_PASSWORD` | Railway MySQL 계정 (비밀값) | K1 |
   | `SEED_ADMIN_PASSWORD` · `SEED_DESK_PASSWORD` · `SEED_GROOMER_PASSWORD` | 시드 계정 비밀번호 (비밀값). 비우면 그 계정은 만들지 않는다 | POL-ACC-009 |
   | `COOKIE_SECURE` | `true` | K2 · K19 |
   | `PHOTO_DIR` | 볼륨 마운트 절대 경로 | K11, #316 |
   | `DUMMY_STAFF_PASSWORD` | 시연(`demo`)일 때만. 더미 직원 비밀번호 (비밀값) | #147 |

3. **Next.js 서비스 환경 변수:** `API_BASE_URL` = Spring 서비스 내부 주소 (rewrites로 같은 출처, K2).
4. **MySQL:** 스키마 `vet_crm`을 utf8mb4 / utf8mb4_0900_ai_ci로 만든다. 테이블은 Flyway가 만든다.
5. **배포 뒤 확인:** 로그에 `사진 폴더 확인 완료`가 찍힌다. 사진을 한 장 올리고 다시 배포한 뒤에도 그 사진이 보인다.

### 배포 순서 (Railway, #334)

Railway 프로젝트 하나에 서비스 3개를 둔다 (K1). 아래 순서대로 만든다. [확인]은 Railway에서 처음 해 보며 확인할 곳이다.

1. **MySQL 서비스.** Railway MySQL(8.0)을 더한다. 접속 정보(호스트 · 포트 · 계정)는 Railway 변수로만 본다. 스키마 `vet_crm`을 utf8mb4 / utf8mb4_0900_ai_ci로 만든다 (위 4번).
2. **Spring 서비스.** GitHub 저장소를 연결하고 Root Directory를 `backend`로 둔다.
   - 빌드: `./gradlew bootJar` (테스트는 CI #335가 돌린다). 시작: `java -jar build/libs/crm-0.0.1-SNAPSHOT.jar`. `build/libs/`에는 `-plain.jar`도 생기니 이름을 정확히 적는다.
   - 볼륨을 붙이고 위 1 · 2번 변수를 넣는다. 포트는 Spring 기본 8080이다 [확인: Railway가 8080을 찾는지, 아니면 서비스 설정에서 포트를 지정].
   - 첫 배포 때 Flyway가 V1부터 마지막 파일까지 넣는다. 로그에 `사진 폴더 확인 완료`가 찍혀야 한다.
3. **Next.js 서비스.** 같은 저장소, Root Directory `frontend`. 빌드 `npm ci && npm run build`, 시작 `npm run start` (`next start`는 Railway가 주는 `PORT`로 뜬다).
   - `API_BASE_URL` = Spring 서비스 **내부 주소** (예: `http://<spring 서비스 이름>.railway.internal:8080`). `next.config.ts`의 rewrites가 빌드 때 이 값을 읽으므로 **빌드 전에** 넣는다. 바꾸면 다시 빌드한다.
   - 공개 도메인은 Next.js 서비스에만 준다. 브라우저는 Next.js 주소 하나만 보고 `/api/*`는 rewrites로 Spring에 간다 (같은 출처, K2 · K10). Spring에는 공개 도메인을 주지 않는다 [확인: 내부 주소가 IPv6여도 Spring이 받는지].
4. **시연 데이터.** 시연이면 Spring을 `prod,demo`로 켜고 `DUMMY_STAFF_PASSWORD`를 넣는다. 적재기는 보호자가 한 명도 없을 때만 넣고, CSV는 jar 안(`classpath:db/dummy/`)에서 읽는다. 시연 전에 Railway DB를 다시 넣을 때는 [더미 README](src/main/resources/db/dummy/README.md) '시연 전 다시 넣기'를 아래처럼 바꿔 한다 (#359, V7 포함). 접속 값은 문서에 적지 않고 Railway 변수 이름만 쓴다 (CLAUDE.md 8번).
   - **CSV 다시 만들기는 로컬에서.** 생성 · 점검 스크립트를 돌린 뒤 바뀐 CSV를 PR로 main에 머지해야 Railway가 그 CSV로 빌드한다. 다시 넣는 날보다 앞서 머지해 둔다.
   - **Railway DB 접속: Railway CLI로 한다 (정함, #334).** MySQL 서비스는 내부 주소(`*.railway.internal`)라 로컬에서 바로 붙지 않는다. Railway CLI로 로그인(`railway login`)하고 프로젝트를 고른 뒤(`railway link`) `railway connect <MySQL 서비스 이름>`으로 로컬 `mysql` 클라이언트를 붙인다. 로컬에 `mysql` 클라이언트가 있어야 한다. MySQL 공개 TCP 주소(`MYSQL_PUBLIC_URL`)는 열지 않는다: DB를 인터넷에 내놓지 않으려고. 공개 주소가 없으면 `railway connect`는 SSH 터널로 붙는다 (Railway 문서 `cli/connect`).
   - **백업 · 지우기에 쓸 터널.** `mysqldump`는 대화형 `mysql`이 아니라 터널로 붙는다 (Railway CLI 5.27 이상). 터미널 1에서 `railway connect <MySQL 서비스 이름> --tunnel-only`로 터널을 열어 둔다(Ctrl+C까지 유지). 터미널 2에서 출력된 로컬 호스트 · 포트 · 계정으로 `mysqldump -h 127.0.0.1 -P <출력된 포트> -u <출력된 계정> -p --single-transaction --no-tablespaces vet_crm > 백업.sql`. 스키마는 Spring `DB_URL`이 가리키는 `vet_crm`이다. Railway MySQL 템플릿의 기본 스키마 `railway`가 아니다 (K1, 위 4번). 출력된 비밀번호 · 접속 값은 문서 · 채팅에 붙여 넣지 않는다 (CLAUDE.md 8번).
   - **순서.** Spring 서비스를 멈춘다 → 위 터널로 백업 (저장소 밖, `Dump completed` 확인) → 같은 터널(또는 `railway connect`)로 `vet_crm`의 테이블을 모두 지운다 → Spring을 다시 켠다(새 CSV가 들어간 배포). 로그 '더미 데이터를 넣었습니다'에서 '열린 예정 없음' 0을 본다.
5. **배포 뒤 확인 (#334 완료 조건).**
   - 공개 주소에서 로그인 → 대시보드가 열린다. 새로 고쳐도 로그인이 유지된다 (서버 세션 8시간, K19).
   - 저장 한 번(예: 연락 결과)이 된다 (CSRF, K10).
   - 사진을 올리고 Spring을 다시 배포해도 사진이 보인다 (K11).
   - 미용사 계정으로 `/targets` · `/admin/staff`를 열면 권한 없음 문구가 뜬다 (POL-ACC-011).
   - 이어서 #369(브라우저 확인)과 [시연 대본](../docs/test/시연%20대본(2026-12-01).md) 리허설을 한다.

## 규칙

- 테이블 · 컬럼 이름은 [DB 설계](../docs/design/)의 이름을 그대로 쓴다.
- DB 변경은 `db/migration/`에 번호를 올린 새 파일로만 한다. 머지된 파일은 고치지 않는다.
- 권한 검사는 화면을 숨기는 것과 별개로 서버에서 한다 (NFR-SEC-002).
- 날짜 판단('오늘', '이번 주 월~일')은 `KstClock`으로 한다. DB `CURDATE()`는 쓰지 않는다 (DB 설계 1장).
- 정책 숫자(누락 14일, 보류 30일 등)는 코드에 박지 않고 `SettingService`로 읽는다.
- `common/`은 공용 패키지라 추가만 하고, 기존 코드를 바꾸려면 PR에 이유를 적는다.

## common에 두는 것 (#142, K16 ③ · K22)

도메인 규칙(누락 · 전환 · 대상 판단 등)은 넣지 않는다.

| 하위 패키지 | 내용 | 쓰는 법 |
| --- | --- | --- |
| `response` | 공통 응답 C1: `ApiResponse`(`{ data }`), `PageResponse`(`{ items, page, size, total }`), `ErrorResponse`(`{ error: { code, message, fields? } }`) | Controller는 `ApiResponse.of(...)`를 돌려준다 |
| `error` | `ErrorCode`(API 설계 1-5 코드 · 정책 4-2 문구), `ApiException`, `GlobalExceptionHandler`(오류 응답을 만드는 한 곳) | 업무 오류는 `throw new ApiException(ErrorCode.X)`. 필수 칸 검사는 `@NotBlank(message = "칸 이름")`처럼 칸 이름만 적으면 "{항목}을(를) 입력해 주세요."가 된다 |
| `web` | `PageQuery`(10개 고정 · page 규칙, K16 ⑥, NFR-PERF-002), `IdempotencyFilter`(저장 두 번 막기, K15), `RequestTraceFilter`(요청 추적 ID · 요청 한 줄 로그, #641) | 목록 Controller는 `page`를 `String`으로 받아 `PageQuery.parse(page)` |
| `time` | `KstClock`: `today()`, `now()`, `weekEnd()`(이번 주 일요일) | '오늘'은 이 값을 쿼리 `:today`로 넘긴다 |
| `audit` | `AuditEntity`(created_by · created_at · updated_by · updated_at 자동 채움), `SessionKeys.STAFF_ID` | Entity가 `AuditEntity`를 상속. #143 로그인이 세션에 `SessionKeys.STAFF_ID`를 넣으면 '기록한 직원'이 채워진다 |
| `setting` | `SettingService.getInt/getString`, `SettingKey` (계약 C2) | `settingService.getInt(SettingKey.MISS_THRESHOLD_DAYS)` |
| `security` | `SecurityConfig`(CSRF, `PasswordEncoder` = BCrypt), 보안 필터 오류도 C1 형식 | 로그인 · 역할 검사는 #143이 더한다 |
| `seed` | 시드 계정 넣기 (POL-ACC-009) | 환경 변수 `SEED_*_PASSWORD` |
| (초안 25) | `RuleChangeLogWriter` (K22) | 초안 25가 `common`에 더한다 |

## CSRF 주고받는 방법 (K10, API 설계 1-6)

1. 화면이 첫 저장 요청 전에 `GET /api/csrf`를 부른다. 응답과 함께 쿠키 `XSRF-TOKEN`이 내려간다 (쿠키가 없으면 어느 응답에든 같이 내려간다).
2. 저장 요청(`POST` · `PUT` · `PATCH` · `DELETE`)마다 쿠키 `XSRF-TOKEN` 값을 헤더 `X-XSRF-TOKEN`에 싣는다.
3. 로그인해도 토큰은 바뀌지 않는다 (직접 만든 로그인 `AuthController`라 Spring Security 로그인 처리를 거치지 않는다). 그래도 화면은 요청마다 쿠키를 새로 읽는다.
4. 토큰이 없거나 틀리면 `403 FORBIDDEN` (C1 형식).
5. 로그인 요청(`POST /api/auth/login`)도 같은 방법이다.

`frontend/src/lib/api/client.ts`가 1~3을 대신 한다. 화면 코드는 신경 쓰지 않아도 된다.

## 저장 두 번 막기 (K15, POL-ERR-002, API 설계 1-5)

- 화면은 **저장 폼 하나에 키 하나**를 만들어(`newIdempotencyKey()`, `frontend/src/lib/api/client.ts`) 헤더 `Idempotency-Key`에 싣고, 저장이 성공할 때까지 같은 키를 쓴다. 성공하면 다음 저장은 새 키다 (`frontend/README.md`). 키를 넘기지 않으면 `client.ts`가 요청마다 새 키를 만들어 다시 누름을 막지 못하니, 저장 폼은 꼭 키를 넘긴다. 버튼 잠금만으로 끝내지 않는다. 같은 키는 **같은 내용**으로 다시 보낼 때만 쓴다. 응답을 못 받은 뒤 내용을 고쳐 보내면 새 키를 만든다. 같은 키로 보내면 서버가 처음 응답을 돌려줘 고친 내용이 조용히 빠진다 (`VisitRecordModal` 방식).
- 서버(`IdempotencyFilter`)는 같은 세션 · 같은 메서드 · 주소 · 같은 키의 요청을 한 번만 처리하고, 두 번째 요청에는 처음 응답을 그대로 준다 (처음 요청이 처리 중이면 기다렸다가 같은 응답). 키는 10분 동안 기억한다.
- 오류 응답(4xx · 5xx)은 기억하지 않는다. 입력 오류(4xx)를 고쳐 같은 키로 다시 보내면 새로 처리하고, 서버 오류(5xx) 뒤에는 다시 저장할 수 있다. 그래서 저장 API는 쓰기를 커밋한 뒤에는 5xx로 답하지 않는다. 커밋 뒤 실패(문자 발송 등)는 성공 응답 안에서 알린다 (API 설계 1-5 '보장 범위', #189).
- 처음 요청이 처리 중이면 두 번째 요청은 기다린다. 기다려도 끝나지 않으면 저장하지 않고 `500 INTERNAL_ERROR`("저장하지 못했습니다. 다시 시도해 주세요.")로 답한다 [제안]. 같은 키로 다시 보내면 처음 응답을 받는다.
- 방문(`POST /api/pets/{id}/visits`) · 연락(`POST /api/contacts`, `POST /api/contacts/sms`) · 등록(`POST /api/guardians`, `POST /api/guardians/{id}/pets`)은 이 장치에 기댄다 (#145 · #148 · #153 · #174).
- 서버가 한 대라 메모리에 기억한다. 서버를 다시 켜거나 10분이 지나면 키가 사라져, 그 뒤 같은 키로 다시 보내면 새로 처리된다 (MVP 한계, #189). 서버를 늘리거나 이 한계를 줄여야 하면 저장소를 DB · Redis로 바꾼다.

## 조립 자리 [제안, #142] (API 설계 4-1)

여러 도메인을 합치는 화면 응답(아이 상세, 보호자 상세, 방문 저장 출력, 타임라인)은 `view/` 패키지에서 합친다. `view`는 모든 업무 패키지보다 위층이라 각 도메인의 Reader(인터페이스)를 읽을 수 있다. 쓰기는 하지 않고, 업무 패키지는 `view`를 import하지 않는다. 미용 목록 · 연락 패널처럼 한 도메인이 아래 도메인을 읽는 것은 그 도메인 안에서 한다.

## 시간대

- JVM 기본 시간대 Asia/Seoul (`CrmApplication`), JSON 시간은 `+09:00` (`spring.jackson.time-zone`).
- DB 연결마다 `SET time_zone = '+09:00'` (`spring.datasource.hikari.connection-init-sql`). `DEFAULT CURRENT_TIMESTAMP` 칸이 한국 시간으로 들어간다 (DB 설계 1장).
