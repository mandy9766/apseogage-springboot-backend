import { z } from 'zod'
import { apiFetch } from '@/shared/api'
import { scenarioEditorApi, type EditorScenario } from '@/features/scenario-draft/scenarioEditorApi'
import type { DraftScope } from '@/features/scenario-draft/scenarioDraftStore'
import {
  ManagementCancelled,
  ManagementPreflightError,
  type ManagementConnection,
  type CopiedDraft,
} from './management'

export { ManagementCancelled } from './management'
const receiptSchema = z.object({
  scenarioId: z.string().regex(/^scn_[A-Za-z0-9]+$/),
  sourceScenarioId: z.string(),
  status: z.literal('DRAFT'),
  scenarioVersion: z.literal(1),
  cards: z.array(z.object({ cardId: z.string() })),
  evaluation: z.null(),
})
type ConfirmReplacement = (draft: EditorScenario, signal: AbortSignal) => Promise<boolean>

export function createPublicManagement(
  scope: DraftScope,
  confirmReplacement: ConfirmReplacement,
  open: (draft: EditorScenario) => void,
): ManagementConnection {
  return {
    userId: scope.userId,
    bind: (plan) => ({
      ...scope,
      scenarioId: plan.scenarioId,
      scenarioVersion: plan.scenarioVersion,
      status: plan.status,
      remove:
        plan.status === 'ACTIVE'
          ? undefined
          : (signal) => scenarioEditorApi.discard(scope, plan.scenarioId, signal),
      copy: async ({ name, signal }) => {
        const draft = await scenarioEditorApi.resume(scope, signal)
        signal.throwIfAborted()
        if (draft) {
          if (!(await confirmReplacement(draft, signal))) throw new ManagementCancelled()
          signal.throwIfAborted()
          const current = await scenarioEditorApi.detail(scope, draft.scenarioId, signal)
          signal.throwIfAborted()
          if (current.scenarioVersion !== draft.scenarioVersion || current.etag !== draft.etag)
            throw new ManagementPreflightError('작성 중인 초안이 변경됐어요. 다시 확인해 주세요.')
          await scenarioEditorApi.discard(scope, draft.scenarioId, signal, draft.etag)
          signal.throwIfAborted()
        }
        const receipt = receiptSchema.parse(
          await apiFetch<unknown>(
            `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/scenarios/${encodeURIComponent(plan.scenarioId)}/copy`,
            { method: 'POST', body: JSON.stringify({ name, useLatestTwin: false }), signal },
          ),
        )
        if (
          receipt.sourceScenarioId !== plan.scenarioId ||
          receipt.scenarioId === plan.scenarioId ||
          receipt.cards.some((card) => plan.cards.some((old) => old.cardId === card.cardId)) ||
          new Set(receipt.cards.map((card) => card.cardId)).size !== receipt.cards.length
        )
          throw new Error('Copy receipt mismatch')
        return {
          scenarioId: receipt.scenarioId,
          sourceScenarioId: receipt.sourceScenarioId,
          status: receipt.status,
          scenarioVersion: String(receipt.scenarioVersion),
        }
      },
      readCopy: async (receipt, signal): Promise<CopiedDraft> => {
        const draft = await scenarioEditorApi.detail(scope, receipt.scenarioId, signal)
        signal.throwIfAborted()
        if (
          String(draft.scenarioVersion) !== receipt.scenarioVersion ||
          draft.etag !== `"${draft.scenarioVersion}"` ||
          !draft.evaluation ||
          draft.evaluation.saved !== null ||
          draft.evaluation.latest !== null ||
          new Set(draft.cards.map((card) => card.cardId)).size !== draft.cards.length
        )
          throw new Error('Copied draft changed')
        return {
          scenarioId: draft.scenarioId,
          name: draft.name,
          status: draft.status,
          scenarioVersion: String(draft.scenarioVersion),
          cards: draft.cards.map((card) => ({
            cardId: card.cardId,
            title: card.title,
            amount: null,
            executionMonths: card.executionMonths,
            completed: null,
          })),
        }
      },
      openEditor: async (target, signal) => {
        if (
          target.userId !== scope.userId ||
          target.businessId !== scope.businessId ||
          target.storeId !== scope.storeId
        )
          throw new Error('Editor scope mismatch')
        const draft = await scenarioEditorApi.detail(scope, target.scenarioId, signal)
        signal.throwIfAborted()
        if (
          String(draft.scenarioVersion) !== target.scenarioVersion ||
          draft.etag !== `"${draft.scenarioVersion}"`
        )
          throw new Error('Editor version mismatch')
        open(draft)
      },
    }),
  }
}
