import { apiFetch, type components } from '@/shared/api'

type Schemas = components['schemas']
export type ChatContext = Schemas['AiQueryContextResponse']
export type ChatAnswer = Schemas['AiChatAnswerResponse']
export type ChatTurn = Schemas['AiChatTurn']
export type ChatPlanItem = Schemas['AiChatActionPayloadItem']
export type ChatQuestion = Schemas['AiChatQuestionRequest']
export interface ChatScope {
  userId: string
  businessId: string
  storeId: string
}

function path(scope: ChatScope) {
  return `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/ai`
}

export const aiChatApi = {
  context: (scope: ChatScope, signal: AbortSignal) =>
    apiFetch<ChatContext>(`${path(scope)}/context`, { signal }),
  ask: (scope: ChatScope, question: ChatQuestion, signal: AbortSignal) =>
    apiFetch<ChatAnswer>(`${path(scope)}/questions`, {
      method: 'POST',
      body: JSON.stringify(question),
      signal,
    }),
}
