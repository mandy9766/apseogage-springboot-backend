import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react'
import { DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
import type { ChatAnswer, ChatContext } from './api'
import { PendingSteps } from './PendingSteps'
import { useAiChat, type ChatMessage } from './useAiChat'
import { VoiceInputButton } from './VoiceInputButton'
import { WhatIfChart } from './WhatIfChart'
import { draftSummary, drawableChart, drawableStartChart } from './whatIf'
import { StartMonthChart } from './StartMonthChart'
import { AreaExpansionChart, AreaRankingChart, AreaTrendChart } from './AreaCharts'
import {
  drawableAreaChart,
  drawableAreaExpansion,
  drawableAreaRanking,
  drawableAreaTrend,
} from './areaChart'
import { CollectCard, type Collect } from './CollectCard'
import { setChatHandoff } from '@/features/scenario-draft/chatHandoff'
import { openResult } from '@/features/result-comparison/openResult'

const small: CSSProperties = {
  font: 'var(--fw-regular) 11px/1.6 var(--font-ui)',
  color: 'var(--text-muted)',
}
const body: CSSProperties = {
  font: 'var(--fw-regular) var(--fs-sm)/1.8 var(--font-ui)',
  color: 'var(--text-body)',
  textWrap: 'pretty',
}
const textButton: CSSProperties = {
  cursor: 'pointer',
  border: '1px solid var(--line-strong)',
  background: 'var(--white)',
  padding: '7px 10px',
  color: 'var(--text-title)',
  font: 'var(--fw-bold) var(--fs-xs)/1.4 var(--font-ui)',
}
// 두 문구 모두 "연결이 준비되지 않았다" 였다. 그 선행 작업이 끝나(446·451)
// 이제는 쓸 수 있으므로, 남은 것은 자료·계획이 실제로 없는 경우뿐이다.
const externalNotice = '우리 동네 상권 자료를 지금은 쓸 수 없어 내 가게 자료로만 답합니다.'
// 서버가 "이 사업장에는 상권 자료가 아직 없다" 고 알린 경우 (Spec 2026-09-26 D).
// 허용해도 답할 자료가 없으므로 질문을 권하지 않고 준비 중이라고만 알린다.
const areaPreparingNotice =
  '상권 자료 준비 중이에요. 자료가 준비되면 우리 동네 같은 업종과 비교해 답해 드려요.'
const planNotice = '저장한 계획이 아직 없습니다. 계획을 만들면 여기서 물어볼 수 있습니다.'
// 대화는 떠다니는 패널이 들고 있다 — 패널을 닫거나 화면을 옮겨도 남고, 새로고침·로그아웃·가게 전환에
// 사라진다 (FR-AI-021, Spec 2026-09-27-chat-launcher-and-sim-autopilot 2). 서버 안내("이 화면을 벗어나면
// 사라집니다")는 대화를 들고 있는 화면의 수명을 알 수 없어 더는 맞지 않는다.
const retentionNotice = '대화는 저장하지 않아요. 새로고침하거나 로그아웃·가게를 바꾸면 사라져요.'
// 가정 계산·최적 시작 달·한도 찾기를 첫 화면에서 바로 물어볼 수 있게 한다 (Spec 2026-09-26-chat-demo-polish-2 6).
const whatIfQuestions = [
  '12월부터 월 120만원으로 알바 한 명 뽑으면?',
  '인테리어 500만원, 언제 하는 게 제일 좋아?',
  '매달 얼마까지 더 써도 괜찮아?',
]
// 상권 인사이트 순위·추세·2호점 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 1). 서버 추천에 상권 질문이
// 없을 때만 쓴다. 문맥에 구·업종 이름이 없으므로 서버 이어서 물어보기와 같은 중립 문구다.
const areaQuestions = [
  '같은 구에서 우리 동네는 몇 등이야?',
  '동네 같은 업종 시장이랑 우리 가게 추세 비교해줘',
  '2호점 내면 어디가 좋아?',
]
const areaSuggestion = /동네|상권|2호점/
// areaQuestions 와 같은 순서의 주제 — 서버 추천이 이미 다룬 주제는 고정 질문을 더하지 않는다.
const areaTopics = [/몇 ?등|순위/, /추세|흐름/, /2호점|확장/]
// 주제 타일은 패널 폭(약 420~460px)에서 두 칸, 더 좁으면 한 칸으로 접힌다.
const tileGrid: CSSProperties = {
  display: 'grid',
  gridTemplateColumns: 'repeat(auto-fill, minmax(150px, 1fr))',
  gap: 8,
}
// 문장 질문은 좁은 패널에서 잘게 끊기지 않게 한 줄에 하나씩 둔다. 넓은 화면(모바일 가로 등)에서는 두 칸.
const questionList: CSSProperties = {
  display: 'grid',
  gridTemplateColumns: 'repeat(auto-fill, minmax(min(100%, 300px), 1fr))',
  gap: 6,
}
const questionButton: CSSProperties = {
  ...textButton,
  textAlign: 'left',
  padding: '10px 12px',
  font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)',
}
const groupTitle: CSSProperties = { ...small, fontWeight: 700, color: 'var(--text-title)' }
const warningMessages: Record<string, string> = {
  NO_DATA_AVAILABLE: '질문에 필요한 자료 일부가 없습니다.',
  DATA_SOURCE_DISCONNECTED: '자료 연결이 끊어져 일부 근거를 사용할 수 없습니다.',
  DATA_STALE: '오래된 자료가 포함되어 있습니다. 기준 기간을 확인해 주세요.',
  EXTERNAL_PROVIDER_UNAVAILABLE: '외부 자료 제공 기관에 연결할 수 없습니다.',
}

