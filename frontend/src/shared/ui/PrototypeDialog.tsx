import * as Dialog from '@radix-ui/react-dialog'
import { useRef } from 'react'
import type { CSSProperties, ReactElement } from 'react'

export const PrototypeDialogTitle = Dialog.Title

/** Adds modal behavior around the approved prototype's existing content and styles. */
export function PrototypeDialog({
  label,
  onClose,
  style,
  children,
}: {
  label: string
  onClose: () => void
  style: CSSProperties
  children: ReactElement
}) {
  const opener = useRef<HTMLElement | null>(null)
  return (
    <Dialog.Root
      open
      onOpenChange={(open) => {
        if (!open) onClose()
      }}
    >
      <Dialog.Portal>
        <Dialog.Overlay asChild>
          <div className="prototype-dialog-overlay" style={style} onClick={onClose}>
            <Dialog.Content
              asChild
              aria-label={label}
              aria-describedby={undefined}
              onOpenAutoFocus={() => {
                opener.current =
                  document.activeElement instanceof HTMLElement ? document.activeElement : null
              }}
              onCloseAutoFocus={(event) => {
                if (opener.current?.isConnected) {
                  event.preventDefault()
                  opener.current.focus()
                }
              }}
            >
              <div
                className="prototype-dialog-content"
                onClick={(event) => event.stopPropagation()}
              >
                {children}
              </div>
            </Dialog.Content>
          </div>
        </Dialog.Overlay>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
