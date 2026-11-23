import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '../session'

/** 마이페이지 프로필은 로그인한 사람이다 — 프로토타입 데모 값(김철수·chulsoo.kim)이 남아 있으면 안 된다. */

function at(url: string) {
  window.history.replaceState(null, '', url)
  return render(<AppProviders><App /></AppProviders>)
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  useSession.getState().clear()
  window.history.replaceState(null, '', '/')
})

describe('/#mypage 프로필', () => {
  it('로그인 응답의 표시 이름·이메일을 보여주고 데모 값은 없다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({ identities: [], identityVerified: false })))
    useSession.getState().signIn(
      { accessToken: 'a', refreshToken: 'r', user: { userId: 'usr_1', email: 'owner@example.com', nickname: '박사장' } },
      true,
    )
    at('/#mypage')

    await waitFor(() => expect(screen.getByText('박사장 사장님')).toBeInTheDocument())
    expect(screen.getByText('owner@example.com')).toBeInTheDocument()
    expect(screen.queryByText(/chulsoo\.kim/)).not.toBeInTheDocument()
    expect(screen.queryByText(/010-1234-5678/)).not.toBeInTheDocument()
    expect(screen.queryByText(/김철수/)).not.toBeInTheDocument()
  })

  it('소셜 계정처럼 이메일이 없으면 지어내지 않고 미등록으로 표시한다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({ identities: [], identityVerified: false })))
    useSession.getState().signIn(
      { accessToken: 'a', refreshToken: 'r', user: { userId: 'usr_2', email: null, nickname: '카카오사장' } },
      true,
    )
    at('/#mypage')

    await waitFor(() => expect(screen.getByText('카카오사장 사장님')).toBeInTheDocument())
    expect(screen.getByText('이메일 미등록')).toBeInTheDocument()
  })
})
