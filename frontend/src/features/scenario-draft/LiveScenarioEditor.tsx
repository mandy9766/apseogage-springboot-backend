import { useRecommendations } from './useRecommendations'
import { storedEffectBands } from '@/features/card-effect/storedEffects'
import { LiveCardEffects } from '@/features/card-effect/LiveCardEffects'
import { readRippleBasis } from '@/features/card-effect/rippleBasis'
import { SimulationExecution } from '@/features/job-status/SimulationExecution'
import { createSimulationBinding } from './simulationBinding'
import { checkedEditorPreview } from './editorPreview'
import {
  placementChanges,
  recommendationPlacementChanges,
  placementSignature,
  placementVersionsKey,
  readPlacementVersions,
  writePlacementVersions,
  type PlacementLayout,
} from './livePlacementInput'
import type { Memo } from './layoutHistory'
import { useEffect, useRef, useState } from 'react'
import './draft.css'
import { directInputValue } from './editorInput'
import { twinApi } from '@/features/twin/api'
import { ApiError } from '@/shared/api'
import type { Baseline } from '@/features/twin/model'
import { planningMonths } from './planningMonths'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
import type { PublicCardPreset } from '@/features/card-library/publicCatalog'
import { createCard10Classifier, publicPresetDisplay, usePublicCardCatalog } from '@/features/card-library'
import { chatHandoffItems, peekChatHandoff, takeChatHandoff, type ChatHandoff, type ChatHandoffItem } from './chatHandoff'
import type { TwinScope } from '@/features/twin/model'
import { useLiveScenario } from './useLiveScenario'
import type { customCardInput } from './customCardInput'
import type { EditorCard } from './scenarioEditorApi'
import { scenarioEditorApi, type EditorScenario } from './scenarioEditorApi'
import { openResult } from '@/features/result-comparison/openResult'
import {
  cardCreateInput,
  timelineInput,
  operatingPolicyInput,
  type DatedPlans,
} from './editorInput'

