import type { Alert } from './api'
import { alertDate, percent, severityLabel } from './model'
import './alert-preview.css'

/** v7 요약 리포트의 미리보기 카드. 방향은 중요도가 아닌 실제 변화율로 표시한다. */
export function AlertPreviewCard({ alert, onOpen }: { alert: Alert; onOpen: (id: string) => void }) {
  const rate = alert.changeRate
  const color = rate == null || rate === 0 ? 'var(--text-muted)' : rate > 0 ? '#D92D20' : '#1B62D4'
  const direction = rate == null ? '!' : rate > 0 ? '↑' : rate < 0 ? '↓' : '→'
  return (
    <button type="button" className="alert-preview-card" onClick={() => onOpen(alert.alertId)}>
      <span className="alert-preview-meta">
        <span className="alert-preview-direction" aria-hidden="true" style={{ background: color }}>
          {direction}
        </span>
        <span>{alertDate(alert.createdAt)} · {severityLabel(alert.severity)}</span>
      </span>
      <span className="alert-preview-title">{alert.title}</span>
      {rate != null && <span className="alert-preview-rate" style={{ color }}>{percent(rate)}</span>}
    </button>
  )
}
