import { classifyShortfall } from '@/shared/lib/shortfall'
import { StatusBadge } from './StatusBadge'

export interface ShortfallLabelProps {
  balance: number
  minimumReserve: number
}

/**
 * Cash Gap 과 최소 유지 잔액 위반을 구분해 표시한다 (FR-RES-014).
 * 둘을 같은 "부족"으로 뭉뚱그리지 않는다.
 */
export function ShortfallLabel({ balance, minimumReserve }: ShortfallLabelProps) {
  const { label, severity } = classifyShortfall(balance, minimumReserve)
  return <StatusBadge tone={severity} label={label} />
}
