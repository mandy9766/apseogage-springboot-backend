import { twinApi } from './api'
import type { DiagnosticCategory, TwinScope } from './model'
import {
  transactionCategories,
  type TransactionCategory,
} from '@/features/transaction-review/model'

export function averageDifference(
  value: number | null | undefined,
  average: number | null | undefined,
) {
  if (value == null || average == null) return null
  const difference = value - average
  return Number.isSafeInteger(difference) ? difference : null
}

export type ObservedCashDay = { date: string; cashIn: number; cashOut: number; cumulative: number }
/** 분석 당시 동결된 거래 한 건. 고정비·정산 입금 카드가 분류·표시명으로 고른다 (S15P21A308-492). */
export type ObservedTransaction = {
  id: string | null
  date: string
  direction: 'IN' | 'OUT'
  amount: number
  category: string | null
  displayName: string | null
}

/** Aggregate all immutable observed transactions, without inventing a bank balance. */
export async function loadMonthCashflow(
  scope: TwinScope,
  version: number,
  month: string,
  signal: AbortSignal,
) {
  const first = await twinApi.month(scope, version, month, 'ALL', 1, signal, 100)
  if (
    !Number.isSafeInteger(first.totalPages) ||
    first.totalPages < 0 ||
    !Number.isSafeInteger(first.totalElements) ||
    first.totalElements < 0
  )
    throw new Error('거래 목록의 페이지를 확인하지 못했어요.')
  const asOf = new Date(first.asOf)
  if (!Number.isFinite(asOf.getTime())) throw new Error('거래의 기준 날짜를 확인하지 못했어요.')
  const asOfDate = asOf.toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
  if (month > asOfDate.slice(0, 7)) throw new Error('아직 관측되지 않은 달이에요.')
  const days = new Map<string, ObservedCashDay>()
  const categories = new Map<TransactionCategory, DiagnosticCategory>()
  const items: ObservedTransaction[] = []
  let cashIn = 0,
    cashOut = 0,
    count = 0
  for (let page = 1; page <= Math.max(1, first.totalPages); page++) {
    signal.throwIfAborted()
    const part =
      page === 1 ? first : await twinApi.month(scope, version, month, 'ALL', page, signal, 100)
    if (
      part.asOf !== first.asOf ||
      part.totalPages !== first.totalPages ||
      part.totalElements !== first.totalElements ||
      part.dataStatus !== first.dataStatus ||
      part.summary.cashIn !== first.summary.cashIn ||
      part.summary.cashOut !== first.summary.cashOut ||
      part.summary.netCashFlow !== first.summary.netCashFlow ||
      part.summary.transactionCount !== first.summary.transactionCount
    )
      throw new Error('거래의 분석 기준이 일치하지 않아요.')
    for (const item of part.items) {
      const parsed = new Date(`${item.date}T00:00:00Z`)
      if (
        !['IN', 'OUT'].includes(item.direction) ||
        !Number.isSafeInteger(item.amount) ||
        item.amount < 0 ||
        !item.date.startsWith(`${month}-`) ||
        item.date > asOfDate ||
        !Number.isFinite(parsed.getTime()) ||
        parsed.toISOString().slice(0, 10) !== item.date
      )
        throw new Error('거래 날짜와 금액을 확인하지 못했어요.')
      const day = days.get(item.date) ?? { date: item.date, cashIn: 0, cashOut: 0, cumulative: 0 }
      if (item.direction === 'IN') {
        cashIn += item.amount
        day.cashIn += item.amount
      } else {
        cashOut += item.amount
        day.cashOut += item.amount
        const category = transactionCategories.includes(item.category as TransactionCategory)
          ? (item.category as TransactionCategory)
          : 'UNKNOWN'
        const row = categories.get(category) ?? { category, monthlyAverage: 0, transactionCount: 0 }
        row.monthlyAverage += item.amount
        row.transactionCount++
        categories.set(category, row)
      }
      days.set(item.date, day)
      items.push({
        id: item.id,
        date: item.date,
        direction: item.direction as 'IN' | 'OUT',
        amount: item.amount,
        category: item.category,
        displayName: item.displayName,
      })
      count++
      if (!Number.isSafeInteger(cashIn) || !Number.isSafeInteger(cashOut))
        throw new Error('금액의 표시 범위를 넘었어요.')
    }
  }
  if (
    count !== first.totalElements ||
    count !== first.summary.transactionCount ||
    cashIn !== first.summary.cashIn ||
    cashOut !== first.summary.cashOut ||
    cashIn - cashOut !== first.summary.netCashFlow
  )
    throw new Error('전체 거래를 확인하지 못했어요. 다시 불러와 주세요.')
  const lastDay = new Date(
    Date.UTC(Number(month.slice(0, 4)), Number(month.slice(5)), 0),
  ).getUTCDate()
  const end = asOfDate.startsWith(month) ? Number(asOfDate.slice(8)) : lastDay
  let cumulative = 0
  const daily = Array.from({ length: end }, (_, index) => {
    const date = `${month}-${String(index + 1).padStart(2, '0')}`
    const day = days.get(date) ?? { date, cashIn: 0, cashOut: 0, cumulative: 0 }
    cumulative += day.cashIn - day.cashOut
    return { ...day, cumulative }
  })
  return {
    daily,
    items,
    rows: [...categories.values()].sort((a, b) => b.monthlyAverage - a.monthlyAverage),
    total: cashOut,
    transactionCount: count,
    dataStatus: first.dataStatus,
  }
}

/** Read all pages from one immutable analysis; never chart an incomplete page set. */
export async function loadMonthCosts(
  scope: TwinScope,
  version: number,
  month: string,
  signal: AbortSignal,
) {
  const first = await twinApi.month(scope, version, month, 'OUT', 1, signal, 100)
  const rows = new Map<TransactionCategory, DiagnosticCategory>()
  let count = 0,
    total = 0
  if (
    !Number.isSafeInteger(first.totalPages) ||
    first.totalPages < 0 ||
    !Number.isSafeInteger(first.totalElements) ||
    first.totalElements < 0
  )
    throw new Error('지출 집계의 페이지를 확인하지 못했어요.')
  for (let page = 1; page <= Math.max(1, first.totalPages); page++) {
    signal.throwIfAborted()
    const part =
      page === 1 ? first : await twinApi.month(scope, version, month, 'OUT', page, signal, 100)
    if (
      part.asOf !== first.asOf ||
      part.totalPages !== first.totalPages ||
      part.totalElements !== first.totalElements ||
      part.summary.cashOut !== first.summary.cashOut
    )
      throw new Error('지출 집계의 기준이 일치하지 않아요.')
    for (const item of part.items) {
      if (item.direction !== 'OUT' || !Number.isSafeInteger(item.amount) || item.amount < 0)
        throw new Error('지출 금액을 확인하지 못했어요.')
      const category = transactionCategories.includes(item.category as TransactionCategory)
        ? (item.category as TransactionCategory)
        : 'UNKNOWN'
      const row = rows.get(category) ?? { category, monthlyAverage: 0, transactionCount: 0 }
      row.monthlyAverage += item.amount
      row.transactionCount++
      rows.set(category, row)
      total += item.amount
      count++
      if (!Number.isSafeInteger(total)) throw new Error('지출 합계가 표시 범위를 넘었어요.')
    }
  }
  if (count !== first.totalElements || total !== first.summary.cashOut)
    throw new Error('전체 지출 내역을 확인하지 못했어요. 다시 불러와 주세요.')
  return { rows: [...rows.values()].sort((a, b) => b.monthlyAverage - a.monthlyAverage), total }
}
