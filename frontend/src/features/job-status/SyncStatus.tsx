import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties } from 'react'

const SEGMENTS = Array.from({ length: 24 }, (_, i) => i)
import styles from './sync-status.module.css'
import {
  progressPercent,
  scopeKey,
  validScope,
  type JobBinding,
  type JobCount,
  type JobResultRef,
  type JobStatus,
  type JobStep,
} from './model'
import { useJobStatus } from './useJobStatus'

const pendingSteps = [
  ['주문·결제 내역 불러오기', '연결한 POS에서 제공하는 기간의 주문 내역을 받아요'],
  ['계좌 거래내역 불러오기', '연결한 계좌의 입출금 내역과 잔액을 읽어요'],
  ['카드 결제·청구 내역 불러오기', '연결한 카드에서 제공하는 내역을 받아요'],
  ['겹치는 거래 맞추기', '카드 매출과 정산 입금이 두 번 세지지 않게 짝을 지어요'],
  ['거래 분류하기', '임대료 · 급여 · 식자재비 · 카드정산으로 나눠요'],
  ['반복되는 흐름 찾기', '매달 반복해서 오가는 돈을 찾아요'],
]

interface Props {
  manual?: boolean
  binding?: JobBinding
  onPreview?: () => void
  onDone?: (result: JobResultRef) => void
  onConnections?: () => void
  previewConfirmed?: boolean
}

export function SyncStatus(props: Props) {
  return props.binding &&
    validScope(props.binding.scope) &&
    props.binding.scope.kind === 'INITIAL_SYNC' ? (
    <ConnectedSync
      key={scopeKey(props.binding.scope) + (props.binding.jobId ?? '')}
      {...props}
      binding={props.binding}
    />
  ) : (
    <SyncView {...props} />
  )
}

function ConnectedSync({ binding, onDone, onConnections }: Props & { binding: JobBinding }) {
  const state = useJobStatus(binding)
  return <SyncView state={state} onDone={onDone} onConnections={onConnections} />
}

