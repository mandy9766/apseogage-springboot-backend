import styles from './StatusBadge.module.css'

/**
 * 상태 뱃지.
 *
 * NFR-023 / FR-TWIN-011:
 * 색상만으로 안전·위험을 구분하지 않는다.
 * 반드시 색 + 아이콘 + 텍스트 3종을 함께 렌더한다.
 */

export type BadgeTone = 'ok' | 'warning' | 'critical' | 'info' | 'neutral'

const TONE: Record<BadgeTone, { icon: string; className: string; srPrefix: string }> = {
  ok: { icon: '●', className: styles.ok!, srPrefix: '정상' },
  warning: { icon: '▲', className: styles.warning!, srPrefix: '주의' },
  critical: { icon: '■', className: styles.critical!, srPrefix: '위험' },
  info: { icon: '◆', className: styles.info!, srPrefix: '안내' },
  neutral: { icon: '○', className: styles.neutral!, srPrefix: '' },
}

export interface StatusBadgeProps {
  tone: BadgeTone
  /** 화면에 보이는 텍스트. 생략할 수 없다 — 색상만으로 구분하면 안 되기 때문이다. */
  label: string
}

export function StatusBadge({ tone, label }: StatusBadgeProps) {
  const t = TONE[tone]
  return (
    <span
      data-testid="status-badge"
      data-tone={tone}
      className={`${styles.badge} ${t.className}`}
    >
      <span aria-hidden="true">{t.icon}</span>
      <span>{label}</span>
      {t.srPrefix && <span className={styles.screenReaderOnly}>{t.srPrefix}</span>}
    </span>
  )
}
