# S15P21A308-290 / BE-045 — 알림 구현·연결 검증

상태: 승인된 A/B/C 구현·연결 및 최신 Develop 병합 후 발행 검증 완료 (2026-09-15 15:42 KST). 아래 구현 경계는 유지한다.
선행 S15P21A308-411 A/B/C 사용자 승인, FR-ALERT-001~011 및 [구현 계획](../specs/2026-09-15-notification-be045-plan.md)을 따른다.
브랜치 `feature/be-notification-alerts-S15P21A308-290`. 최초 구현 기준 `66d14ab`, 최종 병합 대상 Develop `037358d`. 발행 전 검증과 이전 구현 이력을 구분한다.

## 2026-09-15 15:42 KST · 커밋·로컬 병합 후 최종 검증

사용자가 S15P21A308-290 / BE-045 커밋·푸시 및 최신 Develop/411 문서의 로컬 병합을 승인했다.
원본 61개 변경을 별도로 보존하고 구현 커밋 `1b6b321`을 만든 뒤, 최신 Develop `ed61a16`을 포함한
411 문서 `c93c950`을 병합했다(`5889409`). 문서 7개의 충돌만 해결했으며 코드 충돌은 없었다.
411 Spec·검증 기록은 발행본을 그대로 유지하고 290 구현·신규 DDL·검증 링크와 두 작업의 이력을 함께 보존했다.
푸시 직전 다시 fetch하여 411·반복 거래 프론트가 합쳐진 Develop `037358d`를 확인하고 추가 로컬 병합했다.
두 번째 병합에는 충돌이 없었고 backend·Compose·생성 타입은 직전 검증 상태와 동일했다.

이번 요청에서 직접 실행한 최종 결과:

| 항목 | 결과 |
|---|---|
| Notification | 전체 8 suites / 73 tests, 실패·오류·생략 0 |
| Gateway | 전체 30 suites / 308 tests, 실패·오류·생략 0. ALT 66개와 최신 REC 경로·OpenAPI·ArchUnit 포함 |
| 공통 오류 | Auth/Financial/Simulation 각각 CommonErrorContractTest 26개, 78개 통과. 각 서비스 전체 테스트라는 뜻이 아님 |
| 백엔드 빌드 | Notification·Gateway bootJar 성공. Java 21 + Docker Testcontainers, 총 28 tasks 실행 / 1분 36초 |
| 최종 프론트 | 두 번째 최신화 후 56 files / 637 tests 통과(18.14초), 타입 검사·빌드 성공 |
| 린트 | 오류 0, 경고 2: 기존 SocialCallbackScreen exhaustive-deps와 AlertCards 페이지 보정 effect의 set-state-in-effect. 앞선 구현 기록의 경고 1건과 구분 |
| 생성 타입 | 병합된 실제 Gateway OpenAPI로 재생성. REC 경로 추가에 따른 operation ID 이동까지 반영하고 출력 SHA `2321f28c139fc4bc3da80f16b2929e471e41201f982d1a0bcb6cb08920f1d1dc` 일치 |
| 실제 HTTP | 새 Gateway JAR를 검증용 프로세스에만 적용해 실제 Auth/Notification의 기본·명시적·범위 밖 페이지, 상세, 기존 동의 조회 5개 통과. 실행 사본과 빌드 JAR SHA 일치 |
| 설정·문서 | Compose local/prod 기본값·override 4가지, 계약 JSON 25개·주요 상대 링크 14개·ALT 상태 매핑·공통 코드 parity 46개 통과 |
| 보호 범위 | 고정 아키텍처·Notification V1 보존. ERD 정의 74개 유지. 원래 418의 HEAD/status/20개 파일 해시와 ai.zip 보존 |

병합 전 전체 실행은 Notification 73개·Gateway 296개·프론트 610개였고, 첫 병합 후 프론트는 611개였다.
이는 최종 637개와 중복되는 단계별 실행이며 합산하지 않는다. 마지막 프론트 최신화가 backend를 바꾸지 않은 것은 diff로 확인했다.
이 요청에서는 기존 Kafka/Redis 장애·재시작·브라우저 전체 시나리오와 빈 DB ERD 적용을 다시 실행하지 않았다.
아래 15:00 이전 기록은 이전 구현 단계의 증거이며 이번 재실행으로 표시하지 않는다.

