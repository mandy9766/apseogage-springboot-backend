# PublicId 동기화와 Pipeline 복구 검증

- Jira: S15P21A308-423 / NFR-026. 원인 작업: S15P21A308-277 / BE-029.
- 기준: 2026-09-11 fetch한 Develop `9406e6e`.
- 작업 브랜치: `fix/infra-public-id-registry-parity-S15P21A308-423`.

## 원인과 변경

277에서 추가한 `CARD_EFFECT("effect_")`와 길이 설명이 Simulation에만 있어
277·279·285의 원격 parity Job이 실패했다. 278 Pipeline은 취소 상태다.
실제 실패 로그: [277 #519838](https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/519838#L21),
[279 #519844](https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/519844#L21),
[285 #520087](https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/520087#L21).

각 서비스의 기존 접두어를 합쳐 Auth·Financial·Gateway·Notification·Simulation에 동일한
22개 레지스트리를 보관한다. Auth의 `prt_`·`rt_`, Financial/Simulation의 `av_`, Simulation의
`effect_`를 모두 보존한다. 기존 enum 이름·문자열 값, 생성/파싱 로직, ULID 길이와 DB 길이 제한을
바꾸지 않는다. 토큰 저장 행의 ID와 클라이언트에 보내는 비밀 토큰 원문을 구분한다.

기존 AI parity 검사의 두 서비스 범위를 유지하면서 PublicId에 한해 나머지 세 서비스를
추가 검사한다. 파일 누락도 실패한다. CI에는 이 검사 스크립트만 변경될 때의 실행 조건을
추가했다. 검사 제외 목록·MR 실행 정책·다른 Job 설정은 유지한다.

Jira의 공유 모듈 검토 항목은 기존 서비스별 복제·모듈 경계와 사용자의 아키텍처 유지 지시에
따라 복제를 유지하는 것으로 정리했다. 새 공유 모듈이나 서비스 간 코드 의존성은 추가하지 않는다.

## 검증

- 수정 전 기존 parity: 종료 코드 1, PublicId 불일치 1건.
- 검사 범위 확대 후 동기화 전: 종료 코드 1, PublicId 불일치 4건.
- 동기화 후 parity: 종료 코드 0, 비교 46건 일치, PublicId 5개 서비스 확인.
- 저장소 외부 복사본에서 14가지 검증: 정상/복원 정상 2건, 서비스별 접두어 변조 5건,
  서비스별 파일 누락 5건, 줄바꿈 정규화 1건, 기존 AI FigureExtractor 변조 탐지 1건.
  정상·줄바꿈은 종료 코드 0, 의도적으로 깨뜨린 11건은 모두 종료 코드 1을 확인했다.
- CI YAML 파싱 및 변경 전후 구조 비교: parity 스크립트 변경 감지 조건만 추가됨을 확인했다.
- 이번 Gateway 테스트에서 생성한 OpenAPI로 프론트 타입을 외부 파일에 재생성해 기존
  `frontend/src/shared/api/schema.d.ts`와 일치함을 확인했다.
- Backend 전체 `test --rerun-tasks --continue --console=plain`: **386 suites·2,327개 테스트,
  실패/오류/생략 0, BUILD SUCCESSFUL(3분 31초)**. 2026-09-11 20:30 KST에 완료했다.
  Auth 209·Gateway 164·Financial 1,005·Simulation 907·Notification 42개다.
- 다섯 PublicId의 수정 전후 비교에서 기존 접두어 이름/값 전부 보존, enum과 주석 외
  생성·파싱 코드 동일, `git diff --check` 통과를 확인했다.

Backend는 Windows의 Java 21과 기존 UTF-8 컴파일 init script로 모든 Test task를 재실행했다.
Gradle의 기본 `external-write` 제외 설정을 유지한다. 원격 Linux Pipeline을 다시 실행한 것은
아니며 다음 커밋·푸시·병합 후 원격 결과를 별도로 확인해야 한다.

14가지 검증은 임시 복사본에서 수행했고 실제 작업 소스는 변경하지 않았다. 기존 Backend
테스트가 각 모듈의 실제 생성·파싱 및 소비 경로를 검증하며 Gateway의 enum 기반 길이 검사는
추가된 접두어에도 자동 적용된다.

## 문서와 범위

API 공통규약 §5에 기존 `effect_`·`prt_`를 보완하고 `rt_`의 저장 행 식별자 의미 및
다섯 복제본 동기화 규칙을 명시했다. CURRENT_STATE에는 이번 수정·검증을 최신 기록으로
추가한다. 요구사항·통합 정의서·ERD·Migration·schema ownership·Event·공개 엔드포인트와
고정 아키텍처는 의미나 구조가 달라지지 않아 수정하지 않는다. 기존에 병합한 Spec과
과거 검증 기록을 덮어쓰지 않는다. 활성 Excel 원본은 없다.

새 HTTP API나 화면 변경이 없어 프론트 연동 추가는 없다. Frontend·AI·Compose·Seed 검사는
이 수정에서 재실행하지 않았으며 이전 검사 결과를 이번 결과로 재사용하지 않는다.
원래 폴더의 418 미커밋 작업과 `docs/api-spec/endpoints/ai.zip`은 보존한다.
종료 시 원래 브랜치 HEAD·status와 기존 변경 파일 20개의 SHA-256이 보존 기준과 모두 같았다.
구현 검증 당시 커밋·푸시·MR·원격 Pipeline 재실행과 Jira 상태/담당자 변경은 수행하지 않았다.

## 후속 커밋·푸시 승인

사용자가 이번 423 변경의 커밋·푸시를 별도로 요청했다. 발행 전 fetch에서 Develop `9406e6e`와
HEAD가 같고 원격 423 브랜치는 아직 없음을 확인했다. 다섯 PublicId와 검사 스크립트가 위 검증의
복사본과 바이트 단위로 동일해 Backend 전체를 중복 실행하지 않았으며 parity·diff 검사를
다시 통과했다. 실제 발행 SHA는 Git 이력과 MR 인계 파일을 따른다. MR 생성·병합,
원격 Pipeline 재시도, Jira 수동 상태·담당자 변경은 이번 요청에 포함하지 않는다.