function dateTime(value: string | undefined) {
  if (!value || !Number.isFinite(Date.parse(value))) return '제공되지 않음'
  return new Intl.DateTimeFormat('ko-KR', {
    dateStyle: 'short',
    timeStyle: 'short',
    timeZone: 'Asia/Seoul',
  }).format(new Date(value))
}
/** 첫 화면의 기준 한 줄 — "9월 26일 오후 12:48 분석 기준" (Spec 2026-09-26-chat-demo-polish-2 7). */
function analysisBasis(value: string | undefined) {
  if (!value || !Number.isFinite(Date.parse(value))) return '분석 기준 시각 제공되지 않음'
  const time = new Intl.DateTimeFormat('ko-KR', {
    month: 'long',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
    timeZone: 'Asia/Seoul',
  }).format(new Date(value))
  return `${time} 분석 기준`
}
/**
 * 출처에서 원본 근거로 가는 길 (`FE-024` 완료 조건 · `S15P21A308-310`).
 *
 * <p><b>내부 경로는 프런트가 만든다.</b> 계약이 그렇게 정한다 — 화면 경로는 프런트
 * 라우팅이고, 서버가 문자열로 만들면 라우팅을 바꿀 때마다 배포가 묶인다. 서버는
 * `reference.resourceType` 과 `referenceId` 만 준다.
 *
 * <p><b>외부만 예외다.</b> `navigation.href` 는 Backend 가 만든 값만 나간다 —
 * 프런트가 조립할 근거가 없고, 조립하게 두면 결국 LLM 이 준 문자열을 쓰게 된다.
 *
 * @returns 이동할 곳. 만들 수 없으면 `null`
 */
export function sourceLink(
  source: ChatAnswer['sources'][number],
): { href: string; label: string; external: boolean } | null {
  if (source.type === 'EXTERNAL') {
    // 서버가 준 것만 쓴다. 없으면 링크를 만들지 않는다.
    return source.navigation?.href
      ? { href: source.navigation.href, label: '원본 자료 보기', external: true }
      : null
  }

  switch (source.reference?.resourceType) {
    case 'FINANCIAL_TWIN':
      return { href: '/diagnosis', label: '내 가게 진단에서 보기', external: false }
    case 'SIMULATION_RESULT':
      return { href: '/scenarios/result', label: '계획 결과에서 보기', external: false }
    case 'SCENARIO':
      return { href: '/scenarios/saved', label: '저장한 계획에서 보기', external: false }
    case 'ALERT':
      return { href: '/alerts', label: '알림에서 보기', external: false }
    default:
      // 모르는 자원 종류에 아무 데나 보내지 않는다. 엉뚱한 화면으로 보내는 것보다
      // 링크가 없는 편이 낫다.
      return null
  }
}

/**
 * 외부 자료의 기준 지역·기간·갱신 시점 한 줄 (`BR-045` · `S15P21A308-451`).
 *
 * 계약이 표시를 조건이 아니라 **의무**로 둔다. 숫자만 보여 주면 사용자는 그것이
 * 어느 동네·어느 시점 자료인지 모른 채 자기 가게와 비교한다.
 */
export function externalEvidence(source: ChatAnswer['sources'][number]): string | null {
  if (source.type !== 'EXTERNAL') return null

  const parts: string[] = []
  if (source.provider) parts.push(source.provider)
  if (source.region?.name) parts.push(source.region.name)
  if (source.period?.from && source.period?.to) {
    parts.push(`${source.period.from} ~ ${source.period.to}`)
  }
  if (source.updatedAt) parts.push(`갱신 ${source.updatedAt.slice(0, 10)}`)
  if (source.freshness === 'STALE') parts.push('오래된 자료')

  return parts.length ? parts.join(' · ') : null
}

/**
 * 결과 화면 이동 주소 (`Spec 2026-09-26 C3`). 서버는 종류와 공개 ID 만 주고 경로는 여기서 만든다.
 * 대시보드의 "계산 결과 자세히 보기" 와 같은 주소다.
 */
/**
 * 그래프의 "계획 시작"·가장 빠듯한 달을 찾기 시작하는 달. 계획이 여럿이면 가장 이른 시작 달 —
 * 서버가 문장의 "가장 빠듯한 달" 을 고르는 규칙과 같다 (Spec 2026-09-27-chat-plan-basket).
 */
