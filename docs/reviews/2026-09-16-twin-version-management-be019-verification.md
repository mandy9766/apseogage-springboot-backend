# S15P21A308-267 / BE-019 검증 기록

## 기준과 사용자 결정

- 구현 기준: Develop `aaf60572`, 로컬 브랜치 `feature/be-twin-version-snapshot-S15P21A308-267`.
- Jira 직접 조회: 박재명 담당, To Do. 개발 상태를 임의 변경하지 않았다.
- [Spec](../specs/2026-09-16-twin-version-management-be019.md), FR-TWIN-003·004, BR-019·020·048을 따른다.
- 공용 Twin의 과거 이력은 보존하고 실제 매장 Twin만 기존 이벤트로 재평가에 연결한다.
- 자동 Job에는 FIN-I01에 필요한 사용자 문맥이 없다. 사용자 결정에 따라 자동 갱신은
  api/batch 모두 기본 비활성으로 마무리한다. 시스템 인증 계약과 실제 통합 검증 전에는 켜지 않는다.

## 구현과 직접 검증 범위

| 경계 | 검증 내용 |
| --- | --- |
| 영속 멱등 | 동일 Twin·UUID·사유 재요청은 이후 버전 생성 후에도 당시 응답. 다른 사유는 409, 다른 범위는 별도 요청 |
| 동시성 | 동일 키 4개 동시 요청은 버전·Outbox 각 1개. 서로 다른 키 4개는 버전 1~4 |
| 원자성 | Outbox INSERT 실패 시 버전·복사·요청 기록이 함께 롤백되고 동일 키 재시도가 버전 1 생성 |
| 변경 감지 | 동일 입력은 새 버전 없음. A→B→A는 각 관측 상태를 보존. 다른 매장 입력은 자기 버전을 갱신하지 않음 |
| 이력 보존 | 원본 출처·금액·계좌 잔액 변경 후에도 기존 Snapshot 유지. V13→V14의 기존 값·migration checksum 보존 |
| 공용 범위 | 공용 입력 변화가 공용·기존 매장 Twin에 반영되고 실제 매장 ID만 Outbox에 저장 |
| 순회 | 중복 없는 SQL 페이지, 자료가 비어도 기존 Twin 유지, 순회 상한 고정, 실패 범위의 다음 주기 재시도 |
| 수집 경계 | RUNNING 수집 중에는 자동 입력 갱신 보류, 완료 뒤 새 잔액·계좌 근거 저장 |
| 실제 내부 HTTP | 테스트 서버의 거래 분류 PATCH→명시적 입력 재검사→새 FIN-I01 조회. 과거 FIN-I01 본문 유지 |
| 내부 생성 HTTP | 201 멱등 응답, 키·사유 충돌 409, 범위 불일치 404, 문맥 없음 401, 잘못된 UUID 400 |
| 자동 실행 설정 | 실제 api/batch YAML 및 무프로파일 기본 비활성. batch 명시적 opt-in 시 전용 스케줄러에서 호출 |
| Simulation | 다른 매장 이벤트는 해당 ACTIVE 계획을 재평가하지 않음. 기존 관련 회귀 포함 |

HTTP 검증은 Java HttpClient→실제 테스트 서버→PostgreSQL 경로다. 입력 재검사는 테스트가
직접 호출하며, 기본 비활성 스케줄러를 켠 공개 브라우저 E2E나 실 운영 연결로 보고하지 않는다.
Simulation 검증은 테스트 Twin 포트를 사용하므로 실제 FIN-I01 인증 문제가 해결됐다는 근거가 아니다.

## 실행 기록

환경: Windows, Java 21.0.12.1, Docker Engine 29.8.0, Testcontainers PostgreSQL·Redis.
로컬 UTF-8 컴파일 init script와 MS949 Gradle 데몬 인코딩을 사용했으며 저장소 빌드 설정은 바꾸지 않았다.
기본 test가 제외하는 `external-write` 금융망 PoC는 실행하지 않았다.

1. 기존 Twin 회귀를 먼저 통과시킨 뒤, 과거 출처가 현재 원본을 따라 바뀌는 사례와 다른 매장의
   이벤트가 재평가를 접수하는 사례를 각각 실패로 재현했다. 수정 후 두 회귀가 통과했다.
2. 첫 전체 Financial 실행은 1,598건 중 2건 실패했다. V14 테이블 수 기대값 34→35 누락과
   새 HTTP fixture가 계약 밖 분류 `RENT`를 전송한 문제였다. 기대값과 fixture를 수정했다.
3. 추가 검증을 포함한 집중 실행 108건은 자동 활성화 테스트 1건이 실패했다. 테스트가 조건부
   Bean을 등록한 뒤 opt-in 설정을 넣었던 것이 원인이었다. 설정을 먼저 넣도록 고쳤으며,
   자동 실행 설정 테스트 4건을 다시 실행해 통과했다.