interface Props {
  view: string
  onGo: (view: string) => void
  scope: TwinScope
  twinVersion?: number
  simulationReady?: boolean
  months: string[]
  /**
   * 현재 Twin의 기본 예상. 초안이 다른 Twin을 참조하면 동결 기준을 별도로 조회한다.
   * (`S15P21A308-459` · `FR-TWIN-008`).
   */
  baseline?: Baseline | null
}
/** 넘겨받은 카드 중 카드 목록에 있는 것(presetId → 나가는 돈인지). */
type ChatPreset = { known: Map<string, boolean>; presets?: PublicCardPreset[] }
/** [AI가 이어서 진행] 단계 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 3). */
type AutoStep = 'cards' | 'when' | 'type' | 'place'
/** 단계마다 머물 수 있는 화면(다음 단계 화면까지). 그 밖으로 옮기면 사장님이 손으로 잇는 것이라 끈다. */
const AUTO_VIEWS: Record<AutoStep, string[]> = {
  cards: ['sim-pick', 'sim-when'],
  when: ['sim-when', 'sim-type'],
  type: ['sim-type', 'sim-place'],
  place: ['sim-place'],
}
const AUTO_STEPS: [AutoStep | 'result', string][] = [
  ['cards', '카드'],
  ['when', '기간'],
  ['type', '유형'],
  ['place', '배치'],
  ['result', '결과'],
]
const AUTO_MESSAGES: Record<AutoStep, string> = {
  cards: 'AI가 카드를 저장하고 있어요…',
  when: 'AI가 기간을 채우고 있어요…',
  type: '유형은 사장님이 골라 주세요.',
  place: 'AI가 배치를 찾고 결과를 열고 있어요…',
}
export function LiveScenarioEditor(props: Props) {
  return <ScopedEditor key={JSON.stringify(props.scope)} {...props} />
}
function ScopedEditor({
  view,
  onGo,
  scope,
  twinVersion,
  simulationReady,
  months: currentMonths,
  baseline,
}: Props) {
  const state = useLiveScenario(scope, twinVersion, true)
  const [calculationBasis, setCalculationBasis] = useState<{ scenarioId: string; twinVersion: number } | null>(null)
  const doc = state.draft && calculationBasis?.scenarioId === state.draft.scenarioId
    ? { ...state.draft, twinVersion: calculationBasis.twinVersion }
    : state.draft
  const recoveryAttempt = useRef<string | null>(null)
  const recoverBasis = async () => {
    if (!doc) return
    const identity = `${doc.scenarioId}:${doc.twinVersion}`
    if (recoveryAttempt.current === identity) return
    recoveryAttempt.current = identity
    try {
      const latestVersion = simulationReady && twinVersion && twinVersion > doc.twinVersion && baseline?.monthly?.length === 12
        ? twinVersion : (await twinApi.current(scope)).twinVersion
      if (!latestVersion || latestVersion <= doc.twinVersion) return
      const latest = latestVersion === twinVersion && baseline?.monthly?.length === 12
        ? baseline : await twinApi.baseline(scope, latestVersion)
      if (latest.monthly?.length !== 12) return
      setCalculationBasis({scenarioId:doc.scenarioId,twinVersion:latestVersion})
    } catch {
      // Preserve the original error; never invent a baseline.
    }
  }
  // 단계를 옮기면 이전 단계의 저장 실패 문구를 내린다. 이 컴포넌트는 scope 가 같으면
  // 리마운트되지 않아, 내리지 않으면 한 번의 실패가 모든 단계에 남는다.
  const dismiss = state.dismiss
  useEffect(() => {
    dismiss()
  }, [view, dismiss])
  const frozen = useQuery({
    queryKey: [
      'scenario-baseline',
      scope.userId,
      scope.businessId,
      scope.storeId,
      doc?.twinVersion,
    ],
    enabled: !!doc && doc.twinVersion !== twinVersion,
    retry: false,
    queryFn: ({ signal }) => twinApi.baseline(scope, doc!.twinVersion, signal),
  })
  const selectedBaseline =
    !doc || doc.twinVersion === twinVersion ? baseline : frozen.isError ? null : frozen.data
  const months = planningMonths(
    doc && doc.twinVersion !== twinVersion
      ? frozen.data?.monthly?.map((row) => row.month!) ?? []
      : currentMonths,
    selectedBaseline?.baseDate,
  )
  const [input, setInput] = useState<{ picked: string[]; amounts: Record<string, number> } | null>(
    null,
  )
  const [scheduleInput, setScheduleInput] = useState<{
    version: number
    plans: DatedPlans
    autos: Record<string, boolean>
  } | null>(null)
  const [policyInput, setPolicyInput] = useState<{
    version: number
    type: string
    percent: number
  } | null>(null)
  const [effectEditor, setEffectEditor] = useState<{
    card: EditorScenario['cards'][number]
    etag: string
    scenarioId: string
    twinVersion: number
  } | null>(null)
  const [inputError, setInputError] = useState<string | null>(null)
  // 챗봇이 넘긴 조건 (Spec 2026-09-27 화면 4). 렌더 중에는 보기만 하고 마운트 뒤 비운다 — 한 번만 쓴다.
  // 로컬 입력만 채운다. 저장은 사장님이 "다음" 을 눌러야 한다 (FR-AI-020).
  const [chatPick, setChatPick] = useState(() => validHandoff(peekChatHandoff()))
  const [chatWhen, setChatWhen] = useState(chatPick)
  useEffect(() => {
    takeChatHandoff()
  }, [])
  // 넘겨받은 카드가 카드 목록에 있는지·나가는 돈인지. 목록을 받아야 안다.
  const [chatPreset, setChatPreset] = useState<ChatPreset | null>(
    chatPick && !chatPick.some((item) => item.presetId) ? { known: new Map() } : null,
  )
  const addKeys = useRef(new Map<string, string>())
  const activeCards = doc?.cards.filter((c) => c.status !== 'INACTIVE') ?? []
  // BR-047: old repeated runs need explicit confirmation as candidate months.
  const legacySchedule = activeCards.some((card) => card.executionMonths.length > 1)
  const reviewSchedule = legacySchedule && ['sim-type', 'sim-place'].includes(view)
  useEffect(() => {
    if (reviewSchedule) onGo('sim-when')
  }, [reviewSchedule, onGo])
  // "이 조건 그대로" — 넘겨받은 카드만 고른 채로 연다. 이어 쓰는 초안에 예전 카드가 남아 있어도 더하지 않는다
  // (2026-09-27 리허설: 앞 리허설의 알바 채용이 섞여 3장이 됐다). 같은 프리셋 카드가 이미 있으면 그 카드를 쓴다.
  // 계획이 여럿이면(바구니) 목록에 있는 카드를 전부 고르고, 없는 카드는 건너뛴다 (Spec 2026-09-27-chat-plan-basket 화면 3).
  const chatKnown = (chatPick ?? []).filter((item) => item.presetId && chatPreset?.known.has(item.presetId))
  const chatMissed = (chatPick ?? []).filter((item) => !chatKnown.includes(item))
  const chatKey = (item: ChatHandoffItem) =>
    activeCards.find((c) => c.presetId === item.presetId)?.cardId ?? item.presetId!
  const chatKeys = chatKnown.map(chatKey)
  const storedPicked = activeCards.map((c) => c.cardId)
  const picked = input?.picked ?? (chatKeys.length ? chatKeys : storedPicked)
  const amounts =
    input?.amounts ??
    Object.fromEntries(
      activeCards.flatMap((c) => {
        const effect = c.effects.find((e) => e.effectRole === 'DIRECT' && ['KRW', 'RATE'].includes(e.valueUnit))
        return effect?.value != null
          ? [
              [
                c.cardId,
                (((
                  (effect.effectType.endsWith('_EXPENSE') || effect.effectType === 'EXPENSE_RATE_CHANGE')
                    ? effect.direction === 'INCREASE'
                    : effect.direction === 'DECREASE'
                )
                  ? -1
                  : 1) *
                  (effect.valueUnit === 'RATE' ? Number((effect.value * 100).toFixed(4)) : effect.value / 10000)),
              ],
            ]
          : []
      }),
    )
  // BR-047 — 허용 월이 12개월 전부면 맡긴 카드, 일부면 직접 고른 후보다. 저장된 후보를 넓히지 않는다.
  const autoAll = (c: (typeof activeCards)[number]) =>
    c.scheduleMode === 'AUTO_PLACED' && months.length > 0 && months.every((m) => c.allowedMonths.includes(m))
  const storedPlans = Object.fromEntries(
    activeCards.map((c) => [
      c.cardId,
      {
        starts: (c.executionMonths.length > 1 ? [...new Set([...c.executionMonths, ...c.allowedMonths])] : c.scheduleMode === 'AUTO_PLACED' && !autoAll(c) && c.allowedMonths.length
          ? c.allowedMonths
          : c.executionMonths
        )
          .map((m) => months.indexOf(m))
          .filter((i) => i >= 0),
        len: c.runDurationMonths ?? 1,
      },
    ]),
  )
  // 금액은 원 → 만원 단위만 바꾼다(엔진이 계산한 값 그대로). 부호는 화면 규칙(나가는 돈은 음수)을 따른다.
  const pickAmounts =
    !input && chatKnown.length
      ? {
          ...amounts,
          ...Object.fromEntries(
            chatKnown
              .filter((item) => item.amount != null)
              .map((item) => [
                chatKey(item),
                ((chatPreset?.known.get(item.presetId!) ? -1 : 1) * item.amount!) / 10000,
              ]),
          ),
        }
      : amounts
  // 넘겨받은 시작 달·기간은 그 카드가 저장된 뒤 시작 달 단계에서 채운다. 사장님이 고치면 그 값이 이긴다.
  const whenPlans = {
    ...storedPlans,
    ...Object.fromEntries(
      (chatWhen ?? []).flatMap((item) => {
        const chatCard = item.presetId ? activeCards.find((c) => c.presetId === item.presetId) : undefined
        const chatStart = chatCard && item.startMonth ? months.indexOf(item.startMonth) : -1
        if (!chatCard || chatStart < 0) return []
        return [
          [
            chatCard.cardId,
            {
              starts: [chatStart],
              // 기간을 말하지 않았으면 챗봇 계산과 같게 — 반복 카드는 계산 기간 끝까지.
              len:
                item.durationMonths ??
                (chatCard.effects.some((e) => e.effectType.startsWith('RECURRING'))
                  ? months.length - chatStart
                  : storedPlans[chatCard.cardId]!.len),
            },
          ],
        ]
      }),
    ),
  }
  const plans =
    doc && scheduleInput?.version === doc.scenarioVersion ? scheduleInput!.plans : whenPlans
  const labels = Object.fromEntries(activeCards.map((c) => [c.cardId, c.title]))
  const start = async () => {
    if (await state.begin()) onGo('sim-pick')
  }
  const createCustom = async (body: ReturnType<typeof customCardInput>, key: string) => {
    let created: EditorCard | null = null
    const ok = await state.save(async (initial, signal) => {
      const response = await scenarioEditorApi.addCard(
        scope,
        initial.scenarioId,
        initial.etag,
        body,
        key,
        signal,
      )
      const cardId = (response.data as { cardId?: string })?.cardId
      if (!cardId) throw Error('저장된 카드 식별자를 확인하지 못했어요.')
      const latest = await scenarioEditorApi.detail(scope, initial.scenarioId, signal)
      created = latest.cards.find((card) => card.cardId === cardId) ?? null
      if (!created) throw Error('저장된 카드를 확인하지 못했어요.')
    }, true)
    return ok ? created : null
  }
  const saveCards = async (
    selection: string[],
    values: Record<string, number>,
    presets: PublicCardPreset[],
  ) => {
    setInputError(null)
    setInput({ picked: selection, amounts: values })
    try {
      const ok = await state.save(async (initial, signal) => {
        const commands = selection.map((id) => {
          const existing = initial.cards.find((c) => c.presetId === id || c.cardId === id)
          const preset = presets.find((p) => p.presetId === id)
          if (existing) return { existing, value: values[id] }
          if (!preset) throw Error('카드 기준을 확인해 주세요.')
          return { body: cardCreateInput(preset, values[id]) }
        })
        let latest = initial
        for (const command of commands) {
          if ('body' in command) {
            const fingerprint = JSON.stringify(command.body)
            let key = addKeys.current.get(fingerprint)
            if (!key) {
              key = crypto.randomUUID()
              addKeys.current.set(fingerprint, key)
            }
            await scenarioEditorApi.addCard(
              scope,
              latest.scenarioId,
              latest.etag,
              command.body,
              key,
              signal,
            )
          } else if (command.existing) {
            const direct = command.existing.effects.find(e => e.effectRole === 'DIRECT')
            const value = directInputValue(direct?.valueUnit ?? '', command.value)
            await scenarioEditorApi.patchCard(
              scope,
              latest.scenarioId,
              command.existing.cardId,
              latest.etag,
              {
                status: 'READY',
                effects: command.existing.effects.map((effect) =>
                  effect.effectRole === 'DIRECT' && ['KRW', 'RATE'].includes(effect.valueUnit)
                    ? { ...effect, value, confirmedByUser: true }
                    : effect,
                ),
              },
              signal,
            )
          }
          latest = await scenarioEditorApi.detail(scope, latest.scenarioId, signal)
        }
        for (const card of latest.cards.filter(
          (c) =>
            c.status !== 'INACTIVE' &&
            !selection.includes(c.cardId) &&
            !selection.includes(c.presetId ?? c.cardId),
        )) {
          await scenarioEditorApi.patchCard(
            scope,
            latest.scenarioId,
            card.cardId,
            latest.etag,
            { status: 'INACTIVE' },
            signal,
          )
          latest = await scenarioEditorApi.detail(scope, latest.scenarioId, signal)
        }
      }, true)
      if (ok) {
        setInput(null)
        setChatPick(null)
        onGo('sim-when')
      }
      return ok
    } catch (error) {
      setInputError(error instanceof Error ? error.message : '입력값을 확인해 주세요.')
      return false
    }
  }
  const saveMonths = async (
    nextPlans: DatedPlans,
    autos: Record<string, boolean>,
  ) => {
    if (!doc) return false
    setInputError(null)
    try {
      // 배치 화면에서 잠근 카드의 일정을 여기서 바꾸면 새 조건이 옛 고정 자리를 대체한다 — 잠금을 풀고
      // 저장한다. 바꾸지 않은 잠긴 카드는 CARD-07 에 싣지 않아 그 자리를 지킨다 (Spec 2026-09-25 F-12, OQ-063).
      const changed = (card: (typeof activeCards)[number]) =>
        card.executionMonths.length > 1 ||
        JSON.stringify(nextPlans[card.cardId]) !== JSON.stringify(storedPlans[card.cardId]) ||
        !!autos[card.cardId] !== autoAll(card)
      const kept = new Set(activeCards.filter((c) => c.locked && !changed(c)).map((c) => c.cardId))
      const moves = Object.fromEntries(Object.entries(nextPlans).filter(([id]) => !kept.has(id)))
      timelineInput(doc, months, moves, autos)
      const ok = await state.save(async (initial, signal) => {
        let latest = initial
        // Confirm each direct effect's duration together with the explicit schedule choice.
        for (const card of activeCards) {
          const plan = moves[card.cardId]
          if (!plan) continue
          await scenarioEditorApi.patchCard(
            scope,
            latest.scenarioId,
            card.cardId,
            latest.etag,
            {
              effects: card.effects.map((effect) =>
                effect.effectRole === 'DIRECT'
                  ? { ...effect, durationMonths: plan.len, confirmedByUser: true }
                  : effect,
              ),
              // 잠금만 풀면 서버가 옛 자리로 일정을 검사한다 — 새 일정을 함께 실어 푼다.
              ...(card.locked
                ? (({ cardId: _id, ...schedule }) => ({ ...schedule, locked: false }))(
                    timelineInput(latest, months, { [card.cardId]: plan }, autos).moves[0]!,
                  )
                : {}),
            },
            signal,
          )
          latest = await scenarioEditorApi.detail(scope, latest.scenarioId, signal)
        }
        return scenarioEditorApi.timeline(
          scope,
          latest.scenarioId,
          timelineInput(latest, months, moves, autos),
          signal,
        )
      })
      if (ok) {
        setChatWhen(null)
        onGo('sim-type')
      }
      return ok
    } catch (error) {
      setInputError(error instanceof Error ? error.message : '시작 연월을 확인해 주세요.')
      return false
    }
  }
  const savePolicy = async (type: string, percent: number) => {
    if (!doc) return false
    const policy = operatingPolicyInput(type, percent)
    const ok = await state.save((current, signal) =>
      scenarioEditorApi.timeline(
        scope,
        current.scenarioId,
        { expectedScenarioVersion: current.scenarioVersion, operatingPolicy: policy, moves: [] },
        signal,
      ),
    )
    if (ok) onGo('sim-place')
    return ok
  }
  const whenAutos =
    doc && scheduleInput?.version === doc.scenarioVersion
      ? scheduleInput.autos
      : Object.fromEntries(activeCards.map((c) => [c.cardId, autoAll(c)]))
  // [AI가 이어서 진행] — 사장님이 누른 뒤에만 기존 단계 함수를 차례로 부른다 (FR-AI-020). 유형·유보 비율은
  // 사장님이 고른다 — 유형 단계에서 멈춘다 (BR-046). 메모리에만 둔다: 새로고침·가게 전환(리마운트)이면 끝난다.
  const [auto, setAuto] = useState<{ step: AutoStep; stoppedAt?: string } | null>(null)
  // 한 번의 진행에서 단계마다 한 번만 부른다(StrictMode 이중 효과·다시 그리기). id 가 바뀌면 늦은 응답을 버린다.
  const autoRun = useRef({ id: 0, done: new Set<AutoStep>() })
  const autoRunning = !!auto && !auto.stoppedAt
  const runAuto = async () => {
    if (!chatPreset?.presets || autoRunning || state.busy) return
    const id = ++autoRun.current.id
    autoRun.current.done = new Set(['cards'])
    setAuto({ step: 'cards' })
    // 카드 고르기 화면이 "다음" 에 넘기는 값과 같다 — 화면에 채워진(사장님이 고친) 선택·금액.
    const ok = await saveCards(picked, pickAmounts, chatPreset.presets)
    if (autoRun.current.id === id) setAuto(ok ? { step: 'when' } : { step: 'cards', stoppedAt: 'sim-pick' })
  }
  const stopAuto = () => {
    autoRun.current.id++
    setAuto((value) => value && { ...value, stoppedAt: view })
  }
  // 사장님이 다른 화면으로 옮기면(손으로 잇기) 끈다. 멈춘 안내는 그 화면에서만 둔다.
  useEffect(() => {
    if (auto && (auto.stoppedAt ? auto.stoppedAt !== view : !AUTO_VIEWS[auto.step].includes(view))) setAuto(null)
  }, [auto, view])
  // 기간 — 챗봇이 모은 시작 달·기간이 채워진 화면 값 그대로 "카드 배치하러 가기" 와 같은 saveMonths 를 부른다.
  const autoWhen = () => {
    if (autoRun.current.done.has('when')) return
    autoRun.current.done.add('when')
    const id = autoRun.current.id
    if (frozen.isError) {
      setAuto({ step: 'when', stoppedAt: 'sim-when' })
      return
    }
    void saveMonths(plans, whenAutos).then((ok) => {
      if (autoRun.current.id === id) setAuto(ok ? { step: 'type' } : { step: 'when', stoppedAt: 'sim-when' })
    })
  }
  // 유형 — 사장님이 저장해야 잇는다 (BR-046).
  const saveType = async (type: string, percent: number) => {
    if (await savePolicy(type, percent))
      setAuto((value) => (value && !value.stoppedAt && value.step === 'type' ? { step: 'place' } : value))
  }
  const Button = prototypeWindow.DS.Button
  let content
  if (view === 'sim-intro')
    content = <prototypeWindow.SimIntro onNext={() => onGo('sim-pick')} onSkip={() => onGo('sim-pick')} />
  else if (view === 'sim-pick' && !state.loading && chatPick && !chatPreset)
    // 카드 고르기 화면은 첫 값으로만 선택을 받는다 — 넘겨받은 카드를 확인한 뒤에 연다.
    content = (
      <ChatPresetLookup userId={scope.userId} items={chatPick} onResolved={setChatPreset} />
    )
  else if (view === 'sim-pick' && !state.loading)
    content = (
      <>
      {chatPick && (
        <div
          style={{
            display: 'flex',
            flexDirection: 'column',
            gap: 10,
            padding: '12px 16px',
            background: 'var(--white)',
            borderLeft: '3px solid var(--brand)',
            boxShadow: 'inset 0 0 0 1px var(--line)',
          }}
        >
          <p
            role="status"
            data-testid="chat-handoff-banner"
            style={{
              margin: 0,
              font: 'var(--fw-bold) var(--fs-sm)/1.6 var(--font-ui)',
              color: 'var(--text-title)',
            }}
          >
            {chatKeys.length
              ? '대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요.'
              : `대화에서 말한 ${missedTitles(chatMissed, '')}카드를 목록에서 찾지 못했어요. 카드를 직접 골라 주세요.`}
          </p>
          {chatKeys.length > 0 && chatMissed.length > 0 && (
            <p
              data-testid="chat-handoff-missed"
              style={{ margin: 0, font: 'var(--fw-medium) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-body)' }}
            >
              {`대화에서 말한 ${missedTitles(chatMissed, '일부 ')}카드는 목록에서 찾지 못했어요. 직접 골라 주세요.`}
            </p>
          )}
          {chatKeys.length > 0 && chatPreset?.presets && (
            <span className="sim-autopilot-offer">
              <Button variant="primary" size="sm" disabled={state.busy || autoRunning} onClick={() => void runAuto()}>
                AI가 이어서 진행
              </Button>
              <span>카드·기간을 저장하고 결과까지 이어서 진행해요. 유형은 사장님이 골라 주세요.</span>
            </span>
          )}
        </div>
      )}
      <prototypeWindow.SimPick
        persistenceEnabled
        onCreateCustom={createCustom}
        existingCards={doc?.cards ?? []}
        saving={state.busy || state.loading}
        recommendationContext={doc ? { businessId: scope.businessId, storeId: scope.storeId, twinVersion: doc.twinVersion } : null}
        classifier={twinVersion ? createCard10Classifier({ businessId: scope.businessId, storeId: scope.storeId, twinVersion: doc?.twinVersion ?? twinVersion }) : undefined}
        picked={picked}
        amounts={pickAmounts}
        onDraftChange={(p: string[], a: Record<string, number>) => setInput({ picked: p, amounts: a })}
        onNext={saveCards}
        onBack={() => onGo('sim-intro')}
      />
      </>
    )
  else if (state.loading) content = <p role="status">저장된 초안을 불러오는 중이에요.</p>
  else if (!doc)
    content = (
        <div>
          <p>선택한 가게에 편집 중인 계획이 없어요.</p>
          <Button onClick={start} disabled={state.busy || !!state.error}>
            계획 시작
          </Button>
        </div>
      )
  else if (view === 'sim-when' && !months.length)
    content = (
      <p role={frozen.isError ? 'alert' : 'status'}>
        초안이 기준으로 삼은 예상 기간을 확인하고 있어요.
        {frozen.isError && (
          <Button variant="secondary" size="sm" onClick={() => void frozen.refetch()}>
            다시 시도
          </Button>
        )}
      </p>
    )
  else if (view === 'sim-when' || reviewSchedule)
    content = (
      <>
      <prototypeWindow.SimWhen
        key={`${doc.scenarioId}:when`}
        saving={state.busy}
        picked={activeCards.map((c) => c.cardId)}
        plans={plans}
        autos={whenAutos}
        onDraftChange={(_sp: unknown, auto: Record<string, boolean>, pl: DatedPlans) =>
          setScheduleInput({ version: doc.scenarioVersion, plans: pl, autos: auto })
        }
        liveMonths={months}
        cardLabels={labels}
        onNext={(_sp: unknown, auto: Record<string, boolean>, pl: DatedPlans) =>
          saveMonths(pl, auto)
        }
        onBack={() => onGo('sim-pick')}
      />
      </>
    )
  else if (view === 'sim-type')
    content = (
      <prototypeWindow.SimType
        liveMonths={months}
        saving={state.busy}
        value={
          policyInput?.version === doc.scenarioVersion
            ? policyInput.type
            : doc.operatingPolicy?.profileType === 'MAX_REVENUE'
              ? 'MAX_REVENUE'
              : 'KEEP_RESERVE'
        }
        onDraftChange={(type: string, percent: number) =>
          setPolicyInput({ version: doc.scenarioVersion, type, percent })
        }
        pct={
          policyInput?.version === doc.scenarioVersion
            ? policyInput.percent
            : doc.operatingPolicy?.reserveRatio == null
              ? 30
              : doc.operatingPolicy.reserveRatio * 100
        }
        onNext={saveType}
        onBack={() => onGo('sim-when')}
      />
    )
  else
    content = (
      <LivePlacement
        key={`${doc.scenarioId}:${doc.twinVersion}`}
        onEditEffects={(id) => {
          const card = doc.cards.find((card) => card.cardId === id)
          if (card)
            setEffectEditor({
              card,
              etag: doc.etag,
              scenarioId: doc.scenarioId,
              twinVersion: doc.twinVersion,
            })
        }}
        scope={scope}
        draft={doc}
        fallbackMonths={months}
        amounts={amounts}
        state={state}
        onSchedule={() => onGo('sim-when')}
        onUseLatest={() => void recoverBasis()}
        onCheckData={() => onGo('first-flow')}
        onBack={() => onGo('sim-type')}
        autoStart={autoRunning && auto.step === 'place'}
        onAutoDone={(ok) => setAuto(ok ? null : { step: 'place', stoppedAt: 'sim-place' })}
      />
    )
  return (
    <div
      className="live-scenario-editor"
      style={{
        display: 'flex',
        flexDirection: 'column',
        flex: 1,
        minWidth: 0,
        width: '100%',
        gap: 16,
      }}
    >
      {doc && <span className="prototype-sr-only">{doc.name} · 저장된 초안</span>}
      <StartWhenReady
        ready={
          autoRunning &&
          auto.step === 'when' &&
          view === 'sim-when' &&
          !!doc &&
          !state.busy &&
          (months.length > 0 || frozen.isError)
        }
        start={autoWhen}
      />
      {autoRunning && (
        <div className="sim-autopilot-strip" role="region" aria-label="AI 자동 진행">
          <ol>
            {AUTO_STEPS.map(([key, label], i) => {
              const at = AUTO_STEPS.findIndex(([step]) => step === auto.step)
              return (
                <li key={key} data-state={i < at ? 'done' : i === at ? 'current' : 'todo'} aria-current={i === at ? 'step' : undefined}>
                  {label}
                  {i < at ? ' ✓' : key === 'type' ? ' (사장님 선택)' : i === at ? ' (진행 중…)' : ''}
                </li>
              )
            })}
          </ol>
          <span role="status">{AUTO_MESSAGES[auto.step]}</span>
          <Button variant="secondary" size="sm" onClick={stopAuto}>
            멈추기
          </Button>
        </div>
      )}
      {autoRunning && auto.step === 'type' && view === 'sim-type' && (
        <p className="sim-autopilot-callout" role="status">
          유형과 유보 비율을 골라 주세요. 고르면 이어서 진행해요.
        </p>
      )}
      {auto?.stoppedAt === view && (
        <p className="sim-autopilot-stopped" role="status">
          자동 진행을 멈췄어요. 이 화면에서 이어서 진행해 주세요.
        </p>
      )}
      {content}
      {effectEditor && (
        <LiveCardEffects
          key={effectEditor.card.cardId}
          card={effectEditor.card}
          months={months}
          scope={scope}
          twinVersion={effectEditor.twinVersion}
          basis={readRippleBasis(selectedBaseline)}
          busy={state.busy}
          onClose={() => setEffectEditor(null)}
          onReload={() => {
            setEffectEditor(null)
            void state.retry()
          }}
          onSave={(effects) =>
            state.save((_latest, signal) =>
              scenarioEditorApi.patchCard(
                scope,
                effectEditor.scenarioId,
                effectEditor.card.cardId,
                effectEditor.etag,
                { effects },
                signal,
              ),
            )
          }
        />
      )}{' '}
      {(state.error || inputError) && (
        <div
          role="alert"
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 12,
            flexWrap: 'wrap',
            padding: 16,
            border: '1px solid var(--line)',
            borderRadius: 'var(--radius-md)',
            background: 'var(--white)',
            font: 'var(--fw-medium) var(--fs-sm)/1.6 var(--font-ui)',
          }}
        >
          {inputError || state.error}
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setInputError(null)
              void state.retry()
            }}
          >
            저장된 초안 다시 확인
          </Button>
        </div>
      )}
    </div>
  )
}
/** 목록에서 찾지 못한 카드의 제목들(「…」, 「…」 ). 제목이 하나도 없으면 `fallback`. */
function missedTitles(items: ChatHandoffItem[], fallback: string): string {
  const titles = items.flatMap((item) => (item.title ? [`「${item.title}」`] : []))
  return titles.length ? `${titles.join(', ')} ` : fallback
}
/**
 * 넘겨받은 계획마다 화면 입력 규칙에 맞는 값만 남긴다. 맞지 않는 칸은 비워 사장님이 채우게 한다.
 * 카드 고르기 화면은 한 프리셋에 카드 한 장이라, 같은 프리셋이 또 오면 앞의 것만 쓴다.
 */
