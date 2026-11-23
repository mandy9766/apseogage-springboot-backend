import type { Layout } from './layoutHistory'
export interface PreviewPlacement extends Layout {
  rip: Record<string, unknown>
  source: Record<string, string>
}

/** Keep unchanged cards; only the card whose schedule changed uses its new period. */
export function reconcilePlacement(
  cards: string[],
  initial: Layout['span'],
  source: Record<string, string>,
  defaultRip: Record<string, unknown>,
  previous?: PreviewPlacement | null,
): Layout & { rip: Record<string, unknown> } {
  return structuredClone({
    span: Object.fromEntries(
      cards.map((id) => [
        id,
        previous?.source[id] === source[id] && previous?.span[id]
          ? previous.span[id]
          : initial[id]!,
      ]),
    ),
    locks: Object.fromEntries(
      cards
        .filter((id) => previous && Object.hasOwn(previous.locks, id))
        .map((id) => [id, previous!.locks[id]!]),
    ),
    rip: Object.fromEntries(cards.map((id) => [id, previous?.rip[id] ?? defaultRip[id]])),
  })
}

export function validPreviewLayout(
  layout: Layout,
  cards: string[],
  initial: Layout['span'],
  plans: Record<string, { starts: number[]; len: number }> | null,
): boolean {
  return (
    Object.keys(layout.span).length === cards.length &&
    Object.keys(layout.locks).every((id) => cards.includes(id)) &&
    cards.every((id) => {
      const span = layout.span[id],
        base = initial[id]
      if (
        !span ||
        !base ||
        !span.every(Number.isInteger) ||
        span[0] < 0 ||
        span[1] > 11 ||
        span[1] < span[0]
      )
        return false
      const duration = plans?.[id]?.len ?? base[1] - base[0] + 1
      // The preview's initial multi-start envelope and its recommended one-run layout coexist.
      return (
        span[0] + duration <= 12 &&
        (span[1] - span[0] === duration - 1 || span[1] - span[0] === base[1] - base[0])
      )
    })
  )
}