stage 검사에서 새 Gateway 테스트 파일 끝의 빈 줄 1개를 제거했다. Git commit-msg의 자동 Jira 접두사 도우미가
현재 Windows 실행 환경에서 grep/head를 찾지 못했지만 커밋은 성공했다. 이 도우미는 테스트/보안 검증 훅이 아니며,
세 커밋 제목의 올바른 Jira 접두사는 별도로 검사한다. 훅·전역 Git 설정은 바꾸지 않았다.
최종 빌드에는 기존 500kB 초과 번들 경고(약 951kB JS), 테스트 act/scrollTo 및 JDK 안내가 남아 있다.
실제 Jira 290의 BE-045 업무·담당 jaemyungp47·기존 Done 상태를 읽기 확인했고 상태를 변경하지 않았다.
원격 Pipeline·공유 배포·실제 금융망/PortOne·Engine 전체 실행은 검증하지 않았으며 MR 생성·원격 병합은 하지 않는다.
구현 경계는 아래와 동일하다. 푸시는 이 브랜치에만 수행하며 원격 SHA 확인 결과는 MR 인계 파일에 남긴다.

## 15:00까지의 구현 단계 검증 이력

| 항목 | 실행·결과 |
|---|---|
| Notification 기존 기준선 | 구현 전 42개 테스트 통과. 이후 73개와 중복 합산하지 않음 |
| Notification 구현 검증 | Java 21 + PostgreSQL/Kafka Testcontainers. `:notification-service:test :notification-service:bootJar --rerun-tasks` 48초, 8 suites / 73 tests, 실패·오류·생략 0. 테스트 XML 재집계 일치 |
| Auth 실행 파일 | `:auth-service:bootJar --rerun-tasks --no-build-cache`, 4초 성공. Auth 테스트를 다시 실행했다는 뜻이 아님 |
| Gateway | `:gateway-api:test :gateway-api:bootJar --rerun-tasks --no-build-cache`, 48초 성공. 29 suites / 293 tests, 실패·오류·생략 0. 알림 transport 63개와 OpenAPI 포함 |
| 공통 오류 회귀 | Auth/Financial/Simulation/Notification 각각 `CommonErrorContractTest` 26개, 총 104개 통과. Notification 전체 73개에 포함된 공통 테스트와 중복 합산하지 않음. 이 실행이 각 모듈의 XML을 대상 suite만으로 갱신함 |
| 계약 코드 parity | `node docs/reviews/tools/validate-ai-contract-parity.cjs`: 선택 파일 46개 일치. 서비스별 ErrorCode 전체는 원래 다르며 새 ALERT_NOT_FOUND 선언의 status/message만 5개 동일 확인 |
| Compose | 합성 변수와 `--profile all`로 local/prod 설정 조회. Notification 주소 기본값·override 4개 조합 통과. 배포는 하지 않음 |
| 프론트 | 14:24 전체 53 files / 607 tests 통과(알림 집중 14개 포함), 타입 검사·빌드 통과. 린트는 오류 0/기존 경고 1개. 실제 Gateway OpenAPI로 타입 생성 및 재생성 SHA 동일 |
| 프론트 리뷰 보완 | 14:31 마지막 페이지의 읽음 처리로 전체 페이지 수가 줄어드는 문제 3건 실패 재현. 벨/카드의 페이지 범위를 보정한 뒤 14:32 알림 집중 17개와 타입 검사 통과. 전체 610개를 재실행했다는 뜻이 아님 |
| 격리 실제 실행 | 별도 PostgreSQL 17.11·Redis 7.4.11·Kafka 4.1.2 및 Auth/Notification/Gateway 실행. 실제 로그인과 공개 API 응답 확인 |
| ERD | 격리 컨테이너의 새 빈 DB `be290_erd`에 전체 SQL 적용 성공. core 12 / financial 31 / simulation 21 / notification 10 = 74개 |
| 계약 문서 | JSON 예시 25개 파싱, 주요 상대 파일 링크 16개, ALT-01~06 READY 및 ALT-07 REVIEW 구분 통과 |
| 보호 파일 | 고정 아키텍처·Notification V1을 HEAD와 줄바꿈 정규화 비교하여 동일 확인 |
| 최종 리뷰 보완 | Gateway 페이지 불일치 RED 65개 중 2개 실패 → GREEN 알림 transport 66개 통과(18초). Notification 단일 잘못된 헤더의 파서 mutation RED 1개 실패 → 원래 파서 복원 후 GREEN 1개 통과(22초). 실패·오류·생략 0, Gateway bootJar 4초 성공. 기존 전체 실행 건수와 합산하지 않음 |

