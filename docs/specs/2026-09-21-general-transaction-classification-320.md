# S15P21A308-320 / AI-007 일반 거래 분류 후속

2026-09-21 사용자 승인: 일반 거래까지 계약 보완 후 구현.
요구사항 FR-NORM-008·009·011·013. 기존 반복 후보 전용 Spec의 제외 범위를 이번 후속에서 확장한다.

## 결정
- Financial 소유 원장·규칙, AI Service의 비식별 제안, Gateway 인증/사업장 권한 경계를 유지한다.
- 신규 POS_SALE은 SALES/RULE(신뢰도 1)로 정규화하되 사용자 확정은 false, 확인 필요 상태다. affects_cash_balance=false, 삽입 멱등·기존 사용자 변경 보존.
- 기존 POS 및 일반 계좌 거래는 기존 분류 대화상자의 명시적 제안 요청으로 처리한다. 원장 조회만으로 LLM을 호출하거나 일괄 갱신하지 않는다.
- TX-11 POST /businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/classification-suggestion, 본문 없음. 내부는 동일 suffix의 /internal/stores/{storeId} 경로(FIN-I37).
- 응답: transactionId, category(기존 TX 12종), confidence(0..1), source(MERCHANT_RULE/AI_INTERPRETED/UNCLASSIFIED/USER_INPUT), reason(1..500), needsConfirmation=true. 읽기 전용 제안이며 확정은 기존 TX-02.
- Financial은 해당 사업장·매장의 관측 BANK_TRANSACTION/POS_SALE만 조회. 사용자 확정·규칙 소유 거래는 기존 분류를 존중한다. 요청 중 상태 변경은 409 CLASSIFICATION_SCOPE_CHANGED.
- POS 출처 규칙과 명확한 방향/일반 용어 규칙을 우선 적용한다. 의미 근거 없음은 UNKNOWN 유지. 금액·반복 횟수·거래처 실명을 추론 근거로 지어내지 않는다.
- AI-I06에 /transaction-classifications/general 하위 경로를 추가한다. 기존 반복 후보 요청/응답은 그대로 둔다. 일반 요청에는 direction, memoKeywords(고정 허용 어휘만)가 들어간다. 원문·이름·계좌·금액·ID는 보내지 않는다.
- AI confidence<0.60 또는 UNKNOWN은 미분류, 0.60~0.85는 낮은 신뢰도, 그 이상도 사용자 확인 전 확정하지 않는다. 실패는 오류로 안내하고 수동 분류는 계속 가능하다. 자동 재시도하지 않는다.
- 제안은 DB에 저장하지 않아 스키마·마이그레이션·이벤트 변경이 없다. 기존 Twin·운영 자료 일괄 보정 없음.
- 기존 화면/분류 버튼 유지. 제안·근거·선택 버튼만 기존 모달 안에 추가한다. 제안을 선택해도 저장 전에는 원장에 적용하지 않는다.

## 구현·검증 계획
1. POS 회귀 테스트 실패 확인 → 출처 분류 적용, mapping version 증가.
2. 일반 분류 정책·비식별 AI 계약의 실패 테스트 → Financial 조회/제안과 AI 구현.
3. Gateway 권한/응답 검증 및 기존 FE 모달 실제 공개 API 연결.
4. 낮은 근거·오류·권한·사용자 확정·지연 응답 테스트 및 관련 전체 검증. 실행 결과를 검증 문서에 기록.
5. 최종 diff 검토. 커밋·푸시·배포는 이번 승인에 포함되지 않는다.

## 실행 결과

구현·관련 테스트·최종 검토 완료. 출처 오표시 리뷰 항목은 실패 테스트 후 수정했다.
[직접 실행한 검증 및 한계](../verification/2026-09-21-ai320-general-classification.md)를 따른다.
프론트 제안 조회는 자동 실행 대신 명시적 단건 요청으로 정했다. 사용자가 보지 않은 거래의 분류/LLM 호출을 방지하며 기존 미분류도 같은 경로로 처리하기 위한 결정이다.
