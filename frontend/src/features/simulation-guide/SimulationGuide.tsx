import { useEffect, useState } from 'react'
import './simulationGuide.css'

const steps = [
  {
    label: '카드 고르기',
    title: '하고 싶은 일을\n카드로 골라요.',
    description:
      '직원 채용, 장비 구입, 광고 시작 중 생각하던 일을 골라보세요. 카드에 새로 쓸 금액을 적으면 계획에 담을 수 있어요.',
  },
  {
    label: '기간 정하기',
    title: '언제부터, 얼마나\n할지 정해요.',
    description:
      '한 번만 하는 일인지, 여러 달 이어지는 일인지 정하세요. 시작할 달과 지속 기간을 선택하면 계획의 일정이 만들어져요.',
  },
  {
    label: '유형 정하기',
    title: '우리 가게에 맞는\n운영 기준을 골라요.',
    description:
      '여유 자금을 우선하는 지키기형, 매출 기회를 우선하는 최고 매출형 중 내 상황에 맞는 기준을 골라요. 같은 계획도 기준에 따라 추천 일정이 달라질 수 있어요.',
  },
  {
    label: '카드 배치하기',
    title: '달력에 놓고,\n변화를 비교해요.',
    description:
      '카드를 실행할 달에 놓아보세요. 장비 구입을 한 달 늦추거나 채용 시기를 바꾸며, 준비된 미리보기에서 월말 예상 잔액을 비교할 수 있어요.',
  },
  {
    label: '결과 보기',
    title: '결과를 확인하고\n내 계획으로 저장해요.',
    description:
      '결과 보기를 누르면 계산이 시작되고, 완료되면 결과 화면으로 이동해요. 돈이 가장 적게 남는 달을 확인하고 마음에 드는 계획은 이름을 붙여 저장하세요.',
  },
]

export function GuideArt({ step }: { step: number }) {
  return (
    <div className="sim-guide-art" aria-hidden="true">
      <span className="sim-guide-example">사용 방법 예시</span>
      {step === 0 ? (
        <div className="sim-guide-cards">
          {['직원 채용', '장비 구입', '광고 시작'].map((label, i) => (
            <div className={`sim-guide-card card-${i}`} key={label}>
              <span className="sim-guide-card-icon">{['＋', '▦', '↗'][i]}</span>
              <strong>{label}</strong>
              <span>내 가게의 다음 계획</span>
              <b>{i === 1 ? '✓ 선택' : '＋ 담기'}</b>
            </div>
          ))}
        </div>
      ) : null}
      {step === 1 || step === 3 ? (
        <div className="sim-guide-calendar">
          <div className="sim-guide-calendar-title">
            <strong>{step === 1 ? '직원 채용' : '내 계획의 시간표'}</strong>
            <span>{step === 1 ? '3개월 동안' : '드래그해서 배치'}</span>
          </div>
          <div className="sim-guide-months">
            {['1월', '2월', '3월', '4월', '5월', '6월'].map((m) => (
              <span key={m}>{m}</span>
            ))}
          </div>
          <div className="sim-guide-grid">
            <div className="sim-guide-band">직원 채용 · 3개월</div>
            {step === 3 ? <div className="sim-guide-band equipment">장비 구입</div> : null}
          </div>
          <span className="sim-guide-art-note">시작하는 달과 이어지는 기간을 한눈에</span>
        </div>
      ) : null}
      {step === 2 ? (
        <div className="sim-guide-policies">
          {['지키기형', '최고 매출형'].map((label, i) => (
            <div key={label} className={i === 1 ? 'selected' : ''}>
              <span>{['▱', '↗'][i]}</span>
              <strong>{label}</strong>
              {i === 1 ? <b>✓</b> : null}
            </div>
          ))}
          <span className="sim-guide-art-note">가게 운영에 맞는 기준 선택</span>
        </div>
      ) : null}
      {step === 4 ? (
        <div className="sim-guide-result">
          <div>
            <span>계획을 반영한 예상 잔액</span>
            <strong>앞으로의 흐름을 확인해요</strong>
          </div>
          <div className="sim-guide-bars">
            {[44, 59, 38, 66, 78, 91].map((height, i) => (
              <span key={i} style={{ height: `${height}%` }} />
            ))}
          </div>
          <div className="sim-guide-result-footer">
            <span>월별 비교</span>
            <b>✓ 내 계획 저장</b>
          </div>
        </div>
      ) : null}
    </div>
  )
}

