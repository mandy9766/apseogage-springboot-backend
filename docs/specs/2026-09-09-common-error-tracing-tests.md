# 공통 오류 응답·요청 추적 회귀 테스트

- Jira: [S15P21A308-231](https://ssafy.atlassian.net/browse/S15P21A308-231) · BE-001
- 범위 승인: 2026-09-09 사용자 요청 및 최신 Develop 기반 로컬 브랜치 승인
- 근거: NFR-006(민감정보 보호), NFR-024(requestId 추적), API 공통 규약 §3·§8
- 시작 기준: `origin/Develop`의 `8ddd248` · 커밋 전 최신화 기준: `e046468` · 아키텍처 `docs/아키텍쳐_v2.html` 유지

## 목표·범위

Gateway에만 있던 오류 처리 검증을 Auth·Financial·Simulation·Notification까지 보강한다.
각 서비스의 실제 `GlobalExceptionHandler`와 `RequestIdFilter`를 사용하되, 테스트 전용
Controller와 MockMvc로 HTTP 변환 경계를 검증한다. DB·Redis·Kafka·외부 API를 띄우지 않는다.
서비스 간 Java import나 새로운 공용 모듈은 만들지 않는다.

1. 400 입력 오류와 업무 오류의 HTTP status/code, 공통 6개 필드, 빈 `details` 배열 확인.
2. 비어 있지 않은 테스트용 비밀번호·계좌번호의 검증/파싱 실패 시 원문 응답 노출 방지.
3. 내부 예외 메시지를 500 응답에 노출하지 않는지 확인.
4. 전달받거나 생성한 requestId가 응답 헤더·오류 본문에서 일치하는지 확인.
5. 정상 요청, 처리된 오류, FilterChain 예외 이후 MDC 정리 및 다음 요청 격리 확인.

## 구현 순서

기존 테스트 실행 → 서비스별 회귀 테스트 추가 → 실패 원인 확인 → 필요할 때만
승인 범위의 최소 수정 → 5개 서비스 테스트 및 아키텍처 검사 → 검증 기록.
기존 정상 동작을 다루는 특성 테스트는 처음부터 통과할 수 있다. 주요 보호 로직을
잠깐 비활성화했을 때 해당 테스트가 실패하는지도 확인하고 원상 복구한다.

## 계약·문서 영향 및 제외

- 새 HTTP API·응답 필드·오류 코드·Event·DB/ERD·Migration 변경 없음.
- 인증·권한 필터, 실제 Gateway→내부 서비스 네트워크 호출, 비동기 Job 전체 추적,
  운영 로그 전반의 마스킹은 이번 MockMvc/Filter 검증의 완료 범위가 아니다.
- API의 REVIEW 상태와 Jira 개발 상태는 변경하지 않는다. BE-001 전체 완료를 뜻하지 않는다.
- 프론트·고정 아키텍처·기존 Merge된 Spec은 변경하지 않는다. 커밋·푸시는 별도 요청 시 수행한다.

## 확인된 별도 계약 차이

- 공통 규약 §3은 요청 ID를 UUID로 표기하지만 기존 Filter는 64자 이하 영숫자·`-`·`_`도
  허용한다. 이번에는 UUID 보존, 미입력/안전하지 않은 입력의 UUID 생성·일치를 검증하고
  기존 클라이언트의 허용 형식을 임의로 좁히지 않는다.
- 공통 규약 §5는 KST offset을 요구하지만 `ErrorResponse.timestamp` 타입은 `Instant`다.
  이번 테스트는 주입된 시계와 같은 순간을 ISO-8601로 반환하는지 확인한다.
  KST offset 강제 여부의 계약 정리는 별도이며, 단순 테스트 추가로 표기 정책을 바꾸지 않는다.

## 검증 기록

### 2026-09-09 로컬 확인

- 5개 모듈에 `CommonErrorContractTest` 추가. 패키지명을 제외한 테스트 내용 동일성 확인.
- 읽기 전용 코드 리뷰에서 수정 필수 결함은 발견되지 않았다. 추가 의견인 필드 오류의
  `reason` 누락 검사도 모든 모듈에 반영했다. 정적 리뷰를 컴파일·실행 성공으로 간주하지 않는다.
- `git diff --check` 통과. 새 테스트 파일의 줄 끝 공백 검사 통과.
- 원격 fetch 후 `8ddd248`에서 승인된 로컬 브랜치를 생성했다. 작업 전 트리는 깨끗했다.
- 커밋·푸시 및 최신화 승인 후 `e046468`까지 12개 원격 커밋을 fast-forward로 반영했다.
  로컬 `CURRENT_STATE.md` 추가 문구를 저장소 밖에 보존하고, 원격의 FE 경로·AI 정책 변경을
  유지한 채 해당 문구를 다시 적용했다. 자동 stash·reset·이력 재작성은 하지 않았다.
  최신 기준의 Financial·Simulation Tool Gateway와 추가 테스트까지 포함해 전체 검증을 다시 수행했다.
- Jira 231은 BE-001, 박재명 담당, To Do임을 조회했다. 상태를 변경하지 않았다.
- 운영 코드·프론트·고정 아키텍처 변경 없음. Requirements/API/ERD/Event의 기능 계약은
  바뀌지 않아 수정하지 않았고, `CURRENT_STATE.md`에 이번 검증 범위와 이 Spec을 연결했다.

### 실행 환경 — 초기 차단 해소

처음에는 Java 17.0.12만 확인되어 Java 21 Toolchain 탐색에서 중단되었다.
사용자 승인 후 [공식 Temurin ZIP](https://adoptium.net/installation/archives/)을
저장소 밖의 작업 폴더 `../.codex-tmp/be231-java21/`에 압축 해제했다.
시스템 설치·레지스트리·전역 JAVA_HOME/PATH·프로젝트 Java 버전은 변경하지 않았다.

- 실행 JDK: Temurin 21.0.12.1+1, Windows x64.
- SHA-256: `f9d6e191ab098c0d416e7d588a24420a8621cd2f4720dab2459b8b7b2d2d8b4e`.
  공식 API의 체크섬과 다운로드 파일 일치 확인.
- Gradle 8.14.4의 클래스 경로 인자 파일은 UTF-8인데 Java launcher의 Windows native
  encoding은 MS949여서, 한글 경로가 깨지고 이미 컴파일된 테스트에
  `ClassNotFoundException`이 발생했다. 클래스 파일 존재·javap 조회·launcher가 읽은
  classpath의 깨진 경로를 대조하여 코드 실패와 구분했다.
- 이번 Gradle **프로세스만** `-Dfile.encoding=MS949`로 실행하고, 로컬 init script에서
  `JavaCompile.options.encoding = 'UTF-8'`, 테스트의 `file.encoding=UTF-8`을 유지했다.
  전역 또는 저장소의 Gradle 설정을 변경하지 않았다.
- Docker 29.6.2에 연결하여 기존 Testcontainers 기반 통합 테스트도 실행했다.

### 전체 테스트

Java 21과 위 로컬 인코딩 옵션으로 `test --continue --rerun-tasks --no-build-cache` 실행.
캐시 결과가 아니라 실제 컴파일·실행 결과다. 시작 기준 `8ddd248`에서 최초 전체 실행과
임시 결함 복구 후 재실행은 각각 **292개 통과**였다.
최신 `e046468` 반영 후 커밋 직전 재실행은 **399개 통과, 실패 0·오류 0·생략 0**,
`BUILD SUCCESSFUL in 1m 20s`이며 24개 작업을 모두 실행했다.
최종 실행은 2026-09-09 10:40 KST에 종료되었고, 서비스별 XML 보고서 합계를 재확인했다.

| 모듈 | 전체 테스트 | 이번 추가 |
| --- | ---: | ---: |
| Auth | 36 | 23 |
| Financial | 89 | 23 |
| Gateway | 87 | 23 |
| Notification | 39 | 23 |
| Simulation | 148 | 23 |
| **합계** | **399** | **115** |

기존 Gateway 오류 테스트, 5개 모듈 ArchUnit 16개, PublicId·계산 도메인 및
DB 마이그레이션·Outbox/Kafka·Job·Notification 통합 테스트, 최신 기준의
Financial·Simulation Tool Gateway 테스트를 포함한다. 원격에서 추가된 107개는 이번 MR의 신규 테스트 수에 포함하지 않는다.
기존 deprecated API와 JVM CDS 경고는 남아 있으며 새 검증 실패로 분류하지 않는다.

### 보호 로직 회귀 감지 확인

실제 Gateway 구현에 아래 결함을 **하나씩 임시 주입**하여 assertion 실패를 확인했다.
모든 임시 변경을 원래 운영 코드로 복구한 뒤, 새 테스트가 있는 정상 상태에서 전체 테스트를 재실행했다.

| 임시 결함 | 감지 결과 |
| --- | --- |
| 민감 필드 마스킹을 제거하고 원문 반환 | 검증 입력 1개 + 타입 오류 2개, 총 3개 테스트 실패. `***` 대신 테스트용 원문 노출을 감지 |
| 응답 헤더만 `broken-header`로 변경 | 본문 requestId와 불일치하여 테스트 1개 실패 |
| Filter의 finally에서 MDC 정리 제거 | 요청 완료 후 null이어야 할 MDC에 UUID가 남아 테스트 1개 실패 |

임시 결함은 배포하거나 남기지 않았다. 운영 코드의 Git diff가 비어 있는 것으로 복구를 확인했다.

### 재실행 방법

일반적인 Java 21 + Docker 환경에서는 저장소 루트에서 아래 명령을 실행한다.

```powershell
.\gradlew.bat test --continue --rerun-tasks --no-build-cache
```

이번 PC의 한글 경로 환경에서는 로컬 JDK와 init script를 사용한다.

```powershell
$taskJava = '../.codex-tmp/be231-java21/jdk-21.0.12.1+1/bin/java.exe'
& $taskJava -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain test --continue --rerun-tasks --no-build-cache --console=plain '-Dorg.gradle.jvmargs=-Xmx1g -Duser.timezone=Asia/Seoul -Dfile.encoding=MS949' --init-script '../.codex-tmp/be231-java21/utf8-compilation.gradle'
```

전체 기존 통합 테스트 통과도 **운영 배포, 실제 사용자 로그인/권한, Gateway→내부 서비스의
HTTP requestId 전파, 운영 로그 전체의 민감정보 보호**까지 검증한 것으로 확대하지 않는다.
