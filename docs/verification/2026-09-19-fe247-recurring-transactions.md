# 247 / FE-006 반복 후보 거래 수정 — 검증 기록

## 범위와 기준

- 기준 Develop: `e3c080c5`.
- 작업 브랜치: `feature/fe-recurring-transaction-actions-S15P21A308-247`.
- [승인 설계/계획](../specs/2026-09-19-recurring-transaction-actions-fe006.md).
- 변경: 근거 거래 정확 조회, 기존 거래 편집 재사용, 선택 거래 일회성 여부와 연결 후보 재확인.
- 제외: 과거 거래 삭제, 자동 재분석, 배포·외부 데이터 조작, 커밋·푸시·MR.

## 실행한 검증

| 단계 | 명령 / 확인 | 관찰 결과 |
| --- | --- | --- |
| 변경 전 프런트 기준 | `node node_modules/vitest/vitest.mjs run src/features/recurring-review src/features/transaction-review --reporter=dot` | 5개 파일·53건 통과 |
| DB 테스트 환경 | 로컬 Docker `version --format '{{.Server.Version}}'` | 29.8.0 응답. 재시작·초기화 없음 |
| 서버 실패 재현 | Financial HTTP/목록/Twin 및 Gateway 거래 테스트 | Financial 21건 중 4건, Gateway 24건 중 1건 의도한 실패 확인 후 구현 |
| 공유 후보 후속 실패 재현 | `TransactionTwinPropagationTest.oneTimeInvalidatesLinkedCandidatesPreservesHistoryAndRequiresExplicitReconfirmation` | 1건 실패: 공용 후보의 재확인 사유 누락. 수정 후 해당 회귀 통과 |
| 후속 DB 집중 검증 | Financial `TransactionTwinPropagationTest`, `RecurringCandidateDecisionTest`, `RecurringDetectionPipelineTest`, `FlywayMigrationTest`, `RecurringPatternStorageMigrationTest` + `bootJar` | 98건 통과·실패/오류/skip 0, 빌드 성공 |
| 공개 계약 생성 | Gateway `OpenApiSpecTest` 생성물 → `openapi-typescript` | `eventId`, `oneTime` 생성 타입 갱신 |
| 서버 전체 회귀·빌드 | `:financial-service:test :gateway-api:test :financial-service:bootJar :gateway-api:bootJar` | 성공(9분 23초). Financial 2,157건 재실행, Gateway 582건은 변경 없는 성공 결과 재사용. 합계 2,739건 실패·오류·skip 0. 두 빌드 성공 결과 재사용 |
| 문서 계약 | TX/REC/내부 Financial 및 신규 Spec·검증 문서 | JSON 예시 27개 파싱, 상대 링크 확인 통과 |
| 프런트 실패 재현 | 거래 API·반복 후보 UI | 42건 중 새 기능 관련 9건 실패 확인 후 구현 |
| 프런트 집중 회귀 | 거래 API/UI·반복 후보 API/UI/연결 | 5개 파일·70건 통과 |
| 타입·생성 계약 | `tsc -b`, `openapi-typescript` 재생성 | 타입 검사 성공, 재생성 전후 SHA 동일 |
| 린트·배포 빌드 | `oxlint`, `vite build` | 오류 0, 빌드 성공. 변경하지 않은 파일 경고 5개 및 번들 500kB 초과 경고 유지 |
| 최종 프런트 전체 | `vitest run --reporter=json --outputFile=../.superpowers/sdd/2026-09-19-recurring-transaction-actions-fe006/frontend-results-final.json` | 117개 파일·1,376건 통과, 실패·pending 0. `tsc -b`, `oxlint`, `vite build`도 재실행 성공 |
| 독립 작업별 리뷰 | 서버 및 프런트 각각 검토·지적 수정·재리뷰 | 서버 공용 후보 범위, 프런트 토큰 경합·정확 조회 중복·거래 식별 개선 후 승인 |
| 종합 리뷰·수정 재리뷰 | 전체 서버·화면·문서와 기존 호출 경로 검토 | 지연된 근거 조회 중 후보 편집이 겹치는 경합을 RED 재현 후 차단. 집중 82건 및 최종 전체 회귀 통과, 재리뷰 승인. 열린 Critical/Important 없음 |

Node는 기존 Codex 번들 Node를 사용한다. Java21은 기존 로컬 JDK를 사용하며 전역 설정을 바꾸지 않는다.
서버 명령은 저장소 루트에서 실행한다. 로컬 Gradle의 한글 경로 인식 때문에
`-Dorg.gradle.jvmargs=-Xmx1g -Duser.timezone=Asia/Seoul -Dfile.encoding=MS949`와 기존 UTF-8 컴파일 init script를 사용했다.
소스 인코딩·저장소 설정·전역 설정은 바꾸지 않았다.
첫 전체 프런트 실행은 기존 예정 거래 fixture의 `oneTime` 누락으로 1건 실패(1,371건 통과)했다.
fixture를 실제 계약에 맞춰 수정했고 strict 응답 검증은 유지했다. 리뷰 추가 회귀 3건도 먼저
실패를 확인한 뒤 수정했으며 최종 전체 실행에서 모두 통과했다.
기존 테스트의 jsdom `scrollTo` 미지원 출력이 남으며, 첫 전체 실행에는 기존 온보딩 `act` 경고도 있었다.
전체 변경의 최종 종합 리뷰와 수정 재리뷰도 완료했다.

