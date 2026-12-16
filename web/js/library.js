// What the screens call: importing, notes, cards, questions, the daily challenge, marking, progress.
import * as db from './store.js';
import { api } from './api.js';
import * as studyos from './studyos.js';
import { SRS, Challenge, extractFromNotes, markOffline, search, level, streak, readiness, epochDay, XP, parsePaper } from './engines.js';

const now = () => Date.now();

// ---------- Settings ----------
export const settings = {
  async get() {
    return { name: '', target: 10, aiEnabled: true, onboarded: false, ...(await db.meta('settings', {})) };
  },
  async set(patch) { const s = { ...(await settings.get()), ...patch }; await db.setMeta('settings', s); return s; },
};

// ---------- Modules ----------
export async function modules() {
  const [mods, cards, qs] = await Promise.all([db.all('modules'), db.all('cards'), db.all('questions')]);
  const t = now();
  return mods.filter(m => !m.deletedAt).sort((a, b) => a.code.localeCompare(b.code)).map(m => {
    const mc = cards.filter(c => c.moduleId === m.id);
    const mastered = mc.filter(c => SRS.status(c.srs, t) === 'mastered').length;
    return { ...m, cards: mc.length, due: mc.filter(c => c.srs && SRS.isDue(c.srs, t)).length + mc.filter(c => !c.srs).length,
      questions: qs.filter(q => q.moduleId === m.id).length, mastered: mc.length ? Math.round(100 * mastered / mc.length) : 0 };
  });
}
export async function addModule(code, name, programming = false) {
  code = code.trim().toUpperCase(); name = name.trim();
  if (!code || !name) throw new Error('Enter a module code and name');
  const existing = (await db.all('modules')).find(m => m.code === code);
  if (existing && !existing.deletedAt) throw new Error(`${code} is already in your modules`);
  const m = existing ? { ...existing, name, deletedAt: null } : { id: db.uid(), code, name, programming, color: (await db.count('modules')) % 6, createdAt: now() };
  await db.put('modules', m); return m;
}
export async function deleteModule(id) {
  for (const s of ['documents', 'pages', 'cards', 'questions', 'papers', 'attempts']) await db.delWhere(s, 'moduleId', id);
  await db.del('modules', id);
}

// ---------- Notes ----------
/** Saves a document with its pages and builds rule-based cards straight away. Returns null when already imported. */
export async function addDocument(moduleId, name, pages, { category = 'LECTURE_MATERIAL', source = 'upload', allowAi = true } = {}) {
  pages = pages.map((t, i) => ({ number: i + 1, text: (typeof t === 'string' ? t : t.text).trim() })).filter(p => p.text);
  if (!pages.length) throw new Error('No text was found in that file');
  const sha = await db.sha256(pages.map(p => p.text).join('\f'));
  if ((await db.by('documents', 'moduleId', moduleId)).some(d => d.sha === sha)) return null;
  const doc = { id: db.uid(), moduleId, name, category, pageCount: pages.length, sha, source, allowAi, aiDone: false, createdAt: now() };
  const pageRows = pages.map(p => ({ id: db.uid(), documentId: doc.id, moduleId, number: p.number, text: p.text }));
  await db.put('documents', doc); await db.putMany('pages', pageRows);
  const r = extractFromNotes(pageRows.map(p => ({ id: p.id, number: p.number, text: p.text })));
  await saveGenerated(moduleId, doc.id, r.cards.map(c => ({ ...c, origin: 'LECTURE_MATERIAL' })),
    r.questions.map(q => ({ ...q, origin: 'PRACTICE_FROM_NOTES' })));
  return doc;
}
async function saveGenerated(moduleId, documentId, cards, questions) {
  const existingQ = new Set((await db.by('cards', 'moduleId', moduleId)).map(c => c.question.toLowerCase()));
  await db.putMany('cards', cards.filter(c => !existingQ.has(c.question.toLowerCase()) && existingQ.add(c.question.toLowerCase())).map(c => ({
    id: db.uid(), moduleId, documentId, pageId: c.pageId || null, kind: c.kind, question: c.question, answer: c.answer,
    keyTerms: c.keyTerms || [], topic: c.topic || null, example: c.example || null, origin: c.origin, srs: null, createdAt: now() })));
  const existingT = new Set((await db.by('questions', 'moduleId', moduleId)).map(q => q.text.toLowerCase()));
  await db.putMany('questions', questions.filter(q => !existingT.has(q.text.toLowerCase()) && existingT.add(q.text.toLowerCase())).map(q => ({
    id: db.uid(), moduleId, paperId: null, pageId: q.pageId || null, number: '', sub: '', text: q.text, marks: q.marks || 2, type: q.type,
    difficulty: q.difficulty || 2, language: q.language || null, options: q.options || [], correct: q.correct ?? null,
    expected: q.expected || '', keyTerms: q.keyTerms || [], origin: q.origin, srs: null, attempts: 0, createdAt: now() })));
}
export const documents = moduleId => db.by('documents', 'moduleId', moduleId).then(d => d.sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true })));
export const pagesOf = documentId => db.by('pages', 'documentId', documentId).then(p => p.sort((a, b) => a.number - b.number));
export async function deleteDocument(id) {
  await db.delWhere('pages', 'documentId', id); await db.delWhere('cards', 'documentId', id); await db.del('documents', id);
}

