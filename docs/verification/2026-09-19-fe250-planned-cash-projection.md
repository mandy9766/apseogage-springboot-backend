# S15P21A308-250 / FE-005·FR-DATA-012 예정 현금흐름 계산 연결

## 범위와 기준

- 기준 Develop `ea6d0428`, 브랜치 `feature/be-planned-cash-projection-S15P21A308-250`.
- 사용자 승인: 예정 단건·매월 반복을 새 Twin/12개월 현금 예상에 반영하고 기존 UI·과거 결과를 보존한다.
- Financial V30 `planned_schedule` 동결, 입력 지문에 반복 규칙 포함, 날짜 정밀도의 사용자 예정 전개,
  승인 기본 예상 및 기존 schema 2 Simulation 입력 연결. 기존 schema 1/2 저장 결과를 재계산하지 않는다.
- 가정 확인 화면의 기존 예정 지급 선택 목록에 회차 ID를 제공하고 Gateway의 공개 ULID/날짜 검증을 보완했다.
- 최초 구현 완료 시 커밋·푸시·배포·Jira 상태 변경은 수행하지 않았다. 이후 사용자 발행 승인 내역은 아래와 같다.

## 발행 전 검증 — 2026-09-19

사용자 요청으로 구현을 `65347a1a`에 보존한 뒤 별도 승인받아 Develop `2a4047b5`를 로컬 병합했다.
코드/DB 충돌은 없었고 CURRENT_STATE의 250/298 기록을 모두 보존해 문서 충돌을 해결했다.
최신 298 / AI-009 금액 검증까지 포함한 관련 Financial 187건·Simulation 181건이 실패/오류/skip 0으로
통과했다. Gateway 관련 26건은 변경 없어 UP-TO-DATE(앞선 직접 실행 통과)였다.
실제 Docker 공개 HTTP E2E도 다시 실행해 1건 통과, 예정 6회분 순효과 3,801원·최종 잔액 335,801원과
동결 불변·사업장 격리를 재확인했다. 전체 명령 3분1초 성공, Financial/Simulation jar 빌드 포함이다.
FE는 병합 전후 변경이 없어 앞선 25건·타입·lint 검증을 재실행하지 않았다.
발행 범위는 코드·관련 검증 문서의 커밋·푸시이며 MR 생성/병합·배포·Jira 상태 변경은 포함하지 않는다.

## 직접 실행 및 위임 검사 결과 (2026-09-19)

| 검사 | 결과 | 증거와 한계 |
| --- | --- | --- |
| 예정 동결/계산 RED | 3건 모두 기대한 Assertion 실패 | 초기 fixture 필수 review_status 누락 오류를 수정한 뒤 누락 자체를 재현 |
| 기존 JSON·공개 선택 목록 추가 RED | 52건 중 2건 실패 | nullable Boolean 이전의 과거 JSON 읽기 실패와 공개 목록 누락을 각각 보완 |
| Financial 관련 DB/도메인 회귀 | 136건, 실패/오류/skip 0 | Docker PostgreSQL/Redis, PlannedCash·ApprovedBaseline·TwinVersion·TwinBaselineIntegration·BaselineAssembler |
| Simulation 입력 소비 회귀 | 137건, 실패/오류/skip 0 | ApprovedBaselineInputAdapter·RestTwinSnapshotClient 계열; 테스트 task 실행, 변경 없는 컴파일 cache 포함 |
| Gateway 회차 ID RED→GREEN | 24건 중 1건 실패 → 관련 26건 통과 | bare ULID 및 회차 ID 허용, 비윤년 2월29일/잘못된 월/내부 ID/추가 suffix 거절 |
| Financial·Gateway bootJar | 통과 | 실제 빌드 task 실행 |
| FE 예정/거래 화면 | 25건 통과 | 독립 구현자가 신규 안내 assertion 3건 실패 확인 후 Vitest 5파일 통과 |
| FE 타입·린트·포맷 | 통과 | 구현자 직접 실행. lint 오류 0, 기존 무관 경고 4건; 레이아웃/CSS 변경 없음 |
| 공개 Gateway→Financial→Kafka→Simulation HTTP E2E | 1건, 실패/오류/skip 0 | 마지막 확장 실행 1분16초. 실제 격리 서비스 jar·DB·Redis·Kafka, 아래 상세 |
| 독립 리뷰 | 발견 P1 수정 및 재리뷰 중요 지적 없음 | Gateway의 bare ULID 검증이 월간 회차를 거절하던 문제를 회귀 테스트와 함께 수정 |

