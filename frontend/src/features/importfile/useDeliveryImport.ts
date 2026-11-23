import { useEffect, useRef, useState } from 'react'
import { useSession, useSessionRestore } from '@/features/auth'
import { businessApi, useSelectedBusiness } from '@/features/business'
import { ApiError } from '@/shared/api'
import { importApi, type ImportApiConfig, type ImportScope, type ImportResult, type Validation, type Policy, type ImportProvenance, type ImportWithProvenance } from './api'

export const SAVED_MESSAGE = '파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.'
export const POS_SAVED_MESSAGE = 'POS 매출 파일은 저장했어요. 외부 POS는 연결되지 않았고 현금흐름 분석에는 아직 반영하지 않았어요.'
export interface ImportFileConfig extends ImportApiConfig {
  recoveryNamespace: string
  accepts: (name: string) => boolean
  appLabel: (name: string) => string
  unsupportedMessage: string
  scopeNotice: (businessName: string) => string
  savedMessage: string
}
export const DELIVERY_IMPORT_CONFIG: ImportFileConfig = {
  importType: 'DELIVERY_SETTLEMENT', platform: 'COUPANG_EATS', recoveryNamespace: 'delivery-import',
  accepts: name => /\.xlsx$/i.test(name) && !/배민|배달의민족|baemin|요기요|yogiyo/i.test(name),
  appLabel: name => /배민|배달의민족|baemin/i.test(name) ? '배달의민족' : /요기요|yogiyo/i.test(name) ? '요기요' : '쿠팡이츠',
  unsupportedMessage: '현재 쿠팡이츠 XLSX 양식만 저장할 수 있어요. 이 파일은 지원하지 않아요.',
  /*
    저장할 수 있는 상태에서는 아무 말도 하지 않는다. 무엇을 저장하는지는 단계 설명이,
    현금흐름 미반영은 저장 후 문구(SAVED_MESSAGE)가 이미 말한다 (FR-DATA-009).
    저장할 수 없을 때의 notice 는 그대로라 경고 모달은 계속 뜬다.
  */
  scopeNotice: () => '',
  savedMessage: SAVED_MESSAGE,
}
export const POS_STANDARD_IMPORT_CONFIG: ImportFileConfig = {
  importType: 'POS_STANDARD', platform: 'POS_STANDARD', recoveryNamespace: 'pos-standard-import',
  accepts: name => /\.csv$/i.test(name), appLabel: () => 'POS 표준',
  unsupportedMessage: 'POS 표준 CSV만 저장할 수 있어요. 이 파일은 지원하지 않아요.',
  scopeNotice: name => `${name} · POS 표준 CSV 매출을 저장해요. 외부 POS 연결과 현금흐름 분석 완료를 뜻하지 않아요.`,
  savedMessage: POS_SAVED_MESSAGE,
}
type Status = 'selected' | 'unsupported' | 'validating' | 'choice' | 'accepting' | 'polling' | 'saved' | 'error' | 'aborted'
export interface ImportFile {
  id: string; name: string; app: string; file?: File; status: Status; message: string
  details?: { field: string; reason: string }[]
  validation?: ImportWithProvenance<Validation>; validationId?: string; expiresAt?: string; policy?: Policy; key?: string; jobId?: string
  result?: ImportWithProvenance<ImportResult>; progress?: number | null; provenance?: ImportProvenance
  retryable?: boolean; retryKey?: string
}
export type DeliveryFile = ImportFile
type ImportChoice = Policy | 'CONFIRM_REVIEW'
interface Recovery { scope: ImportScope; files: Pick<ImportFile, 'id' | 'name' | 'app' | 'validationId' | 'expiresAt' | 'policy' | 'key' | 'jobId' | 'retryable' | 'retryKey'>[] }
interface RecoveryMap { version: 2; lastScope: string; scopes: Record<string, Recovery> }
const storageKey = (config: ImportFileConfig, userId: string) => `apseogage.${config.recoveryNamespace}.${userId}`
const scopeKey = (scope: ImportScope) => JSON.stringify([scope.userId, scope.businessId, scope.storeId])
function readRecoveries(config: ImportFileConfig, userId: string): RecoveryMap {
  const empty: RecoveryMap = { version: 2, lastScope: '', scopes: {} }
  try {
    const value = JSON.parse(sessionStorage.getItem(storageKey(config, userId)) ?? 'null') as RecoveryMap | Recovery | null
    if (value && 'version' in value && value.version === 2 && value.scopes && typeof value.scopes === 'object') return value
    // Migrate the first local implementation; never trust stored completion or permission.
    if (value && 'scope' in value && value.scope?.userId === userId && Array.isArray(value.files)) {
      const key = scopeKey(value.scope)
      return { version: 2, lastScope: key, scopes: { [key]: value } }
    }
    return empty
  } catch { return empty }
}
function readRecovery(config: ImportFileConfig, userId: string, businessId: string | null): Recovery | null {
  const map = readRecoveries(config, userId)
  const value = businessId ? Object.values(map.scopes).find(r => r.scope?.userId === userId && r.scope.businessId === businessId) : map.scopes[map.lastScope]
  return value?.scope?.userId === userId && Array.isArray(value.files) ? value : null
}
function message(error: unknown) {
  return error instanceof ApiError ? error.message : '요청 결과를 확인하지 못했어요. 다시 확인해 주세요.'
}
function details(error: unknown) {
  if (!(error instanceof ApiError)) return undefined
  const source = Array.isArray(error.body.details) ? error.body.details
    : Array.isArray(error.body.fieldErrors) ? error.body.fieldErrors : undefined
  const safe = source?.filter(detail => typeof detail.field === 'string' && typeof detail.reason === 'string'
    && detail.field.trim() && detail.reason.trim() && detail.field.length <= 80 && detail.reason.length <= 240)
    .slice(0, 3).map(detail => ({ field: detail.field.trim(), reason: detail.reason.trim() }))
  return safe?.length ? safe : undefined
}

