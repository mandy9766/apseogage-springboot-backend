/**
 * 민감정보 마스킹 (NFR-006).
 * 계좌번호·개인정보를 화면에 전체 노출하지 않는다.
 */

/** 계좌번호는 마지막 4자리만 남긴다. */
export function maskAccountNumber(accountNumber: string): string {
  const digits = accountNumber.replace(/\D/g, '')
  if (digits.length <= 4) {
    return '*'.repeat(digits.length)
  }
  return `${'*'.repeat(digits.length - 4)}${digits.slice(-4)}`
}

/** 이름은 가운데를 가린다. */
export function maskName(name: string): string {
  if (name.length <= 1) return name
  if (name.length === 2) return `${name[0]}*`
  return `${name[0]}${'*'.repeat(name.length - 2)}${name[name.length - 1]}`
}
