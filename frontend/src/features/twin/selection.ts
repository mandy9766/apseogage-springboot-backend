import { useSession } from '@/features/auth/session'
import { twinScopeKey, validVersion, type TwinScope } from './model'

// Only scoped public version identifiers; no financial response is stored here.
const selectedVersions = new Map<string, number>()
useSession.subscribe((state, previous) => {
  if (state.user?.userId !== previous.user?.userId) selectedVersions.clear()
})

const cursorKey = (scope: TwinScope) => `apseogage:twin-version:v1:${twinScopeKey(scope)}`

/**
 * 고정을 놓고 최신 버전으로 돌아간다 (FR-TWIN-003).
 *
 * **두 곳을 같이 지운다.** {@link versionCursor} 는 메모리 `Map` 을 먼저 읽고 없을 때만
 * `sessionStorage` 를 보므로, 저장소만 지우면 `Map` 의 값이 계속 이긴다.
 *
 * 2026-09-22 운영에서 분석 결과 버전(6)이 고정된 채 남아, 최신이 8 이 된 뒤에도 그 탭은
 * 계속 6 만 읽었다. 가정 저장은 `If-Match: 6` 을 보내 `409 VERSION_CONFLICT` 로 거부됐고,
 * 사장님이 개발자도구로 이 키를 손으로 지워야 했다 —
 * Spec `docs/specs/2026-09-22-stale-twin-version-recovery.md`.
 */
export function clearVersionCursor(scope: TwinScope): void {
  const key = cursorKey(scope)
  selectedVersions.delete(key)
  try {
    sessionStorage.removeItem(key)
  } catch {
    // 저장소를 못 써도 메모리 값은 지웠다. 읽기 우선순위가 Map 이라 효과가 있다.
  }
}

export function versionCursor(scope: TwinScope, version?: number): number | undefined {
  const key = cursorKey(scope)
  if (validVersion(version)) selectedVersions.set(key, version)
  try {
    if (validVersion(version)) sessionStorage.setItem(key, String(version))
    const stored = Number(sessionStorage.getItem(key))
    return selectedVersions.get(key) ?? (validVersion(stored) ? stored : undefined)
  } catch {
    // Restored Jobs remain readable at their exact version even if storage is denied.
    return selectedVersions.get(key)
  }
}