서비스 검증은 HTTP MockMvc + 실제 PostgreSQL, 실제 Kafka Consumer, Redis 실패/commit 이후 호출 테스트를 포함한다.
동의 철회/첫 설정 동시 요청, 사용자·사업장 격리, 읽음 시각/cutoff, 실제 운영 정책과 변경 이력, 재시작/24시간 경계,
rollback 후 재시도, 필수 source 검증 및 nullable 값의 생략 처리를 확인했다.

### 실제 공개 HTTP·장애 검증

전용 합성 계정으로 Gateway 로그인 후 호출했으며 테스트 대역을 Gateway 뒤에 두지 않았다.
합성 `SCENARIO_RISK_CHANGED`를 실제 Kafka에 발행하고 Notification이 실제 PostgreSQL에 저장한 응답을 확인했다.
이는 Simulation Engine 전체 실행이나 외부 금융망·운영 배포의 검증은 아니다.

- 공개 API **14개 검증**: 미로그인 401, 실제 로그인 2명, 미설정 false/null 및 GET 무저장,
  미동의 수신 없음, 사용자·사업장별 동의와 동일 값 멱등, 미지원 설정/잘못된 타입 400,
  실제 알림 상세의 3개 변화/규칙 스냅샷, 위조 문맥 헤더 무시·권한 격리,
  필터와 독립된 unreadCount, 단건 읽음 시각 보존/개인 격리, 엄격한 전체 읽음 cutoff,
  envelope/source dedup·쿨다운, 철회 수신 억제, 재동의 시 과거 알림 미발송.
- 본인인증 미완료 403을 별도 확인한 뒤 전용 DB에 합성 CI 기록을 준비했다. 실제 PortOne 인증을 완료했다는 뜻이 아니다.
- 실제 Redis **4개 검증**: commit 후 TTL, 해당 캐시 키 유실 시 PostgreSQL 쿨다운 유지,
  전용 Redis 중단 중 수신 2건 commit, Redis 재시작 후 공개 목록 복구.
- 실제 Notification 프로세스 중단/재시작 **3개 검증**: GET/PUT의 503과 가짜 빈 목록/성공 없음,
  재시작 전후 목록·읽음·근거 스냅샷 일치, 재접속 후 같은 시나리오 새 Twin 이벤트의 쿨다운 유지.
- 브라우저 **10개 확인**: 실제 로그인/사업장 선택, 실제 목록 2건/미확인 1건, 상세의 변화 3개 및 읽음 후 벨/목록 0건 동기화,
  동의 true→false 저장/재조회, 사업장2의 미동의 설정, 빈 목록/이전 사업장 알림 제거, 실제 장애 시 저장 실패·false 유지,
  목록 장애 후 실제 재시도 복구, 벨의 확인함 탭에서 두 번째 시각의 알림 상세 선택, 최종 카드/상세 시각 배치.
  추가한 클라이언트의 `/api/v1` 중복 접두사는 실패하는 URL 회귀 테스트와 함께 수정한 뒤 실제 응답을 확인했다.
  앞선 일시적인 화면 오류를 서비스 정상 응답으로 보고하지 않았다.
  원본과 동일한 두 열 카드·요약 위치를 유지하고 제공되지 않는 시계열/통계 대신 이전·현재 값을 표시했다.
  원천 판정 코드와 규칙 식별자를 일반 화면에 그대로 노출하지 않고 한국어 의미와 실제 적용 조건을 표시한다.
  제거한 두 액션 버튼은 없으며 관련 결과 공개 경로가 없는 상태는 연결 준비 중으로 안내한다.

## 실행 환경과 관찰한 경고

별도 합성 테스트 환경만 사용한다. PostgreSQL 35432, Redis 36379, Kafka 39092,
Auth 38084, Notification 38083, Gateway 38080, Vite 35173. 기존 사용자 컨테이너의 포트/볼륨은 변경하지 않았다.
새 합성 사용자 2명·사업장 3개와 멤버십/합성 신원만 전용 DB에 준비했다. 실제 고객/판매자 데이터가 아니다.

