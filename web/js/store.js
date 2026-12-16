// Local storage for the web app: IndexedDB, one store per kind of record.
// Everything stays in this browser on this device; nothing syncs unless the student signs in.

const DB_NAME = 'smartstudy-ai';
const VERSION = 1;
export const STORES = {
  modules: 'id',      // {id, code, name, programming, color, createdAt}
  documents: 'id',    // {id, moduleId, name, category, pageCount, sha, source, aiDone, createdAt}
  pages: 'id',        // {id, documentId, moduleId, number, text}
  cards: 'id',        // {id, moduleId, documentId, pageId, kind, question, answer, keyTerms, topic, origin, srs}
  questions: 'id',    // {id, moduleId, paperId, pageId, number, sub, text, marks, type, difficulty, language, options, correct, expected, keyTerms, origin, srs, attempts}
  papers: 'id',       // {id, moduleId, year, session, totalMarks, source}
  attempts: 'id',     // {id, questionId, moduleId, at, awarded, marks, correct, answer, evaluator}
  challenges: 'day',  // {day, ids, done:{id:attemptId}, target, shortfall, completedAt}
  meta: 'key',        // {key, value}
};
const INDEXES = {
  documents: ['moduleId'], pages: ['documentId', 'moduleId'], cards: ['moduleId', 'documentId'],
  questions: ['moduleId', 'paperId'], papers: ['moduleId'], attempts: ['questionId', 'moduleId'],
};

let dbp = null;
export function open() {
  if (dbp) return dbp;
  dbp = new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      for (const [name, key] of Object.entries(STORES)) {
        if (db.objectStoreNames.contains(name)) continue;
        const s = db.createObjectStore(name, { keyPath: key });
        (INDEXES[name] || []).forEach(i => s.createIndex(i, i));
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
  return dbp;
}
const done = r => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });
async function tx(stores, mode = 'readonly') { return (await open()).transaction(stores, mode); }

export async function get(store, key) { return done((await tx(store)).objectStore(store).get(key)); }
export async function all(store) { return done((await tx(store)).objectStore(store).getAll()); }
export async function by(store, index, value) { return done((await tx(store)).objectStore(store).index(index).getAll(value)); }
export async function put(store, value) { const t = await tx(store, 'readwrite'); t.objectStore(store).put(value); return new Promise((r, j) => { t.oncomplete = () => r(value); t.onerror = () => j(t.error); }); }
export async function putMany(store, values) {
  if (!values.length) return;
  const t = await tx(store, 'readwrite'); const s = t.objectStore(store); values.forEach(v => s.put(v));
  return new Promise((r, j) => { t.oncomplete = r; t.onerror = () => j(t.error); });
}
export async function del(store, key) { const t = await tx(store, 'readwrite'); t.objectStore(store).delete(key); return new Promise(r => { t.oncomplete = r; }); }
export async function delWhere(store, index, value) {
  const t = await tx(store, 'readwrite'); const s = t.objectStore(store);
  const keys = await done(s.index(index).getAllKeys(value)); keys.forEach(k => s.delete(k));
  return new Promise(r => { t.oncomplete = r; });
}
export async function count(store) { return done((await tx(store)).objectStore(store).count()); }
export async function meta(key, fallback = null) { return (await get('meta', key))?.value ?? fallback; }
export async function setMeta(key, value) { return put('meta', { key, value }); }

export async function exportAll() {
  const out = { app: 'smartstudy-ai', version: 1, exportedAt: new Date().toISOString() };
  for (const s of Object.keys(STORES)) out[s] = await all(s);
  return out;
}
export async function importAll(data) {
  if (data?.app !== 'smartstudy-ai') throw new Error('This is not a SmartStudy AI backup file');
  for (const s of Object.keys(STORES)) if (Array.isArray(data[s])) await putMany(s, data[s]);
}
export async function wipe() {
  const db = await open(); const t = db.transaction(Object.keys(STORES), 'readwrite');
  Object.keys(STORES).forEach(s => t.objectStore(s).clear());
  return new Promise(r => { t.oncomplete = r; });
}
export const uid = () => crypto.randomUUID ? crypto.randomUUID() : 'id-' + Date.now().toString(36) + Math.random().toString(36).slice(2);
export async function sha256(text) {
  const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return [...new Uint8Array(buf)].map(b => b.toString(16).padStart(2, '0')).join('');
}
