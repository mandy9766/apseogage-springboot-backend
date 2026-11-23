import { useEffect, useRef, useState, type CSSProperties } from 'react'
import { customApplications, customCardInput } from '@/features/scenario-draft/customCardInput'
import type { EditorCard } from '@/features/scenario-draft/scenarioEditorApi'
import { CARD_CATEGORIES, type CardCategoryCode, type EffectType } from '@/entities/scenario-card'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
import { guessClassification } from './classification'
import type { CardClassifier } from './model'

const inputStyle: CSSProperties = {
  boxSizing: 'border-box',
  minWidth: 0,
  padding: '11px 13px',
  border: '1px solid var(--line-strong)',
  background: 'var(--white)',
  color: 'var(--text-title)',
  font: 'var(--fw-regular) var(--fs-sm)/1.4 var(--font-ui)',
}

export function CustomCardForm({
  busy,
  onCreate,
  onAdded,
  classifier,
}: {
  busy: boolean
  onCreate: (body: ReturnType<typeof customCardInput>, key: string) => Promise<EditorCard | null>
  onAdded: (card: EditorCard) => void
  classifier: CardClassifier
}) {
  const [name, setName] = useState('')
  const [amount, setAmount] = useState('')
  const [application, setApplication] = useState('')
  const [category, setCategory] = useState<CardCategoryCode | ''>('')
  const [analyzing, setAnalyzing] = useState(false)
  const [analyzed, setAnalyzed] = useState(false)
  const [source, setSource] = useState<'AI' | 'LOCAL' | null>(null)
  const [error, setError] = useState<string | null>(null)
  const pending = useRef(false)
  const request = useRef<{ fingerprint: string; key: string } | null>(null)
  const analysisRequest = useRef(0)
  const analysisAbort = useRef<AbortController | null>(null)
  useEffect(() => () => analysisAbort.current?.abort(), [])
  const Button = prototypeWindow.DS.Button
  const resetAnalysis = () => {
    analysisAbort.current?.abort()
    analysisRequest.current += 1
    setAnalyzed(false)
    setAnalyzing(false)
    setSource(null)
    setCategory('')
    setApplication('')
    setAmount('')
  }
  const analyze = async () => {
    const title = name.trim()
    if (!title || analyzing) return
    const requestId = ++analysisRequest.current
    const controller = new AbortController()
    analysisAbort.current?.abort()
    analysisAbort.current = controller
    setError(null)
    setAnalyzing(true)
    try {
      const suggested = await classifier({ title, signal: controller.signal })
      if (requestId !== analysisRequest.current) return
      const result = suggested ?? guessClassification(title)
      setCategory(result.category ?? '')
      setApplication(
        (Object.hasOwn(customApplications, result.effectType)
          ? result.effectType
          : guessClassification(title).effectType) as EffectType,
      )
      setSource(suggested ? 'AI' : 'LOCAL')
      setAnalyzed(true)
    } catch (cause) {
      if (cause instanceof DOMException && cause.name === 'AbortError') return
      if (requestId !== analysisRequest.current) return
      const fallback = guessClassification(title)
      setCategory(fallback.category ?? '')
      setApplication(fallback.effectType)
      setSource('LOCAL')
      setAnalyzed(true)
    } finally {
      if (requestId === analysisRequest.current) setAnalyzing(false)
    }
  }
  return (
    <form
      onSubmit={async (event) => {
        event.preventDefault()
        if (busy || pending.current) return
        setError(null)
        if (!analyzed) {
          await analyze()
          return
        }
        try {
          const body = customCardInput(name, amount, application)
          const fingerprint = JSON.stringify(body)
          if (request.current?.fingerprint !== fingerprint)
            request.current = { fingerprint, key: crypto.randomUUID() }
          pending.current = true
          const card = await onCreate(body, request.current.key)
          if (!card) {
            setError('저장하지 못했어요. 입력을 유지했으니 다시 시도해 주세요.')
            return
          }
          onAdded(card)
          request.current = null
          setName('')
          setAmount('')
          setApplication('')
          setCategory('')
          setAnalyzed(false)
          setSource(null)
        } catch (error) {
          setError(error instanceof Error ? error.message : '입력을 확인해 주세요.')
        } finally {
          pending.current = false
        }
      }}
    >
      <fieldset
        disabled={busy}
        style={{
          border: 0,
          padding: 0,
          margin: 0,
          display: 'flex',
          flexDirection: 'column',
          gap: 12,
        }}
      >
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          <input
            aria-label="카드 이름"
            maxLength={100}
            value={name}
            onChange={(e) => {
              setName(e.target.value)
              if (analyzed || analyzing) resetAnalysis()
            }}
            placeholder="무엇을 하실 건가요? (예: 커피 트럭 운영)"
            style={{ ...inputStyle, flex: 1 }}
          />
          <Button variant="primary" size="lg" type="submit" disabled={busy || analyzing || !name.trim()}>
            {analyzing ? '분석 중' : analyzed ? '카드 저장' : '카드 만들기'}
          </Button>
        </div>
        {analyzing && <span role="status">AI가 유사한 카드 효과를 분석하고 있어요.</span>}
        {analyzed && (
        <div
          style={{
            display: 'flex',
            gap: 8,
            flexWrap: 'wrap',
            font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)',
          }}
        >
          <label>
            분류{' '}
            <select
              aria-label="카드 분류"
              style={inputStyle}
              value={category}
              onChange={(e) => setCategory(e.target.value as CardCategoryCode)}
            >
              <option value="">선택해 주세요</option>
              {CARD_CATEGORIES.map((item) => (
                <option key={item.code} value={item.code}>{item.label}</option>
              ))}
            </select>
          </label>
          <label>
            적용 방식{' '}
            <select
              style={inputStyle}
              value={application}
              onChange={(e) => setApplication(e.target.value)}
            >
              <option value="">선택해 주세요</option>
              {Object.entries(customApplications).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <label>
            직접 카드 금액 (만원){' '}
            <input
              inputMode="decimal"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              style={{ ...inputStyle, width: 100 }}
            />
          </label>
        </div>
        )}
        <span
          style={{
            font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)',
            color: 'var(--text-muted)',
          }}
        >
          {analyzed
            ? `${source === 'AI' ? 'AI 분석' : '카드명 규칙'} 초안이에요. 분류·적용 방식·금액을 수정한 뒤 저장해 주세요.`
            : '카드명을 적으면 AI가 효과 유형을 분석해 수정 가능한 초안을 만들어요.'}
        </span>
        {error && <span role="alert">{error}</span>}
      </fieldset>
    </form>
  )
}