/** Reads uploaded files in the browser: .txt/.md, .pdf (pdf.js), .docx/.pptx (zip XML). */
export async function readFile(file) {
  const name = file.name.replace(/\.[^.]+$/, ''); const ext = (file.name.split('.').pop() || '').toLowerCase();
  if (file.size > 25 * 1024 * 1024) throw new Error('Files up to 25 MB can be added');
  if (['txt', 'md', 'csv'].includes(ext)) return { name, pages: (await file.text()).split(/\f|\n{3,}/) };
  if (ext === 'pdf') {
    const pdfjs = await loadPdfJs(); const doc = await pdfjs.getDocument({ data: await file.arrayBuffer() }).promise; const pages = [];
    for (let i = 1; i <= doc.numPages; i++) {
      const c = await (await doc.getPage(i)).getTextContent(); let last = null, text = '';
      for (const it of c.items) { const y = it.transform[5]; text += (last != null && Math.abs(y - last) > 3 ? '\n' : (text && !text.endsWith(' ') ? ' ' : '')) + it.str; last = y; }
      pages.push(text);
    }
    if (!pages.join('').trim()) throw new Error('This PDF has no text layer (it is a scan). Add a typed copy instead.');
    return { name, pages };
  }
  if (ext === 'docx' || ext === 'pptx') {
    const JSZip = await loadScript('https://cdnjs.cloudflare.com/ajax/libs/jszip/3.10.1/jszip.min.js', 'JSZip');
    const zip = await JSZip.loadAsync(file);
    const xmlText = xml => { const d = new DOMParser().parseFromString(xml, 'application/xml');
      return [...d.getElementsByTagName(ext === 'docx' ? 'w:p' : 'a:p')].map(p => [...p.getElementsByTagName(ext === 'docx' ? 'w:t' : 'a:t')].map(t => t.textContent).join('')).join('\n'); };
    if (ext === 'docx') return { name, pages: (xmlText(await zip.file('word/document.xml').async('string'))).split(/\n{3,}/) };
    const slides = Object.keys(zip.files).filter(f => /^ppt\/slides\/slide\d+\.xml$/.test(f)).sort((a, b) => +a.match(/\d+/)[0] - +b.match(/\d+/)[0]);
    return { name, pages: await Promise.all(slides.map(async f => xmlText(await zip.file(f).async('string')))) };
  }
  throw new Error('Add .pdf, .docx, .pptx or .txt files');
}
function loadScript(src, global) {
  if (window[global]) return Promise.resolve(window[global]);
  return new Promise((res, rej) => { const s = document.createElement('script'); s.src = src; s.onload = () => res(window[global]); s.onerror = () => rej(new Error('Could not load the file reader. Are you online?')); document.head.append(s); });
}
async function loadPdfJs() {
  const lib = await loadScript('https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.min.js', 'pdfjsLib');
  lib.GlobalWorkerOptions.workerSrc = 'https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.worker.min.js';
  return lib;
}