function planStart(payload: NonNullable<ChatAnswer['actions']>[number]['payload'] | undefined): string | null | undefined {
  const starts = (payload?.items ?? [])
    .map((item) => item.startMonth)
    .filter((month): month is string => !!month)
    .sort()
  return starts[0] ?? payload?.startMonth
}

function resultLinkHref(link: NonNullable<ChatAnswer['links']>[number]): string | null {
  if (link.type !== 'RESULT' || !link.resultId) return null
  return `/scenarios/result?resultId=${encodeURIComponent(link.resultId)}`
}

function metricValue(metric: ChatAnswer['metrics'][number]) {
  // 위험 판정은 글이다. 값은 순서 번호라 보여 주면 "2개" 가 된다 — 판정 단어는 라벨에 있다.
  if (metric.code === 'PLAN_RISK_VERDICT') return metric.label.replace(/^계획 위험 판정:\s*/, '')
  if (!Number.isFinite(metric.value)) return '제공되지 않음'
  // 순위는 개수가 아니다 — "3개" 가 아니라 "3위" (Spec 2026-09-27 상권 랭킹).
  if (metric.code === 'AREA_RANK_POSITION') return `${metric.value.toLocaleString('ko-KR')}위`
  const units = { KRW: '원', PERCENT: '%', COUNT: '개', DAYS: '일' }
  return `${metric.value.toLocaleString('ko-KR', { maximumFractionDigits: 10 })}${units[metric.unit] ?? ''}`
}

/** 이 답 앞의 가장 최근 "모은 조건" — 새로 채워진 칸에만 체크 연출을 준다. */
function previousCollect(messages: ChatMessage[], index: number): Collect | null {
  for (let i = index - 1; i >= 0; i--) {
    const message = messages[i]!
    if (message.kind === 'answer' && message.response.collect) return message.response.collect
  }
  return null
}

function Bubble({
  children,
  mine = false,
  wide = false,
}: {
  children: ReactNode
  mine?: boolean
  wide?: boolean
}) {
  return (
    <div
      style={{
        display: 'flex',
        flexShrink: 0,
        width: '100%',
        gap: 10,
        alignItems: 'flex-start',
        justifyContent: mine ? 'flex-end' : 'flex-start',
        animation: 'lfRise .28s cubic-bezier(.22,.8,.2,1) both',
      }}
    >
      {!mine && (
        <span
          style={{
            width: 34,
            height: 34,
            flex: '0 0 auto',
            borderRadius: 17,
            display: 'inline-flex',
            alignItems: 'center',
            justifyContent: 'center',
            background: 'var(--ink-900)',
            color: 'var(--white)',
            font: "400 15px/1 'Song Myung', var(--font-serif)",
          }}
        >
          앞
        </span>
      )}
      <div
        style={{
          maxWidth: wide ? 620 : 520,
          // 좁은 패널에서 그래프·긴 질문이 말풍선을 밀어 넘치지 않게 줄어들 수 있게 한다.
          minWidth: 0,
          boxSizing: 'border-box',
          padding: mine ? '13px 16px' : '18px 20px',
          background: mine ? 'var(--ink-900)' : 'var(--ivory-100)',
          color: mine ? 'var(--white)' : 'var(--text-body)',
          display: 'flex',
          flexDirection: 'column',
          gap: 12,
          overflowWrap: 'anywhere',
        }}
      >
        {children}
      </div>
    </div>
  )
}

/**
 * 수치 표. 답변이 인용한 것을 먼저 보이고 나머지를 접는다 (`S15P21A308-454`).
 *
 * 조회한 것을 모두 그리면 "이번 달 남는 돈 얼마야" 에 최저 잔액·안전마진·기말
 * 잔액까지 카드로 떠서 무엇이 답이고 무엇이 곁다리인지 알 수 없다.
 *
 * 인용 표시가 하나도 없으면 — 답변이 폐기됐거나 숫자를 쓰지 않은 답이다 —
 * 전부 보인다. 그때는 수치가 화면에 남는 유일한 근거다 (`FR-AI-013`).
 */
