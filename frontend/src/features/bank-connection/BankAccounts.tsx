import { useCallback, useEffect, useReducer, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { z } from 'zod'
import { ApiError, apiFetch } from '@/shared/api'
import { useSelectedBusiness } from '@/features/business'
import { useSession } from '@/features/auth'
import styles from './bank-accounts.module.css'

const accountSchema = z.object({ accountId: z.string().min(1), bankName: z.string(), accountNumberMasked: z.string().includes('*'), accountType: z.string().nullable().optional(), balance: z.number().int(), connected: z.boolean() })
// challengeCode: 새로 보낸 1원의 적요에서 백엔드가 읽어 준 값. 복원이거나 아직 안 떴으면 없다.
/** 시연(목) 연결의 고정 인증번호. 서버 MockFinancialAccountAdapter.FIXED_AUTH_CODE 와 같은 공개 고정값이다. */
const MOCK_AUTH_CODE = '1234'
const pendingSchema = z.object({ verificationId: z.string().regex(/^av_[A-Za-z0-9]{26}$/), status: z.literal('PENDING'), challengeHint: z.string(), challengeCode: z.string().regex(/^\d{4}$/).nullish(), attemptsRemaining: z.number().int().nonnegative(), expiresAt: z.string() })
const verifiedSchema = z.object({ verificationId: z.string(), status: z.literal('VERIFIED'), usableUntil: z.string() })
const connectedSchema = z.object({ dataSourceId: z.string().regex(/^ds_[A-Za-z0-9]{26}$/), status: z.literal('CONNECTED'), nextAction: z.literal('START_INITIAL_SYNC') })
const acceptanceSchema = z.object({ jobId: z.string().regex(/^job_[A-Za-z0-9]{26}$/), status: z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']) })
const jobSchema = acceptanceSchema.extend({ requestedJobId: z.string(), partial: z.boolean(), processedCount: z.number().int().nonnegative(), sources: z.array(z.object({ dataSourceId: z.string(), status: acceptanceSchema.shape.status, partial: z.boolean(), processedCount: z.number().int().nonnegative() })) })
// DS-06 시드 매장의 대출 묶음. 옛 서버는 필드를 주지 않는다 — 없으면 빈 목록이다.
const loanSchema = z.object({ loanId: z.string().min(1), productName: z.string(), outstandingBalance: z.number().int(), connected: z.boolean() })
const sourceSchema = z.object({ dataSourceId: z.string().regex(/^ds_[A-Za-z0-9]{26}$/), type: z.string(), adapterMode: z.string(), status: z.string(), displayName: z.string().optional(), accountNumberMasked: z.string().nullable().optional(), collectedTo: z.string().nullable().optional() })
type Source = z.infer<typeof sourceSchema>
type Account = z.infer<typeof accountSchema>
type Pending = z.infer<typeof pendingSchema>
type Job = z.infer<typeof jobSchema>
export type ConnectedBankAccount = Account & { dataSourceId: string; partial: boolean; processedCount: number }
interface Props { onDone: (accounts: ConnectedBankAccount[]) => void; reconnectSourceId?: string; collectingCards?: boolean; deferCollection?: boolean }
type Receipts = { start: string; connect: string; sync: string; reconnectId: string | null; syncType: 'INITIAL' | 'INCREMENTAL' | null }
const newReceipts = (): Receipts => ({ start: '', connect: '', sync: '', reconnectId: null, syncType: null })
type Flow = { businessId: string; selected: string[]; pending: Pending | null; verified: boolean; sourceId: string | null; jobId: string | null; completed: ConnectedBankAccount[]; locked: boolean; keys: Receipts; explicitSourceId: string | null }
// Memory only: remount/retry must reuse uncertain operation receipts. Never persist codes or credentials.
let savedFlow: (Flow & { scope: string }) | undefined
useSelectedBusiness.subscribe((state, previous) => { if (state.businessId !== previous.businessId) savedFlow = undefined })
useSession.subscribe((state, previous) => { if (state.user?.userId !== previous.user?.userId || !state.accessToken) savedFlow = undefined })

/** Keyed business scope drops verification state and ignores late responses on a business switch. */
export function BankAccounts(props: Props) {
  const businessId = useSelectedBusiness(s => s.businessId)
  const userId = useSession(s => s.user?.userId)
  const [generation, setGeneration] = useState(0)
  useEffect(() => {
    const business = useSelectedBusiness.subscribe((next, prev) => { if (next.businessId !== prev.businessId) setGeneration(v => v + 1) })
    const session = useSession.subscribe((next, prev) => { if (next.user?.userId !== prev.user?.userId || (!!next.accessToken !== !!prev.accessToken)) setGeneration(v => v + 1) })
    return () => { business(); session() }
  }, [])
  const scope = `${userId}:${businessId}:${props.reconnectSourceId ?? 'add'}:${generation}`
  return businessId ? <ScopedBankAccounts key={scope} scope={scope} businessId={businessId} {...props} />
    : <p role="status">계좌를 연결할 사업장을 먼저 선택해 주세요.</p>
}

function failure(error: unknown): string {
  if (!(error instanceof ApiError)) return '응답을 확인하지 못했어요. 같은 요청으로 다시 시도해 주세요.'
  const messages: Record<string, string> = {
    BANK_ACCOUNT_VERIFICATION_EXPIRED: '확인 시간이 만료됐어요. 계좌 소유 확인을 다시 시작해 주세요.',
    BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED: '허용된 인증 횟수를 모두 사용했어요. 계좌 소유 확인을 다시 시작해 주세요.',
    BANK_ACCOUNT_NO_LONGER_AVAILABLE: '제공자에서 이 계좌를 찾을 수 없어요. 계좌 목록을 다시 확인해 주세요.',
    BANK_ACCOUNT_VERIFICATION_FAILED: '인증번호가 일치하지 않아요. 입금 내역을 확인해 주세요.',
    DATA_SOURCE_ALREADY_CONNECTED: '이미 등록된 계좌예요. 마이페이지에서 기존 연결 상태를 확인해 주세요.',
    EXTERNAL_PROVIDER_UNAVAILABLE: '금융기관에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.',
    SYNC_ALREADY_RUNNING: '이미 수집 중인 작업이 있어요. 완료 후 다시 시도해 주세요.',
    // 시작 자체가 1원 입금을 만들어 사업장 단위로 횟수를 센다. 연결 문제가 아니다.
    RATE_LIMITED: '소유 확인을 너무 여러 번 시작했어요. 잠시 후 다시 시도해 주세요.',
  }
  const remaining = error.body.details?.find(d => d.field === 'attemptsRemaining')?.reason
  return (messages[error.body.code] ?? '요청을 처리하지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.')
    + (remaining && /^\d{1,2}$/.test(remaining) ? ` 남은 횟수 ${remaining}회.` : '')
}

/**
 * 기다리는 동안은 화면 하나만 남긴다. 진행 중인데 아래에 누를 것이 같이 보이면 무엇을
 * 기다리는 중인지, 눌러도 되는지가 흐려진다. 조상 transform 에 갇히지 않게 body 로 내보낸다.
 */
/** 기다림의 세 구간. 사용자가 한 번 누른 일이 여기까지 이어진다. */
const PHASES = [
  { key: 'account', label: '계좌 확인' },
  { key: 'sync', label: '거래내역' },
  { key: 'card', label: '카드' },
] as const
export type WaitPhase = (typeof PHASES)[number]['key']

/*
  기다리는 동안 도는 설명. 시간을 못 줄이면 그 시간에 무엇을 얻게 되는지라도 말한다.
  전부 이 서비스가 실제로 하는 일이다 — 지금 모으는 자료가 어디에 쓰이는지를 잇는다.
*/
const TIPS = [
  '연결한 금융기관에서 거래내역을 가져와 저장해요.',
  '계좌 내역을 받은 다음 카드 내역을 이어서 가져와요.',
  '가져온 거래는 마지막 단계에서 한 번에 확인할 수 있어요.',
  'AI 분류와 분석은 마지막 분석하기를 누르면 시작해요.',
]

/** 설명 한 줄이 머무는 시간. 읽기엔 넉넉하고 지루하기엔 짧다. */
const TIP_MS = 3_600

/** 궤도를 도는 여섯 점. 각도만 다르고 나머지는 CSS 가 정한다. */
const ORBIT = [0, 60, 120, 180, 240, 300]
/** 월별 정리를 보여주는 막대 다섯. 높이와 시작점이 다르다. */
const BARS = [{ h: '52%', d: '0s' }, { h: '78%', d: '.12s' }, { h: '40%', d: '.24s' }, { h: '92%', d: '.36s' }, { h: '64%', d: '.48s' }]

/** 두 기둥 비교 — 왼쪽은 지금, 오른쪽은 바꿨을 때. */
const TOWERS = [{ h: '46%', d: '0s', fill: 'var(--line-strong)' }, { h: '84%', d: '.3s', fill: 'var(--brand)' }]

/** 카드로 흘러드는 숫자들. */
const NUMS = [{ t: '+1,240', x: '-52px', d: '0s' }, { t: '-860', x: '46px', d: '.5s' }, { t: '+3,100', x: '-14px', d: '1s' }]

export function Waiting({ label, phase, tips = TIPS }: { label: string; phase?: WaitPhase; tips?: readonly string[] }) {
  const [tip, setTip] = useState(0)
  useEffect(() => {
    const timer = window.setInterval(() => setTip(v => (v + 1) % tips.length), TIP_MS)
    return () => window.clearInterval(timer)
  }, [tips.length])
  return createPortal(
    <div className={styles.waitScrim} role="status" aria-live="polite">
      <div className={styles.waitCard}>
        {/* 모션은 장식이라 읽어 주지 않는다 — 무엇을 하는지는 아래 문구가 말한다. */}
        <span className={styles.stage} aria-hidden="true">
          <span className={styles.scene}>
            <span className={styles.halo} />
            <span className={styles.orbit}>
              {ORBIT.map(at => <span key={at} className={styles.orbitDot} style={{ '--dot-at': `${at}deg` } as React.CSSProperties} />)}
            </span>
            {/* 설명이 바뀌면 카루셀이 그 면으로 돌아간다. */}
            <span className={styles.deck} style={{ '--face': tip } as React.CSSProperties}>
              <span className={styles.face} style={{ '--face-at': '0deg' } as React.CSSProperties}>
                {BARS.map(b => <span key={b.d} className={styles.bar} style={{ '--bar-h': b.h, '--bar-delay': b.d } as React.CSSProperties} />)}
              </span>
              <span className={styles.face} style={{ '--face-at': '90deg' } as React.CSSProperties}>
                <span className={styles.line}>
                  <svg viewBox="0 0 100 60" preserveAspectRatio="none">
                    <line className={styles.lineFloor} x1="0" y1="42" x2="100" y2="42" />
                    <path className={styles.linePath} d="M2 14 L26 22 L50 30 L74 44 L98 54" />
                    <circle className={styles.lineDot} cx="74" cy="44" r="3.5" />
                  </svg>
                </span>
              </span>
              <span className={styles.face} style={{ '--face-at': '180deg' } as React.CSSProperties}>
                {TOWERS.map(t => <span key={t.d} className={styles.tower} style={{ '--tower-h': t.h, '--tower-delay': t.d, background: t.fill } as React.CSSProperties} />)}
              </span>
              <span className={styles.face} style={{ '--face-at': '270deg' } as React.CSSProperties}>
                <span className={styles.flow}>
                  {NUMS.map(n => <span key={n.d} className={styles.num} style={{ '--num-x': n.x, '--num-delay': n.d } as React.CSSProperties}>{n.t}</span>)}
                  <span className={styles.note} />
                </span>
              </span>
            </span>
          </span>
        </span>
        <span className={styles.waitLabel}>{label}</span>
        {phase ? (
          <span className={styles.phases}>
            {PHASES.map((p, i) => {
              const now = PHASES.findIndex(x => x.key === phase)
              return <span key={p.key} className={[styles.phase, i === now ? styles.phaseNow : '', i < now ? styles.phaseDone : ''].filter(Boolean).join(' ')}>{p.label}</span>
            })}
          </span>
        ) : null}
        {/* 문구가 바뀔 때마다 새로 읽히도록 key 를 준다. 모션은 CSS 가 맡는다. */}
        <span key={tip} className={styles.tip}>{tips[tip]}</span>
      </div>
    </div>,
    document.body,
  )
}

/**
 * 고르는 동안은 목록 그대로, 확인에 들어가면 한 줄로 접는다.
 *
 * <p>여닫는 상태를 따로 들고 있지 않는다 — `details` 가 그 일을 한다.
 * 접혔을 때도 목록은 DOM 에 남아 있어, 펼쳐 무엇을 골랐는지 다시 볼 수 있다.
 */
function Collapsible({ when, label, children }: { when: boolean; label: string; children: ReactNode }) {
  if (!when) return <>{children}</>
  return <details className={styles.picked}><summary>{label}</summary>{children}</details>
}

/*
  수집 상태를 묻는 간격. 고정 2초로 두면 서버가 200ms 에 끝내도 2초를 기다린다 —
  기다림의 대부분이 실제 수집이 아니라 다음 질문을 기다리는 시간이 된다.
  그래서 처음엔 촘촘히 묻고, 길어지면 간격을 늘려 서버를 덜 두드린다.
*/
const POLL_MS = [250, 400, 700, 1_200, 2_000]
const pollDelay = (tries: number) => POLL_MS[Math.min(tries, POLL_MS.length - 1)]!


function ScopedBankAccounts({ businessId, onDone, reconnectSourceId, collectingCards = false, deferCollection = false, scope }: Props & { businessId: string; scope: string }) {
  // Build-time opt-in for an isolated synthetic environment. Never retry REAL as MOCK.
  const requestedSeedVersion = import.meta.env.VITE_BANK_SEED_VERSION || undefined
  const [serverSeedVersion, setServerSeedVersion] = useState<string | undefined>()
  const seedVersion = serverSeedVersion ?? requestedSeedVersion
  const requestedProvider = requestedSeedVersion ? 'MOCK' : 'SSAFY_FINANCE'
  const adapterMode = seedVersion ? 'MOCK' : 'REAL'
  const provider = seedVersion ? 'MOCK' : 'SSAFY_FINANCE'
  const initial = savedFlow?.scope === scope ? savedFlow : undefined
  const [accounts, setAccounts] = useState<Account[]>([])
  const [loans, setLoans] = useState<z.infer<typeof loanSchema>[]>([])
  // 사장님이 고르기 전에는 이미 연결된 대출이 있으면 켜진 채로 보인다.
  const [loanChoice, setLoanChoice] = useState<boolean | null>(null)
  const [loansHandled, setLoansHandled] = useState(false)
  const loanKey = useRef('')
  const [sources, setSources] = useState<Source[]>([])
  const [explicitSourceId, setExplicitSourceId] = useState<string | null>(initial?.explicitSourceId ?? null)
  const [selected, setSelected] = useState<string[]>(initial?.selected ?? [])
  const [loaded, setLoaded] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [restartable, setRestartable] = useState(false)
  const [correctingTarget, setCorrectingTarget] = useState(false)
  const [pending, setPending] = useState<Pending | null>(initial?.pending ?? null)
  const [verified, setVerified] = useState(initial?.verified ?? false)
  // 이번 흐름에서 사장님이 직접 확인을 통과한 인증번호. 있으면 그 뒤 계좌는 확인을 자동으로 잇는다.
  const vouchedCode = useRef<string | null>(null)
  /* 칸을 누르면 채울 번호. 서버가 1원 적요에서 읽어 준 값이 먼저다. 시연 연결은 번호가 하나로 정해져 있어
     (MOCK_AUTH_CODE) 그 값을 채운다 — 서버 응답에는 인증값을 싣지 않는다(DS-07 누출 검사). */
  const fillCode = pending ? pending.challengeCode ?? (adapterMode === 'MOCK' ? MOCK_AUTH_CODE : null) : null
  const [code, setCode] = useState('')
  const [sourceId, setSourceId] = useState<string | null>(initial?.sourceId ?? null)
  const [jobId, setJobId] = useState<string | null>(initial?.jobId ?? null)
  const [job, setJob] = useState<Job | null>(null)
  const [completed, setCompleted] = useState<ConnectedBankAccount[]>(initial?.completed ?? [])
  const alive = useRef(true)
  const inFlight = useRef(false)
  // 요청이 끝날 때마다 한 번 다시 그린다. busy 가 이미 false 면 setBusy 만으로는 다시 그리지 않아, 다음 계좌의 자동 시작이 멈춘다.
  const [, settle] = useReducer((n: number) => n + 1, 0)
  const keys = useRef(initial?.keys ?? newReceipts())
  const [locked, setLocked] = useState(initial?.locked ?? false)
  const root = `/businesses/${encodeURIComponent(businessId)}`
  const active = accounts.find(a => selected.includes(a.accountId) && !completed.some(c => c.accountId === a.accountId))
  /*
    고른 계좌를 차례로 소유 확인하고 연결한 뒤 다음 단계로 간다. 확인은 계좌마다 1원이 나가고
    인증도 계좌마다 따로다(FR-DATA-024) — 사용자가 고른 수만큼만 나간다. 사장님이 직접 입력하는
    것은 첫 계좌뿐이고, 이어지는 계좌는 서버가 1원 적요에서 읽어 준 코드로 화면이 확인을 잇는다.
  */
  const allDone = selected.length > 0 && !active && completed.length > 0
  const activeOrder = active ? accounts.filter(a => selected.includes(a.accountId)).findIndex(a => a.accountId === active.accountId) + 1 : 0
  // 대출은 제공자 단위 소스 하나가 모두 모은다(DS-02 에 대출 ID 가 없다). 그래서 묶음으로 한 번만 잇는다.
  // 계좌 연결을 마칠 때마다 묻는다. 이미 연결돼 있으면 다시 연결하지 않고 넘어간다.
  const loanLinked = sources.some(s => s.type === 'LOAN' && s.status !== 'DISCONNECTED') || (loans.length > 0 && loans.every(l => l.connected))
  const loanPicked = loanChoice ?? loanLinked
  const loanStep = allDone && !!seedVersion && !reconnectSourceId && !loansHandled && loans.length > 0
  const candidates = active?.connected ? sources.filter(s => s.type === 'BANK_ACCOUNT' && s.adapterMode === adapterMode && s.accountNumberMasked === active.accountNumberMasked) : []
  const existing = reconnectSourceId ? sources.find(s => s.dataSourceId === reconnectSourceId && s.type === 'BANK_ACCOUNT' && s.adapterMode === adapterMode)
    : explicitSourceId ? sources.find(s => s.dataSourceId === explicitSourceId) : candidates.length === 1 ? candidates[0] : undefined
  const needsReconnect = existing && ['FAILED', 'DISCONNECTED'].includes(existing.status)
  const canResume = existing && ['CONNECTED', 'PARTIAL'].includes(existing.status)
  const ambiguous = ((active?.connected || !!reconnectSourceId) && !existing) || (!!reconnectSourceId && !needsReconnect && !canResume)
  useEffect(() => {
    savedFlow = { scope, businessId, selected, pending, verified, sourceId, jobId, completed, locked, keys: keys.current, explicitSourceId }
  }, [scope, businessId, selected, pending, verified, sourceId, jobId, completed, locked, explicitSourceId])

  useEffect(() => {
    alive.current = true
    const business = useSelectedBusiness.subscribe((next, prev) => { if (next.businessId !== prev.businessId) alive.current = false })
    const session = useSession.subscribe((next, prev) => { if (next.user?.userId !== prev.user?.userId || (!!next.accessToken !== !!prev.accessToken)) alive.current = false })
    return () => { alive.current = false; business(); session() }
  }, [])
  const run = useCallback(async (action: () => Promise<void>) => {
    if (inFlight.current) return
    inFlight.current = true; setBusy(true); setError('')
    try { await action() } catch (e) {
      if (alive.current) {
        setError(failure(e))
        if (e instanceof ApiError && keys.current.reconnectId && keys.current.connect
          && ['BANK_ACCOUNT_NOT_VERIFIED', 'DATA_SOURCE_NOT_RECONNECTABLE', 'DATA_SOURCE_NOT_FOUND'].includes(e.body.code)) {
          setCorrectingTarget(!reconnectSourceId)
          setError(reconnectSourceId ? '선택한 기존 연결과 계좌가 일치하지 않아요. 마이페이지로 돌아가 연결 대상을 다시 확인해 주세요.' : '확인한 계좌와 기존 연결이 일치하지 않거나 재연결할 수 없어요. 다른 기존 연결을 선택해 주세요.')
        }
        if (e instanceof ApiError && e.body.code === 'BANK_ACCOUNT_VERIFICATION_FAILED') {
          const remaining = e.body.details?.find(d => d.field === 'attemptsRemaining')?.reason
          if (remaining && /^\d{1,2}$/.test(remaining)) setPending(old => old ? { ...old, attemptsRemaining: Number(remaining) } : old)
        }
        setRestartable(e instanceof ApiError && ['BANK_ACCOUNT_VERIFICATION_EXPIRED', 'BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED'].includes(e.body.code))
      }
    } finally { inFlight.current = false; if (alive.current) { setBusy(false); settle() } }
  }, [reconnectSourceId])
  const load = useCallback(async () => {
    await run(async () => {
      const [rawAccounts, rawSources] = await Promise.all([apiFetch(`${root}/bank-accounts?provider=${requestedProvider}`), apiFetch(`${root}/data-sources`)])
      const result = z.object({ accounts: z.array(accountSchema), loanAccounts: z.array(loanSchema).optional(), provider: z.enum(['MOCK', 'SSAFY_FINANCE']).optional(), adapterMode: z.enum(['MOCK', 'REAL']).optional(), seedVersion: z.string().regex(/^\d+\.\d+\.\d+$/).nullish() }).parse(rawAccounts)
      if (result.seedVersion && (result.provider !== 'MOCK' || result.adapterMode !== 'MOCK')) throw new Error('Invalid bank source identity')
      const stored = z.object({ sources: z.array(sourceSchema) }).parse(rawSources)
      if (alive.current) { setServerSeedVersion(result.seedVersion ?? undefined); setAccounts(result.accounts); setLoans(result.loanAccounts ?? []); setSources(stored.sources); setLoaded(true) }
    })
  }, [root, run, requestedProvider])
  useEffect(() => { void load() }, [load])
  async function post(path: string, body: unknown, operation?: 'start' | 'connect' | 'sync') {
    if (operation && !keys.current[operation]) keys.current[operation] = crypto.randomUUID()
    return apiFetch(root + path, { method: 'POST', body: JSON.stringify(body), headers: operation ? { 'Idempotency-Key': keys.current[operation] } : undefined })
  }
  function start() {
    if (!active || ambiguous) return
    if (!keys.current.start) keys.current.reconnectId = reconnectSourceId ?? (needsReconnect ? existing.dataSourceId : null)
    setLocked(true)
    void run(async () => {
      const result = pendingSchema.parse(await post('/bank-account-verifications', { provider, adapterMode, accountId: active.accountId }, 'start'))
      // 코드가 딸려 오면 입력칸을 누를 때 채운다. 없으면 사용자가 거래내역을 보고 입력한다.
      if (!alive.current) return
      setPending(result); setCode(''); setRestartable(false)
      /*
        첫 계좌를 사장님이 확인한 뒤에는 확인을 곧바로 보낸다. 서버가 1원 적요에서 읽어 준 코드가
        있으면 그것을, 시연 연결(코드가 하나로 정해져 있다)이면 사장님이 방금 통과한 번호를 쓴다.
        서버는 계좌마다 확인을 그대로 거친다(FR-DATA-024). 코드가 없거나 실패하면 입력 칸이 남는다.
        실제 연결은 계좌마다 번호가 달라 앞 번호를 다시 쓰지 않는다 — 남은 횟수만 줄어든다.
      */
      const auto = vouchedCode.current && (result.challengeCode ?? (adapterMode === 'MOCK' ? vouchedCode.current : null))
      if (auto) await confirm(result, auto)
    })
  }
  /**
   * 소유 확인을 마치면 연결과 수집은 사용자가 거절할 이유가 없는 동작이다. 버튼을 세 번 더
   * 누르게 하지 않고 한 번에 잇는다. 멱등키가 동작별로 있어 이어 불러도 중복 요청이 아니다.
   *
   * 중간에 실패하면 이어가지 않는다 — 아래 버튼이 다시 나타나 사용자가 판단한다.
   */
  async function connectVerified(verificationId: string) {
    const raw = keys.current.reconnectId
      ? await post(`/data-sources/${keys.current.reconnectId}/reconnect`, { adapterMode, ownershipVerificationId: verificationId }, 'connect')
      : await post('/data-sources', { type: 'BANK_ACCOUNT', adapterMode, provider, seedVersion, ownershipVerificationId: verificationId }, 'connect')
    const result = (keys.current.reconnectId ? connectedSchema.extend({ nextAction: z.literal('START_INCREMENTAL_SYNC') }) : connectedSchema).parse(raw)
    if (keys.current.reconnectId && result.dataSourceId !== keys.current.reconnectId) throw new Error('Unexpected reconnect source')
    if (!alive.current) return null
    setSourceId(result.dataSourceId)
    return result.dataSourceId
  }
  async function startSync(dataSourceId: string) {
    if (deferCollection && active) {
      setCompleted(old => [...old.filter(a => a.accountId !== active.accountId), { ...active, dataSourceId, partial: false, processedCount: 0 }])
      setPending(null); setVerified(false); setSourceId(null); setJobId(null); setExplicitSourceId(null)
      keys.current = newReceipts()
      return
    }
    keys.current.syncType ??= !seedVersion && existing?.collectedTo ? 'INCREMENTAL' : 'INITIAL'
    const result = acceptanceSchema.parse(await post('/sync-jobs', { syncType: keys.current.syncType, dataSourceIds: [dataSourceId] }, 'sync'))
    if (alive.current) setJobId(result.jobId)
  }
  async function confirm(verification: Pending, entered: string) {
    const result = verifiedSchema.parse(await post(`/bank-account-verifications/${verification.verificationId}/verify`, { verificationCode: entered }))
    if (result.verificationId !== verification.verificationId) throw new Error('Unexpected verification')
    if (!alive.current) return
    setVerified(true); setCode(''); vouchedCode.current = entered
    /*
      이미 살아 있는 연결이면 소유만 다시 확인하고 수집으로 넘어간다.
      DS-02 는 ALREADY_CONNECTED, DS-04 는 NOT_RECONNECTABLE 로 거절하므로
      여기서 연결을 부르면 인증까지 마친 사용자가 마지막에 오류를 본다.
    */
    if (canResume && existing) { await resumeExisting(existing); return }
    const dataSourceId = await connectVerified(verification.verificationId)
    if (dataSourceId) await startSync(dataSourceId)
  }
  function verify() {
    if (!pending || !code.trim()) return
    const verification = pending
    const entered = code.trim()
    void run(() => confirm(verification, entered))
  }
  function connect() {
    if (!pending || !verified) return
    const verificationId = pending.verificationId
    void run(async () => {
      const dataSourceId = await connectVerified(verificationId)
      if (dataSourceId) await startSync(dataSourceId)
    })
  }
  function sync() {
    if (!sourceId) return
    const dataSourceId = sourceId
    void run(async () => { await startSync(dataSourceId) })
  }
  /**
   * 이미 살아 있는 연결의 수집을 잇는다. 연결을 새로 만들거나 덮어쓰지 않는다.
   *
   * <p>`run` 밖에 두는 이유는 소유 확인을 마친 뒤에도 이어서 불러야 하기 때문이다.
   * `run` 은 중복 실행을 막으므로 그 안에서 또 `run` 을 부르면 조용히 무시된다.
   */
  async function resumeExisting(source: Source) {
    if (deferCollection) { await startSync(source.dataSourceId); return }
    const detail = sourceSchema.extend({ recentSyncJobs: z.array(z.object({ jobId: z.string().regex(/^job_[A-Za-z0-9]{26}$/), status: z.string() })) }).parse(await apiFetch(`${root}/data-sources/${source.dataSourceId}`))
    if (detail.dataSourceId !== source.dataSourceId) throw new Error('Unexpected source')
    if (!alive.current) return
    setSourceId(source.dataSourceId)
    const running = detail.recentSyncJobs.find(j => ['QUEUED', 'RUNNING'].includes(j.status))
    if (running) { setJobId(running.jobId); return }
    // 돌고 있는 수집이 없으면 곧바로 시작한다 — 버튼을 한 번 더 누르게 하지 않는다.
    await startSync(source.dataSourceId)
  }
  const poll = useCallback(async () => {
    if (!jobId) return
    await run(async () => {
      const aggregate = jobSchema.parse(await apiFetch(`${root}/sync-jobs/${jobId}`))
      const matches = aggregate.sources.filter(s => s.dataSourceId === sourceId)
      const own = matches[0]
      if (aggregate.requestedJobId !== jobId || matches.length !== 1 || !own) throw new Error('Unexpected job')
      const result = { ...aggregate, status: own.status, partial: own.partial, processedCount: own.processedCount }
      if (!alive.current) return
      setJob(result)
      if (result.status === 'SUCCEEDED' && active && sourceId) {
        const confirmed = explicitSourceId ? sourceSchema.parse(await apiFetch(`${root}/data-sources/${sourceId}`)) : null
        if (!alive.current) return
        if (confirmed && confirmed.dataSourceId !== sourceId) throw new Error('Unexpected source')
        setCompleted(old => [...old, { ...active, ...(confirmed ? { bankName: confirmed.displayName ?? '선택한 기존 연결', accountNumberMasked: confirmed.accountNumberMasked ?? '계좌번호 미제공' } : {}), dataSourceId: sourceId, partial: result.partial, processedCount: result.processedCount }])
        setPending(null); setVerified(false); setSourceId(null); setJobId(null)
        setExplicitSourceId(null)
        keys.current = newReceipts()
      }
    })
  }, [jobId, root, active, sourceId, run, explicitSourceId])
  useEffect(() => {
    if (!jobId || job?.status === 'FAILED' || job?.status === 'CANCELLED') return
    const timer = window.setTimeout(() => { polls.current += 1; void poll() }, job ? pollDelay(polls.current) : 0)
    return () => window.clearTimeout(timer)
  }, [jobId, job, poll])
  function restart() {
    setPending(null); setVerified(false); setCode(''); setError(''); setRestartable(false)
    keys.current = newReceipts()
  }

  /*
    수집은 연결에 이어 자동으로 시작한다. 여기서 버튼이 보이는 것은 그 자동 시작이 **실패한**
    경우뿐이다 — 그때만 무엇을 가져올지 한 줄로 알리고 다시 시도할 자리를 준다.
    잠긴 체크박스 목록을 다시 그리면 "또 고르라는 건가" 로 읽히므로 목록은 감춘다.
  */
  const readyToCollect = !!sourceId && !jobId
  const collecting = !!jobId && job?.status !== 'FAILED' && job?.status !== 'CANCELLED'
  // 처음 목록을 불러오는 중에는 덮지 않는다 — 그때는 아래 한 줄로 충분하다.
  const waiting = loaded && (busy || collecting)
  // 부분 수집은 "어느 기간이 비었는지" 를 여기서만 말한다. 그때만 확인 화면을 남긴다.
  const partialNotice = allDone && completed.some(a => a.partial)
  const handedOff = useRef(false)
  const handOff = useCallback(() => {
    if (handedOff.current) return
    handedOff.current = true
    savedFlow = undefined
    onDone(completed)
  }, [completed, onDone])
  useEffect(() => { if (allDone && !partialNotice && !loanStep) handOff() }, [allDone, partialNotice, loanStep, handOff])
  function finishLoans() {
    if (!loanPicked || loanLinked) { setLoansHandled(true); return }
    void run(async () => {
      loanKey.current ||= crypto.randomUUID()
      const raw = await apiFetch(root + '/data-sources', { method: 'POST', body: JSON.stringify({ type: 'LOAN', provider: 'MOCK', adapterMode: 'MOCK', seedVersion }), headers: { 'Idempotency-Key': loanKey.current } })
      z.object({ dataSourceId: connectedSchema.shape.dataSourceId }).parse(raw)
      if (alive.current) setLoansHandled(true)
    })
  }

  /*
    서버가 읽어 준 코드는 사용자가 입력칸을 누를 때 채운다 (아래 onFocus).
    묻지도 않았는데 칸이 차 있으면 자기가 넣은 것인지 서버가 넣은 것인지 구분하지 못한다.
    누르는 것이 "채워 달라" 는 뜻이 된다.
  */

  /*
    여러 계좌를 골랐으면 하나가 끝나는 대로 다음 계좌로 잇는다. 사용자는 계좌를 고를 때
    이미 한 번 동의했으므로 중간에 같은 버튼을 다시 두지 않는다. 계좌당 한 번만 자동으로
    시작하므로, 실패하면 다시 버튼이 보이고 그때는 사용자가 판단한다.
  */
  const polls = useRef(0)
  const autoStarted = useRef(new Set<string>())
  useEffect(() => {
    if (allDone) return
    if (!completed.length || !active || pending || sourceId || jobId || busy || error || ambiguous) return
    // 앞 계좌의 요청이 아직 끝나지 않았으면 기다린다 — 그 사이에 시작하면 run 이 조용히 무시한다.
    if (inFlight.current) return
    if (autoStarted.current.has(active.accountId)) return
    autoStarted.current.add(active.accountId)
    // 이미 연결된 계좌도 확인부터 — 확인을 마치면 verify 가 수집으로 잇는다.
    start()
  })

  const chosenNames = accounts.filter(a => selected.includes(a.accountId))
    .map(a => `${a.bankName} ${a.accountNumberMasked}`).join(' · ')

  return <div className={styles.root}>
    {readyToCollect || locked ? null : <span className={styles.caption}>조회된 계좌 {accounts.length}개 · 선택 {selected.length}개</span>}
    {!loaded && busy ? <p role="status">사업장 계좌를 불러오는 중…</p> : null}
    {loaded && !accounts.length ? <p>연결 가능한 계좌가 없어요.</p> : null}
    {readyToCollect ? <p className={styles.summary}>{chosenNames || '연결한 계좌'}의 거래내역을 아직 가져오지 못했어요.</p> : null}
    {readyToCollect ? null : <Collapsible when={locked} label={`선택한 계좌 ${selected.length}개`}>{accounts.map(a => <label key={a.accountId} className={styles.row}>
      <input type="checkbox" aria-label={`${a.bankName} ${a.accountNumberMasked}`} checked={selected.includes(a.accountId)} disabled={busy || locked}
        onChange={() => { setExplicitSourceId(null); setSelected(old => old.includes(a.accountId) ? old.filter(id => id !== a.accountId) : reconnectSourceId ? [a.accountId] : [...old, a.accountId]) }} />
      {/*
        이미 연결된 계좌라도 목록에서는 다른 계좌와 똑같이 보인다. 고를 수 있는 목록에서
        절반이 "이미 등록됨" 을 달고 있으면 못 고르는 것으로 읽힌다. 실제로는 고를 수 있고,
        고르면 다른 계좌처럼 소유 확인을 거친 뒤 연결을 새로 만들지 않고 수집을 잇는다.
      */}
      <span className={styles.name}>{a.bankName} {a.accountNumberMasked}</span>
      <span className={styles.balance}>{a.balance.toLocaleString('ko-KR')}원</span>
    </label>)}</Collapsible>}
    {!locked ? <button className={styles.secondary} disabled={busy} onClick={() => void load()}>
      <span aria-hidden="true">↻</span> 실시간 계좌 정보 받아오기
    </button> : null}
    {error ? <p role="alert">{error}</p> : null}
    {reconnectSourceId && loaded && !existing ? <p role="alert">재연결할 기존 계좌를 확인할 수 없어요. 마이페이지에서 다시 확인해 주세요.</p> : null}
    {reconnectSourceId && existing && !needsReconnect && !canResume ? <p role="status">아직 연결 처리 중이거나 재연결할 수 없는 상태예요. 마이페이지에서 상태를 다시 확인해 주세요.</p> : null}
    {!reconnectSourceId && active?.connected && (candidates.length !== 1 || correctingTarget) ? <label className={styles.code}>이어갈 기존 계좌 연결
      <span className={styles.caption}>계좌번호가 없거나 같은 끝자리의 연결이 여러 개예요. 기존 연결을 직접 선택해 주세요. 실패·해제된 연결은 소유 확인 후 재연결해요.</span>
      <select aria-label="이어갈 기존 계좌 연결" value={explicitSourceId ?? ''} disabled={busy || (locked && !correctingTarget)} onChange={e => {
        setExplicitSourceId(e.target.value || null)
        if (correctingTarget && e.target.value) {
          keys.current.connect = ''; keys.current.reconnectId = e.target.value; setCorrectingTarget(false); setError('')
        }
      }}>
        <option value="">기존 연결 선택</option>
        {sources.filter(s => s.type === 'BANK_ACCOUNT' && s.adapterMode === adapterMode && (!correctingTarget || ['FAILED', 'DISCONNECTED'].includes(s.status))).map(s => <option key={s.dataSourceId} value={s.dataSourceId}>{s.displayName ?? '계좌'} · {s.accountNumberMasked ?? '계좌번호 미제공'} · {({ FAILED: '재확인 필요', DISCONNECTED: '연결 해제', CONNECTED: '연결됨', PARTIAL: '일부 수집' } as Record<string, string>)[s.status] ?? '상태 확인 필요'} · {s.dataSourceId}</option>)}
      </select>
    </label> : null}
    {ambiguous ? <p role="status">기존 연결을 선택하면 다시 확인하거나 진행 중 수집을 이어갈 수 있어요.</p> : null}
    {restartable ? <button className={styles.secondary} disabled={busy} onClick={restart}>계좌 소유 확인 다시 시작</button> : null}
    {/*
      이미 연결된 계좌든 아니든 같은 버튼이다. 소유 확인은 언제나 거치고, 확인을 마친 뒤
      연결을 새로 만들지 수집만 이을지는 verify 가 정한다 — 사용자가 고를 일이 아니다.
    */}
    {!pending && !sourceId && !jobId && !allDone ? (
      <button className={styles.primary} disabled={busy || !active || ambiguous} onClick={start}>{busy ? '요청 중…' : '계좌 확인 시작'}</button>
    ) : null}
    {/*
      소유 확인은 한 덩어리로 묶는다. 안내·기한·입력칸이 낱개로 흩어져 있으면 무엇을
      해야 하는 화면인지가 목록에 묻힌다. 제목을 여기 두는 것은 단계 제목이
      "계좌를 골라주세요" 인 채로 인증을 요구하면 어긋나기 때문이다.
    */}
    {pending && !verified ? <section className={styles.verify}>
      <h3 className={styles.verifyTitle}>계좌 주인인지 확인할게요</h3>
      {/* 1원이 어느 계좌로 갔는지 알아야 그 계좌의 거래내역에서 코드를 찾는다. */}
      {active ? (
        <p className={styles.target}>
          <span className={styles.targetName}>{active.bankName} {active.accountNumberMasked}</span>
          {selected.length > 1 ? <span className={styles.targetStep}>{selected.length}개 중 {activeOrder}번째</span> : null}
        </p>
      ) : null}
      {/* 코드를 채워 뒀는데 "찾아서 입력하세요" 라고 하면 무엇을 하라는 건지 어긋난다. */}
      <p className={styles.verifyHelp}>{fillCode ? '거래내역에서 1원 입금을 찾아 뒀어요. 아래 칸을 누르면 인증번호를 채워 드려요.' : pending.challengeHint}</p>
      {/*
        서버가 1원 적요에서 코드를 읽어 줬으면 칸을 누를 때 곧바로 채운다. 한 글자씩 찍는
        효과를 놓쳤거나 지우고 다시 누른 경우를 위한 자리다. 코드가 없으면 채울 것이 없다 —
        인증번호를 만들어 넣지 않는다. 시연 연결만 예외다(아래 MOCK_AUTH_CODE).
      */}
      <label className={styles.code}>인증번호<input aria-label="인증번호" autoComplete="one-time-code" inputMode="numeric" maxLength={4} value={code}
        onFocus={() => { if (fillCode && code !== fillCode) setCode(fillCode) }}
        onChange={e => setCode(e.target.value)} disabled={busy || restartable} /></label>
      <span className={styles.caption}>확인 기한 {new Date(pending.expiresAt).toLocaleString('ko-KR')} · 남은 횟수 {pending.attemptsRemaining}회</span>
      <button className={styles.primary} disabled={busy || restartable || !code.trim()} onClick={verify}>{busy ? '연결하는 중…' : '확인하고 연결하기'}</button>
    </section> : null}
    {verified && !sourceId ? <button className={styles.primary} disabled={busy || restartable || correctingTarget} onClick={connect}>{busy ? '연결 중…' : '확인한 계좌 연결'}</button> : null}
    {readyToCollect ? <button className={styles.primary} disabled={busy} onClick={sync}>{busy ? '접수 중…' : '거래내역 수집 다시 시도'}</button> : null}
    {jobId && !collecting ? <>
      <p role="status">수집을 마치지 못했어요. 연결된 자료는 보존돼요. 마이페이지에서 연결 상태를 확인해 주세요.</p>
      <button className={styles.secondary} disabled={busy} onClick={() => {
        setJobId(null); setJob(null); setSourceId(null); setPending(null); setVerified(false); setLocked(false); keys.current = newReceipts(); void load()
      }}>계좌 연결 상태 다시 확인</button>
    </> : null}
    {partialNotice ? completed.map(a => <p key={a.accountId} role="status">{a.bankName} · {a.processedCount.toLocaleString('ko-KR')}건 수집{a.partial ? ' · 일부 기간만 확보됐어요. 분석 신뢰도와 부족 기간을 확인해 주세요.' : ' 완료'}</p>) : null}
    {partialNotice && !loanStep ? <button className={styles.primary} onClick={handOff}>연결한 계좌로 계속하기</button> : null}
    {loanStep ? <section className={styles.verify}>
      <h3 className={styles.verifyTitle}>대출도 함께 연결할까요?</h3>
      {loans.map(l => <p key={l.loanId} className={styles.target}>
        <span className={styles.targetName}>{l.productName}</span>
        <span className={styles.targetStep}>잔액 {l.outstandingBalance.toLocaleString('ko-KR')}원{l.connected ? ' · 연결됨' : ''}</span>
      </p>)}
      <label className={styles.row}>
        <input type="checkbox" aria-label={`대출 ${loans.length}건 함께 연결`} checked={loanPicked} disabled={busy} onChange={() => setLoanChoice(!loanPicked)} />
        <span className={styles.name}>대출 {loans.length}건 함께 연결</span>
      </label>
      <span className={styles.caption}>{loanLinked && !loanPicked ? '이미 연결된 대출은 마이페이지에서 해제할 수 있어요.' : '대출은 한 번에 연결돼요. 상환 일정이 현금흐름 계산에 들어가요.'}</span>
      <button className={styles.primary} disabled={busy} onClick={finishLoans}>{loanPicked ? (loanLinked ? '대출 포함해서 계속하기' : '대출 연결하고 계속하기') : '대출 없이 계속하기'}</button>
    </section> : null}
    {waiting || collectingCards ? <Waiting
      label={collectingCards ? (deferCollection ? '카드 연결을 확인하고 있어요' : '카드 거래를 가져오고 있어요') : collecting ? '계좌 거래를 가져오고 있어요' : '계좌 정보를 확인하고 있어요'}
      phase={deferCollection ? undefined : collectingCards ? 'card' : collecting ? 'sync' : 'account'}
      tips={deferCollection ? ['계좌와 카드의 연결을 확인하고 있어요.', '거래 수집과 AI 분류는 마지막 분석하기에서 시작해요.'] : undefined} /> : null}
  </div>
}
