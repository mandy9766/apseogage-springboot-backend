/**
 * 챗봇 → 시뮬레이션 화면 핸드오프 (Spec 2026-09-27-chat-agent-and-area-insights 화면 4).
 *
 * 화면 메모리에만 둔다 — 저장소·서버에 남기지 않는다. 시뮬레이션 편집기가 한 번 읽고 비운다.
 * 이 값으로는 아무 요청도 보내지 않는다. 저장은 사장님이 "다음" 을 눌러야 한다 (FR-AI-020).
 */
export interface ChatHandoffItem {
  presetId: string | null
  title: string | null
  /** 원 */
  amount: number | null
  /** YYYY-MM */
  startMonth: string | null
  durationMonths: number | null
}

/** 최상위 필드는 첫 계획이다. `items` 는 대화에서 모은 계획 전부 (Spec 2026-09-27-chat-plan-basket 화면 3). */
export interface ChatHandoff extends ChatHandoffItem {
  items?: ChatHandoffItem[]
}

/** 넘겨받은 계획들. `items` 가 없거나 비었으면 최상위 필드 하나를 계획 하나로 본다(옛 응답). */
export function chatHandoffItems(handoff: ChatHandoff): ChatHandoffItem[] {
  if (Array.isArray(handoff.items) && handoff.items.length) return handoff.items
  const { presetId, title, amount, startMonth, durationMonths } = handoff
  return [{ presetId, title, amount, startMonth, durationMonths }]
}

let pending: ChatHandoff | null = null

export function setChatHandoff(handoff: ChatHandoff): void {
  pending = { ...handoff }
}

/** 비우지 않고 본다. 렌더 중에 읽을 때 쓴다(StrictMode 가 초기화 함수를 두 번 불러도 같은 값). */
export function peekChatHandoff(): ChatHandoff | null {
  return pending
}

/** 읽고 비운다. 한 번만 소비된다. */
export function takeChatHandoff(): ChatHandoff | null {
  const handoff = pending
  pending = null
  return handoff
}