function MetricTable({
  metrics,
  sources,
}: {
  metrics: ChatAnswer['metrics']
  sources: ChatAnswer['sources']
}) {
  const [expanded, setExpanded] = useState(false)
  const cited = metrics.filter((m) => m.cited)
  const rest = metrics.filter((m) => !m.cited)
  const shown = cited.length === 0 || expanded ? metrics : cited
  const hidden = cited.length === 0 ? 0 : rest.length
  // 출처는 답변 위 칩에 한 번 보인다. 출처가 하나뿐이면 카드마다 같은 긴 이름을 되풀이하지 않는다 —
  // 둘 이상일 때만 어느 수치가 어디서 왔는지 카드에 적는다 (Spec 2026-09-26-ai-answer-polish 4).
  // 출처가 아예 없으면 칩도 없으므로 카드에 "근거 출처 미제공" 을 그대로 남긴다.
  const perRowSource = sources.length !== 1
  // 여러 카드가 같은 기간이면 그 기간은 표 위에 한 번만 적고, 다른 기간인 카드만 따로 적는다.
  const periodOf = (metric: ChatAnswer['metrics'][number]) =>
    metric.period?.from && metric.period?.to ? `${metric.period.from} ~ ${metric.period.to}` : null
  const counts = new Map<string, number>()
  shown.forEach((metric) => {
    const period = periodOf(metric)
    if (period) counts.set(period, (counts.get(period) ?? 0) + 1)
  })
  const top = [...counts].sort((a, b) => b[1] - a[1])[0]
  const sharedPeriod = top && top[1] > 1 ? top[0] : null

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
      {sharedPeriod && <span style={small}>기간 {sharedPeriod}</span>}
      <div
        style={{
          display: 'flex',
          flexDirection: 'column',
          background: 'var(--white)',
          border: '1px solid var(--line)',
        }}
      >
        {shown.map((metric, index) => (
          <div
            key={`${metric.code}-${index}`}
            style={{
              display: 'flex',
              alignItems: 'baseline',
              gap: 12,
              padding: '11px 14px',
              borderTop: index ? '1px solid var(--line-soft)' : 'none',
            }}
          >
            <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
              <span
                style={{
                  font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)',
                  color: 'var(--text-muted)',
                }}
              >
                {metric.label}
              </span>
              {(sharedPeriod === null || periodOf(metric) !== sharedPeriod) && (
                <span style={small}>{periodOf(metric) ?? '기준 기간 미제공'}</span>
              )}
              {perRowSource && (
                <span style={small}>
                  {metric.sourceIds
                    ?.map((id) => sources.find((source) => source.sourceId === id)?.label)
                    .filter(Boolean)
                    .join(' · ') || '근거 출처 미제공'}
                </span>
              )}
            </div>
            <span
              style={{
                font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-num)',
                fontVariantNumeric: 'tabular-nums',
                whiteSpace: 'nowrap',
                color: metric.value < 0 ? '#D92D20' : 'var(--text-title)',
              }}
            >
              {metricValue(metric)}
            </span>
          </div>
        ))}
      </div>
      {hidden > 0 && !expanded && (
        <button
          type="button"
          onClick={() => setExpanded(true)}
          style={{ ...textButton, alignSelf: 'flex-start' }}
        >
          함께 조회한 수치 {hidden}개 더 보기
        </button>
      )}
    </div>
  )
}

/**
 * 출처 하나의 원본 근거 링크 (`S15P21A308-310`).
 *
 * <p>만들 수 없으면 왜 없는지 적는다 — 아무 표시도 없으면 사용자는 링크가 빠진
 * 것인지 원래 없는 것인지 모른다.
 *
 * <p>외부 링크는 새 탭으로 연다. 대화가 사라지기 때문이다 (`BR-044` — 서버에
 * 저장하지 않으므로 화면을 벗어나면 복원할 수 없다).
 */
function SourceLink({ source }: { source: ChatAnswer['sources'][number] }) {
  const link = sourceLink(source)
  if (!link) {
    return <div>이 출처는 이동할 원본 화면이 없습니다.</div>
  }
  return (
    <a
      href={link.href}
      {...(link.external ? { target: '_blank', rel: 'noopener noreferrer' } : {})}
      style={{ color: 'var(--brand)', textDecoration: 'underline' }}
    >
      {link.label}
    </a>
  )
}

