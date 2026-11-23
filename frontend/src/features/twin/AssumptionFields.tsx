import type { ReactNode } from 'react'
import type { AssumptionDraft, CostDraft, PaymentDraft, ReceiptDraft } from './assumptions'
import type { Twin, FrozenHeldCardEvidence } from './model'
import styles from './twin.module.css'

export function Field({
  label,
  value,
  onChange,
  type = 'text',
}: {
  label: string
  value: string
  onChange: (v: string) => void
  type?: string
}) {
  return (
    <label className={styles.field}>
      {label}
      <input type={type} value={value} onChange={(e) => onChange(e.target.value)} />
    </label>
  )
}
export function Choice({
  label,
  value,
  onChange,
  options,
}: {
  label: string
  value: string
  onChange: (v: string) => void
  options: [string, string][]
}) {
  return (
    <label className={styles.field}>
      {label}
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        {options.map(([v, label]) => (
          <option key={v} value={v}>
            {label}
          </option>
        ))}
      </select>
    </label>
  )
}
export function Group({
  title,
  missing,
  children,
}: {
  title: string
  missing: boolean
  children: ReactNode
}) {
  return (
    <details className={styles.assumptionGroup} open={missing || undefined}>
      <summary>
        {title}
        {missing ? ' · 확인 필요' : ''}
      </summary>
      <div className={styles.section}>{children}</div>
    </details>
  )
}
const states: [string, string][] = [
  ['UNKNOWN', '확인 전'],
  ['PAID', '이미 지급'],
  ['PENDING', '지급 예정'],
]
export function CostFields({
  cost,
  update,
  remove,
  twin,
}: {
  cost: CostDraft
  update: (c: CostDraft) => void
  remove: () => void
  twin: Twin
}) {
  const set = <K extends keyof CostDraft>(k: K, v: CostDraft[K]) => update({ ...cost, [k]: v })
  return (
    <fieldset className={styles.entry}>
      <legend>운영 비용</legend>
      <Choice
        label="비용 분류"
        value={cost.category}
        onChange={(v) => set('category', v)}
        options={[
          ['MATERIAL_COST', '식자재·재료'],
          ['RENT', '임대료'],
          ['PAYROLL', '인건비'],
          ['UTILITY', '공과금'],
          ['SUBSCRIPTION', '구독료'],
          ['COMMISSION', '수수료'],
          ['MARKETING', '광고비'],
          ['OPERATING_COST', '기타 운영비'],
        ]}
      />
      <Choice
        label="비용 기준"
        value={cost.driver}
        onChange={(v) => set('driver', v as CostDraft['driver'])}
        options={[
          ['FIXED', '월 고정 금액'],
          ['REVENUE', '매출 대비 비율'],
        ]}
      />
      {cost.driver === 'FIXED' ? (
        <Field label="월 고정 금액" value={cost.amount} onChange={(v) => set('amount', v)} />
      ) : (
        <Field label="매출 대비 비용률 (%)" value={cost.rate} onChange={(v) => set('rate', v)} />
      )}
      <div className={styles.formGrid}>
        <Field
          label="비용 시작일"
          type="date"
          value={cost.effectiveFrom}
          onChange={(v) => set('effectiveFrom', v)}
        />
        <Field
          label="비용 종료일"
          type="date"
          value={cost.effectiveTo}
          onChange={(v) => set('effectiveTo', v)}
        />
      </div>
      <h3 className={styles.note}>지급 조건</h3>
      <div className={styles.formGrid}>
        <Field label="지급일" value={cost.paymentDay} onChange={(v) => set('paymentDay', v)} />
        <Field
          label="지급 월 지연"
          value={cost.paymentMonthOffset}
          onChange={(v) => set('paymentMonthOffset', v)}
        />
      </div>
      <Choice
        label="기준월 지급 상태"
        value={cost.currentMonthPayment}
        onChange={(v) => set('currentMonthPayment', v as CostDraft['currentMonthPayment'])}
        options={states}
      />
      <Choice
        label="현금 처리"
        value={cost.cashTreatment}
        onChange={(v) => set('cashTreatment', v as CostDraft['cashTreatment'])}
        options={[
          ['SEPARATE_PAYMENT', '별도 지급'],
          ['WITHHELD_FROM_REVENUE', '매출 정산에서 공제'],
        ]}
      />
      <Choice
        label="대체할 반복 비용"
        value={cost.replacesRecurringPatternId ?? ''}
        onChange={(v) => set('replacesRecurringPatternId', v || null)}
        options={[
          ['', '대체 없음'],
          ...(twin.recurringOutflows ?? [])
            .filter((r) => r.patternId)
            .map((r) => [r.patternId!, r.label ?? r.patternId!] as [string, string]),
          ...(cost.replacesRecurringPatternId &&
          !twin.recurringOutflows?.some((r) => r.patternId === cost.replacesRecurringPatternId)
            ? [[cost.replacesRecurringPatternId, '저장된 대체 참조'] as [string, string]]
            : []),
        ]}
      />
      <button type="button" className={styles.retry} onClick={remove}>
        운영 비용 삭제
      </button>
    </fieldset>
  )
}
export function ReceiptFields({
  receipt,
  update,
  remove,
}: {
  receipt: ReceiptDraft
  update: (r: ReceiptDraft) => void
  remove: () => void
}) {
  return (
    <fieldset className={styles.entry}>
      <legend>정산 채널</legend>
      <Field
        label="정산 비중 (%)"
        value={receipt.share}
        onChange={(share) => update({ ...receipt, share })}
      />
      <Field
        label="입금 지연일"
        value={receipt.delayDays}
        onChange={(delayDays) => update({ ...receipt, delayDays })}
      />
      <Field
        label="정산 수수료율 (%)"
        value={receipt.feeRate}
        onChange={(feeRate) => update({ ...receipt, feeRate })}
      />
      <button type="button" className={styles.retry} onClick={remove}>
        정산 채널 삭제
      </button>
    </fieldset>
  )
}
export function PaymentFields({
  payment,
  update,
  remove,
  twin,
  evidence = [],
  costs = [],
}: {
  payment: PaymentDraft
  update: (p: PaymentDraft) => void
  remove: () => void
  twin: Twin
  evidence?: FrozenHeldCardEvidence[]
  costs?: CostDraft[]
}) {
  return (
    <fieldset className={styles.entry}>
      <legend>지급 일정</legend>
      <Choice
        label="지급 분류"
        value={payment.category}
        onChange={(category) =>
          update({ ...payment, category: category as PaymentDraft['category'] })
        }
        options={[
          ['LOAN', '대출'],
          ['TAX', '세금'],
          ['OTHER', '기타'],
        ]}
      />
      <Field
        label="지급 금액"
        value={payment.amount}
        onChange={(amount) => update({ ...payment, amount })}
      />
      <Field
        label="지급 예정일"
        type="date"
        value={payment.dueDate}
        onChange={(dueDate) => update({ ...payment, dueDate })}
      />
      <Choice
        label="지급 상태"
        value={payment.state}
        onChange={(state) => update({ ...payment, state: state as PaymentDraft['state'] })}
        options={states}
      />
      <Choice
        label="대체할 예정 지급"
        value={payment.replacesSourceKey ?? ''}
        onChange={(replacesSourceKey) =>
          update({ ...payment, replacesSourceKey: replacesSourceKey || undefined })
        }
        options={[
          ['', '대체 없음'],
          ...(twin.scheduledCashflows ?? [])
            .filter(
              (r) =>
                r.scheduledCashflowId &&
                r.direction === 'OUT' &&
                r.reconciliationStatus !== 'MATCHED',
            )
            .map(
              (r) =>
                [
                  r.scheduledCashflowId!,
                  `${r.category ?? '분류 미제공'} · ${r.expectedAt?.slice(0, 10) ?? '일자 미제공'} · ${r.amount ?? '금액 미제공'}원`,
                ] as [string, string],
            ),
          ...(payment.replacesSourceKey &&
          !twin.scheduledCashflows?.some((r) => r.scheduledCashflowId === payment.replacesSourceKey)
            ? [[payment.replacesSourceKey, '저장된 대체 참조'] as [string, string]]
            : []),
        ]}
      />
      <Choice label="보유 카드 근거" value={payment.heldCardEvidenceKey ?? ''}
        onChange={heldCardEvidenceKey => update({ ...payment, heldCardEvidenceKey: heldCardEvidenceKey || null, heldCardPaymentTreatment: undefined, replacesCostOccurrence: null })}
        options={[
          ['', '연결 안 함'],
          ...evidence.filter(row => row.paymentStatus === 'UNPAID' && (row.kind === 'BILL' || (!row.billed && row.status === 'APPROVED')))
            .map(row => [row.evidenceKey, `${row.kind === 'BILL' ? '청구' : '승인'} · ${row.date} · ${row.amount.toLocaleString('ko-KR')}원`] as [string, string]),
        ]} />
      {payment.heldCardEvidenceKey && <>
        <Choice label="보유 카드 처리 방식" value={payment.heldCardPaymentTreatment ?? ''}
          onChange={value => update({ ...payment, heldCardPaymentTreatment: value === 'REPLACES_COST_OCCURRENCE' || value === 'ADDITIONAL_OBLIGATION' ? value : undefined, replacesCostOccurrence: null })}
          options={[[ '', '처리 방식 선택' ], [ 'REPLACES_COST_OCCURRENCE', '승인한 운영 비용의 한 달 지급 대체' ], [ 'ADDITIONAL_OBLIGATION', '별도 추가 의무로 확인' ]]} />
        {payment.heldCardPaymentTreatment === 'REPLACES_COST_OCCURRENCE' && <>
          <Choice label="대체할 운영 비용" value={payment.replacesCostOccurrence?.costId ?? ''}
            onChange={costId => update({ ...payment, replacesCostOccurrence: costId ? { costId, accrualMonth: payment.replacesCostOccurrence?.accrualMonth ?? '' } : null })}
            options={[[ '', '운영 비용 선택' ], ...costs.map(cost => [cost.id, `${cost.category ?? '운영 비용'} · ${cost.amount || '금액 미입력'}원`] as [string, string])]} />
          <Field label="운영 비용 발생 월" type="month" value={payment.replacesCostOccurrence?.accrualMonth ?? ''}
            onChange={accrualMonth => update({ ...payment, replacesCostOccurrence: { costId: payment.replacesCostOccurrence?.costId ?? '', accrualMonth } })} />
        </>}
        <p>지급 예정일은 직접 확인해 입력해야 해요. 은행 출금 대사는 자동으로 확정되지 않아요.</p>
      </>}
      <button type="button" className={styles.retry} onClick={remove}>
        지급 일정 삭제
      </button>
    </fieldset>
  )
}
export function Confirmation({
  name,
  label,
  draft,
  onChange,
  allowNone = true,
}: {
  name: keyof AssumptionDraft['confirmations']
  label: string
  draft: AssumptionDraft
  onChange: (d: AssumptionDraft) => void
  allowNone?: boolean
}) {
  return (
    <Choice
      label={label}
      value={draft.confirmations[name]}
      onChange={(value) =>
        onChange({ ...draft, confirmations: { ...draft.confirmations, [name]: value } })
      }
      options={[
        ['UNKNOWN', '확인 전'],
        ['CONFIRMED', '확인했어요'],
        ...(allowNone ? [['NONE', '없음을 확인했어요'] as [string, string]] : []),
      ]}
    />
  )
}
