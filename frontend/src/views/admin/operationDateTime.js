const dateFormatter = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
})
const timeFormatter = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})

export function koreaDate(value = new Date()) {
  const date = new Date(value)
  return Number.isFinite(date.getTime()) ? dateFormatter.format(date) : ''
}

export function koreaTime(value) {
  if (value == null || value === '') return ''
  const date = new Date(value)
  return Number.isFinite(date.getTime()) ? timeFormatter.format(date) : ''
}
