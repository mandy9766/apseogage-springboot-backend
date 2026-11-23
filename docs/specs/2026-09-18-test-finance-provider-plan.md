# 테스트 금융망 준비 도구 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 교육용 금융망에서 대상 사업장의 전용 계좌·카드·거래를 안전하게 생성하고 재조회할 수 있는 개발용 도구를 제공한다.

**Architecture:** 서비스의 사업장별 회원 식별 규칙과 같은 회원을 사용한다. Node 표준 라이브러리 CLI를 개발 도구로 분리하며 일반 웹 API·AI Tool에는 쓰기 기능을 노출하지 않는다. 카드 서비스 수집/저장·공개 API·UI는 이 도구로 확인한 계약을 소비하는 다음 구현 단위이며 이 계획만으로 전체 작업 완료가 아니다.

**Tech Stack:** Node 24, node:test, fetch, node:crypto, node:fs. 신규 패키지 없음.

**Spec:** `docs/specs/2026-09-18-test-finance-collection-design.md` (사용자 상세 승인 완료).

## Global Constraints

- 기존 자료 삭제/덮어쓰기, 실제 금융기관 송금, 자동 ACTIVE 전환, 자동 재평가 활성화 금지.
- 커밋·푸시·MR·배포 금지. 현재 detached worktree 변경만 허용.
- 비밀번호·API 키·userKey·CVC·전체 계좌/카드번호는 문서나 Git에 남기지 않는다.
- CVC는 메모리에서만 사용하며 DB·Redis·S3·manifest·로그에 보관하지 않는다.
- 외부 쓰기는 기본 비활성이다. 제공자 실호출은 controller가 검토 후 실행한다.
- 제공자 쓰기 응답 유실 시 자동 재전송하지 않는다.
- 사업장 회원은 검증된 `biz_` 공개 ID + `@apseogage.local`이다.
- 테스트 입력은 합성이라고 표시하며 과거 날짜를 만들어 제공자 실이력이라고 주장하지 않는다.

### Task 1: 안전한 준비·조회 CLI와 회귀 테스트

**Files:**
- Create `scripts/test-finance/provider-client.mjs`: 허용 호스트/경로의 외부 호출, Header 구성, 응답 검증, 비밀 없는 오류.
- Create `scripts/test-finance/provision.mjs`: dry-run, read-only inspect, 명시적 apply, 단계별 journal.
- Create `scripts/test-finance/provision.test.mjs`: 테스트용 HTTP 경계 대역과 임시 폴더에서 실행 검증.
- Create `scripts/test-finance/README.md`: 실제 실행법, 비밀 설정, 중복/불명확 응답 복구, 범위·제한.

**Interfaces:** CLI `node scripts/test-finance/provision.mjs --business-id <biz_ULID> --run-id <ascii-id>`는 네트워크 없는 dry-run이다.
`--inspect`는 조회만 수행하고 존재하지 않는 회원을 생성하지 않는다.
`--apply --confirm-business-id <same-id> --journal <local-path>`가 있어야 쓰기한다.
API 키는 `SSAFY_FINANCE_API_KEY` 환경변수에서만 받는다. password/userKey/CVC 인자는 만들지 않는다.
명시적 product/merchant 선택이 필요하면 dry-run/inspect의 비밀 없는 목록과 CLI 옵션으로 받는다.

- [ ] Step 1: 테스트 파일을 작성한다. 다음은 첫 행동 테스트의 의도이며 실제 CLI stdout/종료 코드를 검사한다.

```js
const result = spawnSync(process.execPath, ['scripts/test-finance/provision.mjs',
  '--business-id', 'biz_01M2Q5VN2YQ08F43ZY9Z9GVFB0', '--run-id', 'qa-cafe-v1'],
  {encoding: 'utf8', env: {...process.env, SSAFY_FINANCE_API_KEY: ''}});
assert.equal(result.status, 0);
assert.match(result.stdout, /DRY_RUN/);
```

테스트에서 잡을 결함: 기본 실행의 외부 쓰기, 다른 사업장 confirm 허용, 임의 호스트/redirect로 비밀 전송,
실패 응답을 성공으로 저장, 계좌/카드번호·CVC의 stdout/journal 유출, 응답 유실 후 중복 생성,
기존 임의 계좌 선택, 동일 run 재실행의 이중 입금/결제.

- [ ] Step 2: `node --test scripts/test-finance/provision.test.mjs`로 미구현 실패를 확인한다.
- [ ] Step 3: 명세의 계좌·카드 API로 최소 구현한다. 기존 Java PoC·HeaderFactory와 제공자 명세를 대조한다.

