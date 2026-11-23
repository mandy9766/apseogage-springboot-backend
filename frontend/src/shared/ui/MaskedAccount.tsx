import { maskAccountNumber } from '@/shared/lib/mask'

export interface MaskedAccountProps {
  bankName: string
  accountNumber: string
}

/** 계좌번호는 화면에 전체를 노출하지 않는다 (NFR-006). */
export function MaskedAccount({ bankName, accountNumber }: MaskedAccountProps) {
  return (
    <span data-testid="masked-account">
      {bankName} {maskAccountNumber(accountNumber)}
    </span>
  )
}
