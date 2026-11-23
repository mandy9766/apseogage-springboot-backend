import { useEffect, useRef, useState, type CSSProperties } from 'react'

// Web Speech API 는 표준 DOM 타입에 없다. 여기서 쓰는 만큼만 적는다.
interface Recognition {
  lang: string
  interimResults: boolean
  continuous: boolean
  onresult: ((event: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null
  onerror: ((event: { error: string }) => void) | null
  onend: (() => void) | null
  start(): void
  stop(): void
  abort(): void
}
type RecognitionClass = new () => Recognition

function recognitionClass(): RecognitionClass | null {
  const speech = window as unknown as {
    SpeechRecognition?: RecognitionClass
    webkitSpeechRecognition?: RecognitionClass
  }
  return speech.SpeechRecognition ?? speech.webkitSpeechRecognition ?? null
}

const note: CSSProperties = {
  // 입력 줄을 흐트러뜨리지 않고 버튼 줄 아래 한 줄로 내린다.
  order: 1,
  flexBasis: '100%',
  font: 'var(--fw-regular) 11px/1.6 var(--font-ui)',
  color: 'var(--text-muted)',
}

/**
 * 음성 입력 (Spec 2026-09-26 D). 입력 보조일 뿐이다 — 들은 말을 입력창에 채우기만 하고
 * 보내지 않는다. 사장님이 확인하고 "물어보기" 를 누른다. 지원하지 않는 브라우저에서는 없다.
 */
export function VoiceInputButton({
  value,
  onChange,
  disabled,
}: {
  value: string
  onChange: (next: string) => void
  disabled: boolean
}) {
  const [Speech] = useState(recognitionClass)
  const [recording, setRecording] = useState(false)
  const [failed, setFailed] = useState(false)
  const active = useRef<Recognition | null>(null)
  function halt() {
    // abort 는 남은 결과를 버린다 — 질문을 보낸 뒤 늦은 결과가 빈 입력창을 채우지 않게.
    // 버튼 상태는 뒤이어 오는 onend 가 내린다.
    const recognition = active.current
    active.current = null
    recognition?.abort()
  }
  useEffect(() => halt, [])
  useEffect(() => {
    // 질문을 기다리는 동안에는 듣지 않는다.
    if (disabled) halt()
  }, [disabled])
  const listening = recording && !disabled
  if (!Speech) return null

  function toggle() {
    if (active.current) {
      active.current.stop()
      return
    }
    const base = value.trim()
    const recognition = new Speech!()
    recognition.lang = 'ko-KR'
    recognition.interimResults = true
    recognition.continuous = false
    recognition.onresult = (event) => {
      if (active.current !== recognition) return
      const heard = Array.from(event.results, (result) => result[0]?.transcript ?? '')
        .join('')
        .trim()
      onChange(base ? `${base} ${heard}` : heard)
    }
    recognition.onerror = (event) => {
      if (active.current !== recognition) return
      if (event.error !== 'aborted' && event.error !== 'no-speech') setFailed(true)
      halt()
      setRecording(false)
    }
    recognition.onend = () => {
      if (active.current === recognition) active.current = null
      if (!active.current) setRecording(false)
    }
    setFailed(false)
    active.current = recognition
    try {
      recognition.start()
      setRecording(true)
    } catch {
      active.current = null
      setFailed(true)
    }
  }

  return (
    <>
      <button
        type="button"
        aria-pressed={listening}
        aria-label={listening ? '듣는 중… 누르면 멈춰요' : '음성으로 입력'}
        title={listening ? '듣는 중… 누르면 멈춰요' : '음성으로 입력'}
        disabled={disabled}
        onClick={toggle}
        style={{
          cursor: disabled ? 'not-allowed' : 'pointer',
          padding: '0 12px',
          border: `1px solid ${listening ? 'var(--brand)' : 'var(--line-strong)'}`,
          background: listening ? 'var(--brand)' : 'var(--white)',
          color: listening ? 'var(--white)' : 'var(--text-title)',
          font: 'var(--fw-bold) var(--fs-xs)/1.4 var(--font-ui)',
        }}
      >
        <svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          {listening ? (
            <rect x="7" y="7" width="10" height="10" fill="currentColor" />
          ) : (
            <path d="M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3" />
          )}
        </svg>
      </button>
      {listening && <span style={note}>음성 인식은 브라우저가 처리해요.</span>}
      {failed && (
        <span role="alert" style={note}>
          마이크를 쓸 수 없어요. 글로 물어봐 주세요.
        </span>
      )}
    </>
  )
}
