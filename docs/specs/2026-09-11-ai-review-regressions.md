# 완료 AI 경로 후속 결함 수정

작성일: 2026-09-11
Jira: S15P21A308-429 (완료 AI 경로 후속 결함 4건, 관련 295/298/341)
근거 Requirement: FR-AI-010, FR-AI-019
관련 API: AI-06, AI-11, AI-15 및 AI 내부 요청 검증
관련 Event: 없음
이전 Spec: 2026-09-11-ai-regeneration-budget.md, 2026-09-11-ai-safety-policy-and-fallback.md, 2026-09-10-ai-boundary-validation.md
요구사항과 차이: 없음. 사용자 수정 요청에 따라 round2 F01~F04를 정정한다.
API 변경 여부: 없음
Event Contract 변경 여부: 없음

## 목표 및 구현 범위
- F01: 재생성 여부를 mismatched 목록과 독립적인 내부 boolean으로 보존한다. 기존 생성자 호환성을 유지하고 외부 HTTP payload에 필드를 추가하지 않는다.
- F02: 요청 오류 로그에는 오류 개수만 남긴다. 사용자 필드명/값은 기록하지 않는다.
- F03: 문장 종결부호를 기준으로 상품 권유를 검사한다. 숫자 사이 마침표(소수점·날짜)는 분리하지 않는다. 단순 줄바꿈은 의미 단절로 보지 않는다.
- F04: 세 경로에서 숫자 검증과 안전 검사를 함께 수행하고, 안전 위반이면 숫자 검증 결과도 남기되 즉시 폐기한다. 재생성하지 않는다.

## 제외 범위
미착수 기능, 의미 기반 금융 권유 모델 신설, 전면 문장 분석, 대화 저장, 배포·커밋·푸시.

## 핵심 설계
SafeContext의 재시도 flag는 HTTP 어댑터의 기존 isRetry() 분기를 유지한다. 복제된 코드의 parity를 유지한다. 정책의 적용 순서만 정정하며 판정 기준을 약화하지 않는다. 문장 경계는 한글/영문 종결부호를 대상으로 하고 정규식 정책의 의미 판정 한계는 유지된다. 트랜잭션·동시성·멱등성 변경 없음.

## API / DB / Event 영향
공개 및 내부 HTTP 스키마·DB·Event 변경 없음. Java 내부 record 구성요소만 추가되며 어댑터는 기존 명시적 payload 조립을 유지한다.

## 예외 상황
코드 없는 재생성도 짧은 timeout과 수정 지시를 사용한다. 안전 위반과 숫자 오류가 동시에 있어도 한 번만 생성한다. 알 수 없는 요청 필드명은 로그에 남기지 않는다.

## 테스트 기준
- F01: `SafeContextRetryFlagTest`(Simulation 세 Context), `DiagnosticsSummaryServiceTest > Safe Context` 의 빈 코드 재생성과 record 구성요소·타입, 어댑터 두 곳(`AiServiceSummaryGeneratorTest`, `AiServiceClientContractTest`)의 수정 지시 전송·`retry` 미전송, 그리고 로컬 HTTP 서버로 재생성 읽기 상한이 10초임을 실측.
- F02: `TestErrorBoundary::test_input_error_does_not_log_field_name` — 400 유지, 합성 필드명 로그 미노출, 오류 개수만 기록.
- F03: 두 서비스 `SafetyPolicyGuardTest` — 문단·소수점·날짜 통과, 줄바꿈 권유·문단 내 권유 폐기.
- F04: 세 서비스 `simultaneousMismatchAndSafetyIsNotRetried` — 생성기 호출 1회, `DISCARDED`, 안전 안내, 숫자 불일치 보존.
- 신규 테스트를 제품 수정 전 상태에서 먼저 실패시킨다. 기존 백엔드·AI 회귀와 contract parity 를 함께 실행한다. 실제 결과는 round2 검토 기록에 연결한다.
