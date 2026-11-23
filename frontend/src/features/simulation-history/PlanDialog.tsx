import * as Dialog from '@radix-ui/react-dialog'
import { useRef } from 'react'
import type { ReactNode } from 'react'
import './history.css'

export function PlanDialog({
  open,
  onClose,
  title,
  description,
  children,
  wide = false,
  busy = false,
}: {
  open: boolean
  onClose: () => void
  title: string
  description: string
  children: ReactNode
  wide?: boolean
  busy?: boolean
}) {
  const opener = useRef<HTMLElement | null>(null)
  const content = useRef<HTMLDivElement | null>(null)
  return (
    <Dialog.Root
      open={open}
      onOpenChange={(value) => {
        if (!value && !busy) onClose()
      }}
    >
      <Dialog.Portal>
        <Dialog.Overlay className="sh-overlay" />
        <Dialog.Content
          ref={content}
          className={`sh-dialog ${wide ? 'sh-dialog-wide' : ''}`}
          onOpenAutoFocus={(event) => {
            opener.current =
              document.activeElement instanceof HTMLElement ? document.activeElement : null
            const input = content.current?.querySelector<HTMLInputElement>('input:not(:disabled)')
            if (input) {
              event.preventDefault()
              input.focus()
            }
          }}
          onCloseAutoFocus={(event) => {
            if (opener.current?.isConnected) {
              event.preventDefault()
              opener.current.focus()
            }
          }}
        >
          <header>
            <div>
              <Dialog.Title>{title}</Dialog.Title>
              <Dialog.Description>{description}</Dialog.Description>
            </div>
            <Dialog.Close disabled={busy} className="sh-close" aria-label="닫기">
              ×
            </Dialog.Close>
          </header>
          <div className="sh-dialog-body">{children}</div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
