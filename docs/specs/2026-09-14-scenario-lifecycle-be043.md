# S15P21A308-286 / BE-043 — 시나리오 생명주기

2026-09-14 · 담당 박재명 · FR-RES-005·006·008·010·016, FR-SIM-019, BR-016·017.

## 범위와 기준

사용자의 286 진행 요청에 따라 기존 승인 worktree를 재사용하고 최신 Develop
`b85f807`에서 작업한다. 277 / BE-029, 285 / BE-038의 저장·버전·행 잠금을 확장한다.
Jira의 실제 담당은 박재명, Sprint는 4이며 설명의 과거 최태선 표기와 구분한다.
기존 418 폴더의 미커밋 변경과 ai.zip은 보존한다. 커밋·푸시·MR·Jira 변경은 포함하지 않는다.

고정 아키텍처의 Simulation Server A가 Scenario 상태를 관리한다. 자신의 simulation
스키마만 사용하며 core.store, Financial Twin, Notification에 직접 쓰지 않는다.
새 Migration, 서비스, 상태, 자동 재평가 Job, 알림, UI를 추가하지 않는다.

## 상태 전환과 보존

| 요청 | 허용 전환 | 조건 |
| --- | --- | --- |
| 저장 | DRAFT → SAVED | 예상 버전 일치, 같은 사업장·매장·현재 ScenarioVersion/Twin의 성공한 FINAL Run·Result·Job |
| 활성화 | SAVED → ACTIVE | 같은 사업장의 기존 ACTIVE는 같은 트랜잭션에서 SAVED로 전환 |
| 보관 | SAVED → ARCHIVED | ACTIVE와 DRAFT는 거절, 삭제 없이 기본 목록에서 제외 |

- 재저장·중복 활성화·중복 보관 및 표에 없는 전환은 거절한다. 저장 후 편집은 기존
  BE-038의 독립 DRAFT 복제를 사용한다. ARCHIVED 복원이나 DRAFT 개수 제한을 새로 만들지 않는다.
- 활성화는 SAVED 상태 외에 같은 입력 버전의 SAVED_SNAPSHOT과 성공한 FINAL 결과를 확인한다.
  상태만 SAVED로 기록된 불완전한 과거 행을 대표 계획으로 노출하지 않는다.
- 저장은 계산한 현재 버전을 그대로 고정한다. 저장 이름은 계획 표시명이며 계산 당시
  버전의 snapshot_name을 덮어쓰지 않는다. 입력·카드·제약·Run·Result를 수정하거나 계산하지 않는다.
  FR-SIM-019에 따라 평가와 Run이 동일한 ScenarioVersion을 참조한다.
- SAVED_SNAPSHOT 평가에 원래 Run/Result/Twin과 저장 시각을 연결한다. 평가 시각은 Run의
  완료 시각을 사용하고 저장 시각과 구분한다. 최신 Twin을 확인하지 않았으므로 latest Twin을
  추정하지 않는다. 기존 평가가 있다면 현재 표시만 해제하고 이력을 보존한다.
- 사업장 단위 PostgreSQL transaction advisory lock을 먼저 취득하고, 기존 시나리오 행
  잠금을 사용한다. 다른 매장의 동시 활성화도 직렬화하며 기존 business_id 부분 UNIQUE를
  최종 방어선으로 유지한다. 메모리 잠금이나 core 사업장 행 잠금에 의존하지 않는다.
- ERD의 기존 eval_ULID를 발급하도록 다섯 서비스 PublicId 레지스트리를 함께 확장한다.
  새 ID 의미나 공개 Snapshot 형식을 만들지 않으며 parity 검사로 누락을 확인한다.
- 권한 검증된 호출자 scope를 재사용한다. 타 scope·삭제된 계획/결과 접근은 거절한다.
  인증·Twin 조회를 이 내부 타입이 수행한 것으로 보고하지 않는다.

## 공개 API·프론트 연결 경계