function validHandoff(handoff: ChatHandoff | null): ChatHandoffItem[] | null {
  if (!handoff) return null
  const seen = new Set<string>()
  return chatHandoffItems(handoff)
    .filter((item) => item && typeof item === 'object')
    .map(validItem)
    .filter((item) => {
      if (!item.presetId) return true
      if (seen.has(item.presetId)) return false
      seen.add(item.presetId)
      return true
    })
}
function validItem(item: ChatHandoffItem): ChatHandoffItem {
  const { presetId, title, amount, startMonth, durationMonths } = item
  return {
    presetId: typeof presetId === 'string' && presetId ? presetId : null,
    title: typeof title === 'string' && title ? title : null,
    amount: Number.isSafeInteger(amount) && (amount as number) > 0 ? amount : null,
    startMonth:
      typeof startMonth === 'string' && /^\d{4}-(0[1-9]|1[0-2])$/.test(startMonth) ? startMonth : null,
    durationMonths:
      Number.isInteger(durationMonths) && (durationMonths as number) >= 1 && (durationMonths as number) <= 12
        ? durationMonths
        : null,
  }
}
/**
 * 넘겨받은 카드가 카드 목록에 있는지 본다 (GET 조회뿐 — 저장하지 않는다).
 * 카드 고르기 화면은 같은 캐시를 이어 받아 목록을 바로 그린다(뒤에서 한 번 더 확인할 수 있다).
 */
