# PoC 실호출 증거 (`samples/`)

> INF-001 · SSAFY 금융망 API 실호출 검증 결과물
> 관련 문서 [../capability-matrix.md](../capability-matrix.md) §2.5 · [../open-issues.md](../open-issues.md)

`capability-matrix.md` 의 확인 방법 `호출` 표기는 이 폴더의 파일을 근거로 삼는다.

## 파일

| 파일 | 무엇 | 생성 |
| --- | --- | --- |
| `ssafy-poc-findings.md` | 8개 검증 항목의 결과 요약 | `SsafyFinancePoCTest` 가 생성 — **손으로 고치지 않는다** |
| `ssafy-01-account-list.json` | 계좌 목록 응답 (마스킹) | 〃 |
| `ssafy-02-transactions-12m.json` | 12개월 거래내역 응답 (마스킹) | 〃 |

이 README 만 사람이 쓴다. 나머지는 테스트를 다시 돌리면 덮어써진다.

## 마스킹

커밋되는 파일이므로 `PoCDumpWriter` 가 저장 전에 가린다.

| 대상 | 처리 |
| --- | --- |
| `apiKey` `userKey` `token` 계열 | `****` |
| `accountNo` 계열 | 앞 4자리 + 뒤 4자리만 (`0012********3603`) |
| `userName` `userId` `email` | `****` |

`userName` 이 목록에 있는 이유 — 2026-09-09 첫 실행 덤프에 예금주명이 원문으로
남았다. 자격증명은 아니지만 `field-mapping.md` §9 가 이미 "수집 목적 밖, 개인정보를
늘리지 않는다" 로 버리기로 정한 값이다. 저장하지 않기로 한 값을 증거 파일로 커밋하면
같은 값이 다른 경로로 남는다.

마지막 방어선은 키 이름이 아니라 값이다 — `SsafyFinancePoCTest` 8번이 저장된 파일
전체를 훑어 실제 `apiKey`·`userKey`·계좌번호·`userId` 문자열이 남아 있지 않은지 확인한다.

## probe 계정 (OI-018 검증)

**2026-09-10, BE-003 착수 전 `userId` 형식 검증으로 계정 1건을 만들었다. 되돌릴 수 없다.**

| | |
| --- | --- |
| `userId` | `biz-biz_01JAV8Q3M7XKPZ9WY2RTBCDEFG@apseogage.local` |
| 만든 이유 | OI-018 — 합성 이메일(실제 수신 불가 도메인)을 금융망이 받아 주는지 확인 |
| 만든 방법 | `ssafyPoc` 태스크가 **아니다.** `SsafyMemberClient` 와 같은 엔드포인트로 `POST /member/search` → `POST /member` 두 번만 직접 호출했다 |
| 함께 만든 것 | **없다.** 상품·계좌·거래는 만들지 않았다 |

**운영 데이터와 충돌하지 않는다.** 로컬파트가 실제 `businessPublicId` 가 아니라
`common.md`·`ds.md` 의 **문서 예시 ULID**(`biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` + 1자)에서 왔다.
실제 사업장이 이 ULID 를 발급받을 확률은 ULID 난수부 충돌 확률과 같다.

또한 이 probe 는 접두사가 `biz-biz_` 인 **구 형식**이다. OI-018 이 최종 채택한 형식은
`biz-` 를 뺀 `{businessPublicId}@apseogage.local` 이므로, 운영이 만들 주소와 형태부터 다르다.

이 계정으로 확인된 것과 `E4002`·`E4003` 실측(OI-006 해소)은
[`../open-issues.md`](../open-issues.md) 의 OI-018 · OI-006 에 있다.
`apiKey`·`userKey` 원문은 어디에도 남기지 않았다.

## 숫자를 읽기 전에

**계좌 A 의 첫 거래 `191618`("PoC probe string")은 테스트가 만든 것이 아니다.**
`Q1001` 원인을 찾는 과정에서 `transactionBalance` 의 타입을 확인하려고 curl 로 직접 만든
수동 거래다. **테스트를 다시 돌려도 재생성되지 않는다.**

`ssafy-poc-findings.md` 의 **계좌 A 10건 / 합계 4,010,000원은 이 수동 거래 1건(500,000원)을
포함한 값**이다. 테스트만으로 만들어지는 값은 9건 / 3,510,000원이다. 멱등성(7번)·잔액
정합성(5번) 판정에는 영향이 없다 — 같은 계좌를 두 번 읽어 비교하는 것이라 시작 건수와
무관하다.

`findings` 파일은 테스트가 덮어쓰므로 이 사실은 여기(README)가 정본이다.

**금액은 실제 자산이 아니다.** 잔액·거래금액은 전부 SSAFY 교육용 샌드박스의 테스트 계좌
값이고, 계좌 자체도 이 PoC 가 만든 것이다.

## PoC 계좌 2개의 역할 — 섞어 쓰지 않는다

테스트는 계좌 목록의 앞 두 개를 쓰고, **역할이 다르다.**

| 계좌 | 역할 | 규칙 |
| --- | --- | --- |
| **A** (목록 첫 번째) | 수집 멱등성(FR-DATA-011) · 잔액 정합성 · 12개월 조회 검증 | **1원 인증을 호출하지 않는다** |
| **B** (목록 두 번째) | 1원 인증(`openAccountAuth`) 전용 | **이력을 신뢰할 수 없다.** 건수·합계를 근거로 쓰지 않는다 |

### 왜 나눠야 하는가

`openAccountAuth` 는 **실제 1원 입금 거래를 남기고, 되돌릴 수단이 없다.**
PoC 를 한 번 돌 때마다 계좌 B 에 거래가 1건씩 영구히 쌓인다 — 4회 실행에서
12 → 13 → 14 → 15건으로 늘었다.

계좌 A 는 인증을 걸지 않으므로 4회 모두 **10건 · 4,010,000원 · `external_record_id`
목록까지 동일**했다. 멱등성 판정이 성립하는 것은 이 때문이다.

**계좌 B 건수는 실행마다 증가하므로 문서에 적힌 수치는 특정 시점 기준이며 정확한 값이
아니다.** 이 README 와 `capability-matrix.md` §2.5 의 B 건수·번호 범위는 테스트를 돌릴
때마다 갱신하지 않는다. 정확한 현재 값이 필요하면 `ssafy-poc-findings.md` 를 본다 —
그 파일은 실행할 때마다 다시 생성된다. 계좌 A 의 수치는 불변이므로 그대로 인용해도 된다.

BE-004·BE-005 개발 중 이 테스트를 반복 실행할 때:

- 1원 인증을 다루는 작업은 B 를 쓴다. B 의 거래가 늘어나는 것은 정상이다
- **수집 멱등성 검증은 반드시 A 에서 한다.** B 로 하면 "두 번 수집했더니 건수가 늘었다"
  는 잘못된 결론이 난다 — 늘어난 원인은 수집이 아니라 인증이다
- **A 에 1원 인증을 한 번이라도 걸면 되돌릴 수 없다.** 계좌 이력을 리셋하는 수단이 없다

상세는 `open-issues.md` OI-021.

## 다시 만들려면

```
./gradlew :financial-service:test --tests '*SsafyFinancePoCTest'
```

저장소 루트 `.env` 에 `SSAFY_FINANCE_API_KEY` 와 `SSAFY_FINANCE_USER_ID`(또는 이미 확보한
`SSAFY_FINANCE_USER_KEY`)가 있어야 한다. 없으면 실패가 아니라 **건너뛴다** — 자격증명이
없는 CI 와 팀원의 빌드를 깨지 않는다.
