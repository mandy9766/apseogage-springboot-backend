# 반복·일회성 탐지 확인 화면 — FE-006

작성일: 2026-09-14
Jira: S15P21A308-247 (Sprint 3)
상태: REC-01~03 공개 Gateway 연동 완료 · TX 범위 변경·일회성 확정은 후속
분기 기준: origin/Develop ed61a16 (S15P21A308-438 머지 포함)

## 근거 Requirement

- FR-NORM-008: 사용자 확정 분류 우선.
- FR-NORM-009: 미분류를 임의 분류하거나 숨기지 않는다.
- FR-NORM-010: 단건/같은 거래처 적용 범위 확인 및 되돌리기.
- FR-NORM-012: 반복비/일회성 확인·수정, 과거 거래 보존.
- FR-NORM-013: 미분류·낮은 신뢰도 우선 노출, 유입·유출 조회.
- BR-004: 사용자 확정이 Rule·AI 추정보다 우선.
- 정본: docs/requirements/FR-NORM.md, BR.md 및 FRONTEND_PROTOTYPE_CONTRACT.md의 FE-006 행.

관련 API: REC-01~03. 거래별 범위 적용은 TX-01~05 후속 연동 의존성.
관련 Event: 없음. 프런트가 이벤트를 발행하지 않는다.
이전 Spec: 2026-09-09-recurring-detection-and-classification.md,
2026-09-10-recurring-candidate-storage-and-review-api.md (연계 백엔드 설계, 수정하지 않음).
요구사항과 차이: 아래 계약 공백이 해소되기 전 FE-006 전체 완료로 보고하지 않는다.
API 변경 여부: 이번 프런트 착수 단계에서 없음. 일회성/거래 범위 계약 보완은 별도 확인 필요.
Event Contract 변경 여부: 없음.

## 목표

기존 ClassifyModal·TwinReport 안에서 반복 후보와 탐지 근거를 확인하고,
사용자의 명시적인 저장 동작으로만 확인·수정·제외한다.
API 미연결 상태를 실제 저장 성공으로 표시하지 않는다.

## 현재 코드와 화면 기준

- frontend/src/pages/ui/onboarding.tsx의 ClassifyModal은 LF_DATA 예시를 읽고,
  두 저장 버튼이 모두 onClose만 호출한다. TwinReport 역시 LF_DATA 기반이다.
- frontend/src/app/prototype/PrototypeV7App.tsx가 모달 진입을 연결한다.
- 디자인 정본: C:/Users/SSAFY/Downloads/앞서가게 프로토타입 (오프라인).html.
  해당 원본의 내장 소스와 이식된 화면 소스를 대조하며 새 페이지를 만들지 않는다.
- 모달: 폭 620px, 안내 → 거래처/최근 거래 요약 → 분류 선택 → 직접 입력 순서.
  본문 세로 간격 16px, 선택 항목 간격 8px, 하단 두 버튼 동일 폭·간격 8px.
  제목/본문/금액 폰트와 선택 테두리는 기존 CSS 변수 및 컴포넌트를 유지한다.
- TwinReport: summary/review 두 단계, 기존 헤더·유입/유출 그룹·펼침 거래 행을 유지한다.
  summary의 3열 수치와 1.4fr:1fr 그래프 배치를 새 KPI로 대체하지 않는다.
  좁은 화면과 키보드 검수는 구현 후 별도 수행하며 현재 시각 검수 완료를 주장하지 않는다.

## 구현 범위

1. frontend/src/features/recurring-review/에 계약 타입, 조회/저장 adapter, 상태 처리와 테스트를 둔다.
2. 공통 API client를 통해 REC-01 조회, REC-02 확인·수정·제외, REC-03 선택 후보 일괄 확인·제외를 연결한다.
3. 탐지값(suggestedCategory/averageAmount)과 확정값(confirmedCategory/confirmedAmount/label)을 분리 표시한다.
4. needsReview/reviewReason와 서버 정렬·페이지 계약을 사용한다. 한 페이지 정렬을 전체 정렬로 가장하지 않는다.
5. 로딩·빈 결과·인증/권한 오류·재시도·저장 중·저장 실패·재조회 실패 상태를 제공한다.
6. Mock adapter는 테스트 또는 명시적인 시연 환경에만 주입한다. 실 API 실패 시 Mock으로 자동 전환하지 않는다.

