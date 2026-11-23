import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { ShortfallLabel, StatusBadge } from './index'

describe('StatusBadge (NFR-023, FR-TWIN-011)', () => {
  it('색상 외에 텍스트를 반드시 렌더한다', () => {
    render(<StatusBadge tone="critical" label="잔액 부족" />)
    expect(screen.getByText('잔액 부족')).toBeInTheDocument()
  })

  it('아이콘도 함께 렌더한다 — 색상만으로 구분하지 않는다', () => {
    render(<StatusBadge tone="warning" label="주의" />)
    const badge = screen.getByTestId('status-badge')
    expect(badge.textContent).not.toBe('주의') // 아이콘이 추가로 존재
    expect(badge.querySelector('[aria-hidden="true"]')).not.toBeNull()
  })

  it('tone 별로 서로 다른 아이콘을 쓴다', () => {
    const { rerender } = render(<StatusBadge tone="ok" label="정상" />)
    const okIcon = screen.getByTestId('status-badge').querySelector('[aria-hidden="true"]')?.textContent
    rerender(<StatusBadge tone="critical" label="위험" />)
    const critIcon = screen.getByTestId('status-badge').querySelector('[aria-hidden="true"]')?.textContent
    expect(okIcon).not.toBe(critIcon)
  })
})

describe('ShortfallLabel', () => {
  it('Cash Gap 과 최소 유지 잔액 위반을 다른 문구로 표시한다', () => {
    const { rerender } = render(<ShortfallLabel balance={-1} minimumReserve={3_000_000} />)
    expect(screen.getByText(/Cash Gap/)).toBeInTheDocument()

    rerender(<ShortfallLabel balance={1_000_000} minimumReserve={3_000_000} />)
    expect(screen.getByText('최소 유지 잔액 미달')).toBeInTheDocument()
    expect(screen.queryByText(/Cash Gap/)).toBeNull()
  })
})
