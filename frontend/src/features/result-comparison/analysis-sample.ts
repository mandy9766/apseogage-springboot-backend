import type { ComparisonSnapshot } from './model'
import { demoComparison } from './sample'

// Hand-authored visual fixture ONLY. Never used as a fallback for a live result.
export const demoAnalysisComparison: ComparisonSnapshot = {
  ...demoComparison,
  analysis: {
    context: {
      businessId: demoComparison.businessId,
      storeId: demoComparison.storeId,
      resultId: demoComparison.plan.id,
      scenarioVersion: demoComparison.scenarioVersion,
      basis: { ...demoComparison.plan.basis },
      asOf: demoComparison.asOf,
      runType: demoComparison.runType,
    },
    cause: {
      status: 'ready',
      data: {
        ...demoComparison.report!.cause,
        evidence: [
          '직원 채용 카드와 11월 지급 일정 · 샘플',
          '월말 회복 전, 11월 25일의 일별 최저 잔액 확인',
        ],
      },
    },
    improvements: {
      status: 'ready',
      data: [
        {
          suggestionId: 'sample-suggestion-1',
          candidateResultId: 'sample-candidate-1',
          basis: { ...demoComparison.plan.basis },
          riskResolution: 'DAILY',
          change: '직원 채용을 12월로 옮기면',
          minimumBalance: 5_100_000,
          minimumBalanceDelta: 900_000,
          tradeoffs: ['인력 확보와 추가 매출 효과도 한 달 늦게 시작돼요.'],
          evidence: [
            '실행 월만 11월에서 12월로 변경한 예시',
            '다른 카드의 금액과 기간은 유지한 조건',
          ],
          limitations: ['이 금액은 화면 확인용 예시이며, 실제 시뮬레이션 결과가 아니에요.'],
        },
        {
          suggestionId: 'sample-suggestion-2',
          candidateResultId: 'sample-candidate-2',
          basis: { ...demoComparison.plan.basis },
          riskResolution: 'DAILY',
          change: '직원 채용 규모를 줄이면',
          minimumBalance: 4_800_000,
          minimumBalanceDelta: 600_000,
          tradeoffs: ['인력 지원 효과가 줄어들 수 있어요.'],
          evidence: ['채용 비용과 사용자 입력 효과를 함께 변경한 예시'],
          limitations: ['시연용 조건이며 인건비 절감이나 매출 효과를 보장하지 않아요.'],
        },
      ],
    },
    evidence: {
      status: 'ready',
      data: {
        sources: [
          {
            label: '매장 거래·POS · 샘플',
            period: '2025.09–2026.08',
            asOf: demoComparison.asOf,
            quality: '실제 수집 자료가 아닌 화면 확인용 예시',
          },
        ],
        assumptions: [
          '카드의 실행 월·금액·효과 기간을 고정한 예시',
          '지키기형 정책을 사용한 결과 예시',
        ],
        limitations: [
          '손님의 반응이나 주변 매장의 대응은 반영하지 않았어요.',
          '샘플의 금액과 설명은 실제 가게의 전망이 아니에요.',
        ],
        forecastModelVersion: 'sample-forecast-1',
      },
    },
  },
}
