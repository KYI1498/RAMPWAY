// 1. 화면 · resourceAttachments
const databaseName = 'rampway-admin-resource-preview'
const storeName = 'attachments'

function openDatabase() {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(databaseName, 1)
    request.onupgradeneeded = () => request.result.createObjectStore(storeName)
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  })
}

async function run(mode, operation) {
  const database = await openDatabase()
  try {
    return await new Promise((resolve, reject) => {
      const transaction = database.transaction(storeName, mode)
      const request = operation(transaction.objectStore(storeName))
      transaction.oncomplete = () => resolve(request.result)
      transaction.onabort = () => reject(transaction.error ?? request.error)
    })
  } finally {
    database.close()
  }
}

export const saveResourceAttachment = (id, file) => run('readwrite', store => store.put(file, id))
export const getResourceAttachment = id => run('readonly', store => store.get(id))
export const removeResourceAttachment = id => run('readwrite', store => store.delete(id))
