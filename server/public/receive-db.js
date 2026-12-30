// Notification history. Kept only in this browser; shared by the page and its worker.
const MAX_ITEMS = 200;

function openDb() {
  return new Promise((resolve, reject) => {
    const r = indexedDB.open('notibot', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('items', { keyPath: 'id' }).createIndex('at', 'at');
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
  });
}

async function withItems(mode, work) {
  const db = await openDb();
  try {
    return await new Promise((resolve, reject) => {
      const tx = db.transaction('items', mode);
      const req = work(tx.objectStore('items'));
      tx.oncomplete = () => resolve(req && req.result);
      tx.onerror = tx.onabort = () => reject(tx.error);
    });
  } finally {
    db.close();
  }
}

const listItems = async () =>
  (await withItems('readonly', (s) => s.index('at').getAll())).reverse();
const clearItems = () => withItems('readwrite', (s) => s.clear());

async function saveItem(item) {
  await withItems('readwrite', (s) => s.put(item));
  const old = (await listItems()).slice(MAX_ITEMS);
  if (old.length) await withItems('readwrite', (s) => { old.forEach((i) => s.delete(i.id)); });
}
