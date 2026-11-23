# AI-007 탐지·저장·AI 분류 연결 검증

## 범위와 기준

- 작업: S15P21A308-320, `feature/ai-transaction-classification-S15P21A308-320`
- 수정 시작점: `1783d81028baad3393c8df58d730f508e1390da1`
- 사용자 승인: AI 내부 결함 보완뿐 아니라 수집 거래 → 기존 탐지 엔진 → 후보·근거 저장 → AI 분류 연결 포함. 커밋·푸시 허용, MR 병합·배포는 제외.
- [후속 계획](../specs/2026-09-18-ai320-review-fix-plan.md), [기능 Spec](../specs/2026-09-18-ai-transaction-classification.md)
- 후속 사용자 승인으로 Develop `f3e262ba`를 로컬 통합했다. 코드 충돌 없이 온보딩 수정과 V27 반영 테이블 수 회귀 보정을 보존했다. 최종 검증은 통합된 파일 기준이다.
- 최종 확인 중 추가된 Develop `ce09c0da`도 충돌 없이 통합했다. 새 프런트 통합 테스트 4파일과 검증 문서만 추가됐으며 backend/AI/Compose의 diff는 없었다. Financial·AI 최종 검증 대상 코드는 동일하고 FE 전체·타입·빌드는 통합 후 다시 통과했다.

## 검증 환경

Windows, JDK 21, Gradle 8.14.4, Docker Engine 29.8.0.
한글 경로의 기본 build 디렉터리에서는 컴파일 후 테스트 실행기가 모든 테스트 클래스를
`ClassNotFoundException`으로 읽지 못했다. 제품 테스트의 실패로 집계하지 않는다.
로컬 전용 Gradle init script로 영문 임시 build 경로와 테스트 heap 2GB를 지정하니
동일 브랜치의 `CandidateReviewTest`가 실행·통과했다. 저장소 build 설정은 변경하지 않았다.
Docker는 이미 실행 중이었으며 이번 작업에서는 재시작·소켓 이동·볼륨 변경을 하지 않았다.

첫 전체 실행은 1,999건 중 아키텍처 검사 1건만 실패했다. XML의 위반 7개는 모두
`BusinessCredentialRegressionTest`를 가리켰다. 임시 경로에 표준 `build/` 구획이 없어
ArchUnit의 `DO_NOT_INCLUDE_TESTS`가 테스트 클래스를 제외하지 못한 환경 문제였다.
임시 경로를 `.../ai320-review-build/financial-service/build`로 교정한 재실행은 1,999건 모두 통과했다.
제품 코드·아키텍처 검사 규칙을 완화하지 않았다.

## 직접 실행 기록

| 검증 | 결과 |
|---|---|
| 수정 전 `CandidateReviewTest` | 영문 임시 build 경로에서 통과 |
| 수정 전 반복 후보 FE 테스트 | 3파일 27건 통과 |
| AI 서비스 전체 `pytest -q -p no:cacheprovider` | 최종 신뢰도 회귀 추가 후 254건 통과. 실제 외부 LLM 미호출 |
| 리뷰 결함 회귀 및 탐지 연결 | 집중 41건 통과 후 부분 사용자 결정 회귀를 추가해 최종 파이프라인 13건 통과. 두 실행은 중복되므로 합산하지 않음 |
| FE 집중 / 최종 전체 | 43건 / 최신 Develop 통합 후 104파일 1,221건 통과 |
| FE 타입·변경 파일 lint·프로덕션 빌드 | 통과. 기존 500kB 초과 청크 경고 있음 |
| Financial 최종 전체 / bootJar | 신뢰도 경계 보완 후 2,010건 통과, 실패·오류·건너뜀 0. ArchUnit 5건 포함. 빌드 통과 |
| Gateway 반복 후보 회귀 / bootJar | 12건 통과, 실패·오류·건너뜀 0. 빌드 통과 |
| 탐지·저장·AI 연결 독립 리뷰 | 요구사항 준수·품질 승인. 차단 지적 없음; 급여 근거 설명 주석 1건 보완 |
| FE 독립 리뷰 | 요구사항 준수·품질 승인, 차단 지적 없음 |
| 문서 JSON 예시 | 24블록 파싱 통과. 전체 필수 필드/의미 검증과는 구분 |

집중 회귀는 경고 소실·신뢰도 오류 수용·안전 문맥 누락·수집 후 후보 미생성·사용자 결정 덮어쓰기의
실패를 먼저 확인하고 보완했다. `SyncJobWorkerTest`는 실제 수집 Worker·정규화·탐지·후보/근거 저장·REC 조회를
이어 검증한다. 경계의 금융 제공자와 LLM 응답만 테스트 대역이며 PostgreSQL·Redis는 Testcontainers로 실행했다.

