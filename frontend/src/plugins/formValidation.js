// 1. 앱 설정 · formValidation
import i18n from './i18n'

const notices = new WeakMap()
let nextId = 0
let pendingFocus

// 입력 이름을 사용해 화면마다 같은 형식으로 안내한다.
function fieldLabel(field) {
  const label = field.labels?.[0]
  if (!label) return ''
  const copy = label.cloneNode(true)
  copy.querySelectorAll('input, select, textarea, .ui-field-error, button').forEach(node => node.remove())
  return copy.textContent.trim().replace(/\s+/g, ' ')
}

function objectParticle(label) {
  const code = label.charCodeAt(label.length - 1) - 0xac00
  return code >= 0 && code <= 11171 && code % 28 !== 0 ? '을' : '를'
}

function messageFor(field) {
  const validity = field.validity
  const locale = field.closest('.site-admin') ? 'ko' : i18n.global.locale.value
  const translate = (key, values = {}) => i18n.global.t('validation.' + key, values, { locale })

  if (validity.customError) return field.validationMessage
  if (validity.valueMissing) {
    if (field.type === 'checkbox') return translate('check')
    const label = fieldLabel(field)
    if (['radio', 'select-one', 'select-multiple', 'file', 'date'].includes(field.type)) {
      return label ? translate('chooseField', { field: label, particle: objectParticle(label) }) : translate('choose')
    }
    if (label) return translate('requiredField', { field: label, particle: objectParticle(label) })
    return translate('required')
  }
  if (validity.typeMismatch && field.type === 'email') return translate('email')
  if (validity.tooShort) return translate('minLength', { count: field.minLength })
  if (validity.tooLong) return translate('maxLength', { count: field.maxLength })
  if (validity.rangeUnderflow) return translate('minimum', { value: field.min })
  if (validity.rangeOverflow) return translate('maximum', { value: field.max })
  return translate('format')
}

function showError(field) {
  let notice = notices.get(field)
  if (!notice) {
    const message = document.createElement('span')
    message.id = `rampway-validation-${++nextId}`
    message.className = 'ui-field-error'
    message.setAttribute('role', 'alert')
    const anchor = ['checkbox', 'radio'].includes(field.type) ? field.closest('label') ?? field : field
    anchor.after(message)
    notice = { message, previousInvalid: field.getAttribute('aria-invalid') }
    notices.set(field, notice)
  }
  const describedBy = field.getAttribute('aria-describedby')?.split(/\s+/).filter(Boolean) ?? []
  if (!describedBy.includes(notice.message.id)) {
    field.setAttribute('aria-describedby', [...describedBy, notice.message.id].join(' '))
  }
  field.setAttribute('aria-invalid', 'true')
  field.setAttribute('data-rampway-invalid', '')
  notice.message.textContent = messageFor(field)
}

// 2. 오류 초기화
function clearError(field) {
  const notice = notices.get(field)
  if (!notice) return
  const describedBy = field.getAttribute('aria-describedby')?.split(/\s+/)
    .filter(id => id && id !== notice.message.id)
  if (describedBy?.length) field.setAttribute('aria-describedby', describedBy.join(' '))
  else field.removeAttribute('aria-describedby')
  if (notice.previousInvalid === null) field.removeAttribute('aria-invalid')
  else field.setAttribute('aria-invalid', notice.previousInvalid)
  field.removeAttribute('data-rampway-invalid')
  notice.message.remove()
  notices.delete(field)
}

export default {
  install() {
    // 브라우저의 제출 차단은 유지하고, 기본 말풍선만 필드 아래 안내로 바꾼다.
    document.addEventListener('invalid', event => {
      const field = event.target
      if (!field.validity || !field.closest('#app')) return
      event.preventDefault()
      showError(field)
      if (!pendingFocus) {
        pendingFocus = field
        queueMicrotask(() => {
          pendingFocus?.focus()
          pendingFocus = null
        })
      }
    }, true)

    const refresh = ({ target }) => {
      if (notices.has(target)) {
        if (target.validity.valid) clearError(target)
        else showError(target)
      }
      if (target.type === 'radio' && target.name && target.form) {
        for (const field of target.form.elements) {
          if (field.type === 'radio' && field.name === target.name && field.validity.valid) clearError(field)
        }
      }
    }
    document.addEventListener('input', refresh)
    document.addEventListener('change', refresh)
    document.addEventListener('reset', ({ target }) => {
      for (const field of target.elements ?? []) clearError(field)
    }, true)
  },
}
