import { z } from 'zod'
import { apiFetch, type components } from '@/shared/api'
type Schemas = components['schemas']
type GeneratedValidation = Schemas['ImportValidationResponse']
type GeneratedResult = Schemas['ImportResultResponse']
export type ImportType = GeneratedValidation['importType']
export type ImportPlatform = Schemas['ImportValidationRequest']['platform']
export type Validation = GeneratedValidation
export type ImportResult = GeneratedResult
export type Policy = Schemas['ImportIntakeRequest']['errorRowPolicy']
export interface ImportScope { userId: string; businessId: string; storeId: string }
export interface ImportApiConfig { importType: ImportType; platform: ImportPlatform }
export type ImportProvenance = { kind: 'USER_FILE' } | { kind: 'TEST_FIXTURE'; datasetVersion: string; manifestHash: string }
export type ImportWithProvenance<T> = T & { provenance?: { kind: 'USER_FILE' | 'TEST_FIXTURE' | 'UNKNOWN'; datasetVersion: string | null; manifestHash: string | null } }
export function provenanceLabel(value?: ImportWithProvenance<unknown>['provenance']): string {
  // OQ-060: 시드 출처는 화면에 적지 않는다. provenance 값은 그대로 서버로 간다.
  if (value?.kind === 'TEST_FIXTURE') return ''
  if (value?.kind === 'USER_FILE') return '사용자 파일 자료'
  return '출처 미확인 자료'
}
export const DEFAULT_IMPORT_API_CONFIG: ImportApiConfig = { importType: 'DELIVERY_SETTLEMENT', platform: 'COUPANG_EATS' }
const demoSeedAcceptance = z.object({ jobId: z.string().min(1), status: z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']) })
const demoSeedStatus = z.object({ enabled: z.boolean(), seedVersion: z.string().min(1).nullable() })
const base = (s: ImportScope) => `/businesses/${encodeURIComponent(s.businessId)}/stores/${encodeURIComponent(s.storeId)}/imports`
export const importApi = {
  validate(s: ImportScope, file: File, signal: AbortSignal, config: ImportApiConfig = DEFAULT_IMPORT_API_CONFIG, provenance: ImportProvenance = { kind: 'USER_FILE' }) {
    if (provenance.kind === 'TEST_FIXTURE' && (!provenance.datasetVersion.trim() || provenance.datasetVersion.length > 100 || !/^[a-f0-9]{64}$/.test(provenance.manifestHash))) throw new Error('테스트 자료 버전과 manifest SHA-256을 확인해 주세요.')
    const body = new FormData()
    body.append('file', file)
    body.append('importType', config.importType)
    body.append('platform', config.platform)
    body.append('provenance', JSON.stringify(provenance))
    return apiFetch<ImportWithProvenance<Validation>>(`${base(s)}/validate`, { method: 'POST', body, signal })
  },
  accept(s: ImportScope, validationId: string, errorRowPolicy: Policy, key: string, signal: AbortSignal) {
    return apiFetch<Schemas['ImportAcceptanceResponse']>(base(s), { method: 'POST', body: JSON.stringify({ validationId, errorRowPolicy }), headers: { 'Idempotency-Key': key }, signal })
  },
  job(s: ImportScope, id: string, signal: AbortSignal) {
    return apiFetch<Schemas['ImportJobResponse']>(`/businesses/${encodeURIComponent(s.businessId)}/jobs/${encodeURIComponent(id)}`, { signal })
  },
  retry(s: ImportScope, id: string, key: string, signal: AbortSignal) {
    return apiFetch<Schemas['ImportRetryResponse']>(`/businesses/${encodeURIComponent(s.businessId)}/jobs/${encodeURIComponent(id)}/retry`, { method: 'POST', headers: { 'Idempotency-Key': key }, signal })
  },
  result(s: ImportScope, id: string, signal: AbortSignal) {
    return apiFetch<ImportWithProvenance<ImportResult>>(`${base(s)}/${encodeURIComponent(id)}`, { signal })
  },
  /** 시드 라우팅 매장만 받는다(그 밖은 404). 접수 결과는 IMPORT Job 이라 job() 으로 끝까지 본다. */
  async demoSeed(businessId: string, storeId: string, kind: 'pos-import' | 'settlement-import', key: string, signal: AbortSignal) {
    const path = `/businesses/${encodeURIComponent(businessId)}/stores/${encodeURIComponent(storeId)}/demo-seed/${kind}`
    return demoSeedAcceptance.parse(await apiFetch(path, { method: 'POST', headers: { 'Idempotency-Key': key }, signal }))
  },
  async demoSeedStatus(businessId: string, storeId: string, signal: AbortSignal) {
    const path = `/businesses/${encodeURIComponent(businessId)}/stores/${encodeURIComponent(storeId)}/demo-seed`
    return demoSeedStatus.parse(await apiFetch(path, { signal }))
  },
}
