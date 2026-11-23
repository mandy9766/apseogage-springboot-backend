import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth/session'
import { useSelectedBusiness } from '@/features/business'
import { POS_STANDARD_IMPORT_CONFIG, useDeliveryImport, useImportFiles } from './useDeliveryImport'
import { importApi, provenanceLabel } from './api'

afterEach(() => { cleanup(); vi.unstubAllGlobals(); useSession.getState().clear(); useSelectedBusiness.getState().clear(); sessionStorage.clear() })
const validation = { validationId: 'val_real', importType: 'DELIVERY_SETTLEMENT', fileName: 'generic.xlsx', totalRows: 2, validRows: 2, errorRows: 0, columnCheck: { missingColumns: [], unknownColumns: [] }, errors: [], duplicateCheck: { duplicatedRows: 0, crossFileIdentityVerified: false }, expiresAt: '2099-01-01T00:00:00Z' }
const saved = { importId: 'imp_real', importType: 'DELIVERY_SETTLEMENT', status: 'SUCCEEDED', appliedRows: 2, skippedRows: 0, duplicatedRows: 0, createdEvents: 0, cashFlowStatus: 'NOT_APPLIED', periodFrom: null, periodTo: null, fileName: 'generic.xlsx', processedAt: '2026-09-14T10:00:00Z', warnings: [] }
it('sends explicit fixture provenance and rejects an invalid manifest hash before upload', async () => {
  const calls: RequestInit[] = []
  vi.stubGlobal('fetch', vi.fn(async (_url: string, init: RequestInit) => { calls.push(init); return Response.json({ ...validation, provenance: { kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) } }) }))
  const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
  expect(() => importApi.validate(scope, new File(['x'], 'pos.csv'), new AbortController().signal, POS_STANDARD_IMPORT_CONFIG, { kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'bad' })).toThrow(/SHA-256/)
  expect(calls).toHaveLength(0)
  await importApi.validate(scope, new File(['x'], 'pos.csv'), new AbortController().signal, POS_STANDARD_IMPORT_CONFIG, { kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) })
  expect((calls[0]!.body as FormData).get('provenance')).toBe(JSON.stringify({ kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) }))
})
it('hides fixture origin on screen (OQ-060) and labels legacy origin as unknown', () => {
  expect(provenanceLabel({ kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) })).toBe('')
  expect(provenanceLabel({ kind: 'UNKNOWN', datasetVersion: null, manifestHash: null })).toBe('출처 미확인 자료')
  expect(provenanceLabel(undefined)).toBe('출처 미확인 자료')
})
function login() { useSession.getState().signIn({ accessToken: 'test-token', refreshToken: 'test-refresh', user: { userId: 'usr_real', email: null, nickname: 'test' } }, false); useSelectedBusiness.getState().select('biz_real') }
it('enables import for a selected business from the second list page', async () => {
  login()
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => Response.json(String(input).includes('?page=1')
    ? { content: [{ businessId: 'biz_real', primaryStoreId: 'str_real', name: 'real', role: 'OWNER' }], page: { number: 1, hasNext: false } }
    : { content: [{ businessId: 'biz_other', primaryStoreId: 'str_other', name: 'other', role: 'OWNER' }], page: { number: 0, hasNext: true } })))
  const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  expect(useSelectedBusiness.getState().businessId).toBe('biz_real')
})
function server(options: { partial?: boolean; failIntake?: boolean; noValid?: boolean; resultFails?: boolean; noStore?: boolean; failedJob?: boolean; failRetry?: boolean; pos?: boolean; expired?: boolean; missingColumns?: boolean; duplicate?: boolean } = {}) {
  const requests: { path: string; init?: RequestInit }[] = []
  let failed = false
  let retryFailed = false
  vi.stubGlobal('fetch', vi.fn(async (path: string, init?: RequestInit) => {
    requests.push({ path, init })
    if (path.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_real', primaryStoreId: options.noStore ? null : 'str_real', name: 'real', role: 'OWNER' }] })
    if (path.endsWith('/validate')) {
      if (options.duplicate) return Response.json({ code: 'DUPLICATE_IMPORT', message: '이미 업로드한 파일입니다.', requestId: 'req_dup', details: [] }, { status: 409 })
      if (options.missingColumns) return Response.json({ code: 'FILE_COLUMN_MISSING', message: '파일에 필요한 항목이 없어요.', requestId: 'req_public', details: [{ field: 'salesDate', reason: '필수 열이 없어요.', value: null }] }, { status: 422 })
      return Response.json({ ...validation, ...(options.pos ? { importType: 'POS_STANDARD', fileName: 'pos.csv' } : {}), ...(options.expired ? { expiresAt: '2000-01-01T00:00:00Z' } : {}), ...(options.partial ? { validRows: 1, errorRows: 1, errors: [{ rowNumber: 2, column: '금액', reason: '금액 오류' }] } : {}), ...(options.noValid ? { validRows: 0 } : {}) })
    }
    if (path.endsWith('/imports')) { if (options.failIntake && !failed) { failed = true; throw new TypeError('network') } return Response.json({ jobId: 'job_real', type: 'IMPORT', status: 'QUEUED' }, { status: 202 }) }
    if (path.endsWith('/jobs/job_real')) return Response.json(options.failedJob ? { jobId: 'job_real', type: 'IMPORT', status: 'FAILED', retryable: !retryFailed, error: { code: 'IO', message: '저장 실패' }, resultRef: null } : { jobId: 'job_real', type: 'IMPORT', status: 'SUCCEEDED', resultRef: { type: 'IMPORT', id: 'imp_real' } })
    if (path.endsWith('/jobs/job_real/retry')) { if (options.failRetry && !retryFailed) { retryFailed = true; throw new TypeError('network') } return Response.json({ jobId: 'job_child', type: 'IMPORT', status: 'QUEUED', retriedFromJobId: 'job_real' }) }
    if (path.endsWith('/jobs/job_child')) return Response.json({ jobId: 'job_child', type: 'IMPORT', status: 'SUCCEEDED', resultRef: { type: 'IMPORT', id: 'imp_real' } })
    if (path.endsWith('/imports/imp_real')) { if (options.resultFails) throw new TypeError('network'); return Response.json({ ...saved, ...(options.pos ? { importType: 'POS_STANDARD', fileName: 'pos.csv' } : {}) }) }
    throw new Error(path)
  }))
  return requests
}
it('keeps structured missing-column details so the import row can explain the correction', async () => {
  login(); server({ missingColumns: true }); const { result } = renderHook(() => useImportFiles(POS_STANDARD_IMPORT_CONFIG))
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['amount'], 'pos.csv', { type: 'text/csv' })]))
  await act(() => result.current.start(result.current.files[0]!.id))
  expect(result.current.files[0]!.status).toBe('error')
  expect(result.current.files[0]!.message).toBe('파일에 필요한 항목이 없어요.')
  expect(result.current.files[0]!.details).toEqual([{ field: 'salesDate', reason: '필수 열이 없어요.' }])
})
it('freezes explicit fixture declaration with the selected POS file before validation', async () => {
  login(); const requests = server({ pos: true }); const { result } = renderHook(() => useImportFiles(POS_STANDARD_IMPORT_CONFIG))
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'pos.csv')], { kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) }))
  await act(() => result.current.start(result.current.files[0]!.id))
  const upload = requests.find(r => r.path.endsWith('/validate'))!
  expect((upload.init!.body as FormData).get('provenance')).toBe(JSON.stringify({ kind: 'TEST_FIXTURE', datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) }))
})
it('sends actual File multipart under current public scope and confirms IMP-03 before success', async () => {
  login(); const requests = server(); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  const file = new File(['xlsx bytes'], 'generic.xlsx')
  act(() => result.current.add([file]))
  await act(() => result.current.start(result.current.files[0]!.id))
  await waitFor(() => expect(result.current.files[0]!.message).toBe('파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.'))
  const upload = requests.find(r => r.path.endsWith('/validate'))!
  expect(upload.path).toBe('/api/v1/businesses/biz_real/stores/str_real/imports/validate')
  expect((upload.init!.body as FormData).get('file')).toBe(file)
  expect(new Headers(upload.init?.headers).has('Content-Type')).toBe(false)
  expect(result.current.files[0]!.result?.appliedRows).toBe(2)
})
it('uses the POS_STANDARD multipart pair and keeps POS recovery separate from delivery', async () => {
  login(); const requests = server({ pos: true }); const first = renderHook(() => useImportFiles(POS_STANDARD_IMPORT_CONFIG))
  await waitFor(() => expect(first.result.current.ready).toBe(true))
  const file = new File(['salesDate,amount'], 'pos.csv', { type: 'text/csv' })
  act(() => first.result.current.add([file]))
  await act(() => first.result.current.start(first.result.current.files[0]!.id))
  await waitFor(() => expect(first.result.current.files[0]!.status).toBe('saved'))
  const form = requests.find(r => r.path.endsWith('/validate'))!.init!.body as FormData
  expect(form.get('file')).toBe(file)
  expect(form.get('importType')).toBe('POS_STANDARD')
  expect(form.get('platform')).toBe('POS_STANDARD')
  expect(first.result.current.files[0]!.message).toMatch(/외부 POS는 연결되지 않았고.*분석에는 아직 반영하지 않았어요/)
  expect(sessionStorage.getItem('apseogage.pos-standard-import.usr_real')).toBeTruthy()
  expect(sessionStorage.getItem('apseogage.delivery-import.usr_real')).toBeNull()

  first.unmount(); server(); const delivery = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(delivery.result.current.ready).toBe(true))
  expect(delivery.result.current.files).toHaveLength(0)
})
it('does not accept an expired validation and asks for the original file again', async () => {
  login(); const requests = server({ partial: true, expired: true }); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'generic.xlsx')]))
  const id = result.current.files[0]!.id
  await act(() => result.current.start(id))
  await act(() => result.current.start(id, 'SKIP_ERROR_ROWS'))
  expect(result.current.files[0]!.message).toMatch(/검증 유효시간/)
  expect(requests.filter(r => r.path.endsWith('/imports'))).toHaveLength(0)
})
it('retries a retryable failed Job using the same durable key after an uncertain retry response', async () => {
  login(); const requests = server({ failedJob: true, failRetry: true }); const first = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(first.result.current.ready).toBe(true))
  act(() => first.result.current.add([new File(['x'], 'generic.xlsx')]))
  const id = first.result.current.files[0]!.id
  await act(() => first.result.current.start(id))
  expect(first.result.current.files[0]!.status).toBe('error')
  await act(() => first.result.current.start(id))
  expect(first.result.current.files[0]!.status).toBe('error')
  first.unmount()
  const second = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(second.result.current.files[0]?.status).toBe('error'))
  await act(() => second.result.current.start(id))
  await waitFor(() => expect(second.result.current.files[0]!.status).toBe('saved'))
  expect(second.result.current.files[0]!.jobId).toBe('job_child')
  const retries = requests.filter(r => r.path.endsWith('/retry'))
  expect(retries).toHaveLength(2)
  expect(new Headers(retries[0]!.init!.headers).get('Idempotency-Key')).toBe(new Headers(retries[1]!.init!.headers).get('Idempotency-Key'))
  expect(requests.filter(r => r.path.endsWith('/imports'))).toHaveLength(1)
})
it('does not claim success when the successful Job result cannot be read', async () => {
  login(); server({ resultFails: true }); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'generic.xlsx')]))
  await act(() => result.current.start(result.current.files[0]!.id))
  expect(result.current.files[0]!.status).toBe('error')
  expect(result.current.files[0]!.result).toBeUndefined()
})
it('blocks zero-valid files and lets the user explicitly abort partial validation', async () => {
  login(); const requests = server({ noValid: true }); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'generic.xlsx')]))
  await act(() => result.current.start(result.current.files[0]!.id))
  expect(result.current.files[0]!.status).toBe('aborted')
  expect(requests.filter(r => r.path.endsWith('/imports'))).toHaveLength(0)
})
it('revalidates scope on reload and recovers Job/result without a new upload', async () => {
  login(); server(); const first = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(first.result.current.ready).toBe(true))
  act(() => first.result.current.add([new File(['secret bytes'], 'generic.xlsx')]))
  await act(() => first.result.current.start(first.result.current.files[0]!.id))
  first.unmount(); useSelectedBusiness.getState().clear()
  const requests = server(); const second = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(second.result.current.files[0]?.status).toBe('saved'))
  expect(requests[0]!.path).toBe('/api/v1/businesses')
  expect(requests.some(r => r.path.endsWith('/validate') || r.path.endsWith('/imports'))).toBe(false)
  expect(sessionStorage.getItem('apseogage.delivery-import.usr_real')).not.toMatch(/secret bytes|test-token|appliedRows/)
})
it('never recovers an old store when current public permission no longer includes it', async () => {
  login(); sessionStorage.setItem('apseogage.delivery-import.usr_real', JSON.stringify({ scope: { userId: 'usr_real', businessId: 'biz_real', storeId: 'str_old' }, files: [{ id: 'old', name: 'old.xlsx', jobId: 'job_old' }] }))
  const requests = server(); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  expect(result.current.files).toHaveLength(0)
  expect(requests).toHaveLength(1)
})
it('keeps the accepted retry key after reload when intake response was lost', async () => {
  login(); server({ failIntake: true }); const first = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(first.result.current.ready).toBe(true))
  act(() => first.result.current.add([new File(['x'], 'generic.xlsx')]))
  await act(() => first.result.current.start(first.result.current.files[0]!.id))
  const key = first.result.current.files[0]!.key
  first.unmount(); const requests = server(); const second = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(second.result.current.files).toHaveLength(1))
  await act(() => second.result.current.start(second.result.current.files[0]!.id))
  expect(second.result.current.files[0]!.status).toBe('saved')
  expect(new Headers(requests.find(r => r.path.endsWith('/imports'))!.init!.headers).get('Idempotency-Key')).toBe(key)
  expect(requests.some(r => r.path.endsWith('/validate'))).toBe(false)
})
it('explicit ABORT_ALL leaves partial rows unsaved', async () => {
  login(); const requests = server({ partial: true }); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'generic.xlsx')]))
  const id = result.current.files[0]!.id
  await act(() => result.current.start(id))
  await act(() => result.current.start(id, 'ABORT_ALL'))
  expect(result.current.files[0]!.status).toBe('aborted')
  expect(requests.filter(r => r.path.endsWith('/imports'))).toHaveLength(0)
})
it('retains separate recovery records when the same user switches businesses', async () => {
  login(); server()
  const original = globalThis.fetch
  vi.stubGlobal('fetch', (path: string, init?: RequestInit) => path.endsWith('/businesses')
    ? Promise.resolve(Response.json({ content: [{ businessId: 'biz_real', primaryStoreId: 'str_real', name: 'A', role: 'OWNER' }, { businessId: 'biz_other', primaryStoreId: 'str_other', name: 'B', role: 'OWNER' }] }))
    : original(path, init))
  const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['a'], 'A.xlsx')]))
  await act(() => result.current.start(result.current.files[0]!.id))
  // 사업장이 바뀌면 그 사업장의 복구 기록만 남는다 — biz_other 에는 아직 없으므로 빈다.
  act(() => useSelectedBusiness.getState().select('biz_other'))
  await waitFor(() => expect(result.current.files).toHaveLength(0))
  act(() => result.current.add([new File(['b'], 'B.xlsx')]))
  await act(() => result.current.start(result.current.files[0]!.id))
  act(() => useSelectedBusiness.getState().select('biz_real'))
  await waitFor(() => expect(result.current.files[0]?.name).toBe('A.xlsx'))
  await waitFor(() => expect(result.current.files[0]?.status).toBe('saved'))
})
it('disables unauthenticated/missing-store submission and unsupported formats', async () => {
  const requests = server(); const { result } = renderHook(() => useDeliveryImport())
  act(() => result.current.add([new File(['x'], '배민.xlsx'), new File(['x'], 'generic.csv')]))
  expect(result.current.files.every(f => f.status === 'unsupported')).toBe(true)
  await act(() => result.current.start(result.current.files[0]!.id))
  expect(requests).toHaveLength(0)
  server({ noStore: true }); act(login)
  await waitFor(() => expect(result.current.notice).toMatch(/대표 매장을 선택/))
  expect(result.current.ready).toBe(false)
})
it.each(['remove', 'user', 'business'])('ignores late validation after %s changes', async change => {
  login(); server(); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  let resolve!: (value: Response) => void
  const fetcher = vi.fn(() => new Promise<Response>(r => { resolve = r }))
  vi.stubGlobal('fetch', fetcher)
  act(() => result.current.add([new File(['x'], 'generic.xlsx')]))
  const id = result.current.files[0]!.id
  let pending!: Promise<void>
  act(() => { pending = result.current.start(id) })
  const resolveValidation = resolve
  act(() => {
    if (change === 'remove') result.current.remove(id)
    if (change === 'user') useSession.getState().clear()
    if (change === 'business') useSelectedBusiness.getState().select('biz_other')
  })
  await act(async () => { resolveValidation(Response.json(validation)); await pending })
  expect(result.current.files).toHaveLength(0)
  expect(fetcher.mock.calls.length).toBe(change === 'business' ? 2 : 1)
})
it('requires an explicit choice for row errors and retries uncertain intake with the same key', async () => {
  login(); const requests = server({ partial: true, failIntake: true }); const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'generic.xlsx')]))
  const id = result.current.files[0]!.id
  await act(() => result.current.start(id))
  expect(result.current.files[0]!.status).toBe('choice')
  expect(requests.filter(r => r.path.endsWith('/imports'))).toHaveLength(0)
  await act(() => result.current.start(id, 'SKIP_ERROR_ROWS'))
  expect(result.current.files[0]!.status).toBe('error')
  await act(() => result.current.start(id))
  await waitFor(() => expect(result.current.files[0]!.status).toBe('saved'))
  const keys = requests.filter(r => r.path.endsWith('/imports')).map(r => new Headers(r.init?.headers).get('Idempotency-Key'))
  expect(keys[0]).toBeTruthy(); expect(keys[0]).toBe(keys[1])
})


it('같은 파일을 다시 올려도 막다른 오류로 세우지 않는다', async () => {
  login(); server({ duplicate: true })
  const { result } = renderHook(() => useDeliveryImport())
  await waitFor(() => expect(result.current.ready).toBe(true))
  act(() => result.current.add([new File(['x'], 'same.xlsx')]))
  await act(() => result.current.start(result.current.files[0]!.id))

  // 그 행은 앞서 저장돼 있다. 실패로 세우면 다음 단계로 갈 길이 없어진다.
  expect(result.current.files[0]!.status).toBe('saved')
  expect(result.current.files[0]!.message).toMatch(/이미 올린 파일이에요/)
})