function Answer({
  response,
  context,
  onAsk,
  disabled,
  previousCollect,
  onOpenSimulation,
}: {
  response: ChatAnswer
  context: ChatContext
  onAsk: (question: string) => void
  disabled: boolean
  previousCollect?: Collect | null
  onOpenSimulation?: () => void
}) {
  const sources = response.sources ?? []
  const simulate = (response.actions ?? []).filter((action) => action.type === 'OPEN_SIMULATION')
  // 버튼을 붙일지는 서버가 정한다(되묻기에는 보내지 않고, 챗봇이 계산하지 못하는 비율 카드에는 보낸다).
  // 화면은 그래프가 왔는데 그릴 수 없을 때만 거둔다 — 보이지 않는 결과로 가는 버튼을 막는다.
  const charted =
    response.chart == null ||
    drawableChart(response.chart) ||
    drawableStartChart(response.chart) ||
    drawableAreaChart(response.chart)
  return (
    <Bubble wide>
      {/* 대화로 모은 조건 (Spec 2026-09-27 화면 3). collect 없는 옛 응답은 카드 없음. */}
      {response.collect && <CollectCard collect={response.collect} previous={previousCollect} />}
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
        {sources.map((source) => (
          <span
            key={source.sourceId}
            style={{
              padding: '3px 8px',
              background: 'var(--white)',
              border: '1px solid var(--line)',
              font: 'var(--fw-bold) 10px/1.5 var(--font-ui)',
              color: 'var(--text-muted)',
            }}
          >
            {source.label}
          </span>
        ))}
      </div>
      <span style={body}>
        {response.answerStatus === 'VERIFIED' && response.answer
          ? response.answer
          : response.notice ||
            (response.answerStatus === 'DISCARDED'
              ? '답변을 근거와 확인할 수 없어 표시하지 않습니다.'
              : '지금은 AI 설명을 제공할 수 없습니다. 확인된 근거만 표시합니다.')}
      </span>
      {/* 답변이 실제로 인용한 수치를 먼저 보이고 나머지를 접는다 (S15P21A308-454).
          조회한 것을 모두 그리면 "이번 달 남는 돈 얼마야" 에 최저 잔액·안전마진까지
          카드로 떠서 무엇이 답이고 무엇이 곁다리인지 알 수 없다.
          인용 표시가 하나도 없으면(폐기된 답변 등) 예전처럼 전부 보인다. */}
      {response.metrics?.length > 0 && <MetricTable metrics={response.metrics} sources={sources} />}
      {/* 가정 계산 그래프 (Spec 2026-09-26 §E). 문장이 폐기돼도 Engine 값이라 그대로 그린다. */}
      {drawableChart(response.chart) && (
        <WhatIfChart chart={response.chart} startMonth={planStart(simulate[0]?.payload)} />
      )}
      {drawableStartChart(response.chart) && <StartMonthChart chart={response.chart} />}
      {/* 상권 인사이트 3종 (Spec 2026-09-27 화면 2). 값은 차트 배열·지표 그대로다. */}
      {drawableAreaRanking(response.chart) && (
        <AreaRankingChart chart={response.chart} metrics={response.metrics ?? []} />
      )}
      {drawableAreaTrend(response.chart) && (
        <AreaTrendChart chart={response.chart} metrics={response.metrics ?? []} />
      )}
      {drawableAreaExpansion(response.chart) && (
        <AreaExpansionChart chart={response.chart} metrics={response.metrics ?? []} />
      )}
      {/* 되묻기에는 서버가 버튼을 보내지 않는다 (Spec 2026-09-26-chat-demo-polish-2 8). */}
      {charted &&
        simulate.map((action, index) => (
          <div key={index} style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
            {/* 화면 메모리에 조건을 담고 이동할 뿐이다. 챗봇은 카드를 저장하지 않는다 —
                시뮬레이션 화면이 조건을 채우고, 저장은 사장님이 "다음" 을 눌러야 한다 (FR-AI-020). */}
            <button
              type="button"
              onClick={() => {
                setChatHandoff(action.payload)
                window.location.hash = 'sim-pick'
                // 패널은 닫고 대화는 남긴다 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 2).
                onOpenSimulation?.()
              }}
              style={{
                ...textButton,
                alignSelf: 'flex-start',
                padding: '10px 14px',
                background: 'var(--ink-900)',
                border: '1px solid var(--ink-900)',
                color: 'var(--white)',
              }}
            >
              이 조건 그대로 시뮬레이션 열기 <span aria-hidden="true">›</span>
            </button>
            <span style={small}>
              {draftSummary(action)} — 시뮬레이션 화면에 채워 둘게요. 확인하고 저장은 사장님이 해 주세요. 챗봇은
              저장하지 않아요.
            </span>
          </div>
        ))}
      {(response.links ?? []).map((link) => {
        const href = resultLinkHref(link)
        return href ? (
          <a
            key={`${link.type}-${link.resultId}`}
            href={href}
            // 새로고침 없이 결과로 간다 — 대화가 남는다. 새 탭 열기(가운데·Ctrl 클릭)는 그대로 둔다.
            onClick={(event) => {
              if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
              event.preventDefault()
              openResult(link.resultId)
              onOpenSimulation?.()
            }}
            style={{ ...textButton, alignSelf: 'flex-start', textDecoration: 'none' }}
          >
            {link.label || '결과 자세히 보기'} ›
          </a>
        ) : null
      })}
      <span style={small}>
        질문 기준 · {dateTime(context.basis.asOf)}
        {/* 계획은 사용자가 지목하지 않아도 AI-14 가 기준 계획을 고른다. 어느 계획인지
            보이지 않으면 다른 계획의 숫자를 자기 것으로 읽는다 — 자동 선택을
            허용하는 조건이 이 표시다 (S15P21A308-451). */}
        {context.scenario ? ` · 계획 「${context.scenario.name}」` : ''}
      </span>
      {(sources.length > 0 || context.basis.stale) && (
        <details style={small}>
          <summary style={{ cursor: 'pointer' }}>근거와 출처 확인</summary>
          {/* 기준이 최신이 아니라는 표시는 근거 상세에만 둔다 (Spec 2026-09-26-chat-demo-polish-2 7). */}
          {context.basis.stale && (
            <div style={{ marginTop: 6 }}>최근 자료가 아직 반영되지 않은 기준일 수 있어요.</div>
          )}
          {sources.map((source) => (
            <div key={source.sourceId} style={{ marginTop: 6 }}>
              <span>
                {source.type === 'STORE'
                  ? '내 가게'
                  : source.type === 'PLAN'
                    ? '저장 계획'
                    : '외부 자료'}{' '}
                · {source.label}
              </span>
              {source.reference?.version != null && (
                <span> · 기준 버전 {source.reference.version}</span>
              )}
              {externalEvidence(source) && <div>{externalEvidence(source)}</div>}
              <SourceLink source={source} />
            </div>
          ))}
        </details>
      )}
      {(response.warnings ?? []).map((warning, index) => (
        <span key={`${warning.code}-${index}`} style={small}>
          {warningMessages[warning.code] ?? '자료 일부를 확인할 수 없습니다.'}
          {warning.retryable ? ' 다시 질문할 수 있습니다.' : ''}
        </span>
      ))}
      {(response.limitations ?? []).map((limit, index) => (
        <span key={index} style={small}>
          {limit}
        </span>
      ))}
      {response.followUpQuestions?.length > 0 && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span style={{ ...small, fontSize: 10 }}>이어서 물어보기</span>
          {response.followUpQuestions.map((question, index) => (
            <button
              type="button"
              key={index}
              disabled={disabled || question.length > 1000}
              onClick={() => onAsk(question)}
              style={{
                ...textButton,
                display: 'flex',
                alignItems: 'center',
                gap: 8,
                padding: '11px 14px',
                textAlign: 'left',
              }}
            >
              <span style={{ flex: 1, minWidth: 0 }}>{question}</span>
              <span style={{ color: 'var(--brand)' }}>›</span>
            </button>
          ))}
        </div>
      )}
    </Bubble>
  )
}

