# S15P21A308-267 / BE-019 — 대출·보유 카드 Twin 입력 변경 감지

- 기준 Develop: `23b590d5` (250 병합 포함).
- 요구사항: FR-TWIN-002~004·011, BR-020. 사용자가 대출·카드 변경 감지, 동일 재수집 중복 방지,
  과거 Twin 보존 검증을 승인했다.
- 브랜치: `fix/be-twin-input-fingerprint-S15P21A308-267`.

## 변경

기존 입력 지문에 없던 대출과 보유 카드 근거를 추가했다. 별도 SQL로 범위를 재정의하지 않고
`DebtBalanceReader.read` 및 `BaselineInputReader.heldCards`의 실제 동결 조회를 재사용한다.
대출은 기존 사업장 공용 범위, 보유 카드는 기존 매장/사업장 조회 범위를 유지한다.
연결 안 됨의 미상 부채와 연결 후 0건의 부채 0도 구분한다.

대출의 잔액·상환 조건과 카드의 금액·청구/지급 상태·revision별 공개 근거 ID가 지문에 반영된다.
동일 자료의 재수집 시각은 포함하지 않는다. 기존 카드 수집기는 projection hash가 동일하면
새 revision을 추가하지 않으므로 동일 수집으로 버전이 늘지 않는다.
버전 생성기의 Clock에서 얻은 시각을 감지와 동결 모두 사용한다. 시각 자체는 해시에 포함하지 않는다.

기존 input_components에 새 항목이 없는 Twin은 다음 명시적 refresh 때 한 번 새 버전을 만들 수 있다.
이후 같은 자료는 버전을 유지한다. 과거 버전·해시를 일괄 변경하지 않는다.

## 실행 검증

- Docker PostgreSQL/Redis 기반 `TwinFinancialInputRefreshTest`: 수정 전 4건 중 3건이
  새 버전 부재로 실패함을 확인. 첫 실행의 카드 fixture 중복 식별자 오류는 보완 후 재실행했다.
- 수정 후 최초 4건 통과. 이후 상환일·이율, 미래 카드 revision cutoff, 공용 Twin 갱신 검증을 보강했다.
- 확대 회귀 최초 245건 중 1건 실패: 생성기에 주입한 다음 달 Clock이 입력 조회에 반영되지 않았다.
  생성기의 시각을 입력 조회에 전달하도록 수정했다. 기존 단일 인자 조회 호출 5곳의 컴파일 실패도
  호환 overload 복원으로 해결했으며 생성기 3개 경로는 명시적인 생성 시각을 전달한다.
- 최종 실행: `:financial-service:test --tests 'com.ssafy.apseogage.financial.twin.*' --tests '*HeldCardConnectionTest' --tests '*PlannedCashFlowTest' :financial-service:bootJar --console=plain`.
  Java 21 + UTF-8 컴파일 init script / Docker 환경. **265건, 실패 0·오류 0·건너뜀 0**, 신규 회귀 5건 포함.
  테스트 XML 합산과 종료 코드 0을 직접 확인했다. `bootJar`도 실행 성공(전체 Gradle 2분 31초).
- 최종 독립 재리뷰: 기존 호출 호환성 및 생성기 시각 전달을 확인했고 남은 차단 지적 없음.
- `git diff --check` 통과. 전체 서비스 테스트·공개 HTTP E2E·원격 CI는 이번 범위에서 실행하지 않았다.

## 영향 및 제한

- Financial 내부 감지/동결 동작만 수정한다. 공개 HTTP/Event payload, Gateway·FE, DB 스키마·마이그레이션은 변경하지 않는다.
- FR-TWIN과 통합 요구사항에 누락된 감지 대상을 명시했다. 기존 병합 Spec과 과거 검증 이력은 보존한다.
- 고정 아키텍처·ERD·schema ownership·API 계약은 소유/형식 변경이 없어 유지한다.
- 자동 갱신 설정은 변경하지 않았다. 배포·스케줄러 활성화·실제 금융망 수집·전체 자동 재평가 E2E 완료를 의미하지 않는다.
- 독립 코드 리뷰에서 차단할 결함은 없었고, HELD_CARD fixture와 공용 Twin 회귀 보강 제안을 반영했다.
- 사용자 커밋·푸시 요청 후 origin을 다시 fetch해 Develop `23b590d5`와 차이 0/0임을 확인했다.
  검증 이후 구현 코드 변경은 없고, 발행 시 문서를 함께 포함한다. MR 생성·병합은 별도 요청 대상이다.