// ---------- Past papers ----------
export async function addPaper(moduleId, text, { year, session, source = 'upload', parsed } = {}) {
  const qs = parsed || parsePaper(text);
  if (!qs.length) throw new Error('No numbered questions were found. Questions should start like "QUESTION 1" or "1."');
  const y = year || +(text.match(/\b(20\d\d)\b/)?.[1] || new Date().getFullYear()); const s = session || 'Exam';
  if ((await db.by('papers', 'moduleId', moduleId)).some(p => p.year === y && p.session === s)) return null;
  const paper = { id: db.uid(), moduleId, year: y, session: s, source, createdAt: now() };
  await db.put('papers', paper);
  await db.putMany('questions', qs.map(q => ({ id: db.uid(), moduleId, paperId: paper.id, pageId: null, number: q.number, sub: q.sub, text: q.text,
    marks: q.marks || (q.type === 'MULTIPLE_CHOICE' ? 1 : 4), type: q.type, difficulty: q.difficulty, language: q.language, options: q.options || [],
    correct: null, expected: q.guide || '', keyTerms: [], origin: 'PAST_PAPER', srs: null, attempts: 0, createdAt: now() })));
  return { paper, count: qs.length };
}
export const papers = moduleId => db.by('papers', 'moduleId', moduleId).then(p => p.sort((a, b) => b.year - a.year || a.session.localeCompare(b.session)));
export const paperQuestions = paperId => db.by('questions', 'paperId', paperId).then(q => q.sort((a, b) => (+a.number - +b.number) || a.sub.localeCompare(b.sub)));

// ---------- StudyOS import ----------
export async function importStudyOs(passcode, site, progress = () => {}) {
  const content = await studyos.fetchAndOpen(passcode, site, progress);
  let docs = 0, nPapers = 0, nQs = 0, skipped = 0; const ids = {};
  const mods = await db.all('modules');
  for (const m of content.modules) {
    progress(`Adding ${m.code} ${m.title}…`);
    let mod = mods.find(x => x.code === m.code.toUpperCase());
    if (!mod) { mod = { id: db.uid(), code: m.code.toUpperCase(), name: m.title, programming: studyos.isProgramming(m), color: mods.length % 6, createdAt: now() }; mods.push(mod); }
    if (mod.deletedAt) mod.deletedAt = null;
    await db.put('modules', mod); ids[mod.code] = mod.id;
    for (const u of m.units) {
      const pages = u.pages.map(p => p.text).filter(t => t?.trim());
      if (!pages.length) continue;
      const d = await addDocument(mod.id, studyos.documentName(m, u), pages, { category: studyos.category(u), source: 'studyos', allowAi: studyos.useAi(u) });
      d ? docs++ : skipped++;
    }
  }
  progress('Adding past papers…');
  for (const p of content.papers || []) {
    const moduleId = ids[p.module.toUpperCase()]; if (!moduleId) continue;
    const qs = studyos.paperQuestions(p); if (!qs.length) continue;
    const r = await addPaper(moduleId, p.text, { year: studyos.paperYear(p, new Date().getFullYear()), session: studyos.paperSession(p), source: 'studyos', parsed: qs });
    if (r) { nPapers++; nQs += r.count; } else skipped++;
  }
  return { modules: content.modules.map(m => m.code), docs, papers: nPapers, questions: nQs, skipped };
}