/**
 * The original AiChat layout, with API data replacing prepared answers (FE-024).
 *
 * @param active           패널이 보이는가. 닫혀 있다가 다시 열리면 질문 기준을 새로 받는다 — 닫힌 사이에
 *                         계획을 저장했으면 그 계획을 물어볼 수 있어야 한다. 대화는 그대로다.
 * @param onOpenSimulation "이 조건 그대로 시뮬레이션 열기" 뒤 — 패널이 스스로 닫는다
 */
export function PrototypeAiChat({
  active = true,
  onOpenSimulation,
}: {
  active?: boolean
  onOpenSimulation?: () => void
} = {}) {
  const chat = useAiChat()
  const [text, setText] = useState('')
  const [inputScope, setInputScope] = useState(chat.scopeId)
  const feedRef = useRef<HTMLDivElement>(null)
  const [categoryNotice, setCategoryNotice] = useState<string | null>(null)
  const scrollToQuestion = useRef(false)
  if (inputScope !== chat.scopeId) {
    setInputScope(chat.scopeId)
    setText('')
    setCategoryNotice(null)
  }
  const wasActive = useRef(active)
  useEffect(() => {
    if (active && !wasActive.current && !chat.pending && chat.canRetryContext) void chat.retryContext()
    wasActive.current = active
  }, [active, chat])
  useEffect(() => {
    // Answers never pull readers away from earlier turns in the page transcript.
    if (scrollToQuestion.current) {
      feedRef.current?.lastElementChild?.scrollIntoView?.({ block: 'nearest', behavior: 'smooth' })
      scrollToQuestion.current = false
    }
  }, [chat.messages.length])
  const ask = (question: string) => {
    if (chat.send(question)) {
      scrollToQuestion.current = true
      setText('')
      setCategoryNotice(null)
    }
  }
  // 서버 추천 질문은 달을 "2026-08" 로 적는다. 사장님 말로 "8월"(다른 해면 "2025년 8월")로 바꿔 보여주고 보낸다.
  const thisYear = new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' }).slice(0, 4)
  const suggestions = (chat.context?.suggestedQuestions ?? []).map((q) =>
    q.replace(/^(\d{4})-(\d{2}) /, (_, year: string, month: string) =>
      `${year === thisYear ? '' : `${year}년 `}${Number(month)}월 `,
    ),
  )
  const areaReady = !!chat.context?.externalSourcesAvailable
  const areaNotice =
    chat.context?.capabilities?.find((c) => c.code === 'COMMERCIAL_AREA_READ')?.reasonCode ===
    'NO_DATA_AVAILABLE'
      ? areaPreparingNotice
      : externalNotice
  // 탭 없이 한 화면에 내 가게 · 미리 계산해 보기 · 우리 동네를 함께 둔다 — 탭은 추천 묶음만 바꿀 뿐
  // 챗봇은 탭과 무관하게 답했다 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 1).
  const serverArea = suggestions.filter((q) => areaSuggestion.test(q))
  // 서버 추천을 먼저 두고, 순위·추세·2호점 중 서버가 다루지 않은 주제는 고정 질문으로 채운다 —
  // 서버는 1~2개(순위·평균 비교)만 주므로 그대로 두면 추세·2호점이 첫 화면에서 빠진다.
  const areaAsks = [
    ...serverArea,
    ...areaQuestions.filter((_, i) => !serverArea.some((s) => areaTopics[i]!.test(s))),
  ]
  const categories = [
    {
      title: '매출과 남는 돈',
      icon: 'money',
      question:
        suggestions.find(
          (q) =>
            /매출|순현금흐름|남는 돈/.test(q) && !/계획|「|재료비|지출|비용|정산|입금/.test(q),
        ) ?? '최근 매출과 남는 돈은 얼마야?',
      note: '현재 질의 범위에서 추천된 질문이 없습니다.',
    },
    {
      title: '지출 구조',
      icon: 'box',
      question:
        suggestions.find((q) => /재료비|지출|비용/.test(q)) ?? '최근 지출에서 가장 큰 비용은 뭐야?',
      note: '현재 질의 범위에서 추천된 질문이 없습니다.',
    },
    {
      title: '정산과 입금',
      icon: 'store',
      question:
        suggestions.find((q) => /정산|입금/.test(q)) ?? '확인할 수 있는 정산과 입금 내역을 알려줘.',
      note: '정산·입금에 대한 추천 질문이 아직 제공되지 않습니다.',
    },
    {
      title: '내가 세운 계획',
      icon: 'bolt',
      // AI-14 가 기준 계획을 골라 주므로 이제 물어볼 수 있다 (S15P21A308-451).
      // 계획이 하나도 없으면 scenario 가 null 이고, 그때는 예전처럼 비활성이다.
      question: chat.context?.scenario ? '지금 저장해둔 계획대로 가면 안전해?' : undefined,
      note: planNotice,
    },
  ]
  const disabled = !chat.ready || chat.pending
  return (
    <div
      style={{
        flex: 1,
        minWidth: 0,
        minHeight: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 16,
      }}
    >
      <div
        ref={feedRef}
        role="log"
        aria-label="AI 대화"
        aria-relevant="additions"
        style={{
          flex: '1 1 0',
          minHeight: 0,
          overflowY: 'auto',
          // 패널 안 스크롤이 끝에 닿아도 뒤 화면을 끌고 가지 않는다.
          overscrollBehavior: 'contain',
          display: 'flex',
          flexDirection: 'column',
          gap: 16,
          paddingRight: 6,
        }}
      >
        <Bubble wide>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
            <span
              style={{
                font: '700 19px/1.5 var(--font-ui)',
                color: 'var(--text-title)',
                letterSpacing: '-.01em',
              }}
            >
              안녕하세요, 앞서가게예요.
            </span>
            <span style={{ ...body, lineHeight: 1.75, color: 'var(--text-muted)' }}>
              선택한 가게의 확인된 자료를 근거로 답해드려요. 아래에서 궁금한 주제를 고르거나, 직접
              물어보셔도 돼요.
            </span>
          </div>
          <div role="group" aria-label="내 가게" style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            <span style={groupTitle}>내 가게</span>
            <div style={tileGrid}>
              {categories.map((category) => (
                <button
                  key={category.title}
                  type="button"
                  disabled={!!category.question && disabled}
                  onClick={() => {
                    if (category.question) ask(category.question)
                    else setCategoryNotice(category.note)
                  }}
                  style={{
                    all: 'unset',
                    cursor: category.question && disabled ? 'not-allowed' : 'pointer',
                    boxSizing: 'border-box',
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 6,
                    padding: '12px 12px 11px',
                    background: 'var(--white)',
                    border: '1px solid var(--line)',
                  }}
                >
                  <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                    <span
                      style={{ display: 'inline-flex', flex: '0 0 auto', color: 'var(--brand)' }}
                    >
                      {prototypeWindow.lineIcon(category.icon, 17)}
                    </span>
                    <span
                      style={{
                        font: 'var(--fw-bold) var(--fs-sm)/1.35 var(--font-ui)',
                        color: 'var(--text-title)',
                        textWrap: 'pretty',
                      }}
                    >
                      {category.title}
                    </span>
                  </span>
                  <span style={{ ...small, lineHeight: 1.5, textWrap: 'pretty' }}>
                    {category.question ?? category.note}
                  </span>
                </button>
              ))}
            </div>
            {categoryNotice && (
              <p
                role="status"
                style={{
                  ...body,
                  margin: 0,
                  padding: '12px 14px',
                  background: 'var(--white)',
                  borderLeft: '3px solid var(--brand)',
                }}
              >
                {categoryNotice}
              </p>
            )}
          </div>
          {/* 가게 자료가 준비됐을 때만 보인다 — 자료 없이 계산 질문을 권하지 않는다. */}
          {chat.context && (
            <div
              role="group"
              aria-label="미리 계산해 보기"
              style={{ display: 'flex', flexDirection: 'column', gap: 6 }}
            >
              <span style={groupTitle}>미리 계산해 보기</span>
              <div style={questionList}>
                {whatIfQuestions.map((question) => (
                  <button
                    key={question}
                    type="button"
                    disabled={disabled}
                    onClick={() => ask(question)}
                    style={questionButton}
                  >
                    {question}
                  </button>
                ))}
              </div>
            </div>
          )}
          {/* 상권 질문은 자료를 쓸 수 있을 때만 권한다. 아니면 그 칸에 까닭만 적는다 (Spec 2026-09-26 D). */}
          {chat.context && (
            <div
              role="group"
              aria-label="우리 동네"
              style={{ display: 'flex', flexDirection: 'column', gap: 6 }}
            >
              <span style={groupTitle}>우리 동네</span>
              {areaReady ? (
                <>
                  <div style={questionList}>
                    {areaAsks.map((question) => (
                      <button
                        key={question}
                        type="button"
                        disabled={disabled || question.length > 1000}
                        onClick={() => ask(question)}
                        style={questionButton}
                      >
                        {question}
                      </button>
                    ))}
                  </div>
                  <span style={small}>서울 상권 자료로 우리 동네 같은 업종과 비교해 답합니다.</span>
                </>
              ) : (
                <span
                  style={{
                    ...small,
                    padding: '10px 12px',
                    background: 'var(--white)',
                    border: '1px dashed var(--line-strong)',
                  }}
                >
                  {areaNotice}
                </span>
              )}
            </div>
          )}
          {chat.loading && (
            <span role="status" style={small}>
              질문에 사용할 가게 자료를 확인하고 있습니다.
            </span>
          )}
          {chat.context && <span style={small}>{analysisBasis(chat.context.basis.asOf)}</span>}
        </Bubble>
        {chat.messages.map((message, index) =>
          message.kind === 'user' ? (
            <Bubble mine key={index}>
              <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.5 var(--font-ui)' }}>
                {message.content}
              </span>
            </Bubble>
          ) : (
            <Answer
              key={index}
              response={message.response}
              context={message.context}
              onAsk={ask}
              disabled={disabled}
              previousCollect={previousCollect(chat.messages, index)}
              onOpenSimulation={onOpenSimulation}
            />
          ),
        )}
        {chat.pending && (
          <Bubble>
            {/* 경과 시간 기준 단계 문구 (Spec 2026-09-26 C). 답이 오면 이 말풍선째 내려간다. */}
            <PendingSteps
              question={chat.messages.findLast((message) => message.kind === 'user')?.content ?? ''}
            />
          </Bubble>
        )}
        {chat.failure && (
          <Bubble wide>
            <div role="alert" style={body}>
              {chat.failure.message}
            </div>
            {chat.failure.retryable && (
              <button
                type="button"
                disabled={disabled}
                onClick={() => chat.retry()}
                style={textButton}
              >
                질문 다시 보내기
              </button>
            )}
          </Bubble>
        )}
      </div>
      <div style={{ display: 'flex', flexDirection: 'column', flexShrink: 0, marginTop: 'auto', gap: 8 }}>
        {/* 대화 지우기는 안내 줄 오른쪽에 둔다 — 좁은 패널에서 입력 줄이 두 줄로 깨지지 않게. */}
        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
          <span style={{ ...small, flex: 1, minWidth: 0 }}>{retentionNotice}</span>
          {chat.messages.length > 0 && (
            <button
              type="button"
              onClick={() => {
                chat.clear()
                setText('')
              }}
              style={{ ...textButton, flexShrink: 0, padding: '5px 9px', font: 'var(--fw-bold) 11px/1.4 var(--font-ui)' }}
            >
              대화 지우기
            </button>
          )}
        </div>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          <input
            aria-label="AI에게 질문"
            value={text}
            onChange={(event) => setText(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter' && !event.nativeEvent.isComposing) ask(text)
            }}
            placeholder={
              chat.notice
                ? '가게 자료를 확인한 뒤 질문할 수 있어요.'
                : '예: 이번 달 남는 돈이 얼마야?'
            }
            title={chat.notice ?? undefined}
            aria-description={chat.notice ?? undefined}
            style={{
              all: 'unset',
              boxSizing: 'border-box',
              flex: 1,
              minWidth: 180,
              padding: '15px 18px',
              background: 'var(--white)',
              border: '1px solid var(--line-strong)',
              font: 'var(--fw-regular) var(--fs-body)/1.4 var(--font-ui)',
              color: 'var(--text-title)',
            }}
          />
          {/* 선택형 음성 입력 (Spec 2026-09-26 D). 입력창만 채우고 보내지 않는다. 가게가 바뀌면 새로 연다. */}
          <VoiceInputButton key={chat.scopeId} value={text} onChange={setText} disabled={chat.pending} />
          {chat.notice && chat.canRetryContext && (
            <button
              type="button"
              aria-label="가게 자료 다시 확인"
              title={chat.notice}
              onClick={() => void chat.retryContext()}
              disabled={chat.loading}
              style={{ ...textButton, padding: '0 10px' }}
            >
              <span aria-hidden="true">↻</span>
            </button>
          )}
          <DS.Button
            variant="primary"
            size="lg"
            disabled={disabled || !text.trim() || text.trim().length > 1000}
            onClick={() => ask(text)}
          >
            물어보기
          </DS.Button>
          {text.trim().length > 1000 && (
            <span role="alert" style={{ ...small, flexBasis: '100%' }}>
              질문은 1,000자까지 보낼 수 있습니다.
            </span>
          )}
        </div>
      </div>
    </div>
  )
}
