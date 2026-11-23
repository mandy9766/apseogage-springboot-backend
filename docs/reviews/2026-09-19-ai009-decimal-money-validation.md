# AI-009 소수·음수 금액 검증 보강

- 관련 업무: S15P21A308-298 / AI-009
- 요구사항: FR-AI-010, FR-AI-022
- 기준: Develop `a1e3848d`, 별도 `fix/ai-number-validation-S15P21A308-298` 작업 폴더
- 범위: 수정·검증 후 사용자 승인으로 작업 브랜치에 커밋·푸시. MR 머지·배포·Jira 상태 변경 없음.

## 원인과 수정

Financial·Simulation의 금액 정규식은 억·만 자리에 정수만 허용했다.
검색이 소수점 뒤에서 다시 시작되어 `1.5만원`을 `5만원`,
`-1.5억원`을 양수 `5억원`으로 추출했다.

1. 금액 후보 전체를 소비하고 전체 표기를 검증한다.
2. 억·만·원 각각의 소수점을 BigDecimal로 계산하고 전체 부호를 보존한다.
   `1.5만원 = 15000원`, `-1.5억원 = -150000000원`.
3. 잘못된 표기는 내부 `ExtractedFigure.valid=false`로 남겨 반드시 불일치로 센다.
   자리표시자 0은 확정 금액과 비교하거나 챗봇 인용으로 사용하지 않는다.
4. 쉼표·마침표로 구분된 정상 금액은 별개로 추출한다.
5. 기존 요약 폐기·확정 수치 유지 경로와 API 응답 구조는 유지한다.

내부 공통 코드만 양쪽에 동일하게 보강했다. DB·공개 HTTP 필드·화면 변경은 없다.
내부 API 문서의 금액 정규화 설명과 잘못된 동치 예시도 정정했다.

## 검증

- 기존 Financial 추출기·검증기 테스트: 수정 전 통과.
- 신규 소수·음수·잘못된 표기 테스트: 양쪽에서 각각 19건 중 17건 실패를 확인한 뒤 수정.
- 카드 요약 서비스: 기존 코드에서 잘못된 금액을 통과시키는 실패를 확인.
- 독립 리뷰에서 문장 부호 오탐 발견 → 양쪽 각각 3건 실패 확인 → 경계 보완.
- 최종 명령:

```text
gradle --offline --no-daemon --continue :financial-service:test --tests '*ai.summary.*' :simulation-service:test --tests '*ai.*'
```

- Financial 187건·Simulation 730건: 총 917건, 실패·오류·skip 0.
- 소수·음수 정규화, 이전 잘못된 suffix 값 거절, malformed와 정상 0 혼합,
  복합 금액·쉼표·문장 부호, 진단·카드 요약 폐기를 검증했다.
- 진단 폐기 시 headline/body는 기존 계약대로 null이며 확정 metrics는 남는다.
- `validate-ai-contract-parity.cjs`: 47개 공통 파일 정합 통과.
- `git diff --check`: 통과.
- 독립 리뷰 재검토: 기존 지적 해소, 추가 중요 지적 없음.

초기 실행 중 Gradle 필터를 마지막 task에만 지정해 Financial 전체가 실행됐고,
다음 실행과 결과 파일이 겹쳐 파일 잠금 오류가 발생했다. 해당 실행을 종료한 뒤
각 task에 필터를 명시해 순차 재실행했다. 위 수치는 최종 정상 종료한 실행의 XML 기준이다.

후속 커밋·푸시 전 `gradle --offline --no-daemon --continue test`는 7분 36초에 성공했다.
전체 결과 XML 5,111건(실패·오류·skip 0): Financial 2,126·Simulation 1,892건 실행,
Auth 446·Gateway 574·Notification 73건은 변경 없는 캐시 결과를 포함한다.
Jira #298의 실제 업무 범위도 조회해 확인했으며 기존 Done 상태는 수정하지 않았다.
푸시 전 최신 Develop은 `ea6d0428`로 기준보다 2커밋 앞선다. AI 코드 겹침은 없지만
`CURRENT_STATE.md` 상단에 양쪽 추가가 있어 병합 시 정리해야 한다. 별도 병합은 하지 않았다.

실제 LLM 호출, 배포 환경 E2E는 이번 검증 범위가 아니다.
지표의 의미 연결·날짜·비율 문법 전체에 대한 새 보장은 하지 않는다.

## 기존 MR 충돌 해결 후 검증

사용자 요청에 따라 Develop `ea6d0428`을 동일 작업 브랜치에 병합했다.
`docs/CURRENT_STATE.md`의 양쪽 추가 기록을 보존했고, 양쪽 기능 코드는 변경하지 않았다.
위의 '최신 Develop 통합 미실행'은 최초 푸시 당시 상태다.

```text
gradle --offline --no-daemon --continue :financial-service:test --tests '*ai.summary.*' --tests '*TwinVersionWriterTest' --tests '*ReconciliationCommandServiceTest' :simulation-service:test --tests '*ai.*'
```

병합 후 Financial 226건 실행·Simulation 730건 캐시 재사용으로 총 956건,
실패·오류·skip 0이며 1분 8초에 명령이 성공했다.
47개 공통 코드 정합·공백 오류·충돌 표시 제거도 확인했다.
병합 후 전체 백엔드 테스트는 다시 실행하지 않았으며 기존 MR 브랜치만 갱신한다.
