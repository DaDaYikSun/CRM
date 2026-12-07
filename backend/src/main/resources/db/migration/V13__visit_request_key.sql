-- V13__visit_request_key.sql: 방문 저장 요청 번호 (#625). 저장은 끝났는데 응답이 실패로 보여 같은 요청을 다시 보내도 방문이 중복되지 않게 한다.
-- 화면이 저장 폼마다 만들어 Idempotency-Key 헤더로 보내는 값(K15)을 방문 행에 같이 저장한다. 서버 메모리의 키(10분 · 실패 응답은 안 기억)와 달리 재시작 · 5xx 뒤에도 남는다.
-- NULL 허용: 이미 저장된 방문 · 시연 더미 데이터 · 번호 없이 온 요청(예전 화면)에는 번호가 없다. UNIQUE는 NULL끼리 막지 않는다.
-- 번호는 사람이 입력하는 값이 아니라 화면이 만든 무작위 값(UUID)이다. 같은 번호에 다른 내용 · 다른 아이가 오면 서비스가 409로 답한다.
-- 대소문자를 구분한다(utf8mb4_bin): 기본 정렬은 대소문자를 같게 봐서 key-A와 key-a를 같은 번호로 찾기 때문이다 (PR #660 CodeRabbit 리뷰). 형식은 영문 · 숫자 · - · _ 64자까지.
-- 머지된 마이그레이션은 고치지 않는다 (CLAUDE.md 5번).

ALTER TABLE visit
  ADD COLUMN request_key VARCHAR(64) COLLATE utf8mb4_bin NULL COMMENT '저장 요청 번호 (Idempotency-Key). 같은 번호로 다시 오면 저장된 방문을 돌려준다 (#625)',
  ADD UNIQUE KEY uk_visit_request_key (request_key);