// ---------- AI card building (one document at a time; free tier friendly) ----------
let aiRunning = false;
export async function runAiQueue(onChange = () => {}) {
  if (aiRunning || !api.signedIn || !(await settings.get()).aiEnabled) return;
  aiRunning = true;
  try {
    const docs = (await db.all('documents')).filter(d => d.allowAi && !d.aiDone && d.category !== 'PAST_PAPER');
    for (const d of docs) {
      const pages = await pagesOf(d.id);
      for (let i = 0; i < pages.length; i += 30) {
        const batch = pages.slice(i, i + 30).map(p => ({ id: p.id, number: p.number, text: p.text.slice(0, 20000) }));
        let r;
        try { r = await api.extract(d.name, batch); } catch (e) { if (e.offline || e.status === 429 || e.status === 402) return; throw e; }
        if (r.notice && !r.cards.length) return; // daily budget used or AI unavailable: stop for today
        await saveGenerated(d.moduleId, d.id, r.cards.map(c => ({ kind: c.kind, question: c.question, answer: c.answer, keyTerms: c.key_terms, pageId: c.page_id, topic: c.topic, example: c.example, origin: c.origin })),
          r.questions.map(q => ({ type: q.type, text: q.text, marks: q.marks, expected: q.expected_answer, keyTerms: q.key_terms, options: q.options, correct: q.correct_option, language: q.language, pageId: q.page_id, origin: q.origin })));
      }
      await db.put('documents', { ...d, aiDone: true }); onChange();
    }
  } catch (e) { console.warn('AI queue', e); } finally { aiRunning = false; }
}

// ---------- Revision ----------
export async function dueCards(moduleId = null, limit = 30) {
  const t = now(); const cards = moduleId ? await db.by('cards', 'moduleId', moduleId) : await db.all('cards');
  const due = cards.filter(c => c.srs && SRS.isDue(c.srs, t)).sort((a, b) => a.srs.due - b.srs.due);
  const fresh = cards.filter(c => !c.srs).sort((a, b) => a.createdAt - b.createdAt);
  return [...due, ...fresh].slice(0, limit);
}
export async function rateCard(card, rating) {
  const before = card.srs; const srs = SRS.review(card.srs, rating, now());
  await db.put('cards', { ...card, srs });
  await addXp(rating === 'again' || (before && before.lapses > 0) ? XP.HARD_CARD : XP.CARD);
  await markActive();
  return srs;
}

// ---------- Questions and marking ----------
export async function mark(q, answer, selected = null) {
  if (q.options?.length && q.correct != null) {
    const right = selected === q.correct;
    return { awarded: right ? q.marks : 0, marks: q.marks, correct: right, provisional: false, feedback: right ? 'Correct.' : `Not quite. The answer is "${q.options[q.correct]}".`, evaluator: 'device' };
  }
  if (api.signedIn && (await settings.get()).aiEnabled && answer.trim()) {
    try {
      const r = await api.mark({ question: q.text.slice(0, 6000), type: q.type, marks: Math.min(50, Math.max(1, q.marks || 1)), answer: answer.slice(0, 20000),
        expected_answer: q.expected || null, language: q.language, selected_option: selected, correct_option: q.correct });
      return { awarded: r.marks_awarded, marks: r.marks_available, correct: r.is_correct, provisional: r.provisional, feedback: r.feedback,
        improved: r.improved_answer, misconceptions: r.misconceptions, points: r.rubric_points, evaluator: r.evaluator || 'ai' };
    } catch (e) { /* fall back to the device marker */ }
  }
  return markOffline(answer, q.expected || '', q.keyTerms, q.marks || 1);
}
export async function recordAttempt(q, answer, result) {
  const a = { id: db.uid(), questionId: q.id, moduleId: q.moduleId, at: now(), awarded: result.awarded, marks: result.marks, correct: result.correct, answer, evaluator: result.evaluator };
  await db.put('attempts', a);
  const rating = result.correct ? 'good' : result.awarded > 0 ? 'hard' : 'again';
  await db.put('questions', { ...q, srs: SRS.review(q.srs, rating, now()), attempts: (q.attempts || 0) + 1 });
  await addXp(result.correct ? XP.CORRECT : result.awarded > 0 ? XP.PARTLY : 0);
  await markActive();
  return a;
}

