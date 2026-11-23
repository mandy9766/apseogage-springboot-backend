import { collectBeforeAnalysis } from './collectBeforeAnalysis'
import { enableInAppAlerts } from '@/features/alerts/api'
import { Waiting } from '@/features/bank-connection/BankAccounts'
import { useEffect, useRef, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { useJobStatus } from '@/features/job-status/useJobStatus'
import { SyncView } from '@/features/job-status/SyncStatus'
import styles from '@/features/job-status/sync-status.module.css'
import { buildScope, projectJob, twinApi, twinJobAdapter } from './api'
import { twinScopeKey, type TwinScope } from './model'
import { versionCursor } from './selection'
import { useTwinScope } from './useTwin'

interface Props {
  startFor?: { userId: string; businessId: string; collectionRequestId?: string; settlementStoreId?: string }
  onDone?: (version: number) => void
  onConnections?: () => void
  onReview?: () => void
}
export function TwinAnalysis(props: Props) {
  const { scope, pending, businesses } = useTwinScope()
  if (!scope)
    return (
      <div>
        <SyncView manual onConnections={props.onConnections} />
        {pending && <p role="status">선택한 가게를 확인하고 있어요.</p>}
        {businesses.error && (
          <p role="alert">
            가게 정보를 불러오지 못했어요.{' '}
            <button className={styles.button} onClick={() => void businesses.refetch()}>
              다시 확인
            </button>
          </p>
        )}
      </div>
    )
  if (props.startFor?.collectionRequestId && props.startFor.userId === scope.userId && props.startFor.businessId === scope.businessId)
    return <CollectedAnalysis key={twinScopeKey(scope)+props.startFor.collectionRequestId} scope={scope} {...props} />
  return <ConnectedAnalysis key={twinScopeKey(scope)} scope={scope} {...props} />
}
function CollectedAnalysis(props: Props & { scope: TwinScope }) {
  const [done,setDone]=useState(false)
  const [error,setError]=useState('')
  const [attempt,setAttempt]=useState(0)
  const [label,setLabel]=useState('연결한 거래 자료를 확인하고 있어요')
  useEffect(()=>{
    const controller=new AbortController()
    setError('')
    const settlementStoreId=props.startFor!.settlementStoreId
    void collectBeforeAnalysis(props.scope.businessId,props.startFor!.collectionRequestId!,controller.signal,setLabel,settlementStoreId?{storeId:settlementStoreId}:undefined)
      .then(()=>{if(!controller.signal.aborted)setDone(true)})
      .catch(e=>{if(!controller.signal.aborted)setError(e instanceof Error?e.message:'거래를 가져오지 못했어요.')})
    return ()=>controller.abort()
  },[props.scope.businessId,props.startFor?.collectionRequestId,props.startFor?.settlementStoreId,attempt])
  if(done)return <ConnectedAnalysis {...props}/>
  if(error)return <div className={styles.panel}><h2>거래 수집을 마치지 못했어요</h2><p role="alert">{error}</p><p>완료한 항목은 유지하고 남은 거래를 다시 가져와요.</p><button className={styles.button} onClick={()=>setAttempt(v=>v+1)}>수집 다시 시도</button><button className={styles.button} onClick={props.onConnections}>연결 상태 확인</button></div>
  return <Waiting label={label} tips={['계좌·카드 등 연결한 자료의 거래를 가져와요.','수집이 끝나면 AI 분류와 분석이 이어져요.']} />
}
function ConnectedAnalysis({
  scope,
  onDone,
  onConnections,
  onReview,
  startFor,
}: Props & { scope: TwinScope }) {
  const jobScope = buildScope(scope)
  const state = useJobStatus({ scope: jobScope, adapter: twinJobAdapter, restoreLatest: true })
  const controller = useRef<AbortController | null>(null)
  const lock = useRef(false)
  const [selectedVersion, setSelectedVersion] = useState<number>()
  const requested = startFor?.userId === scope.userId && startFor.businessId === scope.businessId
  const requestedOnce = useRef(false)
  const [requestAdopted, setRequestAdopted] = useState(false)
  useEffect(() => () => controller.current?.abort(), [])
  const intake = useMutation({
    retry: false,
    mutationFn: async () => {
      const keyName = `apseogage:twin-intake:v1:${twinScopeKey(scope)}`
      const previous = sessionStorage.getItem(keyName)
      const reuse = previous && /^[0-9a-f-]{36}$/i.test(previous)
      const key = reuse ? previous : crypto.randomUUID()
      const reasonName = keyName + ':reason'
      // Legacy saved keys were INITIAL. Never change a replay's payload when the latest job changes.
      const reason = reuse
        ? sessionStorage.getItem(reasonName) === 'USER_CONFIRMATION'
          ? 'USER_CONFIRMATION'
          : 'INITIAL'
        : state.job
          ? 'USER_CONFIRMATION'
          : 'INITIAL'
      // Storage failure blocks intake: do not lose the command key on reload.
      sessionStorage.setItem(reasonName, reason)
      sessionStorage.setItem(keyName, key)
      controller.current = new AbortController()
      const signal = controller.current.signal
      // 이상 탐지는 Twin 생성에서 나온다. 접수 전에 인앱 수신을 켜 둔다 (OQ-061).
      await enableInAppAlerts(scope.businessId, signal)
      signal.throwIfAborted()
      const accepted = await twinApi.create(scope, key, signal, reason)
      signal.throwIfAborted()
      if (accepted.type !== 'TWIN_BUILD' || !accepted.jobId)
        throw new Error('접수 상태를 확인할 수 없어요.')
      const job = projectJob(await twinApi.job(scope, accepted.jobId, signal), jobScope)
      signal.throwIfAborted()
      state.adopt(job)
      setRequestAdopted(true)
      sessionStorage.removeItem(keyName)
      sessionStorage.removeItem(reasonName)
    },
    onSettled: () => {
      lock.current = false
    },
  })
  // Only explicit data analysis supplies startFor; simulation entry never starts this job.
  // Opening #sync alone never starts work.
  useEffect(() => {
    if (!requested || requestedOnce.current || state.loading || state.readError || lock.current) return
    requestedOnce.current = true
    if (state.job && ['QUEUED', 'RUNNING'].includes(state.job.status)) {
      setRequestAdopted(true)
      return
    }
    lock.current = true
    intake.mutate()
  }, [requested, state.loading, state.readError, state.job, intake])
  const awaitingRequestedJob = requested && !requestAdopted
  const code = intake.error instanceof ApiError ? intake.error.body.code : undefined
  const needsReview = code === 'UNCONFIRMED_CANDIDATES_EXIST'
  const alreadyRunning = code === 'TWIN_BUILD_ALREADY_RUNNING'
  const message = needsReview
    ? '분석 전에 반복 거래 후보를 확인해 주세요.'
    : alreadyRunning
      ? '이미 진행 중인 분석이 있어요. 저장된 작업을 확인해 주세요.'
      : intake.error instanceof ApiError && [401, 403, 404].includes(intake.error.status)
        ? '로그인과 선택한 가게의 접근 권한을 확인해 주세요.'
        : intake.error instanceof ApiError && intake.error.status < 500
          ? '분석 요청 내용을 확인해야 해요. 가게와 자료 상태를 다시 확인해 주세요.'
          : '분석 접수를 확인하지 못했어요. 다시 누르면 같은 요청을 확인해요. 저장 공간과 연결 상태를 확인해 주세요.'
  return (
    <div className={styles.stage}>
      <SyncView
        manual
        state={awaitingRequestedJob ? { ...state, job: null, loading: state.loading || intake.isPending } : state}
        onConnections={onConnections}
        onDone={(result) => {
          const version = Number(result.id)
          versionCursor(scope, version)
          setSelectedVersion(version)
          onDone?.(version)
        }}
      />
      {/* 끝난 분석은 바로 결과로 넘어간다. 그 길목에 버튼을 세우지 않는다. */}
      {(awaitingRequestedJob || !state.job || (state.job.status === 'SUCCEEDED' && !onDone)) && (
        <div className={styles.panel}>
          <button
            className={styles.button}
            disabled={
              state.loading ||
              !!state.readError ||
              intake.isPending ||
              needsReview ||
              alreadyRunning
            }
            onClick={() => {
              if (!lock.current) {
                lock.current = true
                intake.mutate()
              }
            }}
          >
            {intake.isPending ? '분석 요청 중…' : state.job ? '현재 자료로 새 분석 시작' : '분석 시작'}
          </button>
          {intake.isError && <p role="alert">{message}</p>}
          {needsReview && (
            <button className={styles.button} disabled={!onReview} onClick={onReview}>
              거래 확인하러 가기
            </button>
          )}
          {alreadyRunning && (
            <button className={styles.button} disabled={state.loading} onClick={state.recheck}>
              진행 중인 분석 확인
            </button>
          )}
        </div>
      )}
      {selectedVersion && !onDone && (
        <p role="status">분석을 확인했어요. 분석 요약에서 결과를 볼 수 있어요.</p>
      )}
    </div>
  )
}
