import { useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { ApiError } from '@/shared/api/client'
import { transactionReviewApi } from './api'
import { categoryLabels, readablePosSale, transactionCategories } from './model'
import type {
  ClassificationScope,
  Scope,
  Transaction,
  TransactionCategory,
  UpdateInput,
} from './model'
import './transaction-review.css'

const transactionTime = (value: string | null) =>
  value
    ? new Intl.DateTimeFormat('ko-KR', {
        timeZone: 'Asia/Seoul',
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
      }).format(new Date(value))
    : '날짜 정보 없음'

const errorMessage = (error: unknown) =>
  error instanceof ApiError
    ? error.body.message
    : error instanceof Error
      ? error.message
      : '거래 정보를 다시 확인해 주세요.'

/* 프로토타입 v7 의 픽셀 아이콘. public/assets/images 에 있는 것만 쓴다 —
   없는 파일을 가리켜 깨진 이미지를 내보내지 않는다. */
const categoryIcon: Record<TransactionCategory, string> = {
  SALES: 'revenue',
  MATERIAL_COST: 'machine',
  PAYROLL: 'hire',
  FIXED_OPEX: 'loan',
  VARIABLE_OPEX: 'shock',
  FACILITY: 'machine',
  FINANCE_COST: 'loan',
  DEBT_PRINCIPAL: 'loan',
  FINANCE_INCOME: 'revenue',
  TAX_ETC: 'shock',
  INTERNAL_TRANSFER: 'settlement',
  OWNER_INJECTION: 'settlement',
  OWNER_WITHDRAWAL: 'ads',
  UNKNOWN: 'shock',
}
const PxIcon = ({ name, size = 14 }: { name: string; size?: number }) => (
  <img
    className="tr-px"
    src={`/assets/images/icon-${name}.png`}
    width={size}
    height={size}
    alt=""
  />
)

export function ClassifyDialog({
  scope,
  row,
  onClose,
  onUncertain,
  onSaved,
}: {
  scope: Scope
  row: Transaction
  onClose: () => void
  onUncertain: (eventId: string) => void | Promise<void>
  onSaved: (notice: string) => void
}) {
  const [category, setCategory] = useState(row.category)
  const [categoryChanged, setCategoryChanged] = useState(false)
  const [preview, setPreview] = useState<ClassificationScope | null>(null)
  const [scopeError, setScopeError] = useState<string | null>(null)
  const [previewing, setPreviewing] = useState(false)
  const [saving, setSaving] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const active = useRef(true)
  const previewPending = useRef(false)
  const savePending = useRef(false)
  const previewEpoch = useRef(0)
  const saveEpoch = useRef(0)
  const isOut = row.direction === 'OUT'
  useEffect(() => {
    active.current = true
    return () => {
      active.current = false
      previewEpoch.current += 1
      saveEpoch.current += 1
      previewPending.current = false
      savePending.current = false
    }
  }, [])

  const previewMerchant = async () => {
    if (previewPending.current || savePending.current) return
    previewPending.current = true
    const request = ++previewEpoch.current
    setPreview(null)
    setPreviewing(true)
    setScopeError(null)
    try {
      const result = await transactionReviewApi.scope(scope, row.eventId)
      if (active.current && request === previewEpoch.current) setPreview(result)
    } catch (error) {
      if (active.current && request === previewEpoch.current) setScopeError(errorMessage(error))
    } finally {
      if (request === previewEpoch.current) {
        previewPending.current = false
        if (active.current) setPreviewing(false)
      }
    }
  }

  const save = async (applyScope: 'THIS_ONLY' | 'SAME_MERCHANT') => {
    if (savePending.current || (applyScope === 'SAME_MERCHANT' && previewPending.current)) return
    if (category === 'UNKNOWN' && !categoryChanged) {
      setNotice('적용할 분류를 선택해 주세요.')
      return
    }
    if (applyScope === 'SAME_MERCHANT' && preview?.appliedScope !== 'SAME_MERCHANT') return
    savePending.current = true
    const request = ++saveEpoch.current
    setSaving(true)
    setNotice(null)
    const input: UpdateInput = {
      applyScope,
      category,
      ...(applyScope === 'SAME_MERCHANT' && preview ? { scopeToken: preview.scopeToken } : {}),
    }
    try {
      const result = await transactionReviewApi.update(scope, row.eventId, input)
      if (active.current && request === saveEpoch.current)
        onSaved(
          `${result.affectedTransactionCount}건을 저장했습니다.${result.twinRebuildRequired ? ' 분석 갱신이 필요합니다.' : ''}`,
        )
    } catch (error) {
      if (!active.current || request !== saveEpoch.current) return
      if (
        error instanceof ApiError &&
        error.status === 409 &&
        error.body.code === 'CLASSIFICATION_SCOPE_CHANGED'
      ) {
        previewEpoch.current += 1
        previewPending.current = false
        setPreviewing(false)
        setPreview(null)
        setNotice('적용 대상이 변경되었습니다. 대상을 다시 확인한 뒤 저장해 주세요.')
      } else if (error instanceof ApiError && error.status < 500) {
        setNotice(error.body.message)
      } else {
        await onUncertain(row.eventId)
      }
    } finally {
      if (request === saveEpoch.current) {
        savePending.current = false
        if (active.current) setSaving(false)
      }
    }
  }

  // 표시명 유무와 서버의 거래처 식별 근거는 다르다. TX-05가 실제 적용 범위를 정한다.
  const merchantBlocked = saving || previewing

  return (
    <Dialog.Root open onOpenChange={(open) => !open && !saving && onClose()}>
      <Dialog.Portal>
        {/* prototype-dialog-overlay 는 앱 공통 규칙(포커스 링 · 모션 줄이기 · 좁은 화면 여백)이
            걸리는 자리다. 이 모달만 빠져 있으면 다른 모달과 다르게 동작한다. */}
        <Dialog.Overlay className="tr-overlay prototype-dialog-overlay" />
        <Dialog.Content
          className="tr-dialog prototype-dialog-content"
          aria-describedby="tr-classify-help"
          onEscapeKeyDown={(event) => saving && event.preventDefault()}
          onPointerDownOutside={(event) => saving && event.preventDefault()}
        >
          <header className="tr-dialog-header">
            <Dialog.Title>거래 내역을 확인하고 분류해주세요</Dialog.Title>
            <Dialog.Close disabled={saving} aria-label="닫기">
              ✕
            </Dialog.Close>
          </header>
          <div className="tr-dialog-body">
            <p id="tr-classify-help" className="tr-help">
              정확한 분류는 더 정확한 분석과 미래 계획에 도움이 됩니다.
            </p>
            <h3>다음 거래처를 어떻게 분류할까요?</h3>
            <div className="tr-merchant">
              <PxIcon name={isOut ? 'loan' : 'settlement'} size={22} />
              <div>
                <strong>{readablePosSale(row.counterparty ?? row.description ?? '거래처 정보 없음')}</strong>
                <small>
                  {transactionTime(row.occurredAt ?? row.expectedAt)} ·{' '}
                  {categoryLabels[row.category]}
                  {row.excluded ? ' · 분석 제외' : ''}
                </small>
                {/* 어느 거래를 고치는지는 메모·적요로 갈린다 — 반복 후보에서 열 때는
                    후보가 아니라 근거 거래를 보고 있다는 표시가 된다 (RECUR-04).
                    거래처가 비어 적요가 제목으로 올라갔으면 여기서 또 적지 않는다. */}
                {(row.memo ?? (row.counterparty ? row.description : null)) && (
                  <small>{row.memo ?? row.description}</small>
                )}
              </div>
              <div className="tr-merchant-amount">
                <small>선택한 거래</small>
                <strong className={isOut ? 'tr-out' : 'tr-in'}>
                  {isOut ? '-' : '+'}
                  {row.amount.toLocaleString('ko-KR')}원
                </strong>
              </div>
            </div>
            <span className="tr-label">{isOut ? '나가는 돈 분류' : '들어오는 돈 분류'}</span>
            <div className="tr-category-options" role="group" aria-label="분류">
              {transactionCategories.map((value) => (
                <button
                  type="button"
                  key={value}
                  disabled={saving}
                  aria-pressed={category === value}
                  onClick={() => {
                    setCategory(value)
                    setCategoryChanged(true)
                  }}
                >
                  <PxIcon name={categoryIcon[value]} />
                  {categoryLabels[value]}
                </button>
              ))}
            </div>
            {scopeError && (
              <p role="alert" className="tr-alert">
                {scopeError}
              </p>
            )}
            {preview && (
              <p className="tr-help" role="status">
                {preview.appliedScope === 'SAME_MERCHANT'
                  ? '같은 거래처의 ' +
                    (preview.matchCondition.direction === 'IN' ? '입금' : '출금') +
                    ' ' +
                    preview.affectedTransactionCount +
                    '건에 적용합니다. 아래 버튼으로 확정해 주세요.'
                  : '같은 거래처로 묶을 근거가 없어 선택한 1건에만 적용합니다.'}
              </p>
            )}
            {notice && (
              <p
                role={notice.includes('저장') ? 'status' : 'alert'}
                className={notice.includes('저장') ? 'tr-help' : 'tr-alert'}
              >
                {notice}
              </p>
            )}
          </div>
          <footer className="tr-dialog-actions">
            <button type="button" disabled={saving} onClick={() => void save('THIS_ONLY')}>
              이번 거래만 변경
            </button>
            <button
              type="button"
              className="tr-primary"
              disabled={merchantBlocked}
              onClick={() =>
                void (preview
                  ? save(preview.appliedScope)
                  : previewMerchant())
              }
            >
              {previewing
                ? '대상 확인 중'
                : preview?.appliedScope === 'SAME_MERCHANT'
                  ? preview.affectedTransactionCount + '건 모두 변경'
                  : preview?.appliedScope === 'THIS_ONLY'
                    ? '선택한 1건 변경'
                  : '모두 변경'}
            </button>
          </footer>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
