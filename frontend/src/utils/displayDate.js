// 1. 공통 도우미 · displayDate
export function formatDisplayDate(value, locale, options = {}) {
  const date = new Date(value ?? '')
  if (Number.isNaN(date.getTime())) return ''

  const formatter = new Intl.DateTimeFormat(locale, {
    timeZone: 'Asia/Seoul',
    ...options,
  })
  const parts = formatter.formatToParts(date)
  const lastDatePart = parts.findLastIndex(({ type }) => ['year', 'month', 'day'].includes(type))

  return parts.map(({ type, value }, index) =>
    type === 'literal' && index === lastDatePart + 1 ? value.replace(/^\./, '') : value,
  ).join('').replace(/\.$/, '')
}
