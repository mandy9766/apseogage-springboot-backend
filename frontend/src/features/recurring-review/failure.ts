import { ApiError } from '@/shared/api/client'
export function failureMessage(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 400 && error.body.code === 'VALIDATION_ERROR' && error.message.trim())
      return error.message
    if (error.status === 401) return '다시 로그인한 뒤 확인해 주세요.'
    if (error.status === 403) return '이 가게의 후보를 처리할 권한이 없습니다.'
    if (error.status === 404) return '후보 또는 연결 경로를 찾을 수 없습니다.'
    if (error.status === 409) return '후보 상태가 바뀌었습니다. 목록을 다시 확인해 주세요.'
  }
  return '요청 결과를 확인하지 못했습니다. 목록을 새로고침해 저장 여부를 확인한 뒤 다시 시도해 주세요.'
}