## 최종 인수 체크

- [x] 오래된 근거 거래도 공개 ID로 정확히 재조회하며 다른 사업장·매장은 읽거나 수정하지 않는다.
- [x] 이번 거래·같은 거래처 변경은 기존 범위 확인·충돌 검증을 거친다.
- [x] 선택 거래만 일회성으로 처리하고 다른 거래·현금 효과·과거 Twin은 보존한다.
- [x] 연결 후보는 재확인 전 새 반복 기준선에서 제외되고 탐지·AI가 재확인 상태를 덮어쓰지 않는다.
- [x] EVIDENCE_CHANGED 후보는 유효 근거 없이 재확정하지 않으며 해당 후보의 일괄 확인도 거절한다.
- [x] 후속 일회성 결정을 기존 규칙 되돌리기가 덮어쓰지 않는다.
- [x] 실패·불명확 응답·중복 클릭·컨텍스트 전환·재조회 실패를 정직하게 표시한다.
- [x] 서버 계약·생성 타입·화면·문서가 일치한다.
- [x] 독립 리뷰 및 관련 회귀 테스트 완료.

## 변경하지 않는 문서와 이유

- `docs/아키텍쳐_v2.html`: 고정 아키텍처. Gateway→Financial 경계·DB 소유권 그대로다.
- `docs/event-contract.md`: 신규 이벤트·자동 Twin 갱신·자동 재평가 없음.
- 과거 병합 Spec·검증 이력: 당시 기록을 보존하고 이번 문서에 후속 범위를 기록한다.
- 활성 Excel 원본: 이 checkout의 docs에서 `.xlsx`·`.xls` 파일을 찾지 못했다.

## 남은 검증 / 한계

Financial 테스트는 실제 HTTP와 PostgreSQL/Redis fixture를 사용한다. Gateway 계약 테스트는
loopback Financial stub을 사용하므로 Nginx→Gateway→Financial 전체 E2E의 성공으로 표현하지 않는다.
별도 `baseline-e2e`, `local-node-contract`, 외부 쓰기 태그는 기본 서버 test의 포함 대상이 아니다.
프런트는 실제 API 클라이언트의 요청·응답 매핑 및 화면 동작 테스트로 검증했다.
브라우저 픽셀 인수와 실제 배포 Nginx를 통과하는 전체 흐름은 이번에 실행하지 않았다.
배포 서비스에서 테스트 계정 데이터를 바꾸거나 금융망을 호출하지 않는다.

작업 종료 전 로컬에 공유된 `origin/Develop` 참조는 `c81ea614`로 기준보다 4커밋 앞서 있다.
추가분은 #302 사용자 카드와 #419 인증 CI 변경이며 Financial migration은 여전히 V30까지다.
이번 검증은 `e3c080c5` 기반 작업본에 대한 결과다. 원격 갱신·병합을 실행하지 않았으며,
발행 단계에서 최신 Develop 재확인과 상태/프로토타입 문서 통합 검증이 필요하다.

## 승인된 발행·최신 Develop 통합

사용자가 커밋·푸시 및 최신 Develop 병합·충돌 정리·재검증을 승인했다.
구현과 검증 문서를 `f2c093d1`에 보존한 뒤 새로 조회한 Develop `d047a4ea`를 통합한다.
상태·프로토타입 문서 2곳의 추가 기록 충돌을 양쪽 모두 보존해 해결했다.
내부 Financial 명세는 자동 병합됐고 #289 시스템 인증 계약과 #247 거래 계약이 함께 남는다.
Financial V31 중복이나 소스 코드 충돌은 없었다. 자동 실행 설정·고정 아키텍처는 변경하지 않는다.

- 프런트 전체: `vitest run --reporter=json` 결과 119개 파일·1,380건 통과, 실패·pending 0.
- `tsc -b`, `oxlint`, `vite build` 재실행 성공. 기존 경고만 유지한다.
- 서버 명령: `:financial-service:test :gateway-api:test :simulation-service:test :financial-service:bootJar :gateway-api:bootJar :simulation-service:bootJar`.
- 서버 결과: 9분 16초 성공. Financial 2,162건·Simulation 1,917건 재실행, Gateway 582건은 변경 없는 성공 결과 재사용. 합계 4,661건 실패·오류·skip 0. 세 bootJar 성공.
- 기존 테스트의 deprecated API 및 JVM 클래스 공유 경고는 유지되며 새로운 실패는 없다.
- 푸시 직전 fetch에서 Develop `d047a4ea` 유지 확인. 병합한 내용과 동일하다.
- 실제 원격 MR 생성·병합·배포·금융망 호출은 이번 발행 범위가 아니다.