// ---------- Daily challenge (never below 10) ----------
export async function todaysChallenge() {
  const day = epochDay(); let ch = await db.get('challenges', day);
  const s = await settings.get();
  if (!ch) {
    const [qs, mods] = await Promise.all([db.all('questions'), modules()]);
    const prog = mods.filter(m => m.programming).length * 2 > mods.length && mods.length > 0;
    const plan = Challenge.compose(qs.map(q => ({ id: q.id, type: q.type, origin: q.origin, due: q.srs?.due ?? null, attempted: (q.attempts || 0) > 0 })), s.target, prog, now(), day);
    ch = { day, ids: plan.ids, target: plan.target, shortfall: plan.shortfall, done: {}, completedAt: null };
    if (plan.ids.length) await db.put('challenges', ch);
  }
  const qs = (await Promise.all(ch.ids.map(id => db.get('questions', id)))).filter(Boolean);
  return { ...ch, questions: qs };
}
export async function challengeAnswered(day, questionId, attemptId) {
  const ch = await db.get('challenges', day); if (!ch) return;
  ch.done[questionId] = attemptId;
  if (!ch.completedAt && Object.keys(ch.done).length >= ch.ids.length) { ch.completedAt = now(); await addXp(XP.CHALLENGE); }
  await db.put('challenges', ch);
}
/** Fills a shortfall with AI practice questions from the notes (labelled AI-generated). */
export async function topUpChallenge(count) {
  const docs = (await db.all('documents')).filter(d => d.category !== 'PAST_PAPER');
  if (!docs.length) throw new Error('Add notes first so practice questions can be made from them');
  const d = docs[Math.floor(Math.random() * docs.length)];
  const pages = (await pagesOf(d.id)).slice(0, 20).map(p => ({ id: p.id, number: p.number, text: p.text.slice(0, 20000) }));
  const r = await api.generate({ pages, types: ['DEFINITION', 'EXPLAIN', 'COMPARE', 'MULTIPLE_CHOICE', 'SCENARIO'], count: Math.min(20, count) });
  await saveGenerated(d.moduleId, d.id, [], r.questions.map(q => ({ type: q.type, text: q.text, marks: q.marks, expected: q.expected_answer, keyTerms: q.key_terms, options: q.options, correct: q.correct_option, language: q.language, pageId: q.page_id, origin: q.origin })));
  await db.del('challenges', epochDay());
  return r.questions.length;
}

// ---------- Tutor ----------
export async function tutor(message, history, mode = 'normal', moduleId = null) {
  const pages = moduleId ? await db.by('pages', 'moduleId', moduleId) : await db.all('pages');
  const docs = new Map((await db.all('documents')).map(d => [d.id, d]));
  const hits = search(pages.map(p => ({ pageId: p.id, docName: docs.get(p.documentId)?.name || 'Notes', pageNumber: p.number, text: p.text })), message, 6);
  const passages = hits.map(h => ({ page_id: h.p.pageId, document_name: h.p.docName.slice(0, 200), page_number: h.p.pageNumber, text: h.p.text.slice(0, 4000) }));
  if (!api.signedIn) return { offline: true, passages, reply: null };
  try {
    const r = await api.tutor({ message: message.slice(0, 2000), passages, mode, history: history.slice(-10).map(t => ({ role: t.role, text: t.text.slice(0, 4000) })) });
    return { reply: r.reply, citations: r.citations, supplementary: r.supplementary, followUps: r.follow_ups, passages, notice: r.notice };
  } catch (e) { return { offline: true, error: e.message, passages, reply: null }; }
}