FE 전체 실행에는 이번 변경 밖의 BankAccounts/온보딩/사업장 선택 등의 `act(...)` 경고와
jsdom `scrollTo` 미구현 메시지가 있었다. 테스트 실패는 없지만 경고 없는 실행이라고 보고하지 않는다.
Java 실행의 JDK 클래스 공유 경고·기존 deprecated API 컴파일 안내도 제품 오류와 구분한다.

## 최종 리뷰 보완

전체 브랜치 독립 리뷰에서 P2 3건을 확인해 하나의 수정 묶음으로 보완했다.

1. AI 응답의 `true`/`false`/숫자 문자열이 숫자로 변환되지 않도록 strict 숫자 검증을 적용했다. AI 라우트의 4개 실패를 재현한 뒤 내부 AI 130건이 통과했다.
2. Financial은 실제 HTTP 숫자를 `BigDecimal`로 읽고 숫자 토큰만 허용한다. 기존 소수 4자리 저장 정밀도로 버릴 때 값을 올리지 않아 `0.59999`·`0.84999`가 임계값을 넘지 않는다. 원문 숫자 정밀도를 유지해 이진 부동소수점의 선행 반올림도 피한다. HTTP→서비스→DB 분류·검토 사유를 검증하며, Java 집중 28건이 통과했다.
3. 로컬 `financial-batch`에도 AI 내부 주소를 전달했다. 로컬 Compose 파싱 결과에서 해당 키 존재와 AI health 의존성 미추가를 확인했다. 운영 Compose도 동일 주소 전달을 확인했으며 실제 컨테이너 배포는 하지 않았다.

첫 Java 경계 회귀는 10개 중 4개가 실패했고, 숫자 문자열 보완 회귀도 먼저 1개 실패를 확인했다.
수정 후 집중 검증을 통과했고 범위 제한 재리뷰에서 3건 모두 해결, 새 결함 없음으로 확인했다.
Financial 최종 전체 재실행은 7분 3초에 성공했고 2,010건이 통과했다.

최종 명령은 다음과 같다. Java의 `-I`는 위 환경 설명의 로컬 전용 init script이며 저장소에 포함하지 않는다.

```text
./gradlew.bat -I <local-ascii-build.init.gradle> :financial-service:test :financial-service:bootJar --offline --console=plain
./gradlew.bat -I <local-ascii-build.init.gradle> :gateway-api:test --tests '*RecurringCandidateGatewayTest' :gateway-api:bootJar --offline --console=plain
uv run --offline --python <Python 3.12> pytest -q -p no:cacheprovider
node node_modules/vitest/vitest.mjs run --reporter=dot
node node_modules/typescript/bin/tsc -b --pretty false
node node_modules/vite/bin/vite.js build
node node_modules/oxlint/bin/oxlint <변경한 recurring-review 5개 파일>
git diff --check
```

## 데이터·통합 검증 해석

- 테스트의 금융 제공자와 LLM 응답은 통제된 입력이다. 실제 외부 금융망·LLM의 정확도 또는 접근 성공을 입증하지 않는다.
- PostgreSQL 통합 테스트는 실제 DB 트랜잭션·잠금·저장 경계를 검증하며, 공유 배포 환경의 인수와 구분한다.
- SSAFY 계좌 어댑터는 현재 `counterpartyName`을 제공하지 않는다. 기존 탐지 엔진은 상대방이 없는 거래로 후보를 임의 구성하지 않는다. **연결 코드 구현이 모든 실제 거래의 자동 탐지 성공을 뜻하지 않는다.**
- AI 분류에는 허용 목록에서 추출한 일반 의미 특징이 필요하다. 자료가 없거나 AI가 실패하면 기존 미분류·수동 확인을 유지한다.
- AI 점수는 모델의 제안 신뢰도이며 검증된 정확도/확률이 아니다. 사용자 확인 전 Twin 확정값에 들어가지 않는다.
- 자동 Twin 갱신·ACTIVE 재평가 설정은 변경하지 않는다.

## 문서 대조

- FR-NORM-004~011·013, NFR-034, BR-004/013의 기존 요구를 구현한다. 새 요구사항 ID/제품 정책을 추가하지 않는다.
- REC-01의 AI 출처·신뢰도 표시와 PAYROLL 근거 출처 설명을 보완한다. 공개 필드·경로는 유지한다.
- AI-I06 Safe Context 및 FIN-I36 실패/호출 경계를 보완한다. REVIEW를 자체 승인으로 올리지 않는다.
- ERD·schema-ownership·Event: 기존 Financial 소유 테이블 사용, 새 컬럼/이벤트/타 서비스 DB 접근이 없어 변경하지 않는다.
- `docs/아키텍쳐_v2.html` 및 병합된 과거 Spec은 보존한다.

## 미실행/별도 인수

실제 외부 제공자 호출, 실제 LLM 분류 품질 평가, 공유 배포 환경, 원격 CI 성공,
최종 프로토타입과의 픽셀 단위 비교, MR Reviewer 승인·병합은 이번 로컬 검증과 별도다.