## 핵심 설계

- 조회 키에 businessId/storeId/필터/페이지를 포함한다. 문맥이 없으면 호출하지 않고 안내한다.
- 문맥 변경 시 선택·모달 초안을 초기화하고 이전 요청의 늦은 응답을 새 매장에 적용하지 않는다.
- 후보를 열거나 기본 선택값을 표시하는 것만으로 확정하지 않는다.
- 수정 입력은 계약 enum, 원 단위 안전한 정수, 명칭 최대 100자를 검증한다.
- REC-03은 명시적으로 선택한 후보만, 최대 100건, CONFIRMED/EXCLUDED만 전송한다.
  후보 일괄 확인과 같은 거래처의 거래 전체 변경은 서로 다른 연산이다.
- 저장 중 중복 제출을 차단한다. 네트워크 오류의 변경 요청을 자동 재전송하지 않는다.
- 성공 후 조회를 갱신한다. 저장 성공 뒤 재조회 실패는 저장 실패와 구분해 안내한다.
- 409는 현재 상태를 재조회하고 사용자 판단을 받는다. 자동 덮어쓰기하지 않는다.
- twinRebuildRequired는 기준선이 낡았다는 표시이며 Twin 재생성 완료·직접 실행으로 해석하지 않는다.
- 금액·직원 수·탐지 근거를 프런트에서 추정하거나 LLM으로 생성하지 않는다.

## 계약 공백 및 완료 의존성

| 항목 | 확인 결과와 처리 |
| --- | --- |
| 공개 라우팅 | `S15P21A308-438`이 REC-01~03 Gateway 공개 경로를 구현·머지했다. 화면은 `/api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates`만 호출하며 `/internal/**`를 직접 호출하지 않는다. 배포 환경 Gateway·Financial E2E는 별도 검증이 필요하다. |
| 사업장/매장 문맥 | 실제 로그인 사용자와 useSelectedBusiness의 businessId를 사용하고 BIZ-04에서 해당 사업장의 primaryStoreId를 찾는다. 없으면 호출하지 않는다. 데모 ID는 사용하지 않는다. |
| 일회성 확정 | REC-02에는 status/category/amount/frequency/endsAt/label만 있고 isOneTime이 없다. EXCLUDED를 일회성 확정이라고 표기하지 않는다. 명시 계약 및 기준선 반영 확인이 필요하다. |
| 이번 거래만/모두 변경 | 거래 범위 변경은 426 TX 계약과 Gateway 연결이 필요하다. 후보 ID를 거래 ID처럼 사용하지 않는다. 미연동 CTA는 비활성 사유를 표시한다. |
| 되돌리기 | 후보 확인을 초기 상태로 되돌리는 계약은 별도 확인 필요. 로컬 상태만 되돌려 서버 저장이 취소됐다고 표시하지 않는다. |

REC 기반 후보 확인부터 구현하는 순서를 제안한다. 위 공백은 요구사항 제외나 완료 처리 근거가 아니다.

## 제외 범위

- 보류된 426 코드·마이그레이션·미완료 병합의 수정 또는 복사.
- 탐지 알고리즘/GMS·LLM 연결, 정규화·Twin 계산, Gateway 기능의 임의 추가.
- 무관한 summary 데이터 실연동, 화면 재설계, 샘플 금융 수치 생성.

## API / DB / Event 영향

- 공개 계약은 docs/api-spec/endpoints/rec.md를 사용한다. REC-01~03은 `S15P21A308-438` 머지로 `구현됨` 상태이며, 이 작업은 해당 계약을 변경하지 않는다.
- DB/Migration/Event 변경 없음. 426의 미커밋 계약을 Develop에 이미 있는 것으로 간주하지 않는다.

## 예외 상황 및 테스트 기준