function ChatPresetLookup({
  userId,
  items,
  onResolved,
}: {
  userId: string
  items: ChatHandoffItem[]
  onResolved: (value: ChatPreset) => void
}) {
  const catalog = usePublicCardCatalog(userId)
  useEffect(() => {
    if (catalog.isError) onResolved({ known: new Map() })
    if (!catalog.isSuccess) return
    const known = new Map<string, boolean>()
    for (const item of items) {
      const preset = catalog.data.find((p) => p.presetId === item.presetId)
      const display = preset ? publicPresetDisplay(preset) : null
      if (display?.editable) known.set(item.presetId!, display.outflow)
    }
    // 목록은 [AI가 이어서 진행] 이 "다음" 과 같은 saveCards 를 부를 때 쓴다 (카드 고르기 화면이 넘기는 값과 같다).
    onResolved(known.size ? { known, presets: catalog.data } : { known })
  }, [catalog.isSuccess, catalog.isError, catalog.data, items, onResolved])
  return <p role="status">대화에서 모은 조건을 채우고 있어요.</p>
}
type RecType = 'KEEP_RESERVE' | 'MAX_REVENUE'
type AfterUpload =
  | { kind: 'research' }
  | { kind: 'start' }
  | { kind: 'effects'; cardId: string }
  | { kind: 'leave'; go: () => void }
