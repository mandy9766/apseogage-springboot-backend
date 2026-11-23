# auth-service 공통 패키지 보강과 4레이어 골격 누락 정정

작성일: 2026-09-07
Jira: S15P21A308-NN (Sprint N) — 이슈 미발급, 발급 후 갱신

근거 Requirement:
- NFR-025 — 수집·Simulation·Optimization·AI 설명 모듈을 분리해야 한다. 인수: **인터페이스·계약 테스트 존재** (Highest)
- NFR-011 — Auth/Identity Service 가 인증·계정 연결을 처리하고 API Server 가 서비스 Token 과 권한을 검증해야 한다 (Highest)
- NFR-030 — 운영자용 고급 모니터링은 Highest 완료 후. **기본 로그·헬스체크를 먼저 확보** (Medium)

관련 API:
- 없음 (신규 엔드포인트를 만들지 않는다). 계약 정본은 `docs/environment/API-공통규약.md`

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-07-auth-service-split.md` (auth-service 신설 Spec — `common/` 을 범위에 넣지 않았다)

요구사항과 차이:
- 없음

API 변경 여부:
- 없음. 단, auth-service 의 **에러 응답 형식과 `requestId` 전파가 다른 4개 모듈과 같아진다.**
  지금까지 auth-service 에 엔드포인트가 없어 관측되지 않던 차이다.

Event Contract 변경 여부:
- 없음

## 목표

구조 감사에서 나온 누락 3건을 맞춘다. 전부 **이미 확립된 관례를 따르지 않은 자리**이고,
새 설계 판단은 `common/event/` 제외 하나뿐이다.

### 누락 1·2 — README 가 문서화한 레이어가 git 에 없다

이 저장소는 기능 폴더의 4레이어를 `{domain,application,infrastructure,presentation}/.gitkeep`
으로 git 에 올린다(전체 82개). 각 기능 폴더의 `README.md` 는 4레이어 표를 갖는다.

그런데 두 곳은 README 가 `presentation/` 을 문서화해 놓고 폴더가 없다.

| 위치 | README | git 폴더 |
|---|---|---|
| `gateway/job/` | `:28` `presentation/` 행 있음 | **없음** |
| `financial/outbox/` | `:32` `presentation/` 행 있음 | **없음** |

빈 디렉터리는 git 이 추적하지 않으므로, clone 한 팀원에게는 그 폴더가 보이지 않는다.
`gateway/job/` 은 `POST /simulations` Controller 가 들어갈 자리다.

### 누락 3 — auth-service 에 `common/` 패키지가 없다

나머지 4개 모듈은 모두 갖고 있다. auth-service 만 없다.

```
gateway-api           api config error event web
financial-service     api config error event web
simulation-service    api config error event web
notification-service  api config error event web
auth-service          (없음)
```

이전 Spec(`auth-service-split`)은 **기능 폴더 `.gitkeep` 8개만** 범위로 잡았고
`common/` 은 언급하지 않았다. 구현 누락이 아니라 **Spec 범위 누락**이다.

auth-service 는 `/internal/**` 로그인·토큰 발급·권한 캐시 API 를 갖게 된다. 그때
`ErrorCode` · `ErrorResponse` · `GlobalExceptionHandler` 가 없으면 `API-공통규약` 의
에러 체계를 지킬 수 없고, `RequestIdFilter` 가 없으면 **`requestId` 가 auth 구간에서 끊긴다**
(NFR-030 의 "기본 로그" 요건). 구현하는 사람이 급하면 각자 만들어 **모듈 간 계약이 갈라진다.**

## 구현 범위

1. **`.gitkeep` 2개 추가**
   - `backend/gateway-api/src/main/java/com/ssafy/apseogage/gateway/job/presentation/.gitkeep`
   - `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/outbox/presentation/.gitkeep`
   - 전체 `.gitkeep` 82 → **84**

2. **auth-service `common/` 추가 — 4개 하위만**
   기준은 기존 모듈이다. 7개 클래스가 **패키지명 외 0줄 차이**(전부 byte-identical)임을
   대조로 확인했으므로 기계적으로 복제한다. 이 저장소가 의도적으로 택한 패턴이다
   (`Topics.java` 도 4개 모듈에 동일하게 복제돼 있다).

   | 하위 | 파일 |
   |---|---|
   | `api/` | `PublicId.java` |
   | `config/` | `ClockConfig.java` |
   | `error/` | `BusinessException.java` · `ErrorCode.java` · `ErrorResponse.java` · `GlobalExceptionHandler.java` |
   | `web/` | `RequestIdFilter.java` |
   | (루트) | `README.md` |

## 제외 범위

- **`common/event/` (`EventEnvelope` · `Topics`).** CLAUDE.md §5 가 Auth 의
  **Kafka Producer/Consumer 보유를 금지**한다. 넣으면 경계 위반을 유도하는 유일한 파일이 된다.
  Auth 가 다른 서비스에 알려야 하는 변화(권한 변경 등)는 Kafka 가 아니라
  **Redis 권한 캐시 무효화 + Internal REST** 로 전파한다 (`auth-service-split` Spec §핵심 설계).
- **`config/SchedulingConfig.java`.** Auth 에 스케줄러가 필요한지 지금 알 수 없다.
  `@EnableScheduling` 을 미리 켜면 "나중에 쓸 것 같아서" 구조가 된다 (CLAUDE.md §8).
  필요해지는 시점에 그 작업에서 넣는다.
- **`ErrorCode` 에 auth 전용 코드 추가.** 모듈 공통 enum 이고, 어떤 코드가 필요한지는
  로그인 API 구현 시점에 정해진다. 지금 추측해서 넣지 않는다.
- **auth-service 엔드포인트·Entity·Repository 구현.** 이 Spec 은 골격만 맞춘다.
- **모듈 최상위 `README.md` 신설.** 5개 모듈 전부 없어서 **일관돼 있다.** 누락이 아니다.
- **`common` 클래스를 공용 모듈로 추출하는 것.** 지금 요구사항과 무관하고,
  모듈 간 결합을 만든다. 복제 패턴을 그대로 따른다.

## 핵심 설계

### `event/` 를 빼는 것이 이 Spec 의 유일한 설계 판단이다

나머지는 기존 파일 복제와 빈 폴더 추가다. `event/` 만 판단이 필요하다.

`EventEnvelope`·`Topics` 는 그 자체로는 상수와 DTO다. 그러나 auth-service 에 두면
"여기에 Producer 를 붙여도 된다"는 신호가 된다. CLAUDE.md §5 의 Auth 절대 금지 항목이
**`Kafka Producer/Consumer 보유`** 이므로, 계약 파일부터 두지 않는 편이 경계를 지킨다.

`ArchitectureRulesTest` 는 **패키지 import** 를 검사하므로 이 누락을 잡아주지 못한다.
그래서 규범 문서(`.claude/harness/architecture-rules.md` §1.1-2)에 근거를 남긴다.

### 런타임 동작이 바뀐다 — 의도한 변화다

`GlobalExceptionHandler`(`@RestControllerAdvice`)와 `RequestIdFilter`(Servlet Filter)는
Spring Bean 이라 등록되는 순간 동작한다. auth-service 의 에러 응답이 공통 형식이 되고
`requestId` 가 전파된다. **지금은 엔드포인트가 없어 관측되는 차이가 없고**, 엔드포인트가
생기는 시점에는 이 형식이 맞다.

### 멱등성·동시성·트랜잭션

해당 없음. 클래스 추가와 빈 폴더 추가뿐이다.

## API 영향

없음. 신규 엔드포인트가 없다.
auth-service 에 엔드포인트가 생길 때 `API-공통규약` 의 에러 체계를 따를 수 있게 된다.

## DB 영향

없음.

## Event 영향

없음. **`common/event/` 를 의도적으로 넣지 않는다** (제외 범위 참고).

## 예외 상황

| 상황 | 동작 |
|---|---|
| `ClockConfig` 가 `Clock` 빈을 중복 등록 | auth-service 에 기존 `Clock` 빈이 없어 충돌하지 않는다. 생기면 Spring 이 기동 시 즉시 실패해 조용히 넘어가지 않는다 |
| 패키지 치환 누락 | 컴파일 실패 또는 `ArchitectureRulesTest` 가 cross-service import 로 잡는다 |
| 나중에 `common` 클래스가 모듈 간 갈라짐 | 지금은 대조로 0줄 차이를 확인했다. 자동 검사는 없다 — 후속 조치로 남긴다 |

## 테스트 기준

### 정상 흐름

1. `./gradlew clean build` — BUILD SUCCESSFUL, 기존 177개 테스트 유지 (신규 테스트 없음)
2. 4레이어 감사 재실행 — README 가 문서화한 레이어 중 git 에 없는 것 **0건**
3. `git ls-files | grep -c gitkeep` → **84**
4. auth-service `common` 이 다른 모듈과 패키지명 외 **0줄 차이**
   ```bash
   diff <(sed 's/apseogage\.auth/apseogage.X/' backend/auth-service/.../common/error/ErrorCode.java) \
        <(sed 's/apseogage\.financial/apseogage.X/' backend/financial-service/.../common/error/ErrorCode.java)
   ```
5. auth-service 에 `common/event` 가 **없음** — `git ls-files ... | grep -c 'common/event'` → `0`

### 실패 흐름

1. `Topics.java` 를 auth-service 에 넣으면 → 이 Spec 의 제외 범위 위반.
   `ArchitectureRulesTest` 는 잡지 못하므로 **리뷰에서 막는다** (규범 문서에 근거 기재)
2. 패키지 선언을 안 바꾸고 복사 → 컴파일 실패

### 주요 Edge Case

- `RequestIdFilter` 등록으로 auth-service 의 `/actuator/health` 응답에 헤더가 붙는다 →
  `deploy.sh` 는 본문의 `"status":"UP"` 만 보므로 Health 판정에 영향 없다
- 빈 `presentation/` 에 실제 Controller 가 들어가면 `.gitkeep` 은 삭제한다 (기존 관례)

### 완료 판정

- 위 정상 흐름 5개 전부 통과
- 구조 감사에서 누락 0건