4. **2026-09-16 14:27 KST 최종 전체 회귀 및 빌드 통과**. Financial **1,605건(252 XML suites)**,
   관련 Simulation **18건(6 suites)** 모두 실패·오류·생략 0. 두 서비스 bootJar도 성공했다.
   `--rerun-tasks --no-build-cache`로 **14개 task가 모두 실제 실행**됐고 5분 54초가 걸렸다.
   XML 집계·SHA-256은 로컬 `.codex-tmp/be267-twin-version-20260916/*-results.json`에 별도 보존했다.

최종 실행 명령(로컬 Java/UTF-8 환경 설정 후):

```text
gradlew.bat --console=plain -I <local utf8-compilation.gradle>
  -Dorg.gradle.jvmargs="-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul"
  :financial-service:test :financial-service:bootJar
  :simulation-service:test --tests *TwinUpdatedReevaluationTest :simulation-service:bootJar
  --continue --rerun-tasks --no-build-cache --max-workers=2
```

반복 실행 건수는 중복 합산하지 않는다. 과거 BE-018 검증 수치는 이번 실행 결과에 포함하지 않는다.
읽기 전용 독립 리뷰에서는 새 변경의 Critical/Important 지적이 없었고, 리뷰 자체를 테스트로 세지 않았다.

## 문서 정합성과 보존

- 변경: FR-TWIN·통합 요구사항의 버전/이력 조건 및 BE-019 담당자, FIN-I01 구현 설명,
  공개 Twin의 미연결 상태, Event, ERD·schema ownership, Spec, Twin README, 현재 상태·본 검증 기록.
- 유지: 고정 아키텍처, UI·최종 프로토타입, 기존 V1~V13, Event Envelope·Topic·payload 필드,
  FIN-I01 응답 필드, 공개 TWIN 계약의 REVIEW 상태. 구조·소유 경계·UI를 바꿀 이유가 없다.
- NFR·BR 정책은 기존 멱등·이력·격리 규칙을 구현한 것이므로 문구를 변경하지 않는다.
  docs 아래 유지 중인 Excel 정본은 발견되지 않았다.
- 루트 418의 기존 파일 20개 및 별도 241 작업 파일 10개를 보존 기록의 SHA-256과 대조해 일치했다.
  루트 `docs/api-spec/endpoints/ai.zip`도 기존 SHA-256과 일치한다.
- 커밋·푸시·MR 생성/병합·배포·외부 DB 변경은 수행하지 않는다.
- `git diff --check` 및 새 파일 공백 검사도 통과했다. 기존 CURRENT_STATE 기록은 보존했다.

## 남은 선행 작업과 한계

1. 자동 재평가 Job의 시스템 실행 인증 계약 및 Financial FIN-I01 실호출 검증.
   현재 `RestTwinSnapshotClient`는 `requestedByUserId == null`을 거절한다. 이벤트에 임의 사용자 ID를 넣지 않는다.
2. 위 선행 작업 후 batch에서 `APSEOGAGE_TWIN_REFRESH_ENABLED=true`를 켜고
   실제 수집/사용자 수정→Twin→Kafka→Engine→결과까지 검증해야 한다.
   기존 명시적 내부 생성은 Outbox를 계속 저장하므로 자동 갱신 비활성은 모든 수동 이벤트 발행의 차단을 뜻하지 않는다.
3. 공개 TWIN-01~06은 REVIEW이며 Gateway 공개 Twin route·TWIN_BUILD 접수와 공개 응답 조립이 없다.
   기존 내부 201 생성/FIN-I01 Snapshot을 공개 202 Job 계약으로 바꾸어 연결하지 않았다. 프론트는 미연결이다.
4. BE-020 기본 예상·BE-006 부채·장기 가정 편집은 별도 범위다. 실제 Kafka→계산 전체 E2E,
   공개 Gateway/브라우저 검증, 원격 CI, 운영 데이터 대용량 성능은 이번에 검증하지 않았다.
5. 기존 Simulation Consumer의 이벤트 처리 기록 커밋 후 접수 실패 시 재전달이 생략될 수 있는
   실패 구간은 이번 diff 이전부터 존재한다. 자동 실행을 켜기 전 인증 문제와 함께 후속 확인한다.

입력 순회는 관측 시점의 최신 커밋 상태를 묶는다. 중간의 모든 DB 변경을 개별 버전으로 남기는 CDC가 아니다.

## 커밋·푸시 요청 후 확인

사용자가 같은 작업의 커밋·푸시를 승인했다. fresh fetch의 Develop `e349e4cd`는 구현 기준보다
AI Gateway·생성 타입 관련 2커밋 앞서며 BE-019 파일과 겹치지 않는다. 이력은 임의 병합하지 않는다.
자동 갱신 기본 비활성 환경변수 예시를 `.env.example`에 추가했고, 실제 프로세스 환경·Compose·
배포 설정은 변경하지 않았다. 검증 기록도 구현과 같은 커밋에 포함한다. MR 생성·병합은 별도다.
커밋 전 같은 테스트·bootJar 명령을 재확인해 BUILD SUCCESSFUL / 14개 task UP-TO-DATE였다.
코드 입력이 같아 직전 1,605건·18건 결과를 재사용한 것이며 추가 신규 실행으로 세지 않는다.