// ---------- Progress ----------
async function addXp(n) { if (n) await db.setMeta('xp', (await db.meta('xp', 0)) + n); }
async function markActive() { const days = new Set(await db.meta('activeDays', [])); days.add(epochDay()); await db.setMeta('activeDays', [...days].slice(-400)); }
export async function progress() {
  const t = now();
  const [xp, days, attempts, cards, qs, mods] = await Promise.all([db.meta('xp', 0), db.meta('activeDays', []), db.all('attempts'), db.all('cards'), db.all('questions'), modules()]);
  const tracked = cards.filter(c => c.srs); const mastered = tracked.filter(c => SRS.status(c.srs, t) === 'mastered').length;
  const correct = attempts.filter(a => a.correct).length; const distinct = new Set(attempts.map(a => a.questionId)).size;
  const week = [...Array(7)].map((_, i) => { const d = epochDay() - 6 + i; return { day: d, count: attempts.filter(a => epochDay(a.at) === d).length }; });
  const byModule = mods.map(m => {
    const a = attempts.filter(x => x.moduleId === m.id); const mc = cards.filter(c => c.moduleId === m.id && c.srs);
    return { id: m.id, code: m.code, name: m.name, attempts: a.length, accuracy: a.length ? Math.round(100 * a.filter(x => x.correct).length / a.length) : null,
      mastered: m.mastered, weak: mc.filter(c => SRS.status(c.srs, t) === 'needs-revision').length };
  });
  return { xp, level: level(xp), streak: streak(days, epochDay()), answered: attempts.length, accuracy: attempts.length ? Math.round(100 * correct / attempts.length) : null,
    readiness: readiness(attempts.length, correct, mastered, tracked.length, distinct, qs.length), mastered, tracked: tracked.length, cards: cards.length, questions: qs.length, week, byModule };
}

// ---------- Voice lessons: at least 2 chapters a day ----------
export const MIN_LESSONS = 2;
const LESSON_XP = 30;
async function lessonState() { return { taught: {}, days: {}, pos: null, ...(await db.meta('lessons', {})) }; }
const saveLessonState = s => db.setMeta('lessons', s);

/** Chapters still to teach, in course order, taking turns between modules so every module moves forward. */
async function teachable() {
  const [docs, mods, st] = await Promise.all([db.all('documents'), modules(), lessonState()]);
  const order = new Map(mods.map((m, i) => [m.id, i]));
  const byModule = new Map();
  docs.filter(d => d.category === 'LECTURE_MATERIAL' && !st.taught[d.id] && order.has(d.moduleId))
    .sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true }))
    .forEach(d => { if (!byModule.has(d.moduleId)) byModule.set(d.moduleId, []); byModule.get(d.moduleId).push(d); });
  const queues = [...byModule.entries()].sort((a, b) => order.get(a[0]) - order.get(b[0])).map(e => e[1]);
  const out = []; for (let i = 0; queues.some(q => q.length); i++) { const q = queues[i % queues.length]; if (q.length) out.push(q.shift()); }
  return out;
}
/** Today's chapters (fixed once chosen for the day). moduleId narrows a new plan to one module. */
export async function todaysLessons(moduleId = null) {
  const s = await settings.get(); const want = Math.max(MIN_LESSONS, s.lessonsPerDay || MIN_LESSONS);
  const st = await lessonState(); const day = epochDay(); let ids = st.days[day];
  if (!ids || !ids.length) {
    const list = (await teachable()).filter(d => !moduleId || d.moduleId === moduleId);
    ids = list.slice(0, want).map(d => d.id);
    st.days = Object.fromEntries([...Object.entries(st.days).slice(-30), [day, ids]]);
    await saveLessonState(st);
  }
  const mods = new Map((await db.all('modules')).map(m => [m.id, m]));
  const chapters = (await Promise.all(ids.map(id => db.get('documents', id)))).filter(Boolean)
    .map(d => ({ ...d, module: mods.get(d.moduleId), done: !!st.taught[d.id], parts: null }));
  return { day, want, chapters, done: chapters.filter(c => c.done).length, pos: st.pos, remaining: (await teachable()).length };
}
/** Adds one more chapter to today (for students who want more than 2). */
export async function addLessonToday() {
  const st = await lessonState(); const day = epochDay(); const ids = st.days[day] || [];
  const next = (await teachable()).find(d => !ids.includes(d.id)); if (!next) return null;
  st.days[day] = [...ids, next.id]; await saveLessonState(st); return next;
}
/** A chapter's pages grouped into spoken parts of about 2,500 characters. */
export async function lessonParts(docId) {
  const pages = await pagesOf(docId); const parts = []; let cur = [], len = 0;
  for (const p of pages) {
    const text = p.text.trim(); if (!text) continue;
    if (len + text.length > 2500 && cur.length) { parts.push(cur); cur = []; len = 0; }
    cur.push({ ...p, text: text.slice(0, 4000) }); len += Math.min(text.length, 4000);
  }
  if (cur.length) parts.push(cur);
  return parts;
}
const toPassages = (doc, pages) => pages.slice(0, 8).map(p => ({ page_id: p.id, document_name: doc.name.slice(0, 200), page_number: p.number, text: p.text.slice(0, 4000) }));

