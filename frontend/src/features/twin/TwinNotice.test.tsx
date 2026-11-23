import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api'
import { TwinNotice } from './TwinReport'
import type { useTwin } from './useTwin'

afterEach(cleanup)
it('distinguishes a missing Twin from an authentication failure', () => {
  const state = { error: new ApiError(404, { code: 'TWIN_NOT_FOUND', message: '없음', requestId: 'req_qa' }), refresh: vi.fn() } as unknown as ReturnType<typeof useTwin>
  render(<TwinNotice state={state} />)
  expect(screen.getByText(/아직 생성된 분석 자료가 없어요/)).toBeInTheDocument()
  expect(screen.getByRole('link', { name: '자료 연결·분석 준비하기' })).toHaveAttribute('href', '#connect')
  expect(screen.queryByText(/로그인과 가게 선택을 확인/)).not.toBeInTheDocument()
})
