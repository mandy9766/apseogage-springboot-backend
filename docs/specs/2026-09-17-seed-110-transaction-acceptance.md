# Seed 1.1.0 거래 검토 인수 데이터

S15P21A308-450 / TX-01~05 후속. FR-DATA-021·022, FR-NORM-010, FR-DATA-013, NFR-001·004·006.
2026-09-17 사용자 요청: 우리가 Seed 1.1.0을 먼저 만들고 후속 화면 통합 작업을 진행한다.
기존 Jira 450은 Seed 생성을 별도 작업으로 적었지만 이번 추가 요청은 Seed 제작을 명시했다.
정규화 구현 인수는 아직 승인하지 않았으므로 다른 담당자 범위를 수정하지 않는다.

## 데이터와 생성 방식

- `infra/seed/1.0.0`과 기존 생성기는 보존한다. 기반 manifest의 모든 해시를 확인해 읽는다.
- `generate_seed_110.py`는 1.0.0 기반의 새 `infra/seed/1.1.0`을 결정적으로 생성한다.
- 원장 226건의 ID·날짜·금액·잔액·설명·분류를 그대로 유지하고 일부 `counterpartyName`만 추가한다.
- 원재료 23건(74,962,800원): 합성 식자재 A의 공백/전각 표기 3종.
- 임대료 12건(34,800,000원): 합성 임대인 B. 급여는 별도 합성 급여 C.
- 거래처 없는 현금 입금은 null을 유지해 단건 fallback을 검증한다.
- 원본 거래처를 추측해 채우는 REAL Adapter 변경은 없다. 모두 명시적인 합성 자료다.
- 원장 숫자가 같으므로 기존 계산 golden을 바이트 그대로 상속한다. 새 transaction-review.json은
  동일 거래처 적용·제외·규칙 되돌리기/개별 수정 보존과 Twin 이력 인수 기대값이다.
- 별도 수작업 근거 `infra/seed/hand-check/1.1.0.md`를 golden으로 복사하고 manifest 해시에 포함한다.

## 사용·검증

```text
python infra/seed/tools/generate_seed_110.py
python infra/seed/tools/generate_seed_110.py --verify
python infra/seed/tools/test_seed_110.py
:financial-service:test --tests '*SeedFixtureTest' --tests '*Seed110FixtureTest'
```

테스트/인수 환경은 `new SeedDatasets(SeedFixtureLoader.fromClasspath("1.1.0"))` 또는
`SeedDatasets.fromDirectory(versionDirectory, "1.1.0")`로 명시해 사용한다.
기존 서비스 기본값은 1.0.0이다. 현재 Spring AdapterSelectionConfig는 버전을 1.0.0으로
고정하므로 SEED_DIRECTORY만 1.1.0으로 바꾸면 버전 불일치로 거부된다.
실제 서비스 HTTP 인수 전에는 버전 선택 배선을 별도로 연결해야 하며 기본값을 조용히 바꾸지 않는다.
기존 자료 없는 격리 사업장/DB만 사용한다. 같은 DB에 1.0.0과 1.1.0을 함께 적재하면
버전별 멱등 ID가 달라 동일 금액이 중복될 수 있다.

## 남은 인수 경계

- OI-053 거래처 정규화 규칙은 승인됐으나 현재 BankTransactionNormalizer는 정규화 이름을 null로 둔다.
  실제 일괄 적용 23건을 검증하려면 공용 정규화 구현이 필요하다. SQL로 값을 채워 우회하지 않는다.
- Java 검사는 실제 Loader/Mock Adapter/BankTransactionNormalizer를 호출한다. 서비스 HTTP·DB 적재,
  일괄 저장·되돌리기·Twin/Engine/FE 전체 흐름을 완료했다는 의미는 아니다.
- Seed 생성/재현성과 실제 전체 인수는 별도 완료 항목이다. API·DB·아키텍처 변경 없음.
