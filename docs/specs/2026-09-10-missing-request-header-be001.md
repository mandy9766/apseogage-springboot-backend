# BE-001 필수 요청 헤더 누락 오류 보완

- Jira: [S15P21A308-231](https://ssafy.atlassian.net/browse/S15P21A308-231) · BE-001
- 근거: NFR-006, NFR-024, API 공통 규약 §3·§7·§8·§13.4
- 승인: 2026-09-10 사용자 보완 요청 및 별도 worktree 사용 승인. 구현 완료 후 이번 변경의 커밋·푸시를 별도로 승인했다. MR 생성·병합·Jira 상태 변경은 제외.
- 기준: 구현 시작 Develop `e3ef1e7`; 커밋 전 최신화 `c89e701`; `fix/be-missing-header-S15P21A308-231`
- 선행 이력: [기존 231 테스트 Spec](2026-09-09-common-error-tracing-tests.md)은 병합 당시 기록으로 보존한다.

## 문제와 목표

기존 공통 오류 테스트는 필수 쿼리 파라미터 누락을 검사하지만 필수 요청 헤더 누락을
검사하지 않았다. Develop의 Financial·Gateway·Simulation·Notification에는
`MissingRequestHeaderException` 전용 매핑이 없어 일반 예외 처리로 내려가 500이 된다.
Auth에는 해당 매핑이 이미 있다.

일반 입력 헤더(예: Idempotency-Key)가 필수인 Controller에서 헤더를 생략하면
공통 `400 VALIDATION_ERROR`와 누락 필드를 반환한다. 인증 실패의 기존 401 정책은 유지한다.

## 구현·인수 조건

1. 네 서비스의 Advice에 Auth와 같은 전용 예외 매핑을 추가한다. 서비스 간 import나 새 공용 모듈은 만들지 않는다.
2. 오류는 기존 6개 필드 형식을 사용한다. `details`는 누락 헤더 이름, `필수값 누락`, `value: null`을 담으며 예외 원문·다른 헤더 값을 노출하지 않는다.
3. 전달받거나 생성한 requestId가 응답 헤더·본문에서 같고, 요청 종료 후 MDC가 정리된다.
4. 필수 헤더가 있는 요청은 Controller에 도달한다. 테스트 전용 경로는 운영 API가 아니다.
5. 인증·내부 문맥 헤더는 기존 Filter/Resolver의 `401 UNAUTHORIZED`를 유지한다. 이를 Controller의 일반 입력 검증으로 대체하지 않는다.
6. `required=false`를 사용한 기존 도메인별 검증과 빈 문자열 검증은 변경하지 않는다. 이 수정은 모든 빈 헤더를 자동으로 거부하는 기능이 아니다.

## 실행 순서

기존 5개 모듈 공통 오류 테스트 → 15개 회귀 사례 추가 → 네 서비스의 500 재현 →
전용 매핑 추가 → 공통 오류 및 기존 인증/내부 문맥 테스트 → 문서·diff 검사.

테스트는 실제 Advice와 RequestIdFilter를 MockMvc에 연결한다. 새 사례는 각 모듈에
누락 2개(requestId 제공/생성)와 정상 1개다. 인증 경계는 기존 별도 Filter/통합 테스트로 검증한다.

## 계약·문서 영향

- 공통 API §7·§8에 일반 필수 헤더 누락의 400 처리를 명시하고, §13.4의 401은 인증·내부 문맥 헤더를 가리킴을 명확히 한다.
- 새 API·필드·오류 코드·도메인 규칙은 없다. 요구사항과 Excel, ERD·Migration·Event 변경은 불필요하다.
- 고정 `docs/아키텍쳐_v2.html`의 Gateway 진입/내부 서비스 소유 경계는 유지한다. UI도 수정하지 않는다.
- 기존 원본 작업 폴더의 418 Gateway 변경과 별도 237 반복 후보 작업은 수정·가져오기 하지 않는다.
- API READY 승격, BE-001 전체 완료 및 운영 배포 완료를 선언하지 않는다.

## 검증 기록

- 수정 전 기존 CommonErrorContractTest: 5개 모듈 × 23개 = 115개 통과.
- RED: 신규 누락 사례 8개(4개 서비스 × requestId 제공/생성)가 실제로 `expected 400 but was 500`으로 실패했다. Auth의 26개 및 나머지 서비스의 정상 입력·기존 사례는 통과했다.
- GREEN: 네 Advice 수정 후 5개 모듈 × 26개 = 공통 오류 테스트 130개 모두 통과했다.
- 전체 백엔드 재실행: **1,254개 통과, 실패 0·오류 0·생략 0**, `BUILD SUCCESSFUL in 2m 4s`, 24개 작업을 캐시 없이 실행했다(2026-09-10 15:54 KST 종료).

| 서비스 | 전체 테스트 | 공통 오류 테스트 |
| --- | ---: | ---: |
| Auth | 148 | 26 |
| Financial | 502 | 26 |
| Gateway | 87 | 26 |
| Notification | 42 | 26 |
| Simulation | 475 | 26 |
| 합계 | 1,254 | 130 |

전체 실행에는 AuthInternalHeaderIntegrationTest 4개, Financial·Simulation의 내부 문맥
누락/인가 테스트, 5개 모듈 ArchUnit 17개 및 기존 DB/Kafka 통합 테스트가 포함된다.
외부 쓰기 PoC(`external-write`)는 기존 Gradle 정책대로 **실행 대상에서 제외**했다.
운영 API 연결이나 418 브랜치와의 통합 검증을 완료했다는 의미는 아니다.
기존 deprecated API·JVM CDS 경고는 남아 있지만 테스트 실패는 없다.

마무리 읽기 전용 리뷰에서 수정 필요 이슈가 없음을 확인했다. 네 Advice와 Auth 매핑의
일치, 5개 테스트의 패키지 외 동일성, 기존 401 경로 및 문서 정합성을 대조했다.
`git diff --check`도 통과했다. 최초 인계는 미커밋 상태였으며 이후 커밋·푸시 승인을 받았다.

### 커밋·푸시 준비

- 새로 fetch한 Develop `c89e701`의 4개 커밋은 수정 파일과 겹치지 않아 fast-forward로 반영했다. AI 텍스트 마스킹·requestId 감사 로그 및 추가 테스트를 보존했고 stash·reset·rebase는 사용하지 않았다.
- Jira 231의 실존·BE-001 업무와 박재명 담당, 현재 Done 상태를 읽기 전용으로 확인했다. 이번 변경은 기존 공통 오류 처리의 후속 결함 보완이며 Jira 상태를 바꾸지 않는다.
- 최신화한 트리의 전체 백엔드 테스트를 재실행한 결과와 실제 커밋·푸시 SHA는 아래 기록 및 저장소 밖 MR 인계 파일을 따른다.
- `c89e701` 반영 후 커밋 직전 재실행: **1,271개 통과, 실패 0·오류 0·생략 0**, `BUILD SUCCESSFUL in 2m 33s`(2026-09-10 16:02 KST 종료). Auth 148 / Financial 502 / Gateway 87 / Notification 42 / Simulation 492. 원격에서 추가된 Simulation 테스트 17개는 이번 신규 테스트 수에 포함하지 않는다. 이번 추가는 여전히 15개이며 공통 오류 130개를 모두 재실행했다.
- 명령은 동일한 Java 21·로컬 인코딩 init script를 사용한 `test --continue --rerun-tasks --no-build-cache`다. 외부 쓰기 PoC는 제외했다. 프론트·AI Python 테스트, 별도 418 작업 브랜치 및 운영 배포/실제 외부 API 연동은 이번 검증 대상이 아니다.

### 재실행

Java 21과 실행 중인 Docker 환경에서 저장소 루트:

```powershell
.\gradlew.bat :auth-service:test --tests '*CommonErrorContractTest' :financial-service:test --tests '*CommonErrorContractTest' :gateway-api:test --tests '*CommonErrorContractTest' :simulation-service:test --tests '*CommonErrorContractTest' :notification-service:test --tests '*CommonErrorContractTest' --continue --rerun-tasks --no-build-cache
.\gradlew.bat test --continue --rerun-tasks --no-build-cache
```

이번 Windows 한글 경로에서는 기존 231 검증에서 사용한 로컬 Java 21과 인코딩 init script를
재사용했다([이전 Spec의 실행 환경](2026-09-09-common-error-tracing-tests.md#실행-환경--초기-차단-해소)).
Gradle 프로세스만 MS949, JavaCompile 및 테스트는 UTF-8로 유지했으며 저장소·전역 설정을 변경하지 않았다.
