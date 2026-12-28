// 1. 서버 요청 및 응답 · adminCsv
// 스프레드시트에서 수식으로 해석될 수 있는 사용자 입력을 텍스트로 내보낸다.
function cell(value) {
  let text = String(value ?? '')
  if (/^[\s]*[=+\-@\t\r]/.test(text)) text = "'" + text
  return '"' + text.replaceAll('"', '""') + '"'
}

export function downloadAdminCsv(filename, columns, rows) {
  const csv = [columns.map(([, label]) => cell(label)).join(','),
    ...rows.map(row => columns.map(([key]) => cell(row[key])).join(','))].join('\r\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = filename + '.csv'
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
