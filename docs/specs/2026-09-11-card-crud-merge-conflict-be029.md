# S15P21A308-277 / BE-029 — Develop 충돌 해소

2026-09-11 · 기존 MR 수정 요청 · FR-SCN-020, FR-RES-010, BR-034·047

## 원인과 수정 범위

277 `adfaaa7`과 최신 Develop `0b2d731`을 비교했다. 마이그레이션 테스트 두 파일의
텍스트 충돌 외에 카드 ID 변경과 결과 저장 변경이 V8을 중복 사용한다. 표시된 충돌만 해소하면
Flyway가 시작하지 못한다. 기존 승인 카드 저장 설계와 SQL 동작은 유지한다.

1. Develop에 이미 병합된 V1~V9 파일·checksum을 보존한다.
2. 미병합 카드 ID 변경을 `V10__version_scoped_card_identity.sql`로 이동한다. SQL 내용은 유지한다.
3. 카드 ID 전용 테스트는 V9까지 적용한 뒤 V10 한 건의 효과를 검증한다. 기존 데이터·PK/FK와
   V1~V9 checksum 보존, 버전 간 ID 재사용, 같은 부모/버전 안의 중복 차단을 그대로 검사한다.
4. V7 메타데이터 테스트는 V6→V7에 고정한다. 전체 업그레이드는 V1→최신 V10의 아홉 건을
   적용하고 기존 정책/결과·null 보존을 확인한다.
5. 현재 README·저장 매핑 문서의 카드 ID Migration 번호를 V10으로 맞춘다. 과거 Spec과 검증
   기록은 당시 V8이라는 점을 유지하고 이 후속 기록을 연결한다.

## 작업 경계

279와 원래 폴더 418의 미커밋 파일을 변경하지 않도록 병합 후보를 임시 소스 폴더로 내보내
수정·검증한다. 기존 277 MR source 브랜치만 갱신하며 Develop 직접 푸시·MR 병합은 하지 않는다.
UI·고정 아키텍처·공개 API·Engine 동작·ERD의 제약 정의는 변경하지 않는다.
테스트는 폐기 가능한 PostgreSQL Testcontainer에서 실행한다. 공유 DB 적용·Flyway repair·볼륨 삭제는 없다.

기존 277 V8을 별도로 적용한 개인 DB가 있다면 새 Develop V8과 다른 이력이므로 그 이력을
먼저 확인해야 한다. 이번 수정은 기존 DB 이력을 자동 덮어쓰거나 데이터를 재생성하지 않는다.

## 검증

- 병합 시뮬레이션에서 테스트 두 파일의 충돌과 중복 V8 파일을 확인했다.
- 실제 PostgreSQL에서 `Found more than one migration with version 8` 실패를 재현했다.
- V10 이동 후 카드 ID/효과 메타데이터/전체 저장 Migration 및 기존 카드 CRUD 테스트를 통과했다.
- 최종 검증(2026-09-11 15:26 KST): Java 21로
  `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue` 실행,
  **159개 suite·797개 테스트, 실패/오류/생략 0, JAR 성공(1분 46초)**.
- Develop의 V1~V9 및 UI·고정 아키텍처가 동일함을 Git tree 비교로 확인했다.
  원래 카드 ID V8과 새 V10의 blob SHA는 동일하다. 기존 deprecated/JVM 경고는 유지된다.
- FE/실제 HTTP·공유 DB 검증은 실행하지 않았다. 코드/테스트 병합 검증과 MR 웹 화면은 구분한다.
  GitLab 웹 확인은 로그인 도중 별도 도메인 접근이 자동 승인 검토에서 거부돼 수행하지 못했다.
