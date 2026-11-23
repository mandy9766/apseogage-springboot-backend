import { useEffect } from 'react'
import { Route, Routes } from 'react-router-dom'
import { DashboardPreview } from '@/features/dashboard/DashboardPreview'
import { useSession, useSessionRestore } from '@/features/auth'
import { readMonthCursor } from '@/features/twin/monthSelection'
import { PrototypeV7App } from './prototype'

const prototypeViewsByPath = {
  '/diagnosis': 'first',
  '/ai/chat': 'aichat',
  '/alerts': 'first-anomaly',
  '/me': 'mypage',
  '/connections': 'connect',
  '/scenarios/editor': 'sim-intro',
  '/scenarios/result': 'sim-result',
  '/scenarios/saved': 'saved',
} as const

/**
 * 로그인 전에 들어가는 화면 (FR-AUTH-003).
 *
 * **보호 화면 목록이 아니라 공개 화면 목록을 적는다.** 새 화면을 추가할 때 빠뜨리면
 * 보호가 풀리는 쪽이 아니라 로그인으로 가는 쪽으로 실패해야 한다.
 */
const PUBLIC_SCREENS = new Set([
  'intro',
  'login',
  'oauth',
  'signup',
  'reset',
  'reset-sent',
  'reset-new',
  'verify',
  'verify-login',
])

/**
 * 세션 없이 보호 화면을 열려 하는가.
 *
 * 세션이 사라진 뒤에도 보호 화면을 그리면 모든 조회가 401 로 튕기면서 화면 전체가
 * "자료 부족" 으로 보인다. 2026-09-22 운영에서 그 증상을 Twin 계산 문제로 오진했다 —
 * Spec `docs/specs/2026-09-22-assumption-form-prefill.md` §B.
 *
 * 해시가 없으면 앱이 인트로를 그린다. 처음 온 사람을 로그인으로 밀지 않으며, 소셜 콜백도
 * 해시가 없다 — OAuth 리다이렉트 주소에는 `#fragment` 를 쓸 수 없다.
 */
function needsLogin(signedIn: boolean, view?: string): boolean {
  if (signedIn) return false
  const screen = view ?? window.location.hash.replace('#', '').split('?')[0] ?? ''
  if (screen === '') return false
  return !PUBLIC_SCREENS.has(screen)
}

/** 주소창의 해시를 바꾼다. 화면은 해시로 정해지므로 이것이 곧 화면 이동이다. */
function replaceHash(hash: string) {
  if (window.location.hash === hash) return
  window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}${hash}`)
}

/**
 * 세션이 끊긴 뒤 화면이 따라오게 알린다.
 *
 * 해시는 렌더 중에 이미 바꿨지만 `replaceState` 는 `hashchange` 를 일으키지 않는다.
 * 첫 렌더에서는 해시를 바꾼 뒤에 앱이 mount 하므로 이 알림이 필요 없고(같은 값이라 무해),
 * 쓰는 중 만료된 경우에만 실제로 화면을 로그인으로 옮긴다.
 *
 * 로그인 **성공** 시에는 아무것도 하지 않는다. 그때 화면을 다시 mount 시키면 로그인 화면이
 * 이어서 하려던 이동(본인인증·연결 안내)이 사라진다.
 */
function useFollowHashOnSignOut(signedIn: boolean) {
  useEffect(() => {
    if (signedIn) return
    window.dispatchEvent(new HashChangeEvent('hashchange'))
  }, [signedIn])
}

export function App() {
  // 저장된 세션을 되살리는 동안은 아무 화면도 그리지 않는다. 먼저 그리면 보호 API 가 401 을
  // 맞고 로그인 화면으로 튀었다가 복원 완료 후 되돌아온다. 저장분이 없으면 즉시 끝난다.
  const { restoring } = useSessionRestore()
  const signedIn = useSession((s) => s.user) != null
  if (restoring) return null

  return (
    <Routes>
      {/* 화면 미리보기는 보호 API 를 호출하지 않는다. 세션을 요구하지 않는다. */}
      <Route path="/dashboard" element={<DashboardPreview />} />
      {Object.entries(prototypeViewsByPath).map(([path, view]) => (
        <Route key={path} path={path} element={<PrototypeScreen view={view} signedIn={signedIn} />} />
      ))}
      <Route path="*" element={<PrototypeRoot signedIn={signedIn} />} />
    </Routes>
  )
}

function PrototypeRoot({ signedIn }: { signedIn: boolean }) {
  if (needsLogin(signedIn)) replaceHash('#login')
  useFollowHashOnSignOut(signedIn)

  return <PrototypeV7App />
}

interface PrototypeScreenProps {
  view: (typeof prototypeViewsByPath)[keyof typeof prototypeViewsByPath]
  signedIn: boolean
}

function PrototypeScreen({ view, signedIn }: PrototypeScreenProps) {
  const hash =
    view === 'first' && readMonthCursor(window.location.hash) ? window.location.hash : `#${view}`

  // 경로로 들어온 화면도 같은 판정을 받는다. /diagnosis 는 보호 화면이다.
  replaceHash(needsLogin(signedIn, view) ? '#login' : hash)
  useFollowHashOnSignOut(signedIn)

  return <PrototypeV7App key={view} />
}
