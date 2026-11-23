# S15P21A308-320 / AI-007 일반 거래 분류 검증

기준: Develop 8f9354c6에서 만든 fix/ai-general-transaction-classification-S15P21A308-320.
요구사항: FR-NORM-008·009·011·013. 사용자 승인된 일반 거래 확장 범위만 변경.

## 재현·원인
운영 화면 읽기에서 실수집 테스트 카페의 계좌 거래 10건, 로컬카페 역삼점의 POS 거래 93건이 미분류로 표시됨을 확인했다.
계좌 1원 인증 등은 거래 목적 근거가 없어 미분류 보존이 맞다. POS까지 UNKNOWN으로 정규화되며 AI는 반복 후보에만 연결되어 있었던 경로 누락을 확인했다.
운영 거래를 고치거나 샘플 수치를 성공 결과로 대체하지 않았다.

## 반영
- 신규 POS 매출 SALES/RULE, confidence=1, 사용자 미확정·현금 영향 false 유지. 변환 버전 2. 기존 원본 재처리는 INSERT 멱등으로 사용자 분류 보존.
- 일반 거래 TX-11 → Gateway 권한 확인 → Financial FIN-I37 → 필요할 때 AI-I06 general. 사용자/규칙 우선, 근거 부족 UNKNOWN, AI <0.60 미분류.
- 일반 용어만 AI에 전달. 원문·거래처·계좌·금액·식별자·가짜 반복 이력 미전달. 신뢰도 숫자 문자열 거절, 0.60 경계 Decimal 정밀도 보존.
- 제안은 읽기 전용, 원장·Twin 불변. AI 호출 뒤 근거 변경이면 409. 기존 분류 모달에서 제안/근거 확인 → 선택 → 기존 TX-02 확정.
- 기존 규칙 출처를 사용자 확정으로 잘못 표시하는 리뷰 발견 사항도 회귀 테스트 후 수정.

## 직접 실행한 검증
- Financial 57개, Gateway 26개: 실패/skip 0. Docker PostgreSQL + 실제 로컬 Financial HTTP 4건 포함.
- AI `pytest tests/test_general_classification.py tests/test_internal_ai.py -q`: 133개 통과.
- FE `vitest run src/features/transaction-review`: 26개 통과(제안 선택/명시 저장, 실패 후 수동 분류, UNKNOWN, 닫힌 모달의 늦은 응답 포함).
- 위 관련 테스트 합계 242개. 전체 저장소 테스트 수나 배포 인수 완료 수가 아니다.
- `tsc -b`, 변경 거래 분류 영역 `oxlint`, `vite build`, Financial/Gateway `bootJar` 통과. Vite의 기존 500kB 번들 크기 경고는 남음.
- POS 기대 SALES/실제 UNKNOWN, 일반 AI 경로 404, FE 제안 버튼 부재, 규칙 출처 USER_INPUT 오표시를 각각 실패로 확인한 뒤 수정·통과.
- 최종 `git diff --check` 통과(LF/CRLF 정규화 경고만 존재).

Java 실행은 Java 21 및 기존 로컬 UTF-8 소스/MS949 Gradle 인자 설정을 사용했다. 최초 Windows 한글 경로 ClassNotFound는 이 설정으로 해결 후 실제 테스트를 수행했다. 최종 실행은 `:financial-service:test --tests '*GeneralClassification*' --tests '*AiGeneralClassification*' --tests '*PosSaleNormalizerTest' --tests '*CashFlowEventWriterTest' --tests '*TransactionAuditTest' --tests '*ArchitectureRulesTest' :gateway-api:test --tests '*TransactionGatewayTest' :financial-service:bootJar :gateway-api:bootJar`.
과거 320 테스트 기록을 이번 결과로 재사용하지 않았다.

## 문서 정합성
FR-NORM·통합 요구사항·TX·Financial/AI 내부 계약·API 목록·정규화 매핑·화면 반영 기준·후속 Spec을 갱신했다.
고정 아키텍처는 변경하지 않았다. 신규 저장 테이블/컬럼·이벤트가 없어 ERD/schema-ownership/Event/마이그레이션은 변경하지 않았다. docs 아래 유지 중인 XLSX는 검색되지 않았다. 병합된 과거 Spec은 그대로 둔다.

## 검증 범위와 남은 것
- Docker PostgreSQL 및 실제 로컬 Financial HTTP를 사용한다. Gateway 테스트는 실제 HTTP 응답 서버를 이용한 계약 테스트다.
- AI 테스트는 기존 StructuredLlm 어댑터의 테스트 대역을 이용한 계약 검증이다. 실제 외부 LLM 품질/운영 브라우저의 배포 이후 전체 경로까지 검증했다는 의미가 아니다.
- 프론트는 실제 공개 URL을 호출하도록 연결했고 UI 동작은 컴포넌트 테스트로 확인했다. 이번 변경의 브라우저 픽셀 인수는 수행하지 않았다.
- 기존 미분류 운영 자료는 일괄 수정하지 않았다. 기존 거래는 배포 후 분류창의 제안 요청과 사용자 저장이 필요하다.
- 구현 검증 시점에는 커밋·푸시하지 않았으며, 후속 사용자 요청으로 구현·검증 문서를 함께 커밋·푸시한다. 배포·Jira 상태 변경은 수행하지 않았다. 320은 원래 Done이며 이번은 승인된 후속 확장이다.

## 커밋·푸시 사전 확인

2026-09-21 원격 fetch 후 HEAD와 origin/Develop은 모두 8f9354c6(좌/우 0/0). 직전 검증 이후 코드 변경 없음. 추가 병합 없이 36개 작업 파일만 발행한다. 실제 푸시 결과와 MR 본문은 저장소 밖 인계 파일에 기록한다.