- 미확정 후보 최초 표시·모달 열기·닫기: 저장 API 호출 0건.
- 확인/수정/제외 성공 및 실패, 실패 시 초안 유지·재시도 가능.
- 서버 확정값 우선 표시, 미분류 보존, 금액 0/음수/소수/안전 정수 범위 및 enum 경계 검증.
- 일괄 0건/100건/101건, 중복 클릭, 다른 페이지 후보의 암묵적 포함 방지.
- 401/403/404/409/5xx/네트워크 오류, 저장 성공 후 재조회 실패 구분.
- 매장 전환 후 이전 응답 무시, 후보 선택 초기화.
- 미연동 CTA가 성공처럼 동작하지 않음, Mock이 운영 실패를 가리지 않음.
- 키보드 포커스·닫기·라벨·오류 안내, 데스크톱 및 좁은 화면 시각 대조.
- 실행 예정: frontend에서 npm run typecheck, npm run lint, npm test, npm run build.
- 구현 및 검증 결과는 아래 기록을 따른다.

## 구현 결과 (2026-09-15)

- 사용자가 REC 기반 1차 구현 방향을 승인했다. 추천된 범위에서 구현했으며 아래 공백을 전체 완료로 처리하지 않는다.
- `features/recurring-review`에 공개 API adapter, 계약 모델, 후보 화면·Radix 모달, 문맥 연결을 구현했다.
- 기존 TwinReport의 review 단계에서 LF_DATA 예시 목록을 실제 후보 화면으로 교체했다. summary 예시 표시는 유지한다.
- 후보 API에는 거래 방향이 없어 유입/유출 전체 거래 그룹을 후보 분류로 추정하지 않는다. TX 조회·범위 수정 연결은 후속이다.
- ClassifyModal 원본은 거래 단위 변경용으로 남아 있다. 반복 후보 편집은 별도 typed 모달에서 처리하며 원본 거래 CTA를 REC 연산으로 대체하지 않는다.
- 선택 사업장·사용자의 BIZ-04 조회 결과에서 primaryStoreId를 연결한다. 매장이 없거나 문맥 조회 실패 시 후보 조회/저장을 하지 않는다.
- REC-03은 선택 후보와 Idempotency-Key를 전달하고 부분 실패를 표시한다. 같은 실패 요청의 수동 재시도는 키를 유지한다.
- 0원 수정 허용, 소수/음수/JS 안전 정수 초과 거부. 수신한 금액이 안전 정수가 아니면 표시하지 않고 조회 실패로 처리한다.
- 변경 요청의 인증 복구 자동 재전송을 차단했다. 저장 실패 시 입력을 유지하고, 저장 성공 후 재조회 실패를 별도로 알린다.
- 모달은 620px 상한, 모바일에서는 버튼을 세로 배치한다. 필터·페이지 변경 시 선택을 초기화하고 사업장/사용자 변경 시 모달과 비동기 결과를 분리한다.

### 검증 기록

- 타입 검사 및 프로덕션 빌드 통과. 빌드의 500kB 청크 크기 안내는 남아 있다.
- lint: 새 파일 경고 없음. 기존 SocialCallbackScreen의 hook dependency 경고 1건은 범위 밖이라 유지.
- `npm test`: 51파일 · 563건 통과. 신규 recurring-review 테스트 3파일 · 25건 포함. 실패/건너뜀 없음. `npm run typecheck`, `npm run lint`, `npm run build` 모두 종료 코드 0.
- 실제 브라우저에서 미연결 화면과 테스트 전용 픽스처 목록·모달을 확인했다. 390×844에서 페이지 가로폭 390px, 모달 좌우 16px, 하단 버튼 잘림 없음. Esc 후 진입 버튼 포커스 복원을 확인했다.
- 데스크톱 모달도 확인했지만 원본과 모든 상태의 픽셀 일치 검증은 완료하지 않았다.
- 시각 검수용 HTML/fixture는 제거했다. 운영 fallback이나 시연 저장 코드는 포함하지 않는다.
- `S15P21A308-438` 머지 뒤 공개 Gateway 경로와의 어댑터 정합을 재확인했다. `VALIDATION_ERROR`는 Gateway가 안전하게 전달한 구체 메시지를 화면에 표시한다.
- 438 병합 기준 재검증: recurring-review 대상 3파일 26건과 프런트 전체 55파일 620건이 통과했고, typecheck·lint도 통과했다. lint의 기존 `SocialCallbackScreen` hook dependency 경고 1건은 이 작업 범위 밖이다.
- 배포 환경에서 실제 Gateway/Financial을 함께 호출하는 저장 E2E, 일회성 확정, TX 단건/거래처 범위 수정 및 되돌리기는 여전히 미완료다.
