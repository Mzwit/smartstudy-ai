// Import from StudyOS (the student's passcode-protected study site). Same format as the
// Android app: data/content.bin is AES-256-GCM (12-byte IV first), key = PBKDF2-SHA256(passcode).
// Decryption happens in this browser; the passcode is never stored or sent anywhere.
import { classify, difficulty, language, parsePaper } from './engines.js';

export const DEFAULT_SITE = 'https://mzwit.github.io/studyos/';

export const normalisePasscode = raw => raw.trim().toLowerCase().replace(/[\s_‐-―−]+/g, '-');
const b64 = s => Uint8Array.from(atob(s), c => c.charCodeAt(0));

async function deriveKey(passcode, salt) {
  const base = await crypto.subtle.importKey('raw', new TextEncoder().encode(normalisePasscode(passcode)), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({ name: 'PBKDF2', hash: 'SHA-256', salt: b64(salt.salt), iterations: salt.iter },
    base, { name: 'AES-GCM', length: 256 }, false, ['decrypt']);
}
const decrypt = (key, bytes) => crypto.subtle.decrypt({ name: 'AES-GCM', iv: bytes.slice(0, 12) }, key, bytes.slice(12));

export async function fetchAndOpen(passcode, site, progress = () => {}) {
  const base = (site || DEFAULT_SITE).trim().replace(/\/?$/, '/');
  if (!/^https:\/\//.test(base) && !/^http:\/\/(localhost|127\.0\.0\.1)/.test(base)) throw new Error('The StudyOS address must start with https://');
  progress('Downloading from StudyOS…');
  let saltRes, binRes;
  try {
    [saltRes, binRes] = await Promise.all([fetch(base + 'data/salt.json', { cache: 'no-store' }), fetch(base + 'data/content.bin', { cache: 'no-store' })]);
  } catch { throw new Error('Could not reach StudyOS. Check your internet connection.'); }
  if (!saltRes.ok || !binRes.ok) throw new Error(`StudyOS answered ${saltRes.ok ? binRes.status : saltRes.status}`);
  const salt = await saltRes.json(); const bin = new Uint8Array(await binRes.arrayBuffer());
  progress('Unlocking with your passcode…');
  const key = await deriveKey(passcode, salt);
  try {
    const check = new TextDecoder().decode(await decrypt(key, b64(salt.check)));
    if (check !== 'studyos-ok') throw 0;
  } catch { throw new Error('That passcode does not open StudyOS. Use the same passcode as on the website.'); }
  return JSON.parse(new TextDecoder().decode(await decrypt(key, bin)));
}

// ---- Mapping into SmartStudy's structure (same rules as the Android importer) ----
export const useAi = u => u.kind !== 'reference';
export function category(u) {
  if (u.kind === 'answers' || u.kind === 'reference') return 'STUDY_GUIDE';
  if (u.num === 0 && /overview/i.test(u.title)) return 'COURSE_OUTLINE';
  return 'LECTURE_MATERIAL';
}
export function documentName(m, u) {
  const label = u.label || (u.num === 0 ? 'Overview' : u.kind === 'slides' ? `Unit ${u.num} slides` : `Unit ${u.num}`);
  return `${m.code} ${label} - ${u.title.replace(/ \(lecture slides\)$/, '')}`;
}
export const isProgramming = m => /programming|software/i.test(m.title);
export function paperYear(p, fallback) {
  const t = p.title.match(/\b(20\d\d)\b/); if (t) return +t[1];
  const y = (p.year || '').trim(); const ay = y.match(/^(20\d\d)\s*\/\s*(\d\d)$/); if (ay) return +(ay[1].slice(0, 2) + ay[2]);
  const any = y.match(/\b(20\d\d)\b/); return any ? +any[1] : fallback;
}
export function paperSession(p) {
  const head = p.title.split(/ — | - /)[0].trim();
  return (/^test/i.test(head) ? p.title.trim() : head).slice(0, 60);
}
export function totalMarks(p) {
  const m = (p.instr || '').match(/(\d{2,3})\s*marks/i);
  if (m && !/each/i.test(p.instr)) return +m[1];
  const sum = (p.qs || []).reduce((a, q) => a + q.parts.reduce((b, x) => b + (x.marks || 0), 0), 0);
  return sum || null;
}
export function paperQuestions(p) {
  if (!p.qs?.length) return parsePaper(p.text);
  const out = []; const seen = new Set();
  for (const q of p.qs) for (const part of q.parts) {
    if (!part.text?.trim()) continue;
    const context = `${q.title || ''}\n${part.text}`.toLowerCase();
    const sub = part.label.trim().replace(new RegExp(`^${q.n}(?=[.)a-z]|$)`), '').replace(/^[.) ]+|[.) ]+$/g, '');
    const key = q.n + sub; if (seen.has(key)) continue; seen.add(key);
    out.push({ number: String(q.n), sub, text: part.text.trim(), marks: part.marks ?? null, type: classify(part.text, context, []),
      difficulty: difficulty(part.marks), language: language(context), options: [] });
  }
  return out;
}
