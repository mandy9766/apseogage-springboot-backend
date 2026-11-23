# S15P21A308-437 / FE-022-1 데이터 소스 조회·자료 보존 해제 검증

기준: Develop baeced70. 기존 화면의 연결 목록 영역을 사용하며 DS-01·03·05 공개 Gateway와
마이페이지를 연결했다. Financial 기존 조회·해제 서비스를 재사용했고 DB·고정 아키텍처는 변경하지 않았다.

## 최종 프런트엔드 검증 (2026-09-17)

- DS-05 변경 후 전체 Vitest **67파일·800건 통과** (13:24 실행).
- TypeScript 검사와 production build 성공. 전체 oxlint 오류 없음; 기존 SocialCallbackScreen 의존성 및
  AlertCards effect 경고 2건이 남는다. Vite의 500 kB 초과 번들 권고도 남는다.
- DS-05 확인 전 요청 없음·취소 시 무변경·keepData=true·성공 상태 갱신·실패 후 명시적 재시도를 회귀로 확인했다.
- DataSourceGroup/delete 어댑터 검토: 응답 자료 ID와 DISCONNECTED 상태 검증, 사용자·사업장별 캐시 갱신,
  상세 명시적 확장, 사업장 전환 시 이전 상세 제거를 유지했다. 이번 검토에서 차단 수준 회귀는 발견하지 않았다.

## 실제 로컬 런타임 확인

다음 HTTP·브라우저 증거는 주 작업 담당 에이전트가 실제 런타임에서 확인하고 전달했다.

- Gateway 조회 집중 회귀 58건 통과: 공개 투영, 인증·사업장 범위, 잘못된 내부 응답, 안전한 오류 처리.
  이 수치는 DS-05 후 전체 백엔드 검증 수로 합산하지 않는다.
- Auth·Financial·Gateway bootJar 빌드 성공.
- 작업 전용 PostgreSQL 17.11·Redis 7.4.11, 실제 Auth·Gateway·Financial 프로세스로 HTTP 확인.
  빈 목록/자료 목록/상세 200, 없는 자료/다른 사업장 자료 404, 미인증 401.
- 브라우저에서 합성 계정으로 실제 로그인하고 마이페이지의 마스킹 계좌·수집 기간·잔액 123,000원·
  빈 수집 이력을 확인했다. 자료 없는 사업장으로 바꾸면 이전 계좌와 상세가 사라졌다.
- DS-05 브라우저 확인: 자료 보존 해제 후 연결 해제 상태와 **1건 보존** 표시를 확인했다.
  주 작업 담당자가 작업 전용 PostgreSQL 컨테이너에서 SQL로 financial.data_source의 connection_status=DISCONNECTED와
  financial.source_record의 합성 원본 자료 1건 보존을 확인했다.

위 런타임은 격리 DB에 넣은 합성 자료를 사용했다. 실제 금융기관·POS 호출, 운영 데이터,
공개 배포, 원격 CI 검증은 하지 않았다. 실행 로그/비밀 값은 저장소에 포함하지 않는다.

## 남은 범위

DS-02·04·06~08 및 SYNC/POS 쓰기 연결은 이번 범위가 아니다. OI-033의 사업장별 제공자
자격증명 격리가 없는 REAL 신규 연결·재연결을 노출하지 않는다. DS-05는 기존 수집 자료를
보존하는 해제 경로만 연결했다. 계약 REVIEW를 구현만으로 READY로 바꾸거나 Jira Done으로
변경하지 않았고, 커밋·푸시도 하지 않았다.

## 2026-09-17 발행 준비 재검증 (15:26 KST)

이번 요청은 기존 구현 검토·통합 준비이며 커밋·푸시·로컬 병합은 수행하지 않았다.
원격 fetch 결과 Develop은 `f074456a`, 현재 437 기준 `baeced70`보다 40개 커밋 앞이다.
최신 Develop에 신규 Gateway datasource 패키지와 FE data-sources 기능은 없고,
437 원격 브랜치도 없다. 기존 미커밋 구현은 중복 구현하지 않고 보존했다.

- Gateway `DataSourceGatewayTest --rerun`: **13건**, 실패·오류 0.
  인증, 다른 사업장, 내부 ID 누락, 목록·상세·해제 공개 응답, 잘못된 응답·민감 필드 제한 확인.
- Financial `DataSourceQueryServiceTest`, `DataSourceReconnectAndDisconnectTest`,
  `DataSourceControllerTest`, `DataSourceListLoaderTest --rerun`: **68건**, 실패·오류 0.
  격리 PostgreSQL/Redis를 사용하는 기존 조회·사업장 범위·해제·보존 경로를 검증했다.
- 프런트 전체 **800건** 통과. TypeScript·oxlint·Vite build 통과.
  기존 lint 경고 2건 및 큰 번들 안내 유지. 신규 UI 재설계나 제품 코드 수정은 하지 않았다.
- 최신 Financial의 개설일 기반 `NO_SOURCE_DATA` 추가는 기존 Gateway enum과 FE 한글 표시에 포함돼 있다.
  이는 소스 비교 결과이며 최신 Develop 통합본을 실행했다는 뜻은 아니다.
- 이전 실제 HTTP/브라우저 확인은 이번에 다시 실행하지 않았다. 실제 공급자·원격 CI도 미검증이다.
- 이번 증거: 상위 작업 공간 `.codex-tmp/437-gateway-review.log`, `437-financial-review.log`,
  `437-fe-review.json`, `437-build-review.log`, 각 서비스 JUnit XML. 실행 로그는 발행 대상이 아니다.
- MR 제목·본문 초안은 저장소 밖 `.codex-tmp/MR-S15P21A308-437.md`에 준비했다.
  DS-02·04·06~08, 직접 수집·재연결, 기타 마이페이지 설정은 이 부분 연결의 완료 범위에 포함하지 않는다.
  이 결과만으로 437 전체 Done 또는 병합 가능을 확정하지 않는다.

## 2026-09-17 최신 Develop 통합 및 발행 검증

사용자가 최신 Develop 로컬 병합·검증·커밋·푸시를 승인했다.
기존 변경을 `5e6e3bc9`로 보존하고 Develop `99178d20`을 병합했다.
충돌은 CURRENT_STATE 한 곳이며 437·450 양쪽 이력을 보존했다. 제품 코드 충돌은 없었다.

- Financial DS 조회·권한·해제·자료 보존 회귀 **70건**, 실패·오류 0.
- Gateway DataSourceGatewayTest / TransactionGatewayTest / OpenApiSpecTest **35건**, 실패·오류 0.
- 프런트 전체 **938건**, TypeScript·oxlint·Vite build 통과.
  최신 Develop의 기존 lint 경고 4건과 큰 번들 안내는 유지된다.
- Gateway OpenAPI에서 프런트 생성 타입을 갱신하고 타입 검사를 다시 통과했다.
- `git diff --cached --check` 통과. 직접 테스트 실행 결과이며 이전 수치와 합산하지 않는다.
- 증거는 상위 작업 공간 `.codex-tmp/437-merge-backend.log`, `437-merge-fe.json`,
  `437-merge-build.log` 및 각 모듈 JUnit XML이다. 테스트용 DB는 Testcontainers 관리 범위다.
- 실제 공급자·브라우저 전체 E2E·원격 CI·배포는 이번에도 재실행하지 않았다.
  DS 신규 연결·재연결·직접 수집과 나머지 마이페이지 기능은 이번 MR 범위가 아니다.
- 커밋 훅의 로컬 grep/head 경고가 있었으나 제목의 Jira 접두사와 커밋 성공을 직접 확인했다.
