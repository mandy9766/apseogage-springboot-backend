# 내부 서비스 간 계약 (Internal REST)

> 결정: 2026-09-09 · [`OQ-012`](../../open-questions.md#oq-012--internal-rest-계약을-담을-자리가-없었다) `RESOLVED`
>
> **여기 있는 계약은 서비스끼리만 부른다.** 클라이언트가 호출하지 않고, Nginx가 외부로 라우팅하지 않는다.

## 왜 `endpoints/`와 나눠 두는가

**인증 방식이 애초에 다르다.** 공개 API는 사용자 JWT로 인가하고, 내부 호출은 Gateway가 이미 판정한 문맥을 신뢰한다. 같은 파일에 섞으면 그 차이가 흐려지고, 리뷰어가 "이 엔드포인트는 누가 부르는가"를 매번 다시 판단해야 한다.

**개수 체계도 다르다.** 공개 API 124건(활성 110 / `DEPRECATED` 14)은 프런트가 소비하는 계약의 수다. 내부 계약을 그 숫자에 넣으면 `API_WORK_ASSIGNMENT.md`·`CURRENT_STATE.md`가 뜻하는 바가 달라진다.

## ID 체계

`<서비스약칭>-I<번호>` — 공개 API ID(`TWIN-03` 등)와 겹치지 않는다.

| 접두어 | 제공 서비스 | 파일 |
|---|---|---|
| `AUTH-I` | Auth | [auth.md](auth.md) |
| `FIN-I` | Financial | [financial.md](financial.md) |
| `NOTI-I` | Notification | [notification.md](notification.md) |
| `AI-I` | AI Service | [ai.md](ai.md) |
| `SIM-I` | Simulation | [simulation.md](simulation.md) |

## 서비스 간 경계

| 호출 | 무엇을 위해 | 상태 |
|---|---|---|
| Gateway → Auth | 권한 캐시 miss 채우기 (`NFR-011`) 및 매 보호 요청의 세션 버전 확인 | AUTH-I01 READY. AUTH-I17은 BE-040 사용자 승인 설계, 팀 READY·배포 별도. [현재 계약](auth.md) |
| Gateway → Notification | Alert 목록·상세·단건/전체 읽음·Preference 조회/변경 | **READY 계약**. NOTI-I01~03, 6개 operation. S15P21A308-411 / BE-045, 2026-09-15 사용자 A/B/C 승인. 실제 구현·연동 검증은 별도 |
| Simulation → Financial | Twin Snapshot·매출·정산 Safe Context | 초안 있음 |
| Gateway → Financial | 최초 분석 Job 접수·조회·재시도, 동결 Twin·부분 기본 예상 | [FIN-I21~27](twin-public.md), BE-020 후속 사용자 승인 범위; 실제 검증/배포는 별도 |
| 소유 서비스 → AI Service | LLM 호출 (문장 생성·구조화) | 초안 있음 |
| Gateway → Simulation | 결과 리포트·일별 상세 조회 (SIM-02·SIM-03 프록시) | Simulation 내부 Controller 구현됨, Gateway 프록시는 **골격만**(미구현) |

**골격만**인 파일은 소비자 요구만 적혀 있다. 각 파일의 최신 상태를 확인한다.
Notification은 [승인 Spec](../../specs/2026-09-15-notification-internal-contract.md)에 따라
[290 구현 계획](../../specs/2026-09-15-notification-be045-plan.md)의 구현·기존 프론트 연결을 완료했다. 실제 실행 범위와 외부 의존성은 [290 검증 기록](../../reviews/2026-09-15-notification-be045-verification.md)을 따른다. 계약 READY와 실제 배포 완료는 구분한다.

## 호출 규약

[`common.md` §13 내부 호출 규약](../common.md#13-내부-호출-규약-internal-rest)에 인증·문맥 전달·오류·타임아웃이 있다. **계약을 쓰기 전에 그 절을 읽는다.**

## 이 디렉터리에 쓰지 않는 것

- **Kafka 이벤트** → [`event-contract.md`](../../event-contract.md). 비동기 계약은 그쪽이 정본이다
- **사용자용 API** → [`endpoints/`](../endpoints/README.md)
- **프롬프트 원문** → Spec. 계약에는 입출력 구조만 적는다 (프롬프트는 구현 판단이고 자주 바뀐다)
