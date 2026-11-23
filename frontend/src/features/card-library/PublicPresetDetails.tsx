import type { CSSProperties } from 'react'
import { publicPresetDisplay, type PublicCardPreset } from './publicCatalog'

const column: CSSProperties = { display: 'flex', flexDirection: 'column', gap: 18, minWidth: 0 }
const labels: Record<string, string> = {
  ONE_TIME_EXPENSE: '일회 지출', RECURRING_EXPENSE: '반복 지출',
  ONE_TIME_INCOME: '일회 유입', RECURRING_INCOME: '반복 유입',
  REVENUE_RATE_CHANGE: '매출 비율 변화', EXPENSE_RATE_CHANGE: '비용 비율 변화',
  SETTLEMENT_DELAY: '정산 지연', UNRESOLVED: '효과 의미 확인 필요',
  BASELINE_REVENUE: '기본 예상 매출', BASELINE_OPERATING_EXPENSE: '기본 예상 운영비',
  BASELINE_COST_ITEM: '선택 비용 항목',
}

/** Same detail grid as the prototype, containing only the public catalog's actual fields. */
export function PublicPresetDetails({ preset }: { preset: PublicCardPreset }) {
  const schema = preset.directInputSchema
  const display = publicPresetDisplay(preset)
  return <div className="simulation-card-detail" role="region" aria-label={`${preset.title} 입력 안내`} style={{
    display: 'grid', gridTemplateColumns: 'minmax(0, 1fr) 320px', gap: 48,
    padding: '26px 24px 30px 54px', background: 'var(--ivory-100)',
  }}>
    <div style={column}>
      <span style={{ font: '700 20px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>입력 안내</span>
      <span>{labels[schema.effectType] ?? '효과 의미 확인 필요'} · {display.unit}</span>
      <span>금액 기준: <strong>{display.unit}</strong></span>
      <span>단위: {({ KRW: '원', RATE: '비율', DAY: '일' } as Record<string, string>)[schema.valueUnit] ?? '확인 필요'}</span>
      <span>범위: {schema.min === null ? '하한 미확정' : schema.min.toLocaleString('ko-KR')}
        {' ~ '}{schema.max === null ? '상한 미확정' : schema.max.toLocaleString('ko-KR')}</span>
      {schema.rateBasis && <span>비율 기준: {labels[schema.rateBasis] ?? '기준 확인 필요'}</span>}
      <span>회차 기간: {preset.scheduleSchema.runDurationMonths.min}~{preset.scheduleSchema.runDurationMonths.max}개월</span>
    </div>
    <div style={column}>
      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.75 var(--font-ui)', color: 'var(--text-muted)' }}>
        금액과 효과 값은 직접 입력해야 해요. 이 목록은 계획 저장이나 계산 결과가 아니에요.
      </span>
      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.75 var(--font-ui)', color: 'var(--text-muted)' }}>
        나비효과 추천에는 확인된 매장 기준 정보가 필요해요. 영향 요약은 아직 연결되지 않았어요.
      </span>
    </div>
  </div>
}