/** 판을 올린 뒤 실행 컴포넌트가 새 초안으로 준비되면(작업 상태를 다 읽으면) 한 번 시작한다. */
function StartWhenReady({ ready, start }: { ready: boolean; start: () => void }) {
  useEffect(() => {
    if (ready) start()
  }, [ready, start])
  return null
}
/** 잠긴 카드와 그 시작 달. "다시 찾기" 는 이것이 탐색 때와 다를 때만 켠다 (Spec 2026-09-25 F-8). */
const lockSignature = (layout: PlacementLayout) =>
  Object.keys(layout.locks)
    .filter((id) => layout.locks[id])
    .sort()
    .map((id) => id + ':' + (layout.span[id]?.[0] ?? ''))
    .join('|')
function LivePlacement({
  state,
  onSchedule,
  onCheckData,
  onUseLatest,
  scope,
  draft,
  onEditEffects,
  onBack,
  fallbackMonths,
  amounts,
  autoStart = false,
  onAutoDone,
}: {
  /** [AI가 이어서 진행] — 탐색이 끝나면 "결과 보기" 를 한 번 대신 누른다. 결과를 알린다(true 시작·false 멈춤). */
  autoStart?: boolean
  onAutoDone?: (ok: boolean) => void
  state: ReturnType<typeof useLiveScenario>
  onSchedule: () => void
  onUseLatest?: () => void
  onCheckData: () => void
  scope: TwinScope
  fallbackMonths: string[]
  amounts: Record<string, number>
  onEditEffects: (cardId: string) => void
  draft: EditorScenario
  onBack: () => void
}) {
  const Button = prototypeWindow.DS.Button
  const [placementError, setPlacementError] = useState<string | null>(null)
  // 판은 SimPlace 가 들고 있고, 여기는 그래프를 다시 그릴 판만 300ms 늦게 받는다 (F-7).
  const [board, setBoard] = useState<PlacementLayout | null>(null)
  const boardTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  useEffect(() => () => clearTimeout(boardTimer.current), [])
  const [recType, setRecType] = useState<RecType>(
    draft.operatingPolicy?.profileType === 'MAX_REVENUE' ? 'MAX_REVENUE' : 'KEEP_RESERVE',
  )
  // 판을 올린 뒤 할 일. 올리면 초안 버전이 바뀌므로 새 초안으로 다시 그린 다음에 한다.
  const [after, setAfter] = useState<{ from: number; action: AfterUpload } | null>(null)
  const [startPending, setStartPending] = useState(false)
  const cards = draft.cards.filter((card) => card.status !== 'INACTIVE')
  // 마지막으로 성공한 미리보기. 옮긴 판의 계산이 실패하면 이것을 그대로 보여준다 (F-7).
  const [lastPreview, setLastPreview] = useState<ReturnType<typeof checkedEditorPreview>>()
  const months = lastPreview?.monthly.map((row) => row.month) ?? fallbackMonths
  const index = (month: string) => months.indexOf(month)
  const plans = Object.fromEntries(
    cards.map((card) => [
      card.cardId,
      {
        starts: card.executionMonths.map(index).filter((i) => i >= 0),
        len: card.runDurationMonths ?? 1,
      },
    ]),
  )
  const spans: Record<string, [number, number]> = Object.fromEntries(
    cards
      .filter(
        (card) =>
          plans[card.cardId]!.starts.length > 0 &&
          card.runDurationMonths != null &&
          card.runDurationMonths > 0,
      )
      .map((card) => [
        card.cardId,
        [
          plans[card.cardId]!.starts[0]!,
          plans[card.cardId]!.starts[0]! + card.runDurationMonths! - 1,
        ],
      ]),
  )
  const saved: PlacementLayout = {
    span: spans,
    locks: Object.fromEntries(cards.map((card) => [card.cardId, card.locked])),
  }
  // 저장된 자리와 다른 카드만 실어 보낸다 — 나머지는 서버가 저장값으로 계산한다 (CARD-08 placements).
  const placements = board
    ? cards.flatMap((card) => {
        const start = board.span[card.cardId]?.[0]
        const month = start == null ? undefined : months[start]
        return month && month !== card.executionMonths[0]
          ? [{ cardId: card.cardId, executionMonth: month }]
          : []
      })
    : []
  const query = useQuery({
    // The draft can reference an older Twin than the dashboard. Ask the server
    // about this exact saved version; current-Twin readiness must not suppress it.
    queryKey: [
      'scenario-preview',
      draft.twinVersion,
      scope.userId,
      scope.businessId,
      scope.storeId,
      draft.scenarioId,
      draft.scenarioVersion,
      placements,
    ],
    retry: false,
    // 판을 옮기는 동안에는 직전 그래프를 그대로 두고 흐리게 보여준다.
    placeholderData: keepPreviousData,
    queryFn: async ({ signal }) =>
      checkedEditorPreview(
        await scenarioEditorApi.preview(
          scope,
          draft.scenarioId,
          {
            inputVersion: draft.scenarioVersion,
            scenarioVersion: draft.scenarioVersion,
            twinVersion: draft.twinVersion,
            ...(placements.length ? { placements } : {}),
          },
          signal,
        ),
        draft.scenarioVersion,
        draft.twinVersion,
      ),
  })
  useEffect(() => {
    if (query.data) setLastPreview(query.data)
  }, [query.data])
  // 옮긴 판의 계산이 실패하면 직전 그래프를 그대로 둔다. 저장된 판 자체를 못 그리면 비운다.
  const boardFailed =
    query.isError && placements.length > 0 && lastPreview?.scenarioVersion === draft.scenarioVersion
  const preview = !query.isError ? query.data : boardFailed ? lastPreview : undefined
  const scheduleReady = cards.every(
    (card) =>
      card.runDurationMonths != null &&
      card.runDurationMonths > 0 &&
      card.executionMonths.length > 0 &&
      card.executionMonths.every((month) => months.includes(month)),
  )
  // 탐색 결과를 바꾸는 입력만 담는다 — 판의 자리·잠금은 넣지 않아 판을 올려도 받아 둔 1등이 남는다 (F-3).
  const searchKey = JSON.stringify([
    draft.operatingPolicy,
    cards.map((card) => [
      card.cardId,
      card.scheduleMode,
      card.allowedMonths,
      card.runDurationMonths,
      card.effects,
    ]),
  ])
  const recommendations = useRecommendations(scope, draft, searchKey)
  const searchable = cards.some((card) => !(board?.locks ?? saved.locks)[card.cardId])
  const autoSearchable = cards.some((card) => card.scheduleMode === 'AUTO_PLACED' && !card.locked)
  const searchReady =
    !!preview && scheduleReady && cards.length > 0 && cards.every((card) => card.status === 'READY')
  const run = (action: AfterUpload) => {
    if (action.kind === 'research') void recommendations.request(recType, saved)
    else if (action.kind === 'start') setStartPending(true)
    else if (action.kind === 'effects') onEditEffects(action.cardId)
    else action.go()
  }
  // 배치 화면에 들어오면 한 번 탐색한다. 같은 조건으로는 다시 자동 탐색하지 않는다 (F-1).
  const attempted = useRef<string | null>(null)
  const hasResult = !!recommendations.result
  useEffect(() => {
    if (!searchReady || !autoSearchable || hasResult || recommendations.busy || after) return
    if (attempted.current === searchKey) return
    attempted.current = searchKey
    void recommendations.request(recType, saved)
    // 조건이 바뀔 때만 다시 본다 — request·saved 는 매 렌더 새 값이다.
  }, [searchReady, autoSearchable, hasResult, recommendations.busy, searchKey, after])
  useEffect(() => {
    if (!after || draft.scenarioVersion === after.from) return
    setAfter(null)
    run(after.action)
  }, [after, draft.scenarioVersion])
  /** 판을 초안에 올린 뒤 이어서 할 일을 한다 — 다시 찾기·결과 보기·이전·효과 편집에서만 (F-10). */
  const upload = async (layout: PlacementLayout, action: AfterUpload) => {
    setPlacementError(null)
    clearTimeout(boardTimer.current)
    setBoard(layout)
    let commands: {cardId: string; body: Record<string, unknown>}[]
    try {
      commands = action.kind === 'research'
        ? recommendationPlacementChanges(draft, months, layout)
        : placementChanges(draft, months, layout)
    } catch (error) {
      setPlacementError(error instanceof Error ? error.message : '배치를 확인해 주세요.')
      return
    }
    if (!commands.length) return run(action)
    const from = draft.scenarioVersion
    const ok = await state.save(async (initial, signal) => {
      let latest = initial
      for (const command of commands) {
        await scenarioEditorApi.patchCard(
          scope,
          latest.scenarioId,
          command.cardId,
          latest.etag,
          command.body,
          signal,
        )
        latest = await scenarioEditorApi.detail(scope, latest.scenarioId, signal)
      }
    })
    if (ok) setAfter({ from, action })
    else
      setPlacementError(
        '일부 카드가 먼저 저장됐을 수 있어요. 초안을 다시 확인해도 지금 화면의 배치는 유지돼요.',
      )
  }
  const result = recommendations.result
  const basis = recommendations.basis ?? saved
  const rank1 = (type: RecType) => result?.plans.find((plan) => plan.perspective === type) ?? null
  const layoutOf = (type: RecType): PlacementLayout | null => {
    const approval = rank1(type)?.approval
    if (!approval) return null
    const span = { ...basis.span }
    for (const move of approval.moves) {
      const start = index(move.executionMonths[0]!)
      if (start < 0) return null
      span[move.cardId] = [start, start + move.runDurationMonths - 1]
    }
    return { span, locks: { ...basis.locks } }
  }
  const recs = { KEEP_RESERVE: layoutOf('KEEP_RESERVE'), MAX_REVENUE: layoutOf('MAX_REVENUE') }
  const reasonOf = (type: RecType) =>
    !searchable
      ? '맡긴 카드가 없어 추천할 배치가 없어요. 기간 정하기에서 여러 달이나 ‘알아서 정해주세요’를 고르면 추천해 드려요.'
      : recommendations.busy
        ? '추천을 계산하고 있어요.'
        : recommendations.error
          ? recommendations.error
          : !result
            ? searchReady
              ? '아직 추천을 계산하지 않았어요.'
              : '미리보기와 카드 입력이 준비되면 추천을 계산해요.'
            : !result.feasible || result.resultState === 'INFEASIBLE'
              ? result.conflicts?.map((conflict) => conflict.reason).join(' ') ||
                '조건을 모두 지키는 배치를 찾지 못했어요. 금액·후보 달·고정을 확인해 주세요.'
              : !rank1(type)
                ? type === 'MAX_REVENUE'
                  ? '매출 자료가 없어 최고 매출형 추천을 만들 수 없어요.'
                  : '이 유형의 추천이 없어요.'
                : !recs[type]
                  ? '이 추천에는 배치 정보가 없어요.'
                  : null
  const versionsKey = placementVersionsKey(scope, draft.scenarioId)
  const versionsSig = placementSignature(draft.cards)
  const [versions] = useState(() => readPlacementVersions(versionsKey, versionsSig, months))
  const [versionsWritable, setVersionsWritable] = useState(versions.available)
  useEffect(() => {
    // 카드 구성이 바뀌어 맞지 않게 된 버전은 보관소에서도 지운다 (F-11).
    if (versions.removed) writePlacementVersions(versionsKey, versionsSig, months, versions.memos)
  }, [versions, versionsKey, versionsSig, months])
  const busy = state.busy || recommendations.busy || !!after
  const previewCode = query.error instanceof ApiError ? query.error.body.code : null
  // Recover within the existing editor flow, without adding a separate action.
  // A newer ready basis remounts this editor; it cannot retry the same failed basis.
  useEffect(() => {
    // The public gateway translates unavailable engine responses to SERVICE_UNAVAILABLE.
    if (query.isError && onUseLatest && ['ENGINE_UNAVAILABLE', 'TWIN_NOT_READY', 'SERVICE_UNAVAILABLE'].includes(previewCode ?? '')) {
      onUseLatest()
    }
  }, [query.isError, previewCode, onUseLatest])
  const previewMessage =
    previewCode === 'TWIN_NOT_READY'
      ? '이 계획의 기준 자료에 기본 예상 계산이 아직 없어요. 연결 자료와 계산 상태를 확인해 주세요.'
      : previewCode === 'INVALID_EXECUTION_MONTHS'
        ? '카드의 시작 달과 기간을 확인해 주세요. 여러 달은 실행할 후보로 저장해야 해요.'
      : previewCode === 'INCOMPLETE_CARD_EXISTS'
        ? '확인이 필요한 카드가 있어요. 고른 카드를 눌러 금액과 나비효과를 확인해 주세요.'
        : '미리보기를 계산하지 못했어요.'
  // [AI가 이어서 진행] — 새 탐색 결과가 오면 SimPlace 가 판에 올리는 그 1등(F-4)으로 "결과 보기" 와 같은 upload 를
  // 부른다. 맡긴 카드가 없으면 탐색하지 않으므로 저장된 판 그대로다. 한 번만 누르고, 오류면 누르지 않고 멈춘다.
  const autoFired = useRef(false)
  const autoLayout = recs[recType] ?? recs.KEEP_RESERVE ?? recs.MAX_REVENUE
  const autoReady = !autoSearchable || (!!result && !recommendations.busy && !!autoLayout)
  const autoFailed =
    !!state.error ||
    (query.isError && !boardFailed) ||
    (!!preview && !scheduleReady) ||
    (autoSearchable && !recommendations.busy && (!!recommendations.error || (!!result && !autoLayout)))
  useEffect(() => {
    if (!autoStart || autoFired.current || !autoFailed) return
    autoFired.current = true
    onAutoDone?.(false)
  })
  const binding = createSimulationBinding(scope, draft)
  return (
    <SimulationExecution
      binding={binding}
      fullScreen
      onBack={onBack}
      // 새로고침 없이 연다 — 떠다니는 챗봇의 대화가 남는다.
      onOpenResult={openResult}
    >
      {({ start, blocked, panel, result: outcome }) => {
        const executionBlocked =
          blocked ||
          !preview ||
          !scheduleReady ||
          busy ||
          !!state.error ||
          cards.some((card) => card.status !== 'READY')
        const status = (
          <>
            <div role={query.isError ? 'alert' : 'status'}>
              {query.isPending
                ? '지금 계획을 계산하는 중이에요.'
                : boardFailed
                  ? '옮긴 배치의 그래프를 다시 계산하지 못했어요. 직전 그래프를 보여드려요.'
                  : query.isError
                  ? previewMessage
                  : !scheduleReady
                    ? '카드의 시작 달과 기간을 이전 단계에서 확인해 주세요.'
                    : null}
              {query.isError && (
                <Button variant="secondary" size="sm" onClick={() => void query.refetch()}>
                  다시 시도
                </Button>
              )}
              {previewCode === 'TWIN_NOT_READY' && (
                <Button variant="secondary" size="sm" onClick={onCheckData}>
                  가게 자료 확인
                </Button>
              )}
            </div>
            {panel}
            {outcome}
          </>
        )
        return (
          <>
          <StartWhenReady
            ready={startPending && !blocked}
            start={() => {
              setStartPending(false)
              start()
            }}
          />
          <StartWhenReady
            ready={autoStart && autoReady && !executionBlocked}
            start={() => {
              if (autoFired.current) return
              autoFired.current = true
              onAutoDone?.(true)
              void upload(autoLayout ?? saved, { kind: 'start' })
            }}
          />
          <prototypeWindow.SimPlace
            key={draft.scenarioId + ':' + draft.scenarioVersion + ':' + months.join(',')}
            picked={cards.map((card) => card.cardId)}
            plans={plans}
            spans={spans}
            live={{
              previewReady: !!preview,
              previewPending: query.isPlaceholderData,
              previewFailed: boardFailed,
              scheduleReady,
              months,
              amounts,
              rateLabels: Object.fromEntries(cards.flatMap(card => {
                const effect = card.effects.find(e => e.effectRole === 'DIRECT' && e.valueUnit === 'RATE')
                return effect?.value != null ? [[card.cardId, `${effect.rateBasis === 'BASELINE_REVENUE' ? '매출' : '운영비'} ${Number((effect.value * 100).toFixed(4))}% ${effect.direction === 'INCREASE' ? '증가' : '감소'}`]] : []
              })),
              busy,
              error: state.error,
              onSchedule: (layout: PlacementLayout) =>
                void upload(layout, { kind: 'leave', go: onSchedule }),
              onBack: (layout: PlacementLayout) => void upload(layout, { kind: 'leave', go: onBack }),
              onConfirm: (layout: PlacementLayout) => void upload(layout, { kind: 'start' }),
              onResearch: (layout: PlacementLayout) => void upload(layout, { kind: 'research' }),
              onLayout: (layout: PlacementLayout) => {
                clearTimeout(boardTimer.current)
                boardTimer.current = setTimeout(() => setBoard(layout), 300)
              },
              recs,
              recReasons: {
                KEEP_RESERVE: reasonOf('KEEP_RESERVE'),
                MAX_REVENUE: reasonOf('MAX_REVENUE'),
              },
              recStamp: result?.optimizationId ?? null,
              recBasis: result ? lockSignature(basis) : null,
              recType,
              onRecType: (type: RecType) => setRecType(type),
              lockSignature,
              candidates: Object.fromEntries(
                cards
                  .map((card) => [
                    card.cardId,
                    (card.scheduleMode === 'AUTO_PLACED' ? card.allowedMonths : months).map(index).filter((i) => i >= 0),
                  ]),
              ),
              searching: recommendations.busy
                ? { message: recommendations.message, onCancel: recommendations.cancel }
                : null,
              versions: versions.memos,
              versionsNote: !versionsWritable
                ? '이 브라우저에 보관할 수 없어 화면을 나가면 버전이 사라져요.'
                : versions.removed
                  ? '카드 조건이 바뀌어 버전 ' + versions.removed + '개를 지웠어요.'
                  : null,
              onVersions: (memos: Memo[]) =>
                setVersionsWritable(
                  writePlacementVersions(versionsKey, versionsSig, months, memos),
                ),
              monthly: preview?.monthly ?? [],
              goals: preview?.goalEvaluation?.monthly,
              labels: Object.fromEntries(cards.map((card) => [card.cardId, card.title])),
              onEditEffects: (cardId: string, layout: PlacementLayout) =>
                void upload(layout, { kind: 'effects', cardId }),
              effectBands: Object.fromEntries(
                cards.map((card) => [card.cardId, storedEffectBands(card, months)]),
              ),
              locks: saved.locks,
              // 초안을 다시 불러와 화면을 새로 그려도 아직 올리지 않은 판을 잇는다 — 부분 저장 실패 뒤에도 (F-10)
              editedLayout: board
                ? {
                    span: {
                      ...spans,
                      ...Object.fromEntries(
                        Object.entries(board.span).filter(([id]) => spans[id]),
                      ),
                    },
                    locks: {
                      ...saved.locks,
                      ...Object.fromEntries(
                        Object.entries(board.locks).filter(([id]) => id in saved.locks),
                      ),
                    },
                  }
                : null,
            }}
            type={
              draft.operatingPolicy?.profileType === 'MAX_REVENUE' ? 'MAX_REVENUE' : 'KEEP_RESERVE'
            }
            pct={(draft.operatingPolicy?.reserveRatio ?? 0) * 100}
            draftName={draft.name}
            onBack={onBack}
            onNext={start}
            executionStatus={
              <>
                {status}
                {placementError && <p role="alert">{placementError}</p>}
              </>
            }
            executionBlocked={executionBlocked}
          />
          </>
        )
      }}
    </SimulationExecution>
  )
}
