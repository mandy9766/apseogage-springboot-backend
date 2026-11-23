# common/ — `auth-service` 내부 공용

이 서비스 **안에서만** 공유하는 코드를 둔다. 예: 에러 코드, 공통 응답 포맷, `requestId` 필터.

## 규칙

1. **서비스 간 공유 모듈을 만들지 않는다.** `common-domain` · `common-entity` · `common-service` 는 금지다.
   서비스를 나눈 이유가 배포와 스키마를 분리하기 위해서인데, 공용 모듈이 생기면 그 경계가 컴파일 의존성으로 다시 붙는다.
2. 두 서비스가 같은 코드를 필요로 하면 **복사한다.** 중복이 잘못된 결합보다 싸다.
3. 특정 기능에서만 쓰는 코드는 여기 두지 않는다. 그 기능 폴더 안에 둔다.

## 이 서비스에는 `event/` 를 두지 않는다

다른 4개 모듈의 `common/` 에는 `event/EventEnvelope.java` 와 `event/Topics.java` 가 있다.
**auth-service 에는 의도적으로 없다.**

`CLAUDE.md` §5 가 Auth 의 절대 금지 항목으로 **Kafka Producer/Consumer 보유** 를 규정한다.
계약 파일부터 두지 않는 편이 경계를 지킨다 — 상수와 DTO 만 있어도 "여기에 Producer 를
붙여도 된다" 는 신호가 된다.

Auth 가 다른 서비스에 알려야 하는 변화(권한 변경 등)는 Kafka 가 아니라
**Redis 권한 캐시 무효화 + Internal REST** 로 전파한다.

`ArchitectureRulesTest` 는 패키지 import 를 검사하므로 이 규칙을 잡아주지 못한다.
리뷰에서 막는다 — 근거: `docs/specs/2026-09-07-auth-common-and-layer-skeleton.md`

`config/SchedulingConfig.java` 도 같은 이유로 없다. Auth 에 스케줄러가 필요한지 아직
정해지지 않았고, `@EnableScheduling` 을 미리 켜면 "나중에 쓸 것 같아서" 구조가 된다.