```js
const memberId = `${businessId}@apseogage.local`;
// 전역 USER_KEY fallback 금지. 조회는 member/search, apply에서만 없을 때 member 생성.
// fetch는 redirect:'error', timeout, 응답 코드/자료 구조 검증을 적용한다.
// 쓰기 전 journal에 pending을 원자적으로 저장하고 성공 후 completed를 기록한다.
// pending은 재시작 시 자동 재전송하지 않고 사용자 확인 대상으로 중단한다.
```

상품은 조회하여 명시적으로 선택한 기존 상품을 사용한다. 조회 결과가 없다고 관리자 상품/가맹점을 임의 생성하지 않는다.
전용 계좌 2개 생성, 각각 1,000,000원 입금, 첫 계좌에서 10,000원 테스트 출금,
첫 계좌에 연결된 테스트 카드 1개 발급, 명시적 가맹점에 12,000원·18,000원 결제를 생성한다.
기존 계좌/카드에 입금·출금·결제하지 않는다. 새 카드 한도/청구 요일은 명시하고 자동 출금 가능성을 안내한다.
실제 번호는 메모리에서만 보유한다. journal의 HMAC fingerprint로 제공자 목록에서 재식별하며
HMAC 키는 별도 환경변수로 제공한다. 키 부재/변경·모호한 매칭이면 거절한다.
단일 journal에 대해 동시 실행 잠금을 사용하고, 같은 대상의 다른 run 중복 방지는 운영 가이드에 명시한다.
계좌/카드 생성 결과를 확정할 수 없으면 새 객체를 추측해서 계속하지 않는다.
키·CVC가 섞인 제공자 오류/원문은 출력하지 않는다. 조회 결과는 건수·금액·마스킹·제공 범위만 반환한다.
금액 타입과 카드 목록 API 경로는 제공자 원문을 확인하고 불일치 시 명시적 실패로 남긴다.

- [ ] Step 4: 같은 테스트 명령으로 green을 확인한다. 테스트용 가짜 HTTP 경계만 사용하며 실금융망을 부르지 않는다.
- [ ] Step 5: README에 키를 채팅/Git에 넣지 않는 실행법, 마스킹 출력, pending 복구, 외부 생성과 서비스 수집의 차이를 문서화한다.
- [ ] Step 6: self-review 결과와 red/green 출력·미검증 범위를 작업 보고서에 남긴다. 커밋하지 않는다.

### Task 2: 독립 리뷰와 제공자 인수

**Files:** 변경 도구 전체 및 `docs/verification/2026-09-18-test-finance-provider.md`.
**Interfaces:** Task 1의 CLI와 journal. 성공한 실제 응답에서 비밀 없는 ID/건수/금액만 검증 기록에 남긴다.

- [ ] Step 1: Task 1 diff·보고서와 설계를 독립 리뷰하여 spec/quality 판정을 받는다.
- [ ] Step 2: 중요한 결함은 구현 에이전트가 회귀 테스트와 함께 수정한다.
- [ ] Step 3: controller가 로컬 환경변수 키와 대상 사업장 제공자 바인딩을 확인한다. 조회 호출부터 실행한다.
- [ ] Step 4: 제공자 상품·가맹점·소유 범위가 확인된 경우에만 승인된 테스트 쓰기를 실행한다. 실패/불확실 결과는 중단한다.
- [ ] Step 5: 재조회 및 동일 run 재실행에서 객체·거래 수 증가가 없는지 확인한다.
- [ ] Step 6: 실제 확인한 결과와 미확인 청구 발행/자동 출금을 구분하여 기록한다.

### 실제 명세 불일치에 따른 인수 체크포인트

실호출에서 엑셀의 일부 카드 경로가 404였다. 계좌 생성 → 카드 발급 → 결제를 한 번에 실행하지 않고,
동일 journal의 `--through accounts|card|purchases`로 단계별 중단·재개를 제공한다.
상품·가맹점·사업장·run의 바인딩은 바꾸지 않는다. 상위 단계로 재개해도 완료된 외부 쓰기는 반복하지 않는다.
카드 발급 후 실제 목록·조회 계약을 검증하고 나서 결제 단계로 진행한다.
쓰기 응답이 모호하면 기존대로 pending을 유지하며 자동 재시도하지 않는다.

검증: accounts 단계에서는 카드/결제 쓰기 0건, card 단계에서는 결제 쓰기 0건,
단계 상향 재개에서는 계좌 생성·입출금·카드 발급이 중복되지 않아야 한다.

## 후속 단위

카드 수집/저장/API/UI는 승인된 전체 설계 범위에 포함한다. 제공자 인수 결과를 바탕으로
정확한 DTO·원본 필드·취소/청구 식별·소유 확인·지급 매칭을 별도 구현 계획으로 확정한 뒤 진행한다.
이 순서는 미확인 제공자 계약을 정상 수집 코드에 고정하지 않기 위한 의존성이다.
