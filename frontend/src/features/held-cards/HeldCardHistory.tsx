import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { heldCardApi } from './api'
import { useSession } from '@/features/auth'

export function HeldCardHistory({ businessId, sourceId }: { businessId: string; sourceId: string }) {
  const userId = useSession(s => s.user?.userId ?? null)
  const authenticated = useSession(s => !!s.accessToken)
  if (!userId || !authenticated) return <span role="status">로그인 후 가게를 선택해 주세요.</span>
  return <History key={`${userId}:${businessId}:${sourceId}`} userId={userId} businessId={businessId} sourceId={sourceId} />
}

function History({ userId, businessId, sourceId }: { userId: string; businessId: string; sourceId: string }) {
  const [month, setMonth] = useState('')
  const [approvalPage, setApprovalPage] = useState(0)
  const [billPage, setBillPage] = useState(0)
  const [year, monthNumber] = month.split('-').map(Number)
  const range = month ? { from: `${month}-01`, to: `${month}-${new Date(year!, monthNumber!, 0).getDate()}` } : {}
  const approvals = useQuery({ queryKey: ['held-card-approvals', userId, businessId, sourceId, month, approvalPage], queryFn: ({ signal }) => heldCardApi.transactions(businessId, sourceId, signal, { ...range, page: approvalPage }), retry: false })
  const bills = useQuery({ queryKey: ['held-card-bills', userId, businessId, sourceId, month, billPage], queryFn: ({ signal }) => heldCardApi.bills(businessId, sourceId, signal, { from: month || undefined, to: month || undefined, page: billPage }), retry: false })
  return <div>
    <label>카드 조회 월 <input type="month" value={month} onChange={event => { setMonth(event.target.value); setApprovalPage(0); setBillPage(0) }} /></label>
    {month && <button type="button" onClick={() => { setMonth(''); setApprovalPage(0); setBillPage(0) }}>전체 기간</button>}
    {approvals.isPending || bills.isPending ? <p role="status">저장된 카드 내역을 불러오는 중이에요.</p>
      : approvals.isError || bills.isError ? <p role="alert">저장된 카드 내역을 불러오지 못했어요. <button onClick={() => { void approvals.refetch(); void bills.refetch() }}>다시 시도</button></p>
        : <>
    <p>{approvals.data.provenance === 'TEST_FIXTURE' ? '' : '교육용 금융망 자료 · '}확보 범위 미확인 · 분석 미반영</p>
    <strong>승인 내역 · 현금 출금 아님</strong>
    <p>표시 {approvals.data.items.length}건 / 저장 {approvals.data.totalElements}건</p>
    {approvals.data.items.length ? approvals.data.items.map(row => <p key={row.transactionId}>{row.date} · {row.merchantName ?? '가맹점 미제공'} · {row.amount.toLocaleString('ko-KR')}원 · {row.status}</p>) : <p>저장된 승인 내역이 없어요.</p>}
    <Pagination label="승인 내역" page={approvalPage} size={approvals.data.size} total={approvals.data.totalElements} onPage={setApprovalPage} />
    <strong>청구 내역 · 출금 계좌 미확인</strong>
    <p>표시 {bills.data.items.length}건 / 저장 {bills.data.totalElements}건</p>
    {bills.data.items.length ? bills.data.items.map(row => <p key={`${row.month}:${row.week}`}>{row.month} {row.week}주 · {row.totalAmount.toLocaleString('ko-KR')}원 · 지급일 {row.paymentDate ?? '미제공'}</p>) : <p>저장된 청구 내역이 없어요. 청구액과 지급일을 추정하지 않아요.</p>}
    <Pagination label="청구 내역" page={billPage} size={bills.data.size} total={bills.data.totalElements} onPage={setBillPage} />
    </>}
  </div>
}

function Pagination({ label, page, size, total, onPage }: { label: string; page: number; size: number; total: number; onPage: (page: number) => void }) {
  if (total <= size && page === 0) return null
  return <div aria-label={`${label} 페이지 이동`}>
    <button type="button" aria-label={`${label} 이전 페이지`} disabled={page === 0} onClick={() => onPage(page - 1)}>이전</button>
    <span>{label} {page + 1}페이지</span>
    <button type="button" aria-label={`${label} 다음 페이지`} disabled={(page + 1) * size >= total} onClick={() => onPage(page + 1)}>다음</button>
  </div>
}
