# FE-005 / S15P21A308-250 검증 기록

## 범위와 상태

승인 범위의 로컬 구현·검증 완료. 기준 Develop `09b1cc2c`, 브랜치 `feature/fe-planned-cashflows-S15P21A308-250`.
사용자 승인: 별도 worktree, TX-06~09 기준 예정 관리/Gateway 연결, SCH 대체 이력,
참조된 예정 삭제 제한·제외 안내, 등록 요청 키 영속 중복 방지.
커밋·푸시·MR·Jira 상태 변경 권한은 이번 작업에 없다. #354 공통 추적/로깅 작업은 수정하지 않는다.

## 관찰한 선행 상태

- Financial의 TX-06~09 내부 API와 기존 TX-02 제외·복원 화면은 존재한다. 예정 공개 Gateway는 없다.
- 기존 예정 단건 조회·수정·삭제는 business만 제한하고 같은 business의 다른 store는 제한하지 않는다.
- 예정 원장에 Twin/감사 이력 FK가 남으면 물리 삭제가 실패한다. 참조 데이터를 삭제하거나 FK를 해제하지 않는다.
- 예정 원장 저장에는 요청 영수증이 없어 생성 POST의 재시도 중복 방지가 없다.
- 기존 공용(`store_id=NULL`) 예정은 목록에 포함되지만 TX-02는 정확한 매장 귀속만 허용한다.
  공용 항목의 제외·복원은 현재 매장 경로에서 지원하지 않으며 권한을 임의 확대하지 않는다.
- `TwinRepository.copyCashFlows`는 PLANNED를 복사하지만 recurrence JSON을 복사하지 않는다.
  `BaselineInputReader`의 예정 조회와 `TwinSnapshotReader.expectedFlows`는 EXPECTED만 읽는다.
  단건·월간 사용자 예정 모두 12개월 계산 미연동이다. 이 작업은 계산 엔진 정책을 확장하지 않는다.

## 실행 증거

- FE 기준선: Node24.19.0, `node node_modules/vitest/vitest.mjs run src/features/transaction-review/__tests__`
  → 2파일 10건 성공. 기존 제외·분류·범위 변경 처리 포함.
- FE 전체 기준선(예정 화면 추가 전): `node node_modules/vitest/vitest.mjs run --maxWorkers=4`
  → 96파일 1,127건 성공, 85.75초. 기존 jsdom `Window.scrollTo` 미구현 안내가 출력됐으며 실패는 없다.
- 의존성: package-lock 그대로 설치. 최초 설치 도구가 Node22로 실행되어 engine 경고가 있었으나
  테스트는 명시적 Node24 경로에서 실행했다. package/lock 변경 없음.
- Backend focused: Financial `PlannedCashFlowTest` 20건, 이를 포함한 migration 필터 78건 통과.
  Gateway Planned/OpenAPI/Transaction 필터 29건 통과. 수치는 겹치므로 합산하지 않는다.
  Testcontainers PostgreSQL에서 생성 재생·동시 생성·수정/삭제 뒤 재생·참조 삭제 거절을 검증했다.
  Gateway는 로컬 HTTP stub 검증이며 실제 전체 서비스 호출과 구분한다.
- V26으로 Financial 물리 테이블 수가 41→42가 되어 migration 기대값 2건이 실패했다.
  테이블 기대값 갱신 후 같은 78건을 재실행해 통과했다. ERD 검토본 수38과 물리 수42는 별개다.
- 실제 공개 HTTP: `:financial-service:baselineE2e -PbaselineE2eHoldSeconds=1800`으로
  격리 PostgreSQL/Redis/Kafka 및 Auth/Gateway/Financial/Simulation을 기동했다.
  `node frontend/scripts/fe250-planned-smoke.mjs http://127.0.0.1:<임시포트> --owned-baseline-fixture`
  → `FE250_PUBLIC_SMOKE_PASS`. 생성·목록·수정·삭제, 동일 요청 재생/다른 요청409,
  수정·삭제 후 재생, 잘못된 날짜/금액400, 다른 범위404, 새 Twin의 참조 후 삭제409,
  기존 TX-02 단건 제외·복원, 과거 Twin 응답 불변을 실제 호출로 확인했다.
  테스트 전용 소유자·사업장만 사용하며 공유 DB/외부 제공자를 사용하지 않는다.
- 백엔드 독립 리뷰 후 공용 행 제외 안내와 OpenAPI 입력 기본값/null/생성409를 보완했다.
  focused 재검증 Gateway 30건·Financial 20건, 추가 기본값 검증 후 Gateway 9건 통과.
  재리뷰에서 세 지적 해소를 확인했다. 전후 검증 수치는 서로 겹치므로 합산하지 않는다.
- 실제 Gateway OpenAPI에서 `openapi-typescript 7.13.0`으로 `schema.d.ts` 생성 성공.
  신규 예정 경로 추가에 따른 기존 자동 operation ID 순번 변경도 생성기 결과를 유지한다.
