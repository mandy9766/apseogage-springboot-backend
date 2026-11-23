import { useEffect, useState } from 'react'

/**
 * 답을 기다리는 동안 보일 단계 문구 (Spec 2026-09-26 C).
 *
 * 서버 진행 상황이 아니라 경과 시간 기준이다. 질문 문장으로 고른 한 단계만 달라지고,
 * 추정이 틀려도 결과에는 영향이 없다.
 */
function pendingSteps(question: string): { at: number; label: string }[] {
  const guess = /언제|몇 월|제일 좋|가장 안전/.test(question)
    ? '12가지 시작 달을 비교하고 있어요'
    : /얼마까지|최대 얼마|한도/.test(question)
      ? '가능한 금액을 찾고 있어요'
      : /하면|뽑으면|사면|늘리면|해도 괜찮/.test(question)
        ? '지금 그대로와 비교하고 있어요'
        : null
  return [
    { at: 0, label: '질문을 이해하고 있어요' },
    { at: 2000, label: '가게 자료를 확인하고 있어요' },
    { at: 5000, label: '엔진으로 12개월을 계산하고 있어요' },
    ...(guess ? [{ at: 9000, label: guess }] : []),
    { at: guess ? 13000 : 9000, label: '답을 정리하고 있어요' },
  ]
}

/** 답(또는 실패)이 오면 부모가 내린다 — 내려가는 순간 타이머도 같이 정리된다. */
export function PendingSteps({ question }: { question: string }) {
  const [steps] = useState(() => pendingSteps(question))
  const [shown, setShown] = useState(1)
  const [reduced] = useState(
    () => !!window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches,
  )
  useEffect(() => {
    const timers = steps.slice(1).map((step, index) => setTimeout(() => setShown(index + 2), step.at))
    return () => timers.forEach(clearTimeout)
  }, [steps])
  return (
    <div
      role="status"
      aria-live="polite"
      style={{ display: 'flex', flexDirection: 'column', gap: 6, padding: '2px 0' }}
    >
      {steps.slice(0, shown).map((step, index) => {
        const current = index === shown - 1
        return (
          <span
            key={step.label}
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 8,
              font: 'var(--fw-regular) var(--fs-sm)/1.5 var(--font-ui)',
              color: current ? 'var(--text-title)' : 'var(--text-muted)',
            }}
          >
            <span aria-hidden="true" style={{ width: 12, textAlign: 'center', color: 'var(--brand)' }}>
              {current ? (
                <span
                  style={{
                    display: 'inline-block',
                    width: 6,
                    height: 6,
                    borderRadius: 3,
                    background: 'var(--ink-300)',
                    animation: reduced ? 'none' : 'lfPulse 1s ease-in-out infinite',
                  }}
                />
              ) : (
                '✓'
              )}
            </span>
            {step.label}
          </span>
        )
      })}
    </div>
  )
}
