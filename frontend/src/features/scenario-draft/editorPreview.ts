import { z } from 'zod'
const previewSchema = z.object({
  resultKind: z.literal('PREVIEW'),
  previewStatus: z.literal('READY'),
  inputVersion: z.number().int(),
  scenarioVersion: z.number().int(),
  twinVersion: z.number().int(),
  goalEvaluation: z
    .object({
      monthly: z
        // shortfall 은 엔진이 정책 버전의 비교 대상(V7·V8: 그 달 순현금흐름)으로 판정한 미달액이다.
        // 화면은 이 값으로 미달 달을 센다 — 월말 잔액과 목표를 다시 비교하지 않는다 (BR-046).
        .array(
          z.object({
            month: z.string(),
            targetBalance: z.number().int().safe(),
            shortfall: z.number().int().safe().min(0),
          }),
        )
        .length(12),
      limitations: z.array(z.string()).default([]),
    })
    .nullish(),
  monthly: z
    .array(
      z.object({
        month: z.string().regex(/^\d{4}-(0[1-9]|1[0-2])$/),
        endingBalance: z.number().int().safe(),
        netCashFlow: z.number().int().safe(),
        // 매출 축. 분모가 없으면 서버가 빼서 보낸다 — 0으로 채우지 않는다 (Spec 2026-09-27 placement-chart-tabs).
        baselineRevenue: z.number().int().safe().nullish(),
        plannedRevenue: z.number().int().safe().nullish(),
      }),
    )
    .length(12),
})
export function checkedEditorPreview(raw: unknown, scenarioVersion: number, twinVersion: number) {
  const result = previewSchema.parse(raw)
  if (
    result.inputVersion !== scenarioVersion ||
    result.scenarioVersion !== scenarioVersion ||
    result.twinVersion !== twinVersion
  )
    throw Error('미리보기 기준이 달라요.')
  const indices = result.monthly.map(
    ({ month }) => Number(month.slice(0, 4)) * 12 + Number(month.slice(5)),
  )
  if (indices.some((value, index) => index > 0 && value !== indices[index - 1]! + 1))
    throw Error('미리보기 월 순서가 올바르지 않아요.')
  if (
    result.goalEvaluation &&
    result.goalEvaluation.monthly.some((row, index) => row.month !== result.monthly[index]?.month)
  )
    throw Error('목표 금액의 월 기준이 달라요.')
  return result
}