### 공개 HTTP E2E

기존 기본 인수 모드에만 추가했다. core/recovery/seed/heldCard 모드를 다시 실행하거나 수정하지 않았다.

1. 실제 공개 TX-07로 당일 단건 IN 701원, 월말 월간 IN 1,300원 3회, 월간 OUT 400원 2회를 등록한다.
2. 동일 멱등 키 재시도는 새 행을 만들지 않는다. 다른 사업장 격리는 기존 인수로 확인한다.
3. 공개 current/버전2 Twin 조회가 성공하고, 원본 공개 ID + 날짜의 회차와 금액/방향을 제공한다.
   가정 화면이 사용하는 문자열 앞 10자리 날짜도 KST 예정일과 일치함을 직접 확인한다.
4. OUT 회차 두 개를 기존 otherPayments.replacesSourceKey로 명시적으로 대체해 중복 계산하지 않는다.
5. 동결 futureCash 6건의 순효과는 3,801원이다. 공개 월별 결과와 실제 저장된 Simulation
   baseline_calculation 결과를 함께 확인하며 최종 잔액은 335,801원이다.
6. 원본 예정 금액을 PATCH한 뒤에도 과거 Twin과 저장 결과는 그대로다.

월말/윤년/당일/시작·종료 포함/12개월 제한, 동일 금액의 별도 예정, 다른 사업장·매장/공용 범위,
분석 제외, 원본 변경 후 동결 불변, 과거 planned_schedule NULL 및 userPlanned 누락 JSON은 관련 회귀로 확인했다.

### 재현 명령

Windows JDK 21과 기존 UTF-8 compile init script를 사용했다. 한글 경로의 Gradle JVM은
`-Dorg.gradle.jvmargs=-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul`을 사용한다.

```text
./gradlew.bat -I <existing utf8-compilation.gradle> <JVM flags> :financial-service:test --tests '*PlannedCash*Test' --tests '*ApprovedBaseline*Test' --tests '*TwinVersion*Test' --tests '*TwinBaselineIntegrationTest' --tests '*BaselineAssemblerTest' :financial-service:bootJar :simulation-service:test --tests '*ApprovedBaselineInputAdapterTest' --tests '*RestTwinSnapshotClient*Test' --console=plain
./gradlew.bat -I <existing utf8-compilation.gradle> <JVM flags> :gateway-api:test --tests '*TwinGatewayTest' --tests '*TwinMonthDetailGatewayTest' :gateway-api:bootJar --console=plain
./gradlew.bat -I <existing utf8-compilation.gradle> <JVM flags> :financial-service:baselineE2e --console=plain
node node_modules/vitest/vitest.mjs run src/features/planned-cashflows src/features/transaction-review --reporter=dot
node node_modules/typescript/bin/tsc -b
node node_modules/oxlint/bin/oxlint
```

## 유지한 조건 및 미검증 범위

- 자동 Twin 갱신/재평가 기본 비활성을 유지한다. 저장은 분석 완료가 아니며 새 분석 생성·가정 확인이 필요하다.
- 예정은 현금 계획이다. 매출/발생 비용을 자동 추론하거나 자료의 INCOMPLETE를 승격하지 않는다.
- 기존 비용 지급과 관계가 미확인인 예정 지출은 CASH_OUTFLOW_RELATION_UNCONFIRMED를 유지한다.
  명시적 대체는 회차별이며 금액/날짜만으로 서로 다른 계획을 합치지 않는다.
- 과거 단건 예정은 확인 필요로 남기고, 지난 월간 회차는 새 예상에 이월하지 않는다.
- 공유 배포·실제 외부 금융망·배포 브라우저·GitLab CI·전체 프로젝트 회귀는 이번 검증 범위가 아니다.
- 변경 문서: FR-DATA, 통합 요구사항, TX/TWIN/FIN-I01, ERD/schema ownership, 프로토타입 데이터 안내 예외, Spec·현재 상태.
- 고정 아키텍처 HTML·Event 계약·API URL/응답 필드·기존 마이그레이션은 변경하지 않았다.
  신규 이벤트/서비스/필드 계약이 없으며 REVIEW 준비 상태도 유지한다. 기존 2026-09-18 저장 구현 Spec은 당시 이력으로 보존한다.