- 리뷰 보완 후 전체 BE 회귀: `:financial-service:test :gateway-api:test --console=plain`
  → BUILD SUCCESSFUL(8분15초). XML 집계 Financial 287파일 1,953건, Gateway 63파일 540건,
  실패·오류·skip 모두0. 로컬 테스트 heap2GB/격리 출력 경로를 사용했다.
- 화면 추가 후 FE 전체 99파일 1,141건 통과. 관련 planned/transaction 5파일 24건,
  타입 검사·변경 파일 lint·Vite build 통과. 전체 lint의 기존 타 기능 경고4건과
  jsdom scrollTo/bundle-size 안내는 별도로 남아 있다.
- 최종 백엔드 격리 스택에서도 공개 HTTP smoke를 다시 통과했다. 실제 브라우저에서는
  테스트 계정 로그인→가게 선택→거래 확인→예정 관리 진입→월간 234,000원 등록→
  245,000원/단건 수정→제외→복원→삭제 확인창 취소를 검증했다.
  삭제 성공/참조409는 실제 HTTP와 UI 테스트로 검증했으며 브라우저에서 삭제 확정은 하지 않았다.
- 데스크톱과 390×844 viewport에서 입력 모달을 확인했다. 최초 native 입력칸이 작게 보이는
  문제를 예정 모달에 한정해 40px 높이로 수정했다. 월간 폼의 내부 스크롤 및 하단 저장/취소
  접근을 확인하고 viewport를 원래 크기로 복원했다.
- 프런트 독립 리뷰에서 예정 관리에서 복귀할 때 거래 목록 캐시가 남는 문제를 재현했다.
  복귀 시 조회 키를 갱신하고, 대기 중 과거 행을 표시하지 않는 회귀 테스트를 추가했다.
  RED(조회1회/기대2회)→GREEN 후 재리뷰 통과. 최종 부모 실행 전체 FE **99파일 1,142건**
  (87.29초), `tsc -b`, 변경 파일 oxlint, Vite build 모두 exit0. 앞선1,141건과 합산하지 않는다.
- 종료 확인: 첫 baselineE2e는 release 후 BUILD SUCCESSFUL을 확인했다. 두 번째 스택에서는
  공개 smoke·브라우저 검증을 완료했지만 실행 세션이 사라져 최종 Gradle 종료 결과는 수집하지 못했다.
  따라서 두 번째 baselineE2e의 완료 성공을 별도로 합산하지 않는다. 검증용 두 포트와 해당 서버
  프로세스가 남아 있지 않음을 읽기 전용으로 확인했다.
  종료 시점에는 Docker Linux 엔진 pipe도 없어 컨테이너 상태 재조회는 불가했다.
  Docker 설정·볼륨을 수정하거나 초기화하지 않았으며, 위 테스트 성공은 엔진이 동작하던 실행 결과다.

## 아직 완료로 주장하지 않는 항목

실 제공자/공유 DB/운영 배포, 원격 CI, 예정 항목의 계산 반영.
백엔드 전체 회귀와 실제 HTTP 검증은 위 실행 범위를 따른다.

## 최종 리뷰

전체 변경 독립 리뷰에서 Critical/Important 지적 없이 승인 범위의 로컬 인계 가능을 확인했다.
FE 초기 일부 테스트는 모듈 부재에 의한 실패 및 구현 후 특성 검증이므로 모든 사례의 행동 RED를
입증한 것으로 주장하지 않는다. 리뷰 중 거래 목록 복귀 회귀는 실제 RED→GREEN으로 확인했다.
기존 경고와 위 두 번째 E2E 종료 결과 미수집 제한을 유지하며 커밋·푸시는 하지 않았다.

## 후속 커밋·푸시 및 Develop 충돌 해결

사용자 후속 승인으로 구현을 `989a40d6`에 커밋·푸시했다.
추가 충돌 해결 요청으로 Develop `e7c7e80d`를 병합했다. 충돌은 CURRENT_STATE 최신 기록
1곳이며 #250·#354·#355 기록을 모두 보존했다. 코드·SQL 충돌 및 Financial V26 번호 중복은 없다.
병합 상태에서 예정/거래 FE 테스트 25건·타입 검사, Gateway 예정/거래/Job 라우팅 테스트
41건(실패·오류0), Financial·Simulation 테스트 컴파일을 확인했다.
Gradle BUILD SUCCESSFUL(41초); Simulation 컴파일은 FROM-CACHE였다.
DB 통합·전체 회귀·브라우저·원격 CI는 이번 병합 후 재실행하지 않았다. 앞선 결과와 구분한다.
충돌 마커·미해결 파일 없음과 staged diff 검사를 확인한 후 사용자 승인대로 병합 커밋을 푸시한다.
MR 병합·Jira 상태 변경은 하지 않는다.
