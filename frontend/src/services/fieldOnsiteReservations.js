import { adminRequest } from './adminData'

// 같은 접수 요청의 재시도에는 동일한 키를 사용한다.
export const quoteFieldOnsite = body => adminRequest('post', '/onsite-reservations/availability', { data: body })
export const createFieldOnsite = (body, key) => adminRequest('post', '/onsite-reservations', {
  data: body,
  headers: { 'Idempotency-Key': key },
})
export const listFieldOnsite = page => adminRequest('get', '/field-reservations/onsite', { params: { page, size: 10 } })
