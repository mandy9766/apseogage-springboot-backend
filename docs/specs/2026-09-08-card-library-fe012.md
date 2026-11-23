# FE-012 카드 라이브러리·인라인 금액 편집 화면 구현

작성일: 2026-09-08

- 담당자: 박상은
- Jira: [S15P21A308-302](https://ssafy.atlassian.net/browse/S15P21A308-302) · Sprint 3
- 근거 Requirement: FR-SCN-003, FR-SCN-004, FR-SCN-021, FR-SCN-025 / BR-042
- 근거 문서: [프론트엔드 화면 구현 계약](../FRONTEND_PROTOTYPE_CONTRACT.md) · [프론트 구조 규범](../../frontend/src/README.md) · [v6 연결 규칙](../api-spec/prototype-v6.md) §7 · [최종 프로토타입 기준](../PROTOTYPE_FINAL_ALIGNMENT.md) §2
- 관련 API: [CARD-01](../api-spec/endpoints/card.md) · [CARD-02](../api-spec/endpoints/card.md) · [CARD-03](../api-spec/endpoints/card.md)
- 관련 Event: 없음
- 이전 Spec: 없음
- 요구사항과 차이: 없음. 이번 범위는 FE-012의 화면·샘플 상태 구현이며 실서비스 연동 완료가 아니다.
- API 변경 여부: **없음.** 인라인 금액 편집은 기존 CARD-02/03 의 DIRECT 효과 `value` 를 사용한다. `CARD-01~03` 은 `REVIEW` 를 유지하며 이 Spec 이 승인·구현 완료를 뜻하지 않는다. 계약 확정은 `BE-028~032` 담당과의 공동 승인 대상이다.
- Event Contract 변경 여부: 없음

## 목표 및 범위 확인 근거

Sprint 3(2026-09-08~15) 의 `FE-012` 를 진행한다. **2026-09-09 에 전제가 두 개, 2026-09-10 에 하나가 더 바뀌어 이 Spec 을 두 번 개정했다.**

| 처음 전제 | 지금 |
| --- | --- |
| `features/scenario-editor/` 에 대시보드 패턴으로 새로 만든다 | `S15P21A308-403` 병합으로 **FSD 구조가 확정**됐다. 화면은 이미 `pages/ui/simulation.tsx` 의 `SimPick` 으로 이관돼 있다 |
| 화면 마크업이 내 범위다 | [프론트엔드 화면 구현 계약](../FRONTEND_PROTOTYPE_CONTRACT.md) 이 `FE-012` 를 *"`SimPick` 카드 목록·6개 카테고리/전체·검색·선택 표시·인라인 금액·사용자 정의 카드 유지. 선택 토글과 금액 편집 분리"* 로 규정했다 |
| `SimPick` 에 인라인 금액 편집이 없다 | **2026-09-10 확인: 이미 있다.** `S15P21A308-403` 이 `amtOn`/`amtVal` 편집 전환을, `S15P21A308-305` 가 `moneyValues`·`cancelledAmount`·`amountError` 를 넣어 Enter 확정·Escape 복원·취소 직후 blur 재저장 방지까지 동작한다 (`simulation.tsx:619~675`) |

**마크업은 `S15P21A308-403` 이 만들고 배치·디자인을 계속 담당한다. 이 Spec 의 범위는 그 위에 올리는 데이터·계약·검증이다.**

`-403` 의 `SimPick` 은 프로토타입 런타임을 기계적으로 이관한 상태다 — 카드가 `['직원 채용', '월 -280만원', '매출 +8%', 'people']` 처럼 **표시 문자열**이고, 파일 상단이 `@ts-nocheck` + `eslint-disable` 인 **호환 계층**이다. [프론트 구조 규범](../../frontend/src/README.md) 이 *"`prototype-v7` slice 는 동작 변화 없이 이전하기 위한 호환 경계이며, 신규 비즈니스 기능은 이 전역 호환 패턴을 복제하지 않고 일반 의존성 규칙에 따라 구현한다"* 고 정한다.

따라서 이 작업은 **표시 문자열을 계약 있는 데이터로 바꾸고, 금액 편집 로직을 정식 레이어에 두는 것**이다. 화면 파일 자체를 가져오지 않는다.

`FR-SCN-021` 이 화면 형태를 규정한다 — *"카드 선택은 간결한 검색·선택·금액 수정 목록으로, 나비효과는 배치 카드 클릭 모달로 제공"*. 나비효과는 이번 범위가 아니다.

## 2026-09-10 착수 전 실제 상태 확인

`Develop`(`4563eda`) 의 `SimPick` 을 직접 읽어 화면 계약의 `FE-012` 요구와 대조했다. **요구의 대부분이 이미 구현돼 있다.**

| 화면 계약 요구 | 상태 | 근거 |
| --- | --- | --- |
| 카드 목록 · 6개 카테고리 | 있음 | `simulation.tsx:122` `PICK_CATS` 6분류, `:400` `ALL_CATS` 가 `직접 입력` 을 더한다 |
| `전체` | **없음** | `ALL_CATS` 에 `전체` 항목이 없다. 검색(`:404` `searching`)으로만 전 분류를 가로지른다 |
| 검색 | 있음 | `:404~406` `it[0].includes(q)` |
| 선택 표시 | 있음 | `:345` `sel` 과 상단 `고른 카드` 칩 목록 |
| 인라인 금액 편집 | 있음 | `:619~675`. `:352` `amtOn` 편집 전환, `:646` Enter 확정·Escape 복원, `:646` blur 확정 |
| 취소 직후 blur 재저장 방지 | 있음 | `:347` `cancelledAmount` ref 가 `commit()` 을 막는다 |
| 선택 토글과 금액 편집 분리 | 있음 | 금액 버튼·입력의 `e.stopPropagation()` (`:662`, `:648`) |
| 사용자 정의 카드 유지 | 있음 | `:354` `mine`, `:409` `GUESS` 로 분류·금액을 추정한다 |
| 초안 유지 | 있음 | `:360` `onDraftChange` → `usePreviewDraft` 의 `PreviewDraftInput` |

`S15P21A308-403`(Juyeon Choi) 이 편집 전환을, `S15P21A308-305`(박재명) 이 `moneyValues`·`cancelledAmount`·`amountError` 를 넣었다. **구현 범위 ④ 는 "없는 것을 만드는 일" 이 아니라 "있는 것을 정식 레이어로 옮기고 단위·식별자를 바로잡는 일" 이다.**

남은 차이는 화면이 아니라 **데이터·단위·식별자** 다.

| 이 Spec 의 요구 | 지금 |
| --- | --- |
| 저장·전송은 정수 `원` (§핵심 설계 2) | `:346` `moneyValues[name] = -280` 으로 **만원 숫자**를 그대로 들고 있다. 환산이 없다 |
| 금액은 0 이상 **절댓값** + 방향 | 음수 만원을 그대로 저장하고 `:672` `money < 0` 으로 색을 고른다 |
| 카드는 `presetId` 로 구분 (§핵심 설계 3) | `:401` `meta[n]` · `SIM_MONEY['직원 채용']` 처럼 **이름 문자열**이 키다. 동명 카드를 구분할 수 없다 |
| 빈 값은 `null` 이고 `0` 과 다르다 | `:621` `money != null` 로 편집 가능 여부만 가른다. 빈 값 상태가 없다 |
| 늦은 응답 `STALE` · `계산 중` | 없다. 로컬 상태만 바꾼다 |
| 프리셋 26장은 `entities` | `:122` 안에 리터럴로 박혀 있다. `frontend/src/entities/` 에는 v7 호환 목 `prototype-data.ts`(전역 `prototypeWindow` 주입, 이전 세대 16장 `cardLibrary`)와 `README.md` 만 있고 **slice 가 하나도 없다** |
| 잘못된 입력에 오류 표시 | `:626` 에 있으나 만원 기준 정규식이라 원 환산 규칙과 함께 다시 판정해야 한다 |

`usePreviewDraft` 의 `PreviewDraftInput.amounts` 도 `Record<string, number>` 로 **이름 → 만원** 이다. ③ 은 새 저장소를 만드는 일이 아니라 이 타입을 `presetId` · 정수 원 기준으로 바꾸는 일이다.

**따라서 겉모습은 바뀌지 않는다.** 이번 작업의 성과는 화면이 아니라 계약이다.

## 2026-09-10 설계 개정 ② — 일회성·할부, 사용자 정의 카드 분류, 업종 카드

세 가지 제품 결정이 추가됐다. 셋 다 기존 계약에 자리가 있고, 하나만 계약 확장이 필요하다.

| 결정 | 계약 근거 | 이 Spec 의 반영 |
| --- | --- | --- |
| 일회성 카드는 기간 단계에서 달 대신 **일시불/할부** 를 고른다 | [효과 공통 계약](../api-spec/card-effect.md) `effectType` `ONE_TIME_*` · `paymentTerms{mode, installmentMonths, upfrontRate}`. 분할은 일회 금액 유출만 | `directInputSchema.effectType` 이 분기 축. `allowsInstallment()` 는 `ONE_TIME_EXPENSE`+`KRW` 만 true. **개월 수만 받고 `upfrontRate=0` 고정.** 실행 월은 `SimPlace` 배치가 정하므로 `SimWhen` 은 달을 묻지 않는다. `SimWhen` 분기 자체는 `FE-013`(306) 범위 |
| 사용자 정의 카드는 **LLM 이 카테고리·일회/반복을 판단하고 나비효과를 만든다** | [CARD-10](../api-spec/endpoints/card.md) 이 `customTitle` 로 정성 제안을 돌려준다. 숫자는 만들지 않는다 (FR-SCN-014). 늦은 응답 폐기를 §4 가 요구 | 카테고리·일회/반복 판단은 어느 계약에도 없어 **`CARD-10` 응답에 `classification{suggestedCategory, suggestedEffectType}` 를 비구속 제안으로 추가** 한다(미승인). 실패 시 지금의 `GUESS` 규칙으로 초안 + 직접 선택 (FR-AI-013). 상태 기계 `IDLE → CLASSIFYING → SUGGESTED \| UNAVAILABLE`, 입력 변경 시 `STALE`. "자연어 카드 생성 구현 안 함"(정의서 §909) 과의 경계: LLM 은 분류·제안만, 값은 사용자 |
| 더미 카드를 늘리되 **카페·요식업 한정** | `CARD-01` 에 업종 파라미터 없음. 업종 Enum 은 [biz.md](../api-spec/endpoints/biz.md) `CAFE\|RESTAURANT\|BAKERY\|BAR\|OTHER` | 프리셋에 `industries` 를 두고 매장 업종으로 거른다. 없거나 `OTHER` 면 공통 26장만 (FR-SCN-025). `CARD-01` 에 `industry` 쿼리 제안(미승인). 외부 변화를 뺀 5개 카테고리에 4장씩, 20장 초안을 작성해 검토받는다. **외부 충격·가정 카드는 새로 만들지 않는다**(2026-09-10 결정) — 외부 변화는 프로토타입 공통 4장만 둔다. 새 카드는 손으로 쓴 `RIPPLE` 이 필요 없다 — `CARD-10` 이 `presetId` 로도 제안한다 |

**어휘를 계약 것으로 바꿨다.** ① 의 첫 구현이 쓰던 `MONTHLY / ONE_TIME / TIMES_PER_YEAR / AS_NEEDED` 는 계약에 없는 말이었다. `effectType`(`ONE_TIME_EXPENSE`·`RECURRING_EXPENSE`·`ONE_TIME_INCOME`·…) + `recurrence` + `valueUnit`(`KRW`·`DAY`) 으로 같은 것을 표현한다. `TIMES_PER_YEAR`(돌발 지출)·`AS_NEEDED`(외주 활용)는 계약상 **`ONE_TIME_EXPENSE` + 비연속 시작 월 여러 개** 이고 `SimWhen` 이 이미 `starts[]` 로 지원한다. `정산 지연` 은 금액이 아니라 일수(`valueUnit: DAY`)다. 카테고리 코드도 `CARD-01` Query 의 `STAFF|FACILITY|MARKETING|FINANCE|OPERATION|EXTERNAL` 을 쓴다 — 어제 "Enum 대응 미확정" 이라 적었으나 Query 에 문서화돼 있었다.

계약이 "…등" 으로 열어 둔 자리에 프리셋 Schema 유형으로 `RECURRING_INCOME`(배달앱 입점·가격 인상 — 실제 매출 유입)·`SETTLEMENT_DELAY` 를 뒀다. **비용 절감은 수입이 아니다** — `RECURRING_EXPENSE` + `direction: DECREASE` 로 둔다(수수료 재협상·요금제 변경·임대료 재계약·보험 정리). 수입 증가와 비용 절감을 섞으면 손익 계산과 문구가 흐려진다(2026-09-10 결정). `contractNote` 로 표시했고 `CARD-01` 승인 때 확정한다.

"설정 모달" 의문은 해소됐다 — 정의서 §3578 의 "선택 후 열리는 효과 설정 모달" 은 화면 계약이 `FE-011`(301) 로 보낸 나비효과 모달이다. 이 Spec 범위가 아니다.

### 초안 상태 모델 (③ 의 목표 형태)

```ts
interface CardDraft {
  cardId: string                                   // 초안 내 식별자 — 같은 프리셋 여러 장 가능
  source:
    | { kind: 'PRESET'; presetId: string }
    | { kind: 'CUSTOM'; title: string; category: CardCategoryCode | null;
        classification: 'IDLE' | 'CLASSIFYING' | 'SUGGESTED' | 'UNAVAILABLE' | 'STALE' }
  effectType: EffectType                           // 분기 축 — 프리셋 값 또는 제안을 사용자가 확정
  amountWon: number | null                         // 정수 원 절댓값, null = 미입력
  paymentTerms: PaymentTerms | null                // ONE_TIME_EXPENSE 만
  schedule: { starts: number[]; len: number } | null  // 반복 카드만 (SimWhen)
  autoPlaced: boolean
}
```

`PreviewDraftInput.picked`/`amounts`(이름→만원)는 `SimWhen`·`SimPlace`·결과 화면이 읽고 있다. **`cards` 를 옆에 추가하고 기존 필드는 어댑터로 파생**시킨 뒤 화면별로 옮긴다. 한 번에 바꾸면 세 화면이 깨진다.

**③ 구현 (2026-09-10)** — `features/scenario-draft/cardDraft.ts`. `PreviewDraftInput` 에 `cards` 를 더하고 `usePreviewDraft.update()` 가 `reconcileCards()` 로 두 형태를 맞춘다. 레거시 패치(`picked`/`amounts`/`pickState`/`plans`/`autos`)는 레거시 값을 그대로 두고 `cards` 만 파생하므로 **화면이 보는 값은 바뀌지 않는다.** `cards` 패치는 레거시를 파생한다 — 아직 아무도 쓰지 않는다. 사용자 정의 카드는 `custom:<title>` 로 식별하고 `classification: 'IDLE'` 에서 시작한다. 일수 카드(정산 지연)는 `amountWon` 을 담지 않는다. 비용 절감 카드를 `cards` → 레거시로 되돌리면 부호가 `+` 가 된다 — 프로토타입 `-20` 표기가 아니라 나비효과 방향이며, ⑤ 에서 화면이 옮겨질 때 드러난다.

## 구현 범위

**① 카드 프리셋 데이터 (`entities`)**

- 프로토타입 `PICK_CATS` 6분류 26장을 `CARD-01` 응답 형태의 데이터로 정의한다. **여기에 카페·요식업 20장(외부 변화를 뺀 카테고리당 4장) 초안을 더한다.**
- `presetId` · `title` · `icon` · `category` · `kind` · `industries` · `directInputSchema{effectType, valueUnit, …}` · `effectSchemas[]` · `scheduleSchema` · `relatedPresetIds` · `conflictPresetIds`. 어휘는 계약 것이다 (§2026-09-10 설계 개정 ②).
- `rules.ts` 에 계약 해석 순수 함수를 둔다 — `isOneTime` · `allowsInstallment` · `installmentTerms` · `unitLabelOf`. `SimWhen`(`FE-013`) 이 같은 함수로 분기한다.
- `CARD-01` 검증 항목대로 **모든 프리셋에 `directInputSchema`·`scheduleSchema` 와 1개 이상의 `effectSchema`** 를 둔다.
- 금액은 `defaultValue = null`. 프리셋 예시 금액을 확정값으로 채우지 않는다 (`CARD-01` 구현 메모).

**② 금액 환산·검증 로직 (`shared/lib`)**

- 기존 `shared/lib/money.ts` 를 확장한다. 만원 표기와 정수 원의 상호 환산, 유효성 판정.
- 규칙은 §핵심 설계 2. 순수 함수로 두고 테스트를 함께 쓴다.

**③ 카드 초안 상태 (`features/scenario-draft`)**

- `scenarioDraftStore.ts` 는 `DraftSession<T>` 로 이미 일반화돼 있다. **저장소 자체를 고치지 않는다.** 바꿀 것은 `T` 에 해당하는 `usePreviewDraft.ts` 의 `PreviewDraftInput` 이다.
- `amounts: Record<string, number>`(이름 → 만원) 를 `presetId` 키와 정수 원 기준으로 바꾸고, 입력 중 값과 마지막 저장 값을 구분한다.
- 카테고리 이동·검색·이전 단계 이동에도 초안이 유지된다 (`FR-SCN-021`, `FR-SCN-026`). **이미 `onDraftChange` 로 동작하므로 회귀시키지 않는 것이 기준이다.**
- 필수값 누락 판정과 안내 메시지 (`FR-SCN-004`). 가정 선택으로 값을 대체하지 않는다.
- `PreviewDraftInput` 은 `SimWhen`·`SimType`·`SimPlace` 도 함께 쓴다. 필드를 바꾸면 `FE-010`·`FE-013` 범위에 닿으므로 **`amounts`·`pickState` 밖은 건드리지 않는다.**

**④ 인라인 금액 편집 로직 이관 (`features`)**

- **이미 `SimPick` 안에 있다** (`:619~675`). 새로 만들지 않고 확정·취소·검증 로직을 화면 밖 순수 단위로 꺼낸다.
- 지금 동작 중 **유지할 것**: 선택 토글과 금액 편집 분리, Enter 확정, Escape 복원, 취소 직후 blur 재저장 방지, 오류 문구를 입력 옆에 표시.
- 지금 동작 중 **고칠 것**: 만원 숫자 저장 → 정수 원, 이름 키 → `presetId`, 빈 값과 `0` 구분, 음수 저장 → 절댓값 + 방향.
- 늦은 응답 폐기와 `STALE`·`계산 중` 표시는 새로 넣는다. 규칙은 §핵심 설계 2.
- **④ 구현 (2026-09-10)** — `features/card-library/`. `amountEdit.ts` 가 확정·취소·검증의 순수 상태 기계다: `beginAmountEdit`(현재 값을 만원으로, 없으면 빈 칸) → `changeAmountText` → `commitAmountEdit` 이 `SAVED`(정수 원) / `CLEARED`(빈 값 → `null`) / `REJECTED`(오류와 함께 열림) / `IGNORED`(취소·확정 직후 blur) 를 돌려준다. `classification.ts` 가 사용자 정의 카드 분류 상태 기계다: `requestId` 로 늦은 응답을 버리고, 제목이 바뀌면 `STALE`, AI 가 `null` 이면 `UNAVAILABLE` + 로컬 규칙(`SimPick` 의 `GUESS` 를 옮김 — 예시 금액은 가져오지 않음). `api.ts` 는 CARD-10 어댑터 자리(`classification` 제안 기준, 미승인)이며 `unavailableClassifier` 로 AI 없이도 흐름이 돈다. 화면 연결은 ⑤ 다.

**⑤ `SimPick` 연결**

- `pages/ui/simulation.tsx` 의 `SimPick` 이 ①~④를 `import` 해서 쓰도록 최소 변경한다. 같은 파일이 이미 `@/shared/lib/prototype-runtime` 을 import 하므로 같은 방식이다.
- **하드코딩 표시 문자열을 데이터에서 파생된 값으로 교체**하고, 이미 있는 금액 편집 UI 의 상태를 ③·④ 로 갈아끼운다.
- 배치·디자인·구획은 바꾸지 않는다. `S15P21A308-403` 담당 범위다.
- **⑤ 는 마지막에 한다.** 2026-09-10 기준 미머지 브랜치 `fix/fe-anomaly-legacy-entry-S15P21A308-308`(`FE-019`, 박재명) 이 이 파일에서 165줄을 삭제한다. 그 MR 이 머지되기 전에 같은 파일을 고치면 충돌한다. ①~④ 는 이 파일에 닿지 않으므로 먼저 진행할 수 있다.
- `전체` 탭은 Jira 구현 범위("전체/6개 카테고리")에도 명시된 확정 요구다. ⑤ 에서 넣었다.
- **⑤ 구현 (2026-09-10, `308` 머지 후)** — `SimPick` 의 `PICK_CATS` 리터럴을 `buildPickCats(industry)` 로 바꿔 프리셋에서 파생한다. 튜플 모양 `[name, cost, eff, icon, categoryLabel, presetId, source]` 은 유지해 구획·순서·스타일을 건드리지 않았다. 금액 편집은 `amountEdit` 상태 기계, 사용자 정의 카드는 `classification` 상태 기계 + `classifier` prop(기본 `unavailableClassifier` → 로컬 규칙) 으로 갈아끼웠고 가짜 `setTimeout(1800)` 분류를 제거했다. 빈 값은 `—` 로 보이며 편집 가능하다. **금액이 필요한 선택 카드에 값이 없으면 CTA 를 막고 "금액을 입력해주세요 (N장)" 을 보여준다** — 그대로 두면 `simulation-result.tsx` 의 `simCost` 폴백이 -150만원을 몰래 넣기 때문이다 (FR-SCN-004). 부수 변경: `prototype-data.ts` `SHOP.industry = 'CAFE'`, `SIM_MONEY` 의 절감 2장 부호 `+`, 기존 테스트의 `-1.5` 입력을 `1.5` 로.

## 제외 범위

- **화면 마크업·배치·디자인·CSS** — `S15P21A308-403` 범위다. `SimPick` 의 구획·순서·열 비율·폰트·색·여백·CTA 위치를 바꾸지 않는다.
- **새 화면 파일·새 라우트 생성** — 화면 계약이 `SimPick` **유지**를 요구한다. `features/scenario-editor/` 를 새로 만들지 않는다.
- **폐기 라우트 제거** — 어제 Spec 의 구현 범위 ⑥ 이었다. `S15P21A308-403` 병합으로 라우팅이 `app/App.tsx` 의 `prototypeViewsByPath` 로 정리되면서 `SCR-07`·`SCR-08` 경로가 이미 없어 **해소됐다.** 제거할 대상이 남아 있지 않다.
- **나비효과** — `FR-SCN-021` 이 배치 단계 모달로 규정하고 화면 계약이 `FE-011`(301) 에 배정했다. `-403` 에 남아 있는 구 `RIPPLE` 모델(원 금액·`AI 예상`·단일 `합치면` 합계)은 이번에 손대지 않는다.
- **실행 월·유형·타임라인** — `FE-013`(306) · `FE-010`(300). 화면 계약이 `SimWhen`·`SimType`·`SimStepBar` 를 `FE-013`, `SimPlace` 를 `FE-010` 으로 확정했다. 어제 Spec 에 적었던 `FR-SCN-019` 배정 정정 제안은 **화면 계약으로 해소돼 불필요하다.**
- **실제 `CARD-01/02/03` 호출** — `BE-030` 대기. 이번에는 프리셋 데이터를 로컬로 공급하고 어댑터 자리만 만든다.
- **`FR-SCN-025`** 업종 맞춤 카드 목록은 Medium 이다. 업종 정보 없이 공통 흐름이 동작하는 것만 보장한다.
- API 상태 승격, Jira 완료 처리, 커밋·푸시·MR 생성.

## 핵심 설계

### 1. 레이어 배치 — FSD 의존성 규칙을 따른다

[프론트 구조 규범](../../frontend/src/README.md) 의 `app → pages → features → entities → shared` 를 지킨다.

| 무엇 | 어디 | 근거 |
| --- | --- | --- |
| 카드 프리셋 26장 | `entities` | 규범이 *"원본 목 데이터는 `entities`"*. `FE-010`·`FE-011`·`FE-013` 도 공유한다 |
| 금액 환산·검증 | `shared/lib/money.ts` **확장** | 비즈니스 독립 순수 함수. 이미 파일과 테스트가 있다 |
| 카드 초안 상태 | `features/scenario-draft` **확장** | 이미 존재한다. 규범이 *"화면 간 공유 클라이언트 상태는 Zustand"* |
| 인라인 금액 편집 컴포넌트 | `features` | 사용자가 수행하는 기능 |
| 화면 조합 | `pages/ui/simulation.tsx` (**`S15P21A308-403` 소유**) | 화면 계약이 `SimPick` 유지를 요구한다 |

- **새 slice 를 미리 만들지 않는다.** 규범이 *"비어 있는 레이어나 한 파일만 감싸는 이름 반복 폴더를 미리 만들지 않는다"*, *"재사용이 확인되기 전에는 무조건 `shared` 로 올리지 않는다"* 고 정한다.
- slice 밖에서는 `index.ts` 공개 API 만 import 한다.
- 스타일은 컴포넌트와 같은 폴더의 CSS Module 에 둔다. 어제 Spec 의 `prototype-fonts.css` 재사용 항목은 **불필요해졌다** — `-403` 이 `app/styles` 와 `shared/ui/prototype-design-system.tsx` 로 정리했다.

### 2. 금액 규칙 — [v6 연결 규칙](../api-spec/prototype-v6.md) §7

| 규칙 | 내용 |
| --- | --- |
| 단위 | UI 는 `만원`, 저장·전송은 정수 `원`. `1.5만원 = 15000원`. 소수 만원은 원으로 정확히 환산 가능할 때만 허용 |
| 빈 값 | `null`(미완성). **`0` 이 아니다.** `0` 은 프리셋이 허용할 때만 유효 (`CARD-01` 의 `defaultValue = null`) |
| 부호 | 금액은 0 이상 **절댓값**. 유출·유입은 효과 종류/방향으로 표현. UI 의 `−280만원` 표시를 음수로 전송하지 않는다 |
| 잘못된 입력 | 숫자만 추출해 금액을 바꾸지 않는다. 오류를 입력 옆에 표시하고 자동 저장하지 않는다 |
| 확정·취소 | Enter 또는 유효한 blur 로 확정, Escape/취소는 이전 값 복원. **취소 직후 blur 가 다시 저장하지 않게 한다** |
| 선택과 분리 | 금액만 고쳐도 카드가 선택/해제되지 않는다 (화면 계약 명시 요구) |
| 초안 유지 | 카테고리·검색·이전 단계 이동에도 값을 유지한다 (`FR-SCN-021`, `FR-SCN-026`) |
| 늦은 응답 | 편집 직후 `STALE`, 요청 중 `계산 중`, 실패 시 재시도. 이전 요청의 늦은 응답이 최신 입력을 덮지 않는다 |

미완성 입력은 `INCOMPLETE` 로 보존할 수 있으나 실행은 막는다.

### 3. 계약 경계 — `REVIEW` 를 코드에 고정하지 않는다

`CARD-01~03` 이 `REVIEW` 이므로 **요청·응답 필드명을 컴포넌트 prop 에 박지 않는다.** `entities` 의 프리셋 타입은 FE 내부 표시 모델이고, 실제 연동 시 승인된 계약과 **어댑터**에서 대응한다. `FE-008` 대시보드가 `model.ts` 를 *"FE 내부 표시 모델, HTTP DTO 아님"* 으로 둬서 `DASH-01` `REVIEW` 상태로 화면을 완결한 것과 같은 방식이다.

카드는 이름이 아니라 `presetId`/`cardId` 로 구분한다. 동일 이름 카드가 여럿일 수 있다.

### 4. 호환 계층을 확장하지 않는다

`pages/ui/simulation.tsx` 는 `@ts-nocheck` + `eslint-disable` 인 v7 호환 경계다. 이 파일에 로직을 더 넣지 않고 **`import` 로 연결만 한다.** 같은 파일이 이미 `@/shared/lib/prototype-runtime` 을 import 하므로 같은 방식이다.

규범이 *"신규 비즈니스 기능은 이 전역 호환 패턴을 복제하지 않는다"* 고 정한다. `prototypeWindow.X = function` 형태를 새로 만들지 않는다.

### 5. 브라우저는 계산하지 않는다

공헌이익·잔액·Cash Gap·나비효과를 프론트에서 계산하지 않는다. 프로토타입의 데모 상수(`window.SIM_MONEY`, 고정 잔액 배열, 자동 채워진 효과율·기간)를 로직으로 복사하지 않는다. 화면 계약 공통 기준 3번이 같은 요구다.

### 6. `외부 변화` 카테고리

`원재료비 상승`·`정산 지연`·`매출 급감`·`돌발 지출` 은 사용자의 결정이 아니라 외부 충격이다. 이번에는 프로토타입대로 같은 레일에 두되, 별도 축으로 분리할지는 `CARD` 계약 논의에 올린다. 화면 계약이 *"6개 카테고리/전체 유지"* 를 요구하므로 **이번에 구조를 바꾸지 않는다.**

### 7. 검색 원본과 표시 탭을 나눈다 (2026-09-11 리뷰)

`ALL_CATS` 는 `[전체, …6개 분류, 직접 입력]` 이고 **`전체` 는 프리셋을 한 벌 더 들고 있는 표시용 묶음**이다. 검색이 그 배열 전체를 훑어, 모든 프리셋이 검색 결과에 두 번 들어갔다.

거기에 렌더링 키가 이름이라 **같은 키가 두 개**가 되고, React 가 행을 정리하지 못해 검색어를 좁힌 뒤에도 이전 행이 남았다. 리뷰가 `직원 채용` 검색에서 **3행**을 재현했다 — 중복 2 + 남은 1 이다. 콘솔 경고로 끝나는 문제가 아니었다.

검색 원본(`SEARCH_ITEMS`)을 프리셋과 사용자 정의 카드에서 **한 번만** 만들고, 키는 `presetId` 또는 `custom:{이름}` 을 쓴다. **`전체` 탭의 표시 내용은 바꾸지 않는다** — 화면 계약의 *"6개 카테고리/전체 유지"* 는 그대로다.

### 8. 저장한 금액을 그대로 보여준다 (2026-09-11 리뷰)

입력은 만원 소수 **넷째 자리**까지 받는다 (`parseManWonInput`). 표시는 `money.toLocaleString()` 이라 기본 자릿수로 반올림해, **1 원을 넣으면 `-0만원`** 이 됐다. 저장값은 1 원 그대로였으니 화면만 거짓말을 한 것이고, 사용자는 입력이 먹지 않았다고 읽는다 (`FR-NORM-003`).

`formatManWon()`(`maximumFractionDigits: 4`)에 절댓값 원을 넘기고 **부호를 따로 붙인다.** 파일 안에서 이미 `Math.round(Math.abs(money) * WON_PER_MAN)` 로 원을 만들고 있어 같은 식을 쓴다. 1 원·9 원·10 원 경계를 화면 테스트에 넣었다.

### 9. 사용자 정의 카드의 분류를 초안까지 나른다 (2026-09-11 리뷰)

화면은 분류 결과의 `effectType` 을 **`한 번`/`매월` 단위 문자열로만 쓰고 버렸다.** 초안 어댑터는 사용자 정의 카드를 전부 `RECURRING_EXPENSE` · `IDLE` 로 고정했다. 그래서 `냉장고 수리` 는 화면에 *"한 번"* 으로 보이면서 초안에서는 반복 비용이 됐다 — 같은 카드의 의미가 두 곳에서 달랐다 (`FR-AI-013`).

`mine` 튜플에 `effectType`(7)·분류 상태(8) 칸을 더하고 `cardsFromLegacy` 가 읽는다. **두 칸은 나중에 붙었다** — 그 전에 저장된 초안에는 없으므로 읽기마다 가드를 두고, 없으면 지금 동작(`RECURRING_EXPENSE` · `IDLE`)으로 떨어진다. 없는 값을 지어내지 않는다 (`BR-013`).

> 서버 저장·실제 계산 반영까지 확인한 것은 아니다. 리뷰가 밝힌 대로 화면 콜백과 초안 변환까지가 이번 재현 범위다.

## API 영향

**제안 2건, 승인 전.** 상태는 승격하지 않는다.

- `CARD-01` 요청에 `industry` 쿼리(선택), 응답 `content[].industries`.
- `CARD-10` 응답에 `classification{suggestedCategory, suggestedEffectType, limitations}` — `customTitle` 요청에만, 비구속.

둘 다 `card.md` 에 "2026-09-10 제안, 미승인" 으로 적어 두었다. `BE-030` 담당과 합의 대상이다.

`CARD-01` 의 `content[].category` 는 예시가 `MARKETING` 인데 프로토타입 분류는 `인력 / 매장·설비 / 판매·마케팅 / 자금·고정비 / 공급·운영 / 외부 변화` 6개다. **Enum 값과 표시 이름의 대응은 확정되지 않았다.** 표시 모델에서 내부 코드와 라벨을 분리해 두고, `CARD-01` 승인 시 어댑터에서 매핑한다. 이 Spec 이 Enum 을 확정하지 않는다.

`CARD-01` 검증 항목의 *"모든 프리셋에 `directInputSchema`·`scheduleSchema` 와 1개 이상의 `effectSchema` 가 있다"* 는 샘플 26장에도 적용한다.

## DB 영향

없음. `simulation` 소유 `scenario_card`·`scenario_card_effect` 는 조회·저장 대상이 아니며 이번 단계에 HTTP 호출과 DB 접근이 없다. 카드 테이블은 아직 Flyway 마이그레이션에 없고 ERD 검토본에만 있다.

## Event 영향

없음.

## 예외 상황

- 빈 문자열·공백·`-`·`1.5.2` 같은 잘못된 입력은 저장하지 않고 입력 옆에 오류를 표시한다. 숫자만 추출해 다른 금액으로 바꾸지 않는다.
- 프리셋이 금액을 요구하지 않는 경우(예: 정산 지연) 금액 입력을 강요하지 않는다.
- 검색 결과 0건과 카테고리 0건을 구분해 안내한다.
- 샘플 데이터를 실제 가게 값으로 표시하지 않는다. 실패 시 샘플 정상값으로 몰래 대체하지 않는다.
- 카드 0장 상태에서 다음 단계로 넘어가지 않는다.

## 테스트 기준

- 단위 환산 — `1.5만원 → 15000`, `280만원 → 2800000`, `0 → 0`, 빈 값 → `null`.
- 빈 값과 `0` 이 다른 상태로 저장되고, 미입력이 `0` 으로 채워지지 않는다.
- `−280만원` 표시가 절댓값 + 방향으로 분리되어 보관된다.
- Enter/유효한 blur 로 확정, Escape 로 이전 값 복원, **취소 직후 blur 가 재저장하지 않는다.**
- 잘못된 입력에서 저장이 일어나지 않고 오류가 표시된다.
- 금액 편집이 선택 상태를 바꾸지 않는다. 카테고리 이동·검색 후에도 초안 금액이 유지된다.
- 검색·카테고리 필터 결과, 빈 상태, 로딩, 실패/재시도.
- 카드 0장에서 다음 단계 버튼이 비활성이다.
- 라우트 연결.
- 검색이 한 카드를 한 번만 내놓고, 검색어를 좁히면 이전 행이 남지 않는다 (§핵심 설계 7).
- 1 원·9 원·10 원·1.5만원이 저장한 그대로 보인다 (§핵심 설계 8).
- 사용자 정의 카드의 일회성 분류가 초안의 `effectType` 까지 간다 (§핵심 설계 9).
- 기존 테스트, `npm run typecheck`, `npm run lint`, `npm run build`.

**2026-09-11 리뷰 반영 후 전체 회귀 425건 통과** (실패 0) · typecheck · lint · build 통과. 테스트 +7.

## 남은 작업 및 인계

- **`BE-030` 완료 후** `CARD-01` 응답을 `entities` 표시 모델로 매핑하는 어댑터 작성. `category` Enum 대응이 미확정이다 — `CARD-01` 예시는 `MARKETING` 하나뿐인데 프로토타입 분류는 6개 한글이다.
- **`CARD-02/03` 인라인 금액 편집 계약을 `BE-028~032` 담당과 공동 승인**한 뒤 저장 경로 연결. ETag/`scenarioVersion` 보관과 해당 입력 버전의 `CARD-08` 만 표시하는 규칙을 적용한다 ([v6 연결 규칙](../api-spec/prototype-v6.md) §7).
- **나비효과 구 `RIPPLE` 제거** — `FE-011`(301) 에서 다룬다. `-403` 에 원 금액·`AI 예상`·단일 `합치면` 합계가 남아 있고, [최종 프로토타입 기준](../PROTOTYPE_FINAL_ALIGNMENT.md) §4 는 비용 `%` 분모를 **해당 월 기본 예상 운영비**로 정했다.
- **파일 소유 경계** — `S15P21A308-403` 이 `pages/ui/simulation.tsx` 의 배치·디자인을 계속 담당한다(2026-09-09 확인). 이 Spec 은 그 파일에 `import` 연결과 데이터 교체만 하고 구획을 바꾸지 않는다. 같은 파일을 동시에 고칠 때는 먼저 알린다.
- **동시 작업 현황(2026-09-10)** — 이 파일은 이틀 새 `S15P21A308-403`·`273`·`305`·`358` 로 네 번 바뀌었고 `FE-019`(308) 가 아직 열려 있다. ⑤ 착수 전에 `308` 머지 여부를 확인한다. `scenarioDraftStore.ts` 도 `305` 가 만졌으므로 ③ 착수를 담당자에게 알린다.
- **`전체` 탭** — 화면 계약이 요구하나 `SimPick` 에 없다. 마크업 소유자와 합의가 필요하다.
- **시각 검수** — 화면 계약 공통 기준 4번대로 기능 테스트와 시각 검수를 **따로 기록**한다. 원본과 같은 viewport·같은 단계에서 비교하고 좁은 화면의 금액·버튼 잘림과 키보드 접근을 확인한다.
- **구현 검증 기록 (2026-09-10)** — 화면 계약 공통 기준 4번대로 기능 테스트와 시각 검수를 따로 적는다.
  - 기능 테스트: `npm run typecheck` · `npm run lint` · `npx vitest run` **33 파일 406개 통과** (Develop `c89e701` 위 rebase 기준). 이 작업이 더한 테스트 — `shared/lib/__tests__/money.test.ts`(환산 14), `entities/scenario-card/__tests__/presets.test.ts`(프리셋 15), `features/scenario-draft/cardDraft.test.ts`(어댑터 12), `features/card-library/__tests__/{amountEdit,classification}.test.ts`(18), `app/prototype/cardLibrary.test.tsx`(화면 4 — 전체 탭·업종 카드, 단위 표기·절감 부호, 부호 거부·빈 값 `—`·재편집, 사용자 정의 카드 추정 분류·금액 없이는 CTA 차단).
  - 시각 검수: Vite dev 서버 `#sim-pick`, 1440×1150 viewport. 구획·순서·열 비율·폰트·색·여백·CTA 위치 원본과 동일. `전체 2/42`(공통 26 + 카페 16) 탭이 왼쪽 목록 맨 위에 추가됨, `인력 8개` 목록에 `외주 활용 한 번 -30만원`·`바리스타 교육 한 번 —`·`피크타임 단기 인력 매월 —` 표시 확인. 콘솔 오류 없음. 좁은 화면(모바일) 검수는 아직 안 했다 — `S15P21A308-358` 의 반응형 규칙을 따르는지 별도 확인이 필요하다.
  - 미검증: `CARD-10` 실제 호출(어댑터만), `STALE` Preview 표시(`FE-010` 범위), `SimWhen` 의 일시불/할부 분기(`FE-013`, `-306` 브랜치).