/** The spoken explanation of one part. Without AI, the notes themselves are read in a natural order. */
export async function teachPart(doc, parts, index, history) {
  const pages = parts[index];
  const intro = index === 0 ? `Start the lesson on "${doc.name.replace(/^\S+\s/, '')}". Greet the student briefly and say what this chapter covers. ` : '';
  const outro = index === parts.length - 1 ? ' This is the last part: finish with a short summary of the whole chapter.' : '';
  if (api.signedIn && (await settings.get()).aiEnabled) {
    try {
      const r = await api.tutor({ message: `${intro}Teach part ${index + 1} of ${parts.length}.${outro}`, mode: 'lesson', passages: toPassages(doc, pages),
        history: history.slice(-8).map(t => ({ role: t.role, text: t.text.slice(0, 4000) })) });
      if (r.reply && !/AI is offline/.test(r.reply)) return { text: r.reply, ai: true, notice: r.notice };
    } catch (e) { if (!e.offline) console.warn(e); }
  }
  const body = pages.map(p => p.text).join('\n').split('\n').map(l => l.replace(/^\s*(?:[-•*▪●]|\d+[.)])\s+/, '').trim()).filter(l => l.length > 2)
    .map(l => /[.!?:]$/.test(l) ? l : l + '.').join(' ');
  const head = index === 0 ? `Today's chapter is ${doc.name.replace(/^\S+\s/, '')}. I'll read it with you from your notes. ` : `Part ${index + 1}. `;
  return { text: head + body + (index === parts.length - 1 ? ' That is the end of this chapter.' : ' Any questions before we go on?'), ai: false };
}
/** Answers a spoken question (or the student's reply to a check question) in a few spoken sentences. */
export async function askInLesson(doc, parts, index, question, history) {
  const pagesInPart = parts[index] || [];
  const extra = search((await db.by('pages', 'moduleId', doc.moduleId)).map(p => ({ pageId: p.id, docName: doc.name, pageNumber: p.number, text: p.text, raw: p })), question, 4)
    .map(h => h.p.raw).filter(p => !pagesInPart.some(x => x.id === p.id));
  if (api.signedIn && (await settings.get()).aiEnabled) {
    try {
      const r = await api.tutor({ message: question.slice(0, 2000), mode: 'voice', passages: toPassages(doc, [...pagesInPart, ...extra]),
        history: history.slice(-8).map(t => ({ role: t.role, text: t.text.slice(0, 4000) })) });
      if (r.reply) return r.reply;
    } catch (e) { return `Sorry, I couldn't reach the AI just now. ${e.message} Let's carry on, and you can ask again later.`; }
  }
  const hit = search([...pagesInPart, ...extra].map(p => ({ pageId: p.id, docName: doc.name, pageNumber: p.number, text: p.text })), question, 1)[0];
  return hit ? `Here is what your notes say about that. ${hit.p.text.slice(0, 500)} Shall we continue?` : `I can't find that in your notes for this chapter. Sign in under Settings so I can explain it with AI. Shall we continue?`;
}
export async function saveLessonPos(docId, part) { const st = await lessonState(); st.pos = docId ? { docId, part, at: now() } : null; await saveLessonState(st); }
export async function finishLesson(docId) {
  const st = await lessonState(); if (st.taught[docId]) return;
  st.taught[docId] = now(); st.pos = null; await saveLessonState(st); await addXp(LESSON_XP); await markActive();
}