RES-01~03은 REVIEW이며 Gateway에 공개 경로가 없다. RES-01의 snapshotId(snp_)는
현재 저장 모델에 대응하는 공개 Snapshot 계약이 없고, 예시의 저장 버전 증가와 계산 버전
보존 규칙의 관계가 미정이다. RES-02의 autoReevaluationEnabled는 Notification 동의 조회
계약도 필요하다. 내부 eval_ 식별자를 snp_로 위장하거나 동의를 true로 만들지 않는다.
상태 전환 내부 오류는 기존 공통 오류를 사용하며 미승인 HTTP 오류/DTO를 새로 정의하지 않는다.

기존 SavePlanDialog·SimulationHistory는 실제 공개 adapter를 주입하는 구조다.
위 계약과 Gateway가 준비되면 해당 화면에 연결한다. 이 작업은 내부 application/DB 구현이며
실제 HTTP·브라우저 통합 완료가 아니다. REVIEW를 임의로 READY로 바꾸지 않는다.

추가로 현재 `SimulationJobWorker`의 Run 생성은 ScenarioVersion FK를 전달하지 않고
`SimulationRun` 엔티티에도 해당 매핑이 없다. 실제 Worker 결과의 scenario_version_id가
NULL이므로 이 저장 서비스가 RESULT_NOT_FOUND로 거절한다. 공개 경로뿐 아니라
Job/Run → 계산한 ScenarioVersion 연결이 E2E 선행이다. 286에서 버전 검증을 약화하거나
요청받은 현재 버전으로 과거 Run을 추정 연결하지 않는다.

## 구현·검증 순서

1. 기존 시나리오 저장 테스트를 현재 checkout에서 실행해 기준 상태를 확인한다.
2. 실제 PostgreSQL 테스트로 저장·상태 전환·scope·버전 충돌·Snapshot 보존의 미구현 실패를 확인한다.
3. 기존 Repository를 재사용한 생명주기 application 및 SQL을 구현한다.
4. 동시 활성화, 삭제/편집과의 경합, 이전 ACTIVE 해제 후 실패 롤백을 실제 DB에서 검사한다.
5. Simulation 회귀 테스트·JAR 빌드, 관련 문서·diff·기존 작업 보존을 검증한다.

## 검증 기록

최초 사전 실행은 Docker Engine 미실행으로 초기화에서 실패했다. Docker 재시작도
기존 dockerInference stale 소켓 접근 오류로 종료됐다. 종료 상태와 폴더 내용(알려진 빈 소켓)을
확인한 뒤 `%LOCALAPPDATA%/Docker/run`과 `%LOCALAPPDATA%/docker-secrets-engine`을
각각 `.stale.be286-20260914`로 보존·재생성하여 Engine 29.6.2를 시작했다.
이미지·볼륨·WSL 디스크·설정을 초기화하지 않았다. 이전 제품 오류의 영구 수정은 아니다.

- 기존 저장 테스트 16개가 직접 통과했다. 새 상태 전환은 미구현 예외/assertion 실패를
  확인한 뒤 구현했다. 테스트의 Scope import/페이지 accessor 오류와 명시 PK fixture의
  identity sequence를 수정했다. 이 초기 실패를 기능 검증 통과로 계산하지 않았다.
- 최초 생명주기 16개, 보강 후 23개가 PostgreSQL에서 통과했다. 저장과 편집 경합 테스트는
  트랜잭션의 pg_stat_activity 캐시 때문에 첫 대기 관측에 실패했다. 통계 Snapshot을 비운 뒤
  실제 행 잠금 대기와 편집 완료 후 VERSION_CONFLICT를 확인했다.