/** Files stay in memory. Recovery retains only identifiers and the immutable intake key/policy. */
export function useDeliveryImport() {
  return useImportFiles()
}

/** Generic public IMP-01~03 flow. Delivery remains the default for existing callers. */
export function useImportFiles(config: ImportFileConfig = DELIVERY_IMPORT_CONFIG) {
  const { restoring } = useSessionRestore()
  const userId = useSession(s => s.user?.userId)
  const authenticated = useSession(s => !!s.accessToken)
  const selected = useSelectedBusiness(s => s.businessId)
  const [scope, setScope] = useState<ImportScope | null>(null)
  const [notice, setNotice] = useState('로그인 후 등록된 매장을 확인하면 파일을 저장할 수 있어요.')
  const [files, setFiles] = useState<ImportFile[]>([])
  const [reload, setReload] = useState(0)
  const rows = useRef<ImportFile[]>([])
  const currentScope = useRef<ImportScope | null>(null)
  const controllers = useRef(new Map<string, AbortController>())
  const mounted = useRef(true)
  const valid = (s: ImportScope) => mounted.current && currentScope.current === s && useSession.getState().user?.userId === s.userId && !!useSession.getState().accessToken && (!useSelectedBusiness.getState().businessId || useSelectedBusiness.getState().businessId === s.businessId)
  function publish(next: ImportFile[], s = currentScope.current) {
    rows.current = next; setFiles(next)
    if (!s || !valid(s)) return
    try {
      const saved: Recovery = { scope: s, files: next.filter(f => f.validationId || f.jobId).map(({ id, name, app, validationId, expiresAt, policy, key, jobId, retryable, retryKey }) => ({ id, name, app, validationId, expiresAt, policy, key, jobId, retryable, retryKey })) }
      const map = readRecoveries(config, s.userId)
      const key = scopeKey(s)
      sessionStorage.setItem(storageKey(config, s.userId), JSON.stringify({ ...map, lastScope: key, scopes: { ...map.scopes, [key]: saved } }))
    } catch { /* The current session can continue without recovery storage. */ }
  }
  function update(s: ImportScope, id: string, change: Partial<ImportFile>) {
    if (valid(s) && rows.current.some(f => f.id === id)) publish(rows.current.map(f => f.id === id ? { ...f, ...change } : f), s)
  }
  async function watch(s: ImportScope, id: string, jobId: string, signal: AbortSignal) {
    while (valid(s) && !signal.aborted) {
      const job = await importApi.job(s, jobId, signal)
      if (!valid(s) || signal.aborted) return
      if (job.jobId !== jobId || job.type !== 'IMPORT') throw new Error('Invalid import job')
      if (job.status === 'FAILED' || job.status === 'CANCELLED') {
        const retryable = job.status === 'FAILED' && job.retryable
        // A lost retry 202 may already have made the parent non-retryable. Replay its
        // persisted key to discover the canonical child; never create another key.
        const pendingRetry = !!rows.current.find(f => f.id === id)?.retryKey
        update(s, id, { status: retryable || pendingRetry ? 'error' : 'aborted', retryable, message: pendingRetry ? '이전에 재접수한 저장 결과를 다시 확인해 주세요.' : job.error?.message ?? '파일 저장을 완료하지 못했어요. 파일을 해제한 뒤 상태를 확인해 주세요.' }); return
      }
      if (job.status === 'SUCCEEDED') {
        if (job.resultRef?.type !== 'IMPORT' || !job.resultRef.id) throw new Error('Missing import result')
        const result = await importApi.result(s, job.resultRef.id, signal)
        if (signal.aborted || !valid(s)) return
        if (result.importId !== job.resultRef.id || result.status !== 'SUCCEEDED' || result.importType !== config.importType || result.cashFlowStatus !== 'NOT_APPLIED' || result.createdEvents !== 0) throw new Error('Invalid import result')
        update(s, id, { status: 'saved', message: config.savedMessage, result, progress: 100 }); return
      }
      update(s, id, { status: 'polling', message: '파일을 저장하는 중이에요.', progress: job.progress })
      await new Promise<void>(resolve => { const timer = setTimeout(done, 1500); function done() { clearTimeout(timer); signal.removeEventListener('abort', done); resolve() } signal.addEventListener('abort', done, { once: true }) })
    }
  }
  async function start(id: string, choice?: ImportChoice, readOnly = false) {
    const s = currentScope.current
    let row = rows.current.find(f => f.id === id)
    if (!s || !valid(s) || !row || controllers.current.has(id) || ['unsupported', 'saved', 'aborted'].includes(row.status)) return
    if (choice === 'ABORT_ALL') { update(s, id, { status: 'aborted', message: '파일 저장을 중단했어요.', policy: choice }); return }
    const controller = new AbortController(); controllers.current.set(id, controller)
    const { signal } = controller
    try {
      if (row.jobId) {
        if ((row.retryable || row.retryKey) && !readOnly) {
          const retryKey = row.retryKey ?? crypto.randomUUID()
          update(s, id, { status: 'accepting', message: '같은 파일과 오류 행 정책으로 저장을 다시 접수하는 중이에요.', retryKey })
          const child = await importApi.retry(s, row.jobId, retryKey, signal)
          if (!valid(s) || signal.aborted) return
          if (child.type !== 'IMPORT' || child.retriedFromJobId !== row.jobId || !child.jobId) throw new Error('Invalid retry acceptance')
          update(s, id, { jobId: child.jobId, retryable: false, retryKey: undefined })
          await watch(s, id, child.jobId, signal)
        } else {
          update(s, id, { status: 'polling', message: '저장 결과를 확인하는 중이에요.' })
          await watch(s, id, row.jobId, signal)
        }
        return
      }
      if (!row.validationId) {
        if (!row.file) throw new Error('Select the file again')
        update(s, id, { status: 'validating', message: '파일 양식과 행을 확인하는 중이에요.', details: undefined })
        const validation = await importApi.validate(s, row.file, signal, config, row.provenance)
        if (!valid(s) || signal.aborted) return
        if (!validation.validationId || validation.importType !== config.importType) throw new Error('Invalid validation')
        row = { ...row, validation, validationId: validation.validationId, expiresAt: validation.expiresAt }
        update(s, id, row)
        const expiresAt = Date.parse(validation.expiresAt)
        if (!Number.isFinite(expiresAt) || expiresAt <= Date.now()) { update(s, id, { status: 'aborted', message: '검증 유효시간이 지났어요. 원본 파일을 다시 선택해 주세요.' }); return }
        if (validation.validRows < 1 || validation.columnCheck.missingColumns.length) { update(s, id, { status: 'aborted', message: '저장 가능한 행이 없거나 필수 열이 누락됐어요. 파일을 확인해 주세요.' }); return }
        if (validation.errorRows > 0 && !choice) { update(s, id, { status: 'choice', message: `정상 ${validation.validRows}행 · 오류 ${validation.errorRows}행. 오류 행 처리 방법을 선택해 주세요.` }); return }
        const hasValidationNotice = validation.columnCheck.unknownColumns.length > 0 || validation.duplicateCheck.duplicatedRows > 0
        if (validation.errorRows === 0 && hasValidationNotice && choice !== 'CONFIRM_REVIEW') {
          update(s, id, { status: 'choice', message: '검증 안내를 확인한 뒤 저장해 주세요.' }); return
        }
      }
      if (row.status === 'choice' && !choice) return
      const policy = row.policy ?? (choice === 'CONFIRM_REVIEW' ? 'ABORT_ALL' : choice) ?? (row.validation && row.validation.errorRows === 0 ? 'ABORT_ALL' : undefined)
      if (!policy) { update(s, id, { status: 'aborted', message: '파일을 다시 선택해 검증 결과를 확인해 주세요.' }); return }
      const key = row.key ?? crypto.randomUUID()
      // Persist BEFORE sending: a lost 202 must be retried with this exact body/key.
      update(s, id, { status: 'accepting', message: '파일 저장을 접수하는 중이에요.', policy, key })
      const accepted = await importApi.accept(s, row.validationId!, policy, key, signal)
      if (!valid(s) || signal.aborted) return
      if (!accepted.jobId || accepted.type !== 'IMPORT') throw new Error('Invalid acceptance')
      update(s, id, { status: 'polling', message: '파일을 저장하는 중이에요.', jobId: accepted.jobId })
      await watch(s, id, accepted.jobId, signal)
    } catch (error) {
      if (signal.aborted) return
      /*
        같은 파일을 다시 올린 것은 실패가 아니라 이미 끝난 일이다. 그 행은 전에 저장돼
        있으므로(FR-DATA-011), 막다른 오류로 세우면 다음 단계로 갈 길이 없어진다.
      */
      if (error instanceof ApiError && error.body.code === 'DUPLICATE_IMPORT') {
        update(s, id, { status: 'saved', message: '이미 올린 파일이에요. 먼저 저장한 내용을 그대로 씁니다.' })
        return
      }
      update(s, id, { status: 'error', message: message(error), details: details(error) })
    } finally { if (controllers.current.get(id) === controller) controllers.current.delete(id) }
  }
  useEffect(() => {
    mounted.current = true
    const active = controllers.current
    return () => { mounted.current = false; active.forEach(c => c.abort()); active.clear() }
  }, [])
  useEffect(() => {
    let alive = true
    const active = controllers.current
    controllers.current.forEach(c => c.abort()); controllers.current.clear()
    currentScope.current = null; setScope(null); rows.current = []; setFiles([])
    if (restoring || !authenticated || !userId) { setNotice(restoring ? '로그인 상태를 확인하는 중이에요.' : '로그인 후 등록된 매장을 확인하면 파일을 저장할 수 있어요.'); return }
    setNotice('등록된 사업장과 매장 권한을 확인하는 중이에요.')
    void businessApi.listAll().then(page => {
      if (!alive || useSession.getState().user?.userId !== userId) return
      const recovery = readRecovery(config, userId, selected)
      const businessId = selected ?? recovery?.scope.businessId ?? (page.content.length === 1 ? page.content[0]!.businessId : null)
      const business = page.content.find(b => b.businessId === businessId)
      if (!business?.primaryStoreId) { setNotice('등록된 사업장과 대표 매장을 선택한 후 파일을 저장해 주세요.'); return }
      const s = { userId, businessId: business.businessId, storeId: business.primaryStoreId }
      currentScope.current = s; setScope(s); setNotice(config.scopeNotice(business.name))
      const scopedRecovery = readRecoveries(config, userId).scopes[scopeKey(s)]
      if (scopedRecovery?.scope.userId === s.userId && scopedRecovery.scope.businessId === s.businessId && scopedRecovery.scope.storeId === s.storeId && Array.isArray(scopedRecovery.files)) {
        const restored: ImportFile[] = scopedRecovery.files.filter(f => typeof f.id === 'string' && typeof f.name === 'string').map(f => ({ ...f, status: 'error', message: f.expiresAt && Date.parse(f.expiresAt) <= Date.now() ? '검증 유효시간이 지났어요. 원본 파일을 다시 선택해 주세요.' : '이전에 접수한 저장 결과를 확인해 주세요.' }))
        publish(restored, s)
        restored.filter(f => f.jobId).forEach(f => { void start(f.id, undefined, true) })
      }
    }).catch(error => { if (alive) setNotice(message(error)) })
    return () => { alive = false; currentScope.current = null; active.forEach(c => c.abort()); active.clear() }
    // Each user/selection change is a new permission boundary; do not reuse cached business data.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [userId, authenticated, restoring, selected, reload])
  const ready = !!scope && scope === currentScope.current && valid(scope)
  return { files, ready, notice, scope, recheck: () => setReload(v => v + 1), start,
    add(list: File[], provenance: ImportProvenance = { kind: 'USER_FILE' }) {
      const additions: ImportFile[] = list.slice(0, 3).map(file => {
        const unsupported = !config.accepts(file.name)
        return { id: crypto.randomUUID(), name: file.name, app: config.appLabel(file.name), file, provenance, status: unsupported ? 'unsupported' : 'selected', message: unsupported ? config.unsupportedMessage : '파일 선택만 완료 · 업로드·검증 전' }
      })
      publish([...rows.current, ...additions])
    },
    remove(id: string) { controllers.current.get(id)?.abort(); controllers.current.delete(id); publish(rows.current.filter(f => f.id !== id)) },
  }
}
