import { dataSourceApi } from '@/features/data-sources/api'
import { heldCardApi } from '@/features/held-cards/api'
import { importApi } from '@/features/importfile/api'
import { ApiError } from '@/shared/api'
const wait = (signal: AbortSignal) =>
  new Promise<void>((resolve, reject) => {
    signal.throwIfAborted()
    const abort = () => {
      clearTimeout(timer)
      reject(signal.reason)
    }
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', abort)
      resolve()
    }, 1000)
    signal.addEventListener('abort', abort, { once: true })
  })
/** The request receipt survives retries; completed sources are never collected twice. */
export async function collectBeforeAnalysis(
  businessId: string,
  requestId: string,
  signal: AbortSignal,
  progress: (label: string) => void,
  /** 연결 단계에서 [카드·배달 정산 불러오기]를 누른 시드 매장. 은행 수집 뒤에야 서버가 받는다. */
  settlement?: { storeId: string },
) {
  signal.throwIfAborted()
  const { sources } = await dataSourceApi.list(businessId, signal)
  signal.throwIfAborted()
  const targets = sources.filter(
    // Only provider-collected kinds have a sync job. Imported sources (POS files, seed settlement
    // statements) arrive through imports and are routed to bank collection if synced.
    (s) =>
      s.adapterMode !== 'FILE' &&
      ['BANK_ACCOUNT', 'HELD_CARD', 'LOAN'].includes(s.type) &&
      ['CONNECTED', 'PARTIAL', 'FAILED'].includes(s.status),
  )
  // 정산 근거는 은행 수집이 만든다. 계좌·대출 → (요청된) 정산 → 나머지(카드) 순서로 모은다.
  const first = targets.filter((s) => s.type === 'BANK_ACCOUNT' || s.type === 'LOAN')
  const ordered = [
    ...first,
    ...(settlement ? (['SETTLEMENT'] as const) : []),
    ...targets.filter((s) => !first.includes(s)),
  ]
  for (const source of ordered) {
    signal.throwIfAborted()
    if (source === 'SETTLEMENT') {
      await importSettlement(businessId, settlement!.storeId, requestId, signal, progress)
      continue
    }
    const receiptKey =
      'apseogage:collection:' + requestId + ':' + businessId + ':' + source.dataSourceId
    const saved = sessionStorage.getItem(receiptKey)
    let receipt: { key: string; type: 'INITIAL' | 'INCREMENTAL'; jobId?: string; done?: boolean } =
      saved
        ? JSON.parse(saved)
        : {
            key: crypto.randomUUID(),
            type: source.adapterMode === 'MOCK' && source.seedVersion ? 'INITIAL' : source.lastSucceededAt || source.collectedTo ? 'INCREMENTAL' : 'INITIAL',
          }
    if (receipt.done) continue
    progress(source.displayName + ' 거래를 가져오고 있어요')
    if (!receipt.jobId) {
      const detail = await dataSourceApi.detail(businessId, source.dataSourceId, signal)
      signal.throwIfAborted()
      const running = detail.recentSyncJobs?.find((j) => ['QUEUED', 'RUNNING'].includes(j.status))
      sessionStorage.setItem(receiptKey, JSON.stringify(receipt))
      receipt.jobId =
        running?.jobId ??
        (await dataSourceApi.sync(businessId, source.dataSourceId, receipt.type, receipt.key)).jobId
      signal.throwIfAborted()
      sessionStorage.setItem(receiptKey, JSON.stringify(receipt))
    }
    for (;;) {
      const job = await heldCardApi.syncJob(businessId, receipt.jobId!, signal)
      signal.throwIfAborted()
      const matches = job.sources.filter((s) => s.dataSourceId === source.dataSourceId)
      const own = matches[0]
      if (job.requestedJobId !== receipt.jobId || matches.length !== 1 || !own)
        throw new Error('거래 수집 대상을 확인하지 못했어요.')
      // A seed fixture covers a fixed period, so an INITIAL request beyond it is always partial
      // and a retry returns the same rows. Only real providers must retry a partial collection.
      const seedPeriodLimited = source.adapterMode === 'MOCK' && !!source.seedVersion
      if (own.status === 'SUCCEEDED' && (!own.partial || seedPeriodLimited)) {
        receipt.done = true
        sessionStorage.setItem(receiptKey, JSON.stringify(receipt))
        break
      }
      if (['FAILED', 'CANCELLED', 'SUCCEEDED'].includes(own.status)) {
        sessionStorage.setItem(
          receiptKey,
          JSON.stringify({ key: crypto.randomUUID(), type: receipt.type }),
        )
        throw new Error(
          source.displayName +
            (own.partial
              ? ' 거래가 일부만 수집됐어요. 다시 시도해 주세요.'
              : ' 거래 수집에 실패했어요. 다시 시도해 주세요.'),
        )
      }
      await wait(signal)
    }
  }
}

/** 시드 정산 불러오기. 영수증이 끝났다고 하면 다시 부르지 않는다. */
async function importSettlement(
  businessId: string,
  storeId: string,
  requestId: string,
  signal: AbortSignal,
  progress: (label: string) => void,
) {
  const receiptKey = 'apseogage:collection:' + requestId + ':' + businessId + ':demo-settlement'
  const saved = sessionStorage.getItem(receiptKey)
  const receipt: { key: string; jobId?: string; done?: boolean } = saved
    ? JSON.parse(saved)
    : { key: crypto.randomUUID() }
  if (receipt.done) return
  progress('카드·배달 정산 자료를 불러오고 있어요')
  if (!receipt.jobId) {
    // 응답을 잃어도 같은 키로 다시 보내도록 보내기 전에 남긴다.
    sessionStorage.setItem(receiptKey, JSON.stringify(receipt))
    try {
      receipt.jobId = (
        await importApi.demoSeed(businessId, storeId, 'settlement-import', receipt.key, signal)
      ).jobId
    } catch (error) {
      if (error instanceof ApiError && error.body.code === 'SEED_SOURCE_NOT_COLLECTED') {
        // 접수되지 않았다. 같은 키가 이 거절을 재생하지 않게 다음 시도는 새 키로 한다.
        sessionStorage.setItem(receiptKey, JSON.stringify({ key: crypto.randomUUID() }))
        throw new Error(
          '계좌 거래가 아직 준비되지 않아 카드·배달 정산을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.',
        )
      }
      throw error
    }
    signal.throwIfAborted()
    sessionStorage.setItem(receiptKey, JSON.stringify(receipt))
  }
  for (;;) {
    const job = await importApi.job({ userId: '', businessId, storeId }, receipt.jobId!, signal)
    signal.throwIfAborted()
    if (job.jobId !== receipt.jobId || job.type !== 'IMPORT')
      throw new Error('정산 불러오기 작업을 확인하지 못했어요.')
    if (job.status === 'SUCCEEDED') {
      receipt.done = true
      sessionStorage.setItem(receiptKey, JSON.stringify(receipt))
      return
    }
    if (job.status === 'FAILED' || job.status === 'CANCELLED') {
      sessionStorage.setItem(receiptKey, JSON.stringify({ key: crypto.randomUUID() }))
      throw new Error('카드·배달 정산을 불러오지 못했어요. 다시 시도해 주세요.')
    }
    await wait(signal)
  }
}