const statusText: Record<JobStatus, string> = {
  QUEUED: '대기 중',
  RUNNING: '진행 중',
  SUCCEEDED: '완료',
  FAILED: '실패',
  CANCELLED: '취소됨',
}
const titles: Record<JobStatus, string> = {
  QUEUED: '분석 순서를 기다리고 있어요',
  RUNNING: '가져온 거래를 분류하고 분석하고 있어요',
  SUCCEEDED: '가게 정보 분석을 마쳤어요',
  FAILED: '분석을 마치지 못했어요',
  CANCELLED: '분석이 취소됐어요',
}
const failureText = {
  CONNECTION: '연결된 곳에서 자료를 받지 못했어요. 연결 상태를 확인해 주세요.',
  INPUT: '분석할 자료를 확인해야 해요. 연결 화면에서 자료를 확인해 주세요.',
  UNAVAILABLE: '잠시 분석을 진행할 수 없어요. 잠시 후 다시 확인해 주세요.',
  UNKNOWN: '분석 도중 문제가 생겼어요. 완료된 단계와 실패한 단계를 확인해 주세요.',
}
function validProcessed(count: JobCount | null): boolean {
  return (
    !!count &&
    Number.isSafeInteger(count.processed) &&
    count.processed! >= 0 &&
    !!count.unitLabel.trim()
  )
}
export function SyncView({
  state,
  onPreview,
  onDone,
  onConnections,
  previewConfirmed,
  manual,
}: Props & { state?: ReturnType<typeof useJobStatus> }) {
  const job = state?.job
  const running = job?.status === 'RUNNING' && !state?.readError
  const count = running ? job.count : null
  const percent = progressPercent(count)
  const completed = job?.status === 'SUCCEEDED' && !state?.readError
  const shownPercent = completed ? 100 : running ? percent : null
  /*
    저장된 자료 분석(manual)에는 단계별 상태가 없다 — 서버가 주지 않는다. 예전에는 여섯 줄을
    "확인 전" 으로 세워 뒀는데, 끝나도 그대로라 읽는 사람에게 아무것도 알려주지 않았다.
    수집 화면에서는 단계 상태가 실제로 내려오므로 그때의 예고 목록은 그대로 둔다.
  */
  const steps: JobStep[] =
    job?.steps ??
    (manual
      ? []
      : pendingSteps.map(([title, caption], i) => ({
          id: String(i),
          title: title!,
          caption: caption!,
          status: null,
          count: null,
        })))
  const readyResult =
    job?.status === 'SUCCEEDED' &&
    !state?.readError &&
    job.result?.kind === 'TWIN' &&
    job.result.id.trim()
      ? job.result
      : null
  /*
    이미 끝난 분석은 누를 것을 묻지 않고 결과로 보낸다. 진행바가 한 번 차는 동안만
    머무르는데, 그 사이에 무엇이 끝났는지가 읽힌다. 한 번만 보낸다 — 다시 돌아왔을 때
    또 튕겨 나가면 이 화면을 아예 볼 수 없다.
  */
  const moved = useRef<string>()
  const onDoneRef = useRef(onDone)
  useLayoutEffect(() => { onDoneRef.current = onDone }, [onDone])
  const resultId = readyResult?.id
  const canMove = !!onDone
  useEffect(() => {
    if (!resultId || !canMove || moved.current === resultId) return
    const timer = window.setTimeout(() => {
      moved.current = resultId
      onDoneRef.current?.({ kind: 'TWIN', id: resultId })
    }, 2_000)
    return () => window.clearTimeout(timer)
  }, [resultId, canMove])
  const [delayedJob, setDelayedJob] = useState<string>()
  const active = job?.status === 'QUEUED' || job?.status === 'RUNNING'
  const delayed = active && !!job && delayedJob === job.jobId
  useEffect(() => {
    if (!active || !job) return
    const timer = window.setTimeout(() => setDelayedJob(job.jobId), 60_000)
    return () => window.clearTimeout(timer)
    // Keep the elapsed time while polling updates the same active job.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [job?.jobId, active])

  const title = state?.readError
    ? '분석 상태를 확인해 주세요'
    : job
      ? manual && job.status === 'RUNNING'
        ? '저장된 가게 자료를 분석하고 있어요'
        : titles[job.status]
      : state?.loading
        ? '진행하던 분석을 확인하고 있어요'
        : previewConfirmed
          ? '분석 과정을 미리 확인해 보세요'
          : manual
            ? '저장된 가게 자료를 분석할 준비를 해요'
            : '가게 정보를 연결하면 분석을 시작해요'
  return (
    <section className={styles.panel} aria-label="데이터 분석">
      {!completed && (
        <header className={styles.header}>
          <h1>{title}</h1>
        </header>
      )}
      <div className={styles.progress}>
        {!completed && (
          <div className={styles.progressLabel} role="status">
            <strong>
              {state?.readError
                ? '상태 확인 필요'
                : job
                  ? statusText[job.status]
                  : state?.loading
                    ? '기존 작업 확인 중'
                    : state
                      ? '진행 중인 분석 없음'
                      : previewConfirmed
                        ? '분석 과정 예시'
                        : '연결 준비 중'}
            </strong>
            <span>
              {shownPercent === null
                ? running
                  ? '처리할 자료 수를 확인하고 있어요'
                  : ''
                : completed
                  ? '100%'
                  : `현재 단계 ${shownPercent}%`}
            </span>
          </div>
        )}
        {!job ? (
          <div className={styles.meter} aria-hidden="true" />
        ) : (
          <div
            className={styles.meter}
            data-running={running || undefined}
            role="progressbar"
            aria-label={running ? `${job.currentStepLabel || '현재 단계'} 진행률` : '분석 진행률'}
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={shownPercent ?? undefined}
            aria-valuetext={
              state?.readError
                ? '상태 확인 필요'
                : shownPercent !== null
                  ? `${shownPercent}%`
                  : running
                    ? '처리할 자료 수를 확인하고 있어요'
                    : statusText[job.status]
            }
          >
            <span className={styles.segs} aria-hidden="true">
              {SEGMENTS.map((i) => (
                <span
                  key={i}
                  className={styles.seg}
                  data-lit={(i / SEGMENTS.length) * 100 < (shownPercent ?? 0) || undefined}
                  style={{ '--i': i } as CSSProperties}
                />
              ))}
            </span>
            <strong className={styles.meterValue}>
              {state?.readError
                ? '확인 필요'
                : shownPercent !== null
                  ? `${shownPercent}%`
                  : running
                    ? '준비 중'
                    : statusText[job.status]}
            </strong>
          </div>
        )}
        {/* 단계 이름도 건수도 없으면 줄을 두지 않는다 — "확인 중" 같은 빈 문구만 남는다. */}
        {running && (job.currentStepLabel || validProcessed(count)) && (
          <p>
            {job.currentStepLabel}
            {validProcessed(count) && (
              <>
                {job.currentStepLabel ? ' · ' : ''}
                {count!.processed!.toLocaleString('ko-KR')}
                {percent !== null && ` / ${count!.total!.toLocaleString('ko-KR')}`}
                {count!.unitLabel}
              </>
            )}
          </p>
        )}
        {!state && (
          <p>
            {previewConfirmed
              ? '선택한 연결 대상은 이 화면을 나가기 전까지 유지돼요. 시연 화면에서는 실제 연결·업로드·분석을 진행하지 않아요.'
              : manual
                ? '로그인하고 분석할 가게를 선택해 주세요. 분석은 자동으로 시작되지 않아요.'
                : '아직 실제 거래정보와 연결되지 않았어요. 분석이 자동으로 시작되지는 않아요.'}
          </p>
        )}
        {state && !state.loading && !state.readError && !job && (
          <p>
            {manual
              ? '진행 중인 분석을 찾지 못했어요. 아래 버튼으로 저장된 자료 분석을 시작할 수 있어요.'
              : '진행 중인 분석을 찾지 못했어요. 연결 화면에서 분석을 시작해 주세요.'}
          </p>
        )}
        {state?.readError && (
          <div role="alert" className={styles.notice}>
            {state.readError === 'ACCESS'
              ? '이 가게의 작업인지 확인할 수 없어요. 연결 상태와 로그인 정보를 확인해 주세요.'
              : '상태를 확인하지 못했어요. 분석이 실패한 것은 아니에요. 마지막 확인 내용은 아래에 남겨두었어요.'}
          </div>
        )}
        {job?.status === 'FAILED' && !state?.readError && (
          <p>{failureText[job.failureReason ?? 'UNKNOWN'] ?? failureText.UNKNOWN}</p>
        )}
        {state?.retryError && !state.readError && (
          <div role="alert" className={styles.notice}>
            {state.retryError === 'STORAGE'
              ? '브라우저에 재시도 상태를 보관할 수 없어요. 저장 공간이나 설정을 확인한 뒤 다시 시도해 주세요.'
              : '다시 분석 요청이 전달됐는지 확인하지 못했어요. 다시 누르면 중복 실행 없이 같은 요청을 확인해요.'}
          </div>
        )}
        {job?.staleInput && (
          <p>분석을 시작한 뒤 새 자료가 들어왔어요. 이번 분석은 시작할 때의 자료를 사용해요.</p>
        )}
      </div>
      {steps.length === 0 ? null : (
        <ol className={styles.steps}>
          {steps.map((step) => (
            <li
              key={step.id}
              className={styles.step}
              aria-label={step.title}
              data-state={step.status ?? 'UNKNOWN'}
            >
              <span
                className={`${styles.icon} ${step.status === 'RUNNING' && !state?.readError ? styles.spinning : ''}`}
                aria-hidden="true"
              >
                {step.status === 'SUCCEEDED'
                  ? '✓'
                  : step.status === 'FAILED'
                    ? '!'
                    : step.status === 'CANCELLED'
                      ? '−'
                      : null}
              </span>
              <div className={styles.stepBody}>
                <div className={styles.stepHeading}>
                  <strong>{step.title}</strong>
                  <span>{step.status ? statusText[step.status] : '확인 전'}</span>
                  {validProcessed(step.count) && (
                    <span>
                      {step.count!.processed!.toLocaleString('ko-KR')}
                      {step.count!.unitLabel}
                    </span>
                  )}
                </div>
                {/* 순서를 기다리는 동안에는 제목만 — 설명 줄이 쌓이면 대기 화면이 산만해진다. */}
                {job?.status === 'QUEUED' ? null : <p>{step.caption}</p>}
              </div>
            </li>
          ))}
        </ol>
      )}
      {delayed && active && <div className={styles.notice} role="status">
        <p>분석이 오래 걸리고 있어요. 처리할 거래가 많으면 시간이 더 필요할 수 있어요.</p>
        <div className={styles.actions}>
          <button className={styles.button} disabled={state?.loading} onClick={state?.recheck}>진행 상태 다시 확인</button>
          {onConnections && <button className={styles.button} onClick={onConnections}>이전 화면으로 돌아가기</button>}
        </div>
        <p>화면을 나가도 접수된 분석은 계속 진행돼요.</p>
      </div>}
      {state?.readError === 'NETWORK' && (
        <button
          type="button"
          className={styles.button}
          disabled={state.loading}
          onClick={state.recheck}
        >
          상태 다시 확인
        </button>
      )}
      {job?.status === 'FAILED' && job.retryable && !state?.readError && (
        <div className={styles.actions}>
          <button
            type="button"
            className={styles.button}
            disabled={state?.retrying || state?.loading}
            onClick={state?.retryJob}
          >
            분석 다시 시도
          </button>
          {state?.retrying && <p role="status">재시도 요청을 확인하고 있어요.</p>}
        </div>
      )}
      {/* 자동으로 넘어가는 중이면 누를 것을 두지 않는다 — 스스로 가는 화면에 버튼은 방해다. */}
      {job?.status === 'SUCCEEDED' && !state?.readError && !(readyResult && onDone) && (
        <div className={styles.actions}>
          <button
            type="button"
            className={styles.button}
            disabled={!readyResult || !onDone}
            onClick={() => {
              if (readyResult) onDone?.(readyResult)
            }}
          >
            분석 결과 보기
          </button>
          {(!readyResult || !onDone) && <p>분석 결과로 이동할 준비가 아직 되지 않았어요.</p>}
        </div>
      )}
      {onPreview && (
        <button type="button" className={styles.button} onClick={onPreview}>
          분석 화면 예시 보기
        </button>
      )}
      {onConnections &&
        (!job || state?.readError || job.status === 'FAILED' || job.status === 'CANCELLED') && (
          <button type="button" className={styles.button} onClick={onConnections}>
            {previewConfirmed ? '연결 대상 수정' : '연결 화면으로 가기'}
          </button>
        )}
    </section>
  )
}