첫 Auth 실행은 검증 스크립트가 JWT 키를 DER base64로 전달해 실패했다. 기존 Auth는 PEM base64를 요구한다.
합성 키의 인코딩만 바로잡아 재실행한 뒤 health 200/UP를 확인했다. 제품의 인증 규칙이나 키는 변경하지 않았다.
이벤트 스크립트의 변수명 오류는 첫 이벤트 발행 전에 바로잡았다. 재시작 스크립트는 Windows PowerShell 5가 UTF-8 한글 경로를
잘못 읽어 파일이 없다고 보고했다. 실제 파일은 있었으며 PowerShell 7과 자식 프로세스 출력 파이프 처리로 수정했다.
이 과정에서 Notification bootJar를 다시 생성했다(3초, 2 tasks 실행/2 up-to-date). 실제 서버 결함이나 파일 삭제가 아니었다.
강제 중단 후 Kafka 멤버십 재조정이 최초 20초 polling 한도를 초과했다. 같은 대기 이벤트가 재접속 후 처리됐는지와
재시작 전 스냅샷을 후속 조회로 검증했으며, 향후 재시작 검증 대기는 60초로 구분했다. Kafka 설정은 변경하지 않았다.
기존 JDK 공유/사용 중단·SpringDoc 개발 모드·Git LF/CRLF 안내가 있으며 테스트 실패와 구분한다.
프론트는 기존 `SocialCallbackScreen`의 exhaustive-deps 경고 1건과 500kB 초과 번들 경고가 남아 있다.
새 알림 코드의 HMR export 경고는 수정했다. 이 작업에서 임의 번들 분할이나 기존 인증 코드를 변경하지 않았다.
전체 프론트 테스트의 기존 React act 경고와 jsdom `window.scrollTo` 미구현 안내도 남아 있다.

## 최종 리뷰와 보완

Notification·Gateway·프론트 독립 리뷰, 프론트 페이지 축소 보완 재검토 및 전체 변경 리뷰를 승인받았다.
전체 리뷰의 경미한 지적 3건도 보완했다: 단일 잘못된 헤더/중복 헤더 테스트 분리, 요청과 응답의
page/size 불일치 시 503 처리, 내부 계약의 실제 FirstDashboard/AlertCards 연결 대상 정정.
이 5개 파일 변경의 범위 재검토도 승인됐으며 남은 Critical/Important는 없다.
최종 집중 검사로 테스트 XML은 Gateway 66개/Notification 1개로 갱신됐다. 앞선 전체 서비스 실행 결과를 대체하거나 합산하지 않는다.

최종 새 Gateway JAR와 실행 사본의 SHA 일치를 확인하고 실제 공개 GET **5개**를 추가 검사했다.
기본 0/20 페이지, 명시적 1/1 페이지의 실제 두 번째 알림, 정상 범위 밖 7/1의 빈 목록 200,
저장된 상세의 변화 3개, 기존 동의 true/false 보존이 모두 통과했다. 새 Kafka 이벤트나 동의/읽음 변경은 하지 않았다.
첫 재시작 시 일반 sandbox에서 소유권 확인용 CIM 조회가 거부됐다. 권한을 갖춘 실행에서 기록된 PID/실행 경로를
확인한 뒤 해당 검증용 Gateway만 재시작했다. 제품 장애나 사용자 서비스 중단이 아니었다.

최종 문서 JSON 25개·상대 링크 16개·상태 매핑·ERD 74개 정의와 diff 공백을 확인했다.
원래 418 HEAD/status/20개 파일 해시·ai.zip 및 고정 아키텍처·Notification V1은 보존됐다.
검토용 작업 폴더·로컬 검증 환경(Vite 35173)·로그를 보존했다. 기존 사용자 5173 서버는 변경하지 않았다.

## 구현 경계

Financial `ANOMALY_DETECTED`의 상세 원천 생산, Push/사용자 임계값 편집은 이 구현의 완료 주장에 포함하지 않는다.
현재 Develop에는 관련 결과/시나리오/거래 상세 공개 Gateway 경로가 없어 상세 대상 이동은 구체적 선행 조건이다.
기존 화면에서 연결 불가를 안전하게 안내하며 샘플 결과나 내부 API로 대체하지 않는다.
현재 Auth 멤버십 모델의 Gateway 권한 캐시 정책을 유지한다. 향후 철회/재가입·Push 수신 자격 동기화는 별도다.

411은 계약 승인 사실을 기존 Jira 댓글에 반영했고 `In Progress`를 유지했다. 문서 MR 리뷰·병합 후 완료 판단한다.
조회한 Jira 290은 이미 Done이었으나 해당 기준 코드에는 구현이 없었다. 개발 이슈 상태는 변경하지 않았다.
15:00 구현 완료 시점에는 커밋·푸시·MR 생성·병합·공유 배포·운영 DB 변경을 하지 않았다. 이후 승인된 발행 검증은 위 최신 기록을 따른다.