export function SimulationGuide({
  onStart,
  onClose,
  review = false,
  startLabel = '시뮬레이션 시작하기',
}: {
  onStart?: () => void
  onClose?: () => void
  review?: boolean
  startLabel?: string
}) {
  const [step, setStep] = useState(0)
  const [holding, setHolding] = useState(false)
  useEffect(() => {
    const release = () => setHolding(false)
    window.addEventListener('pointerup', release)
    window.addEventListener('pointercancel', release)
    window.addEventListener('blur', release)
    return () => {
      window.removeEventListener('pointerup', release)
      window.removeEventListener('pointercancel', release)
      window.removeEventListener('blur', release)
    }
  }, [])
  const [reduced, setReduced] = useState(false)
  useEffect(() => {
    const media = window.matchMedia?.('(prefers-reduced-motion: reduce)')
    if (!media) return
    const update = () => setReduced(media.matches)
    update()
    media.addEventListener('change', update)
    return () => media.removeEventListener('change', update)
  }, [])
  useEffect(() => {
    if (holding || reduced) return
    const timer = window.setInterval(() => {
      if (!document.hidden) setStep((v) => (v + 1) % steps.length)
    }, 5000)
    return () => window.clearInterval(timer)
  }, [holding, reduced, step])
  const current = steps[step]!
  return (
    <section
      className={'sim-guide sim-guide-centered' + (review ? ' sim-guide-review' : '')}
      aria-label="시뮬레이션 사용 가이드"
      aria-roledescription="캐러셀"
      onPointerDownCapture={() => setHolding(true)}
    >
      <header className="sim-guide-header">
        <div>
          <span className="sim-guide-eyebrow">SIMULATION GUIDE</span>
          <h2>생각하던 계획, 먼저 돌려보세요.</h2>
        </div>
        {review && (
          <button
            type="button"
            className="sim-guide-close"
            aria-label="사용법 닫기"
            onClick={onClose}
          >
            ×
          </button>
        )}
      </header>
      <div className="sim-guide-viewport" aria-live={holding || reduced ? 'polite' : 'off'}>
        <div
          className="sim-guide-body sim-guide-slide"
          key={step}
          role="group"
          aria-label={current.label}
          aria-roledescription="슬라이드"
        >
          <div className="sim-guide-copy">
            <span className="sim-guide-eyebrow">{current.label}</span>
            <h3>{current.title}</h3>
            <p>{current.description}</p>
          </div>
          <GuideArt step={step} />
        </div>
      </div>
      <footer className="sim-guide-footer">
        <nav className="sim-guide-navigation" aria-label="안내 선택">
          <button
            type="button"
            className="sim-guide-arrow"
            aria-label="이전 안내"
            onClick={() => setStep((v) => (v + steps.length - 1) % steps.length)}
          >
            ←
          </button>
          <div className="sim-guide-progress">
            {steps.map((item, index) => (
              <button
                key={item.label}
                type="button"
                aria-label={`${item.label} 안내로 이동`}
                title={item.label}
                aria-current={step === index ? 'true' : undefined}
                onClick={() => setStep(index)}
              >
                <span />
              </button>
            ))}
          </div>
          <button
            type="button"
            className="sim-guide-arrow"
            aria-label="다음 안내"
            onClick={() => setStep((v) => (v + 1) % steps.length)}
          >
            →
          </button>
        </nav>
        <button
          type="button"
          className="sim-guide-start"
          disabled={review ? !onClose : !onStart}
          onClick={review ? onClose : onStart}
        >
          {review ? '편집으로 돌아가기' : startLabel} <span>›</span>
        </button>
      </footer>
    </section>
  )
}