- **2026-09-14 09:44 KST 직접 전체 실행: 409 suites·2,493개, 실패/오류/생략 0,
  BUILD SUCCESSFUL(3분 42초), Simulation JAR 빌드 성공.**

  ```text
  GradleWrapperMain test :simulation-service:bootJar --rerun-tasks --continue --console=plain
  -Dorg.gradle.jvmargs=-Xmx1g -Duser.timezone=Asia/Seoul -Dfile.encoding=MS949
  ```

  기존 Java 21.0.12.1+1과 UTF-8 compilation init script를 사용했다.
  Auth 209, Financial 1,147, Gateway 165, Notification 42, Simulation 930개다.
  외부 송금 external-write 검증은 기존 기본 제외 상태로 실행하지 않았다.
  기존 deprecated API·JVM CDS 경고는 남아 있다. 폐기용 PostgreSQL/Kafka 등의 검증이며 공유 DB 적용이 아니다.
- PublicId를 포함한 공통 복제 parity 46개·다섯 서비스 레지스트리가 일치한다.
- 독립 코드 리뷰에서 내부 생명주기의 수정 필요 결함은 발견되지 않았다. 리뷰 의견의
  실제 Worker 버전 연결 누락을 원본 코드로 재확인하고 통합 선행에 추가했다.
- 전체 실행 이후 제품 코드는 변경하지 않았다. 실제 Worker와 같은 NULL ScenarioVersion
  결과 거절 사례 하나를 추가해 **09:47 KST 생명주기 24개, 실패/오류/생략 0,
  BUILD SUCCESSFUL(21초)**를 직접 확인했다. 전체 2,493개 기록과 이 후속 검증을 구분한다.
- git diff --check와 신규 파일 whitespace 검사를 통과했다.
- UI·Migration·ERD·Event·고정 아키텍처는 그대로다. 해당 영역 DDL이 변하지 않아 ERD를
  수정하지 않았으며 공개 API 필드/상태도 임의 변경하지 않았다. 활성 Excel은 없다.
  실제 Jira 담당/Sprint의 오래된 문서 표기와 현재 상태·API 구현 메모·소유권 설명을 정렬했다.
- 원래 418 폴더의 HEAD·Git 상태 20개·파일 해시가 기존 보존 기록과 같고 ai.zip도 보존됐다.
  커밋·푸시·MR·Jira 상태 변경·공개 HTTP/FE 연결·공유 DB 적용은 하지 않았다.

## 커밋·푸시 승인 후 확인

사용자가 실제 연동이 아직 불가능하면 현재 286 변경을 커밋·푸시하도록 승인했다.
위의 미발행 기록은 구현 당시 상태다. 발행 전 fetch한 Develop은 `e744f8e`이며
이 작업의 출발점 `b85f807`보다 28개 커밋이 추가됐다. 본인인증·계정 연결·Simulation
입력 무결성 변경이며 286 변경 경로와 겹치지 않는다. 별도 merge/rebase는 하지 않았다.

최신 원격에서도 RES-01~03은 REVIEW, Gateway에 공개 시나리오 경로가 없고
Worker/SimulationRun의 ScenarioVersion 연결도 없다. 286의 버전 검증을 유지하고
실제 프론트 연결 완료로 보고하지 않는다. 현재 작업 브랜치의 검증과 최신 Develop을
합친 런타임 검증을 구분한다. 발행하는 커밋·원격 SHA는 Git 이력과 저장소 밖 MR 인계 파일을 따른다.
MR 생성·병합·Jira 수동 상태 변경은 이번 승인에 포함하지 않는다.

발행 전 직접 재검증: **2026-09-14 09:54 KST, 409 suites·2,494개,
실패/오류/생략 0, BUILD SUCCESSFUL(3분 8초), Simulation JAR 빌드 성공.**
위와 같은 Java 21·UTF-8 init script 및 전체 `test :simulation-service:bootJar --rerun-tasks`
명령을 사용했다. Simulation 931개(생명주기 24개 포함), 나머지 서비스 수는 위 기록과 같다.
공통 parity 46개·PublicId 다섯 서비스와 diff whitespace 검사도 통과했다.
이 결과는 현재 286 브랜치 검증이며 최신 Develop의 다른 변경과 합친 런타임 검증은 아니다.
