import { useEffect, useMemo, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { PrototypeDialog, PrototypeDialogTitle } from '@/shared/ui/PrototypeDialog'
import { ApiError } from '@/shared/api'
import {
  createDraft,
  draftPayload,
  manualReplacementDraft,
  proposeAssumptions,
  type ReceiptDraft,
} from './assumptions'
import { stringifyExact } from './decimal'
import { twinApi } from './api'
import { clearVersionCursor } from './selection'
import { settlementApi } from '@/features/settlement-review/api'
import { money, type Baseline, type EstimationProvenance, type Twin, type TwinScope } from './model'
import { Confirmation, CostFields, Field, PaymentFields, ReceiptFields } from './AssumptionFields'
import styles from './twin.module.css'
import ui from './assumptionsDialog.module.css'

const costLabels: Record<string, string> = {
  MATERIAL_COST: '식자재·재료',
  RENT: '임대료',
  PAYROLL: '인건비',
  UTILITY: '공과금',
  SUBSCRIPTION: '구독료',
  COMMISSION: '수수료',
  MARKETING: '광고비',
  OPERATING_COST: '기타 운영비',
}
const amountText = (value: string) =>
  value ? value.replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '원' : '금액 확인 필요'

const limitationLabels: Record<string, string> = {
  TWELVE_MONTH_ACCURACY_NOT_VALIDATED: '향후 12개월 예측 정확도는 검증되지 않았어요.',
  CURRENT_VINTAGE_RETROSPECTIVE_NOT_POINT_IN_TIME:
    '현재 수집된 과거 자료로 돌아본 결과이며, 당시 확보 가능했던 자료만으로 검증한 것은 아니에요.',
  INTRADAY_PATTERN_NOT_MODELED: '하루 중 시간대별 매출 패턴은 반영하지 않았어요.',
  RECURRENCE_CONTINUATION_ESTIMATED: '반복 지출이 앞으로도 이어진다고 추정했어요.',
  PURCHASE_NOT_CONSUMPTION: '구매액과 실제 재료 소비액은 다를 수 있어요.',
  FUTURE_PURCHASE_CADENCE_ESTIMATED: '향후 구매 주기는 추정값이에요.',
  ONE_TIME_NOT_RECURRED: '일회성 비용은 이후 달에 반복하지 않았어요.',
  ONE_TIME_ON_DUE_DATE: '원본 지급기일에 일회성 비용으로 반영했어요.',
  INSURANCE_ACCRUAL_SIMPLIFIED_TO_PAYMENT_DATE:
    '보험료를 보장 기간별로 나누지 않고 지급일에 반영했어요.',
  GROUPED_WON_ROUNDING: '묶음 금액의 원 단위 반올림으로 차이가 날 수 있어요.',
  SYNTHETIC_WEEKEND_ONLY_CALENDAR:
    '영업일 달력은 주말만 비영업일로 간주해요. 실제 공휴일은 반영되지 않았어요.',
  SOURCE_SCHEDULE_UNKNOWN: '정산·카드·납부 일정의 근거를 확인하지 못했어요.',
}

function evidenceMethod(itemId: string, method: string) {
  if (itemId === 'source-schedules' && /futureCash|SettlementTerms\[|CardTerms\[/.test(method))
    return '원본 정산 기간과 카드 마감·결제일을 사용해 날짜별 입출금을 계산해요. 요약 지연일·지급일을 직접 입력한 조건으로 사용하지 않아요.'
  return method
}

function evidenceGroups(evidence: EstimationProvenance['evidence']) {
  const groups = new Map<string, {
    key: string
    origin: string
    method: string
    limitations: string[]
    fields: number
    references: number
  }>()
  for (const item of evidence) {
    const method = evidenceMethod(item.itemId, item.method)
    const limitations = [...new Set(item.limitations)].sort()
    const key = JSON.stringify([item.origin, method, limitations])
    const group = groups.get(key)
    if (group) {
      group.fields += 1
      group.references += item.sourceRefs.length
    } else {
      groups.set(key, {
        key, origin: item.origin, method, limitations,
        fields: 1, references: item.sourceRefs.length,
      })
    }
  }
  return [...groups.values()]
}

function limitationText(code: string) {
  if (limitationLabels[code]) return limitationLabels[code]
  return /^[A-Z][A-Z0-9_:]+$/.test(code)
    ? `해석되지 않은 계산 주의사항이 있어요 (코드: ${code}).`
    : code
}

/** 같은 정산 조건인가. id 는 행마다 새로 만들므로 값만 본다. */
function sameTerms(current: ReceiptDraft[], proposed: ReceiptDraft[]): boolean {
  const key = (rows: ReceiptDraft[]) =>
    rows.map((r) => `${r.share}|${r.delayDays}|${r.feeRate}`).join(',')
  return key(current) === key(proposed)
}

export function TwinAssumptionsDialog({
  scope,
  twin,
  baseline,
  onClose,
  onSaved,
}: {
  scope: TwinScope
  twin: Twin
  baseline: Baseline
  onClose: () => void
  onSaved: (version: number) => void
}) {
  /**
   * 시스템이 이미 관측·확정한 값을 후보로 채운다 (Spec 2026-09-22 §A).
   *
   * 반복 지출은 Twin 응답에 함께 오므로 첫 렌더부터 채워진다. 정산 조건은 REC-01 을 따로
   * 읽어야 해서 조금 늦게 온다 — 조회가 실패하거나 비어도 폼은 그대로 열린다. 가정 확인이
   * 정산 조회에 의존하면 그 장애가 시뮬레이션 진입을 막는다.
   */
  const client = useQueryClient()
  const settlements = useQuery({
    queryKey: ['assumption-settlement-evidence', scope.businessId, scope.storeId],
    queryFn: ({ signal }) => settlementApi.settlements(scope, {}, signal),
    staleTime: 60_000,
    retry: false,
  })
  const proposal = useMemo(
    () =>
      proposeAssumptions(twin.baseDate!, {
        recurringOutflows: twin.recurringOutflows,
        settlements: settlements.data?.content,
      }),
    [twin.baseDate, twin.recurringOutflows, settlements.data],
  )
  const [draft, setDraft] = useState(() =>
    createDraft(
      twin.baseDate!,
      twin.assumptions,
      proposal,
      twin.estimatedAssumptions ?? baseline.estimatedAssumptions,
    ),
  )
  /**
   * 늦게 온 정산 제안을 한 번만 채운다.
   *
   * 저장된 가정이 있거나 사용자가 이미 채널을 넣었으면 건드리지 않는다 — 고친 값을 덮으면
   * 안 된다. 그 경우에는 칸 옆의 `시스템 추정 … [적용]` 이 담당한다.
   */
  const [manualReplacement, setManualReplacement] = useState(false)
  const documentedSchedule =
    !twin.assumptions &&
    Boolean(
      twin.estimatedAssumptions || baseline.estimatedAssumptions || baseline.estimationProvenance,
    )
  const filled = useRef(false)
  useEffect(() => {
    if (
      filled.current ||
      twin.assumptions ||
      documentedSchedule ||
      manualReplacement ||
      proposal.receipts.length === 0
    )
      return
    filled.current = true
    setDraft((current) =>
      current.receipts.length > 0 ? current : { ...current, receipts: proposal.receipts },
    )
  }, [proposal, twin.assumptions, documentedSchedule, manualReplacement])
  const frozenEvidence = baseline.forecastBasis?.heldCardEvidence ?? []
  const groupedEvidence = useMemo(
    () => evidenceGroups(baseline.estimationProvenance?.evidence ?? []),
    [baseline.estimationProvenance],
  )
  const [confirmed, setConfirmed] = useState(false)
  const sourceReadOnly = documentedSchedule && !manualReplacement
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<string>()
  const alive = useRef(true)
  const inFlight = useRef(false)
  const attempt = useRef<{ body: string; key: string; version: number }>()
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])
  const submit = async (event: React.FormEvent) => {
    event.preventDefault()
    if (inFlight.current || !confirmed || sourceReadOnly) return
    setError(undefined)
    try {
      const body = stringifyExact(draftPayload(draft))
      if (attempt.current?.body !== body)
        attempt.current = { body, key: crypto.randomUUID(), version: twin.twinVersion! }
      const request = attempt.current!
      inFlight.current = true
      setPending(true)
      const saved = await twinApi.saveAssumptions(scope, request.version, request.key, request.body)
      if (alive.current) onSaved(saved.twinVersion)
    } catch (e) {
      if (!alive.current) return
      // 409 의 원인은 둘이다 (`api-spec/endpoints/twin.md:680`) —
      // `VERSION_CONFLICT`(기준 버전이 낡음) 와 `IDEMPOTENCY_KEY_REUSED`(같은 키·다른 요청).
      // 고정을 놓는 것은 앞쪽뿐이다. 뒤쪽까지 놓으면 같은 입력의 멱등 재시도가 깨진다.
      if (e instanceof ApiError && e.status === 409 && e.body.code === 'VERSION_CONFLICT') {
        /**
         * `If-Match` 가 어긋났다 = 들고 있던 기준 버전이 낡았다
         * (`api-spec/endpoints/twin.md:715` — 조용히 덮어쓰지 않는다).
         *
         * 낡은 고정을 놓고 최신을 다시 읽는다. 예전에는 여기서 "최신 버전을 확인한 뒤
         * 다시 검토해 주세요" 라고만 안내했는데, **확인할 방법을 주지 않았다** — 2026-09-22
         * 운영에서 사장님이 개발자도구로 고정 키를 손으로 지워야 했다.
         *
         * **자동으로 다시 저장하지 않는다.** 낡은 기준에서 만든 값을 새 기준에 그대로 밀어
         * 넣으면 사용자가 보지 못한 변화를 승인하게 된다. 입력은 남기고 한 번 더 누르게 한다.
         */
        clearVersionCursor(scope)
        // 기준 버전이 달라졌으므로 같은 요청이 아니다. 멱등성 키를 재사용하지 않는다.
        attempt.current = undefined
        void client.invalidateQueries({
          queryKey: ['twin', scope.userId, scope.businessId, scope.storeId],
        })
        setError(
          '최신 기준으로 다시 불러왔어요. 입력은 그대로예요. 내용을 확인한 뒤 다시 저장해 주세요.',
        )
        return
      }
      setError(
        e instanceof ApiError && e.status === 409
          ? '다른 버전과 충돌했어요. 입력은 유지돼요. 최신 버전을 확인한 뒤 내용을 다시 검토해 주세요.'
          : e instanceof Error
            ? e.message
            : '저장 결과를 확인하지 못했어요. 같은 입력으로 다시 시도해 주세요.',
      )
    } finally {
      inFlight.current = false
      if (alive.current) setPending(false)
    }
  }
  const unresolvedCostPayments = draft.costs.filter(
    (cost) => cost.currentMonthPayment !== 'PAID' && cost.currentMonthPayment !== 'PENDING',
  ).length
  const groups = [
    {
      id: 'costs',
      title: '운영 비용과 지급 조건',
      missing: draft.confirmations.operatingCosts === 'UNKNOWN' || unresolvedCostPayments > 0,
      content: (
        <>
          {draft.costs.map((c, i) => (
            <CostFields
              key={c.id}
              cost={c}
              twin={twin}
              update={(next) =>
                setDraft({ ...draft, costs: draft.costs.map((c, k) => (k === i ? next : c)) })
              }
              remove={() => setDraft({ ...draft, costs: draft.costs.filter((_, k) => k !== i) })}
            />
          ))}
          <button
            type="button"
            className={styles.retry}
            onClick={() =>
              setDraft({
                ...draft,
                costs: [
                  ...draft.costs,
                  {
                    id: crypto.randomUUID(),
                    category: 'OPERATING_COST',
                    driver: 'FIXED',
                    amount: '',
                    rate: '',
                    effectiveFrom: draft.effectiveFrom,
                    effectiveTo: draft.effectiveTo,
                    paymentDay: '',
                    paymentMonthOffset: '',
                    currentMonthPayment: 'UNKNOWN',
                    cashTreatment: 'SEPARATE_PAYMENT',
                    replacesRecurringPatternId: null,
                  },
                ],
              })
            }
          >
            운영 비용 추가
          </button>
        </>
      ),
    },
    {
      id: 'receipts',
      title: '매출 정산과 입금 조건',
      missing: draft.confirmations.receipts === 'UNKNOWN',
      content: (
        <>
          <p className={styles.note}>
            비중 합계는 100%예요. 지연일은 달력일 기준이며 영업일 계산이 아니에요.
          </p>
          {/* 저장된 값이 시스템 추정과 다르면 함께 보여준다. 2026-09-22 운영에는 실제 2.5%·2일
              대신 0%·0일이 저장돼 있었다 — 폼이 빈칸으로 열려 관문을 통과시키려고 넣은 값이다.
              출처를 글로 밝힌다 (FR-TWIN-011). 누르지 않으면 아무것도 바뀌지 않는다. */}
          {proposal.receipts.length > 0 && !sameTerms(draft.receipts, proposal.receipts) && (
            <p className={styles.note}>
              시스템 추정:{' '}
              {proposal.receipts
                .map((r) => `비중 ${r.share}% · 수수료 ${r.feeRate}% · 입금 ${r.delayDays}일`)
                .join(' / ')}{' '}
              (관측된 정산 {settlements.data?.content.length ?? 0}건에서 계산){' '}
              <button
                type="button"
                className={styles.retry}
                onClick={() => setDraft({ ...draft, receipts: proposal.receipts })}
              >
                이 값으로 채우기
              </button>
            </p>
          )}
          {draft.receipts.map((r, i) => (
            <ReceiptFields
              key={r.id}
              receipt={r}
              update={(next) =>
                setDraft({ ...draft, receipts: draft.receipts.map((r, k) => (k === i ? next : r)) })
              }
              remove={() =>
                setDraft({ ...draft, receipts: draft.receipts.filter((_, k) => k !== i) })
              }
            />
          ))}
          <button
            type="button"
            className={styles.retry}
            onClick={() =>
              setDraft({
                ...draft,
                receipts: [
                  ...draft.receipts,
                  { id: crypto.randomUUID(), share: '', delayDays: '', feeRate: '' },
                ],
              })
            }
          >
            정산 채널 추가
          </button>
        </>
      ),
    },
    {
      id: 'payments',
      title: '대출·세금·기타 지급',
      missing: ['debtPayments', 'taxPayments', 'otherPayments'].some(
        (k) => draft.confirmations[k as 'debtPayments'] === 'UNKNOWN',
      ),
      content: (
        <>
          <Confirmation
            name="debtPayments"
            label="대출 지급 확인"
            draft={draft}
            onChange={setDraft}
          />
          <Confirmation
            name="taxPayments"
            label="세금 지급 확인"
            draft={draft}
            onChange={setDraft}
          />
          <Confirmation
            name="otherPayments"
            label="기타 지급 확인"
            draft={draft}
            onChange={setDraft}
          />
          {draft.payments.map((p, i) => (
            <PaymentFields
              key={p.id}
              payment={p}
              twin={twin}
              evidence={frozenEvidence}
              costs={draft.costs}
              update={(next) =>
                setDraft({ ...draft, payments: draft.payments.map((p, k) => (k === i ? next : p)) })
              }
              remove={() =>
                setDraft({ ...draft, payments: draft.payments.filter((_, k) => k !== i) })
              }
            />
          ))}
          <button
            type="button"
            className={styles.retry}
            onClick={() =>
              setDraft({
                ...draft,
                payments: [
                  ...draft.payments,
                  {
                    id: crypto.randomUUID(),
                    category: 'OTHER',
                    amount: '',
                    dueDate: '',
                    state: 'UNKNOWN',
                  },
                ],
              })
            }
          >
            지급 일정 추가
          </button>
          <Field
            label="세금 준비금 (원)"
            value={draft.taxReserve}
            onChange={(taxReserve) => setDraft({ ...draft, taxReserve })}
          />
          <p className={styles.note}>준비금은 지급 일정과 별개예요. 빈 값은 미확인으로 보존해요.</p>
        </>
      ),
    },
    {
      id: 'cash',
      title: '현금 범위와 대사 확인',
      missing:
        draft.confirmations.cashScope === 'UNKNOWN' ||
        draft.confirmations.reconciliation === 'UNKNOWN',
      content: (
        <>
          <Confirmation
            name="cashScope"
            label="현금 범위 확인"
            draft={draft}
            onChange={setDraft}
            allowNone={false}
          />
          <Confirmation
            name="reconciliation"
            label="실제·예정 중복 대사 확인"
            draft={draft}
            onChange={setDraft}
            allowNone={false}
          />
          <p className={styles.note}>
            확인만으로 실제 관측 자료가 완전해지지는 않아요. 기존 예정과 생성 비용이 겹치면 계산이
            제한될 수 있어요.
          </p>
        </>
      ),
    },
    {
      id: 'revenue',
      title: '매출 전망과 기간',
      missing: draft.remainingRevenue === '' || !draft.partial,
      content: (
        <>
          <div className={styles.formGrid}>
            <Field
              label="가정 시작일"
              type="date"
              value={draft.effectiveFrom}
              onChange={(effectiveFrom) => setDraft({ ...draft, effectiveFrom })}
            />
            <Field
              label="가정 종료일"
              type="date"
              value={draft.effectiveTo}
              onChange={(effectiveTo) => setDraft({ ...draft, effectiveTo })}
            />
          </div>
          <Field
            label="월 매출 성장률 (%)"
            value={draft.growth}
            onChange={(growth) => setDraft({ ...draft, growth })}
          />
          <p className={styles.note}>
            비워 두면 시스템 전망을 유지해요. 0은 매월 성장 없음이에요. 비율은 소수점 이하
            36자리까지 입력할 수 있어요.
          </p>
          <Field
            label="확인한 휴무일 (쉼표로 구분)"
            value={draft.closedDates}
            onChange={(closedDates) => setDraft({ ...draft, closedDates })}
          />
          <details>
            <summary>월별 계절 배수</summary>
            <div className={styles.formGrid}>
              {Array.from({ length: 12 }, (_, i) => String(i + 1)).map((m) => (
                <Field
                  key={m}
                  label={`${m}월 계절 배수`}
                  value={draft.seasonality[m] ?? ''}
                  onChange={(v) =>
                    setDraft({ ...draft, seasonality: { ...draft.seasonality, [m]: v } })
                  }
                />
              ))}
            </div>
          </details>
        </>
      ),
    },
  ]
  const summaries = [
    {
      title: '운영비',
      lines: draft.costs.length
        ? draft.costs.slice(0, 3).map((cost) => {
            const label = costLabels[cost.category] ?? '운영비'
            const amount =
              cost.driver === 'FIXED'
                ? label + ' · 월 ' + amountText(cost.amount)
                : label + ' · 매출의 ' + (cost.rate || '미입력') + '%'
            const payment =
              cost.currentMonthPayment === 'PAID'
                ? '이번 달 지급 완료'
                : cost.currentMonthPayment === 'PENDING'
                  ? '이번 달 지급 예정'
                  : '이번 달 지급 확인 필요'
            return (
              amount +
              ' · ' +
              (cost.paymentDay ? '매월 ' + cost.paymentDay + '일' : '지급일 확인 필요') +
              ' · ' +
              payment
            )
          })
        : [
            draft.confirmations.operatingCosts === 'NONE'
              ? '운영비 없음'
              : '등록된 운영비가 없어요',
          ],
      count: draft.costs.length,
      confirmation: (
        <Confirmation
          name="operatingCosts"
          label="운영 비용 확인"
          draft={draft}
          onChange={setDraft}
          allowNone={draft.costs.length === 0}
        />
      ),
    },
    {
      title: '매출 입금',
      lines: draft.receipts.length
        ? draft.receipts
            .slice(0, 3)
            .map(
              (receipt) =>
                '입금 ' +
                (receipt.delayDays || '미입력') +
                '일 · 수수료 ' +
                (receipt.feeRate || '미입력') +
                '% · 비중 ' +
                (receipt.share || '미입력') +
                '%',
            )
        : [
            draft.confirmations.receipts === 'NONE'
              ? '정산 채널 없음'
              : '입금 조건을 확인해 주세요',
          ],
      count: draft.receipts.length,
      confirmation: (
        <Confirmation
          name="receipts"
          label="정산 조건 확인"
          draft={draft}
          onChange={setDraft}
          allowNone={draft.receipts.length === 0}
        />
      ),
    },
    {
      title: '추가 지급',
      lines: draft.payments.length
        ? draft.payments
            .slice(0, 3)
            .map(
              (payment) =>
                (payment.category === 'LOAN'
                  ? '대출'
                  : payment.category === 'TAX'
                    ? '세금'
                    : '기타') +
                ' · ' +
                amountText(payment.amount) +
                ' · ' +
                (payment.dueDate || '날짜 확인 필요'),
            )
        : [groups[2]!.missing ? '대출·세금·기타 지급을 확인해 주세요' : '추가 지급 없음'],
      count: draft.payments.length,
      confirmation:
        draft.payments.length === 0 ? (
          <>
            <button
              type="button"
              className={ui.secondary}
              onClick={() =>
                setDraft({
                  ...draft,
                  confirmations: {
                    ...draft.confirmations,
                    debtPayments: 'NONE',
                    taxPayments: 'NONE',
                    otherPayments: 'NONE',
                  },
                })
              }
            >
              추가 지급 없음
            </button>
            <p className={ui.hint}>대출 상환·세금 등 추가로 낼 돈이 없을 때 선택해 주세요.</p>
          </>
        ) : null,
    },
  ]
  return (
    <PrototypeDialog
      label="기본 예상 가정 확인"
      onClose={onClose}
      style={{
        position: 'fixed',
        inset: 0,
        zIndex: 1000,
        background: 'rgba(20,25,24,.4)',
        display: 'grid',
        placeItems: 'center',
        padding: 16,
      }}
    >
      <form className={ui.dialog} onSubmit={submit}>
        <header className={ui.header}>
          <div>
            <p className={ui.eyebrow}>시뮬레이션 준비</p>
            <PrototypeDialogTitle className={ui.title}>기본 예상 가정 확인</PrototypeDialogTitle>
            <p className={ui.intro}>
              {sourceReadOnly
                ? '자동 예상의 근거를 살펴보고, 필요할 때만 직접 조건으로 바꿔 주세요.'
                : '알고 있는 값은 채워 두었어요. 비어 있는 조건만 확인해 주세요.'}
            </p>
          </div>
          <button type="button" className={ui.close} onClick={onClose} aria-label="닫기">
            ×
          </button>
        </header>
        <div className={ui.body}>
          <p className={ui.source}>
            {twin.baseDate} 기준 · {twin.assumptions ? '저장된 조건' : '관측 자료에서 가져온 조건'}
            {baseline.forecastBasis?.dataProvenance?.kinds?.includes('UNKNOWN')
              ? ' · 출처 미확인 자료'
              : ''}
          </p>
          {baseline.estimationProvenance && (
            <details className={styles.note}>
              <summary>자동 예상의 근거</summary>
              <p>관측 자료로 만든 예상이며, 사용자가 확인한 조건과는 구분해 보관해요.</p>
              <ul>
                {groupedEvidence.map((item) => (
                  <li key={item.key}>
                    <span>
                      {item.origin === 'SOURCE_DOCUMENTED'
                        ? '원본 자료'
                        : item.origin === 'USER_CONFIRMED'
                          ? '사용자 확인'
                          : item.origin === 'SYSTEM_ESTIMATED'
                            ? '자동 추정'
                            : '출처 미확인'}{' '}
                      ·{' '}
                    </span>
                    <span>{item.method}</span>
                    <span> · 항목 {item.fields}개 · 근거 연결 {item.references}건</span>
                    {item.limitations.map((limitation) => (
                      <p key={limitation}>{limitationText(limitation)}</p>
                    ))}
                  </li>
                ))}
              </ul>
            </details>
          )}
          {sourceReadOnly && (
            <section className={ui.card} aria-label="원본 지급 일정">
              <h3>
                {baseline.estimationProvenance?.scheduleMode === 'SOURCE_DOCUMENTED'
                  ? '원본 지급 일정을 사용하고 있어요'
                  : '지급 일정의 근거가 부족해요'}
              </h3>
              <p>
                {baseline.estimationProvenance?.scheduleMode === 'SOURCE_DOCUMENTED'
                  ? '원본의 주간 정산·카드 청구 일정으로 입출금을 계산해요. 단순 입금 지연일이나 매월 지급일로 자동 변환하지 않아요.'
                  : '근거가 없는 지급일은 임의로 채우지 않아요. 자료를 보완하거나 직접 조건을 입력해 주세요.'}
              </p>
              <p>
                직접 조건으로 바꾸면 정산·카드대금·대출·세금 지급 조건을 새로 입력해야 해요. 저장
                전까지 기존 자동 예상은 유지돼요.
              </p>
              <button
                type="button"
                className={ui.secondary}
                onClick={() => {
                  setDraft((current) => manualReplacementDraft(current))
                  setConfirmed(false)
                  setManualReplacement(true)
                }}
              >
                직접 조건으로 바꾸기
              </button>
            </section>
          )}
          {!sourceReadOnly && (
            <fieldset disabled={pending} className={ui.fields}>
              <div className={ui.cards}>
                {summaries.map((summary, index) => (
                  <section key={summary.title} className={ui.card} aria-label={summary.title}>
                    <div className={ui.cardHeading}>
                      <h3>{summary.title}</h3>
                      <span className={groups[index]!.missing ? ui.missing : ui.complete}>
                        {groups[index]!.missing ? '확인 필요' : '확인됨'}
                      </span>
                    </div>
                    <ul className={ui.values}>
                      {summary.lines.map((line, i) => (
                        <li key={i}>{line}</li>
                      ))}
                      {summary.count > 3 && <li>외 {summary.count - 3}건</li>}
                    </ul>
                    {summary.confirmation}
                    <details className={ui.details}>
                      <summary>
                        {index === 0 && unresolvedCostPayments > 0
                          ? `지급 상태 ${unresolvedCostPayments}건 확인`
                          : `${summary.title} 상세 수정`}
                      </summary>
                      <div className={ui.detailBody}>{groups[index]!.content}</div>
                    </details>
                  </section>
                ))}
              </div>
              <section className={ui.checks} aria-label="시작 전 확인">
                <div className={ui.checkHeading}>
                  <h3>시작 전 확인</h3>
                  <span>모르는 값은 비워 두셔도 돼요</span>
                </div>
                <div className={ui.checkGrid}>
                  <Confirmation
                    name="cashScope"
                    label="현금 범위 확인"
                    draft={draft}
                    onChange={setDraft}
                    allowNone={false}
                  />
                  <Confirmation
                    name="reconciliation"
                    label="실제·예정 중복 대사 확인"
                    draft={draft}
                    onChange={setDraft}
                    allowNone={false}
                  />
                  <Field
                    label="당일 남은 매출 (원)"
                    value={draft.remainingRevenue}
                    onChange={(remainingRevenue) => setDraft({ ...draft, remainingRevenue })}
                  />
                </div>
                <p className={ui.hint}>
                  {draft.currentDayDate} 관측 매출에 더할 금액이에요. 남은 매출이 없으면 0을 입력해
                  주세요.
                </p>
                <label className={ui.checkbox}>
                  <input
                    type="checkbox"
                    checked={draft.partial}
                    onChange={(e) => setDraft({ ...draft, partial: e.target.checked })}
                  />
                  불완전한 POS 과거 자료를 매출 전망에 사용하는 데 동의해요
                </label>
                {(groups[3]!.missing ||
                  groups[4]!.missing ||
                  groups.slice(0, 3).some((group) => group.missing)) && (
                  <p className={ui.hint}>
                    미확인 조건이 있으면 저장 후에도 계산이 제한될 수 있어요.
                  </p>
                )}
              </section>
              <details className={ui.advanced}>
                <summary>매출 전망·기간 상세 설정</summary>
                <div className={ui.detailBody}>{groups[4]!.content}</div>
              </details>
            </fieldset>
          )}
          <p className={ui.reserve}>
            서버가 확인한 최소 유지 잔액: {money(baseline.minimumReserveAmount)} ·{' '}
            <a href="#mypage">설정에서 확인</a>
          </p>
        </div>
        {!sourceReadOnly && (
          <footer className={ui.footer}>
            {error && (
              <p role="alert" className={ui.error}>
                {error}
              </p>
            )}
            <label className={ui.checkbox}>
              <input
                type="checkbox"
                checked={confirmed}
                disabled={pending}
                onChange={(e) => setConfirmed(e.target.checked)}
              />
              입력한 가정을 확인했어요
            </label>
            <button className={ui.primary} disabled={!confirmed || pending}>
              {pending ? '저장 중…' : '이 조건으로 시작하기'}
            </button>
            <p className={ui.hint}>저장 후 새 버전으로 계산해요. 기존 계획은 그대로 유지돼요.</p>
          </footer>
        )}
      </form>
    </PrototypeDialog>
  )
}
