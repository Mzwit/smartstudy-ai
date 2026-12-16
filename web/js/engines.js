// SmartStudy AI study engines: the same rules as the Android app's domain layer,
// in plain JavaScript so the web app works offline. No DOM access here (tested in Node).

// ---------- Spaced repetition (SM-2 variant, four buttons) ----------
export const SRS = {
  DEFAULT_EASE: 2.5, MIN_EASE: 1.3, MASTERED_DAYS: 21, RELEARN_MS: 10 * 60 * 1000,
  DAY: 86400000,
  fresh() { return { ease: 2.5, interval: 0, reps: 0, lapses: 0, due: 0, last: null, lastLapse: null }; },
  review(s, rating, now) {
    s = { ...SRS.fresh(), ...(s || {}) };
    if (rating === 'again') {
      return { ...s, ease: Math.max(SRS.MIN_EASE, s.ease - 0.2), interval: 0, reps: 0, lapses: s.lapses + 1,
        due: now + SRS.RELEARN_MS, last: now, lastLapse: now };
    }
    const ease = rating === 'hard' ? Math.max(SRS.MIN_EASE, s.ease - 0.15) : rating === 'easy' ? s.ease + 0.15 : s.ease;
    const good = s.reps === 0 ? 1 : s.reps === 1 ? 6 : s.interval * s.ease;
    const interval = rating === 'hard' ? (s.reps === 0 ? 1 : Math.max(s.interval * 1.2, s.interval + 1))
      : rating === 'easy' ? (s.reps === 0 ? 4 : good * 1.3) : good;
    return { ...s, ease, interval, reps: s.reps + 1, due: now + Math.round(interval * SRS.DAY), last: now };
  },
  status(s, now) {
    if (!s || s.last == null) return 'new';
    if (s.lastLapse != null && now - s.lastLapse < 7 * SRS.DAY) return 'needs-revision';
    if (s.reps < 2) return 'learning';
    if (s.interval < SRS.MASTERED_DAYS) return 'understood';
    return 'mastered';
  },
  isDue(s, now) { return !s || (s.due || 0) <= now; },
};

// ---------- Question types and the daily challenge ----------
export const QTYPES = ['DEFINITION', 'SHORT_ANSWER', 'EXPLAIN', 'COMPARE', 'MULTIPLE_CHOICE', 'TRUE_FALSE', 'PROGRAMMING',
  'CODE_DEBUGGING', 'CODE_COMPLETION', 'ALGORITHM_DESIGN', 'SQL_QUERY', 'NETWORK_CONFIGURATION', 'SCENARIO', 'MATHEMATICAL'];
export const TYPE_LABEL = {
  DEFINITION: 'Definition', SHORT_ANSWER: 'Short answer', EXPLAIN: 'Explain', COMPARE: 'Compare', MULTIPLE_CHOICE: 'Multiple choice',
  TRUE_FALSE: 'True / false', PROGRAMMING: 'Programming', CODE_DEBUGGING: 'Debug code', CODE_COMPLETION: 'Complete code',
  ALGORITHM_DESIGN: 'Algorithm', SQL_QUERY: 'SQL', NETWORK_CONFIGURATION: 'Network config', SCENARIO: 'Scenario', MATHEMATICAL: 'Calculation',
};
export function slotOf(type) {
  switch (type) {
    case 'DEFINITION': return 'DEFINITION';
    case 'SHORT_ANSWER': case 'EXPLAIN': return 'SHORT_EXPLANATION';
    case 'COMPARE': return 'COMPARISON';
    case 'MULTIPLE_CHOICE': case 'TRUE_FALSE': return 'MULTIPLE_CHOICE';
    case 'SCENARIO': return 'SCENARIO';
    default: return 'PRACTICAL';
  }
}

export const Challenge = {
  MIN: 10,
  DEFAULT_MIX: { DEFINITION: 3, SHORT_EXPLANATION: 2, COMPARISON: 1, MULTIPLE_CHOICE: 1, PRACTICAL: 2, SCENARIO: 1 },
  PROGRAMMING_MIX: { DEFINITION: 2, SHORT_EXPLANATION: 1, COMPARISON: 1, MULTIPLE_CHOICE: 1, PRACTICAL: 4, SCENARIO: 1 },
  GROWTH: ['PRACTICAL', 'DEFINITION', 'SHORT_EXPLANATION', 'SCENARIO', 'COMPARISON', 'MULTIPLE_CHOICE'],
  target(user) { return Math.max(Challenge.MIN, user | 0); },
  slots(user, programming) {
    const mix = { ...(programming ? Challenge.PROGRAMMING_MIX : Challenge.DEFAULT_MIX) };
    let extra = Challenge.target(user) - Object.values(mix).reduce((a, b) => a + b, 0);
    for (let i = 0; extra > 0; i++, extra--) mix[Challenge.GROWTH[i % 6]]++;
    return mix;
  },
  rank(q, now) {
    const pp = q.origin === 'PAST_PAPER';
    const due = q.due != null && q.due <= now;
    if (pp && due) return 0; if (pp && !q.attempted) return 1;
    if (!pp && due) return 2; if (!pp && !q.attempted) return 3;
    return pp ? 4 : 5;
  },
  /** candidates: [{id,type,origin,due,attempted}]. Never lowers the target; reports a shortfall instead. */
  compose(candidates, userTarget, programming, now, seed) {
    const target = Challenge.target(userTarget);
    const slots = Challenge.slots(userTarget, programming);
    const rnd = mulberry32(seed);
    const seen = new Set();
    const pool = candidates.filter(c => !seen.has(c.id) && seen.add(c.id))
      .map(c => ({ c, r: rnd() }))
      .sort((a, b) => Challenge.rank(a.c, now) - Challenge.rank(b.c, now) || (a.c.due ?? Infinity) - (b.c.due ?? Infinity) || a.r - b.r)
      .map(x => x.c);
    const chosen = [];
    const has = new Set();
    for (const [slot, n] of Object.entries(slots)) {
      let k = 0;
      for (const q of pool) { if (k >= n) break; if (slotOf(q.type) === slot && !has.has(q.id)) { chosen.push(q); has.add(q.id); k++; } }
    }
    for (const q of pool) { if (chosen.length >= target) break; if (!has.has(q.id)) { chosen.push(q); has.add(q.id); } }
    return { target, ids: chosen.map(q => q.id), shortfall: Math.max(0, target - chosen.length) };
  },
};
export function mulberry32(a) {
  return function () { a |= 0; a = a + 0x6D2B79F5 | 0; let t = Math.imul(a ^ a >>> 15, 1 | a);
    t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; };
}

// ---------- Rules-based cards and practice questions from notes ----------
const PRONOUNS = new Set(['it', 'this', 'that', 'they', 'there', 'he', 'she', 'we', 'you', 'these', 'those', 'which', 'what', 'here', 'i']);
const STOP = new Set(['the', 'and', 'for', 'that', 'with', 'from', 'into', 'are', 'was', 'were', 'this', 'its', 'their', 'which', 'such',
  'can', 'has', 'have', 'used', 'uses', 'use', 'also', 'other', 'when', 'where', 'while', 'each', 'more', 'most', 'than',
  'being', 'been', 'they', 'them', 'only', 'some', 'many', 'very', 'between', 'about', 'allows']);
const IS_A = /^(?:(?:An?|The)\s+)?([A-Za-z][\w\-/() ]{1,50}?)\s+(is|are)\s+((?:an?|the|one|any|used|when|how|where|a set|the process)\b.{8,300})$/;
const REFERS = /^(?:(?:An?|The)\s+)?([A-Za-z][\w\-/() ]{1,50}?)\s+(refers to|means|is defined as|can be defined as|is known as|describes)\s+(.{8,300})$/i;
const COLON = /^(?:[-•*▪●]\s*)?([A-Z][\w\-/() ]{1,40}?)\s*(?::|\s[–—-]\s)\s*(.{15,300})$/;
const FORMULA = /^([A-Za-z][\w ()]{0,30}?)\s*=\s*([^=;{}]{3,80})$/;
const BULLET = /^\s*(?:[-•*▪●]|\d+[.)])\s+(.+)$/;
const ADV = /\b(advantages?|benefits?|disadvantages?|limitations?|drawbacks?)\b/i;

const fullStop = s => /[.!?]$/.test(s) ? s : s + '.';
const articleless = s => { const m = s.match(/^(An?|The)\s+(.*)$/i); const t = m ? m[2] : s;
  const term = t.length > 1 && /[a-z]/.test(t[1]) ? t[0].toLowerCase() + t.slice(1) : t; return m ? `${m[1].toLowerCase()} ${term}` : term; };
function goodTerm(term) {
  const words = term.split(/\s+/);
  return words.length >= 1 && words.length <= 6 && !PRONOUNS.has(words[0].toLowerCase()) &&
    (term.match(/\d/g) || []).length <= 2 && /[A-Za-z]/.test(term);
}
export function definitionIn(sentence) {
  const s = sentence.trim();
  const m = s.match(REFERS) || s.match(IS_A);
  if (m) { const term = m[1].trim(); return goodTerm(term) ? [term, fullStop(s)] : null; }
  const c = s.match(COLON);
  if (c) { const term = c[1].trim(), def = c[2].trim(); if (goodTerm(term) && def.split(' ').length >= 4) return [term, `${term}: ${fullStop(def)}`]; }
  return null;
}
export function keyTerms(definition, term) {
  const tw = new Set(term.toLowerCase().split(' '));
  return [...new Set(definition.toLowerCase().replace(/[^a-z0-9\s-]/g, ' ').split(/\s+/)
    .filter(w => w.length >= 5 && !STOP.has(w) && !tw.has(w)))].sort((a, b) => b.length - a.length).slice(0, 3);
}
function headingOf(lines) {
  const l = lines[0];
  if (!l) return null;
  if (l.length >= 3 && l.length <= 60 && !l.endsWith('.') && (l.match(/[A-Za-z]/g) || []).length >= 3 && !BULLET.test(l) &&
    l.split(' ').length <= 8 && !l.includes('=')) return l.replace(/:+$/, '');
  return null;
}
function sentences(lines) {
  return lines.flatMap(line => { const m = line.match(BULLET); const body = m ? m[1] : line;
    return body.split(/(?<=[.!?])\s+(?=[A-Z])/).map(s => s.trim()); }).filter(s => s.length >= 8);
}
/** pages: [{id, number, text}] -> {cards, questions, topics}. Answers are the notes' own sentences. */
export function extractFromNotes(pages, max = 200) {
  const defs = new Map(); const cards = []; const topics = []; let topic = null;
  for (const p of pages) {
    const lines = p.text.split('\n').map(s => s.trim()).filter(Boolean);
    const h = headingOf(lines); if (h && h !== topic) { topic = h; topics.push({ name: h, pageId: p.id }); }
    for (const s of sentences(lines)) {
      const d = definitionIn(s);
      if (d && !defs.has(d[0].toLowerCase())) defs.set(d[0].toLowerCase(), { term: d[0], def: d[1], pageId: p.id, topic });
      const f = s.match(FORMULA);
      if (f && /[+\-*/^√Σ]/.test(s) && f[1].trim().split(' ').length <= 4)
        cards.push({ kind: 'FORMULA', question: `What is the formula for ${f[1].trim()}?`, answer: s, keyTerms: [f[1].trim()], pageId: p.id, topic });
    }
    lines.forEach((line, i) => {
      const k = line.match(ADV); if (!k || BULLET.test(line) || line.length > 80) return;
      const items = []; for (let j = i + 1; j < lines.length && BULLET.test(lines[j]) && items.length < 6; j++) items.push(lines[j].match(BULLET)[1]);
      if (items.length >= 2) {
        const subject = (line.includes(' of ') ? line.split(' of ').slice(1).join(' of ') : (topic || 'this topic')).replace(/[:.]+$/, '');
        const label = /^(dis|lim|draw)/i.test(k[1]) ? 'disadvantages' : 'advantages';
        cards.push({ kind: 'ADVANTAGES', question: `Name the ${label} of ${subject}.`, answer: items.map(x => '• ' + x).join('\n'),
          keyTerms: items.map(x => x.split(' ').slice(0, 3).join(' ')), pageId: p.id, topic });
      }
    });
  }
  const list = [...defs.values()];
  const withArticle = d => { const m = d.def.match(new RegExp('^(An?|The)\\s+' + d.term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '\\b', 'i'));
    return (m ? m[1].toLowerCase() + ' ' : '') + articleless(d.term); };
  for (const d of list) cards.push({ kind: 'DEFINITION', question: `What is ${withArticle(d)}?`, answer: d.def, keyTerms: keyTerms(d.def, d.term), pageId: d.pageId, topic: d.topic });
  const qs = list.map(d => ({ type: 'DEFINITION', text: `Define ${withArticle(d)}.`, marks: 2, expected: d.def, keyTerms: keyTerms(d.def, d.term), pageId: d.pageId, topic: d.topic }));
  if (list.length >= 4) list.forEach((d, i) => {
    const distract = []; for (let k = 1; k <= list.length && distract.length < 3; k++) { const o = list[(i + k * 7) % list.length]; if (o.term !== d.term && !distract.includes(o.term)) distract.push(o.term); }
    if (distract.length === 3) {
      const options = [...distract, d.term].sort((a, b) => (hash(a) ^ hash(d.term)) - (hash(b) ^ hash(d.term)));
      const clue = d.def.replace(new RegExp(d.term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'gi'), '______');
      qs.push({ type: 'MULTIPLE_CHOICE', text: `Which term matches this description? "${clue}"`, marks: 1, expected: d.term, keyTerms: [], pageId: d.pageId, topic: d.topic, options, correct: options.indexOf(d.term) });
    }
  });
  const seen = new Set();
  return { cards: cards.filter(c => { const k = c.question.toLowerCase(); return !seen.has(k) && seen.add(k); }).slice(0, max), questions: qs, topics };
}
export function hash(s) { let h = 0; for (let i = 0; i < s.length; i++) h = (Math.imul(31, h) + s.charCodeAt(i)) | 0; return h; }

// ---------- Past paper parser ----------
const WORDS = ['ONE', 'TWO', 'THREE', 'FOUR', 'FIVE', 'SIX', 'SEVEN', 'EIGHT', 'NINE', 'TEN'];
const QHEAD = new RegExp(`^(?:QUESTION|Question)\\s+(\\d{1,2}|${WORDS.join('|')}|${WORDS.map(w => w[0] + w.slice(1).toLowerCase()).join('|')})\\b\\s*(?:\\{\\s*\\d{1,3}\\s*\\})?[.:)]?\\s*(.*)$`);
const NUMBERED = /^(\d{1,2})[.)]\s+(.+)$/;
const SUB = /^(?:\(([a-h])\)|([a-h])[.)]\s)\s*(.*)$/;
const ROMAN = /^(?:\((i{1,3}|iv|vi{0,3}|ix|x)\)|(i{1,3}|iv|vi{0,3}|ix|x)[.)]\s)\s*(.*)$/;
const MARKS = /[\[({]\s*(\d{1,3})\s*(?:marks?|mks?|pts?|points?)?\s*[\])}]|\b(\d{1,3})\s*marks?\b/gi;
const OPTION = /^\(?([A-Da-d])[.)]\s+(.{1,200})$/;
const WRITE_CODE = /\bwrite (?:an? )?(?:[\w+#]+ ){0,2}(?:program|function|method|class|code|script)\b/;
const LANGS = { 'C++': ['c++', 'cout', 'cin', '#include', 'std::'], Java: ['java', 'system.out', 'public static void', 'public class'],
  Python: ['python', 'def ', 'print(', 'elif'], JavaScript: ['javascript', 'console.log', '=>'], Kotlin: ['kotlin', 'fun ', 'println('],
  'C#': ['c#', 'console.writeline'], SQL: ['sql', 'select ', 'insert into', 'create table'], PHP: ['php', '<?php', 'echo '] };

export function classify(text, context = '', options = []) {
  const t = text.toLowerCase(); const has = (...w) => w.some(x => t.includes(x));
  if (has('true or false', 'true/false', 'state whether')) return 'TRUE_FALSE';
  if (options.length >= 3 || has('which of the following')) return 'MULTIPLE_CHOICE';
  if (has('debug', 'find the error', 'identify the error', 'identify the bug', 'correct the following code', 'errors in the following')) return 'CODE_DEBUGGING';
  if (has('complete the following code', 'complete the code', 'fill in the missing', 'fill in the blank')) return 'CODE_COMPLETION';
  if (has('sql', 'query to', 'write a query')) return 'SQL_QUERY';
  if (WRITE_CODE.test(t) || has('implement a', 'code segment', 'program that')) return 'PROGRAMMING';
  if (has('algorithm', 'pseudocode', 'pseudo-code', 'flowchart')) return 'ALGORITHM_DESIGN';
  if (has('subnet', 'configure', 'ip address', 'vlan', 'router', 'routing table', 'cidr')) return 'NETWORK_CONFIGURATION';
  if (has('calculate', 'compute', 'solve the', 'solve for', 'determine the value', 'how many')) return 'MATHEMATICAL';
  if (has('compare', 'differentiate', 'distinguish', 'difference between', 'contrast', ' versus ', ' vs ')) return 'COMPARE';
  if (has('scenario', 'case study', 'you have been', 'you are a') ||
    (has('company', 'organisation', 'organization', 'business', 'client', 'school', 'hospital', 'bank') &&
      has('wants', 'needs', 'plans to', 'would like', 'has asked', 'you would', 'is looking'))) return 'SCENARIO';
  if (has('define', 'what is meant by', 'what is a ', 'what is an ', 'meaning of')) return 'DEFINITION';
  if (has('explain', 'describe', 'discuss', 'why ', 'how does', 'justify', 'evaluate')) return 'EXPLAIN';
  return /scenario|case study/.test(context) ? 'SCENARIO' : 'SHORT_ANSWER';
}
export function language(context) {
  let best = null, n = 0;
  for (const [l, signs] of Object.entries(LANGS)) { const c = signs.filter(s => context.includes(s)).length; if (c > n) { n = c; best = l; } }
  return best;
}
export function difficulty(m) { return m == null ? 3 : m <= 2 ? 1 : m <= 5 ? 2 : m <= 10 ? 3 : m <= 15 ? 4 : 5; }

export function parsePaper(text) {
  const blocks = []; let number = null, letter = '', cur = null;
  const start = (n, sub, first) => { cur = { number: n, sub, text: first }; blocks.push(cur); };
  for (const raw of text.split('\n')) {
    const line = raw.trim(); if (!line) continue;
    let head = line.match(QHEAD);
    if (!head) { const m = line.match(NUMBERED); if (m && m[2].length > 10 && /[A-Z]/.test(m[2][0])) head = m; }
    const sub = line.match(SUB), roman = line.match(ROMAN);
    if (head) { number = /^\d+$/.test(head[1]) ? String(+head[1]) : String(WORDS.indexOf(head[1].toUpperCase()) + 1); letter = ''; start(number, '', head[2]); }
    else if (number && roman && letter) start(number, `${letter}.${roman[1] || roman[2]}`, roman[3]);
    else if (number && sub && !isOption(line, cur)) { letter = (sub[1] || sub[2]).toLowerCase(); start(number, letter, sub[3]); }
    else if (cur) cur.text += '\n' + line;
  }
  const byNum = {}; blocks.forEach(b => (byNum[b.number] ||= []).push(b));
  return blocks.flatMap(b => {
    const sibs = byNum[b.number];
    if (!b.sub && sibs.length > 1 && !new RegExp(MARKS.source, 'i').test(b.text)) return [];
    const stem = b.sub ? (sibs.find(s => !s.sub)?.text.trim() || '') : '';
    const full = b.text.trim();
    const all = [...full.matchAll(new RegExp(MARKS.source, 'gi'))]; const last = all[all.length - 1];
    const marks = last ? +(last[1] || last[2]) : null;
    const options = full.split('\n').map(l => l.trim().match(OPTION)).filter(Boolean).map(m => m[2]);
    let body = full.replace(new RegExp(MARKS.source, 'gi'), '').split('\n').filter(l => !OPTION.test(l.trim())).join('\n').trim();
    if (!body) body = full.replace(new RegExp(MARKS.source, 'gi'), '').trim();
    const context = (stem + '\n' + full).toLowerCase();
    return [{ number: b.number, sub: b.sub, text: stem && stem.length < 400 ? `${stem}\n${body}`.trim() : body, marks,
      type: classify(full, context, options), difficulty: difficulty(marks), language: language(context), options: options.length >= 2 ? options : [] }];
  });
}
function isOption(line, cur) {
  if (!OPTION.test(line)) return false;
  const t = cur?.text?.toLowerCase().trim(); if (!t) return false;
  return t.includes('which of the following') || t.includes('choose') || t.includes('select the') ||
    (t.endsWith('?') && !new RegExp(MARKS.source, 'i').test(t) && line.length < 80);
}

// ---------- Offline marking (estimate, always provisional) ----------
const EVAL_STOP = new Set(['a', 'an', 'the', 'is', 'are', 'of', 'to', 'and', 'or', 'in', 'on', 'for', 'it', 'its', 'that', 'this', 'with', 'by',
  'as', 'be', 'can', 'from', 'which', 'their', 'they', 'at', 'was', 'were', 'has', 'have', 'not', 'but', 'into', 'other', 'than', 'then', 'so', 'such']);
const norm = t => t.toLowerCase().replace(/[^a-z0-9+#\s]/g, ' ').replace(/\s+/g, ' ').trim();
const words = t => norm(t).split(' ').filter(w => w.length > 2 && !EVAL_STOP.has(w));
export function stem(w) {
  if (w.length > 5 && w.endsWith('ing')) return w.slice(0, -3);
  if (w.length > 4 && w.endsWith('ies')) return w.slice(0, -3) + 'y';
  if (w.length > 4 && /(s|x|z|ch|sh)es$/.test(w)) return w.slice(0, -2);
  if (w.length > 3 && w.endsWith('s') && !w.endsWith('ss')) return w.slice(0, -1);
  if (w.length > 4 && w.endsWith('ed')) return w.slice(0, -2);
  return w;
}
export function markOffline(answer, expected, terms, marks) {
  let t = (terms || []).map(x => x.trim().toLowerCase()).filter(Boolean);
  if (!t.length) t = [...new Set(words(expected || ''))].slice(0, 8);
  const aw = new Set(words(answer).map(stem)); const at = norm(answer);
  const matched = [], missing = [];
  t.forEach(term => ((term.includes(' ') ? at.includes(term) : aw.has(stem(term))) ? matched : missing).push(term));
  const cov = t.length ? matched.length / t.length : 0;
  const awarded = Math.round(cov * marks * 2) / 2;
  const feedback = !answer.trim() ? 'No answer given.' : cov >= 0.8 ? 'Strong answer. It covers the key points.'
    : cov >= 0.4 ? `Partly there. Add: ${missing.slice(0, 3).join(', ')}.` : 'This misses the main points. Compare with the model answer.';
  return { awarded, marks, correct: cov >= 0.6, provisional: true, matched, missing, feedback, evaluator: 'device' };
}

// ---------- Search over the student's own notes (BM25) ----------
const RSTOP = new Set(['the', 'a', 'an', 'and', 'or', 'of', 'to', 'in', 'on', 'for', 'is', 'are', 'was', 'were', 'be', 'it', 'its', 'this', 'that',
  'with', 'as', 'by', 'at', 'from', 'what', 'which', 'how', 'why', 'when', 'who', 'do', 'does', 'can', 'me', 'my', 'i', 'you', 'your',
  'explain', 'tell', 'about', 'please', 'give', 'between']);
export const tokenize = t => t.toLowerCase().replace(/[^a-z0-9+#]+/g, ' ').split(' ').filter(w => w.length > 1 && !RSTOP.has(w)).map(stem);
export function chunk(p, size = 700) {
  if (p.text.length <= size) return [p];
  const parts = []; let sb = '';
  for (const piece of p.text.split(/(?<=[.!?\n])\s+/)) { if (sb.length + piece.length > size && sb) { parts.push(sb); sb = ''; } sb += piece + ' '; }
  if (sb.trim()) parts.push(sb);
  return parts.map(t => ({ ...p, text: t.trim() }));
}
/** passages: [{pageId, docName, pageNumber, text}] */
export function search(passages, query, limit = 5) {
  const docs = passages.flatMap(p => chunk(p)); const toks = docs.map(d => tokenize(d.text));
  const avg = toks.reduce((a, t) => a + t.length, 0) / (toks.length || 1) || 1;
  const df = new Map(); toks.forEach(t => new Set(t).forEach(w => df.set(w, (df.get(w) || 0) + 1)));
  const q = [...new Set(tokenize(query))]; if (!q.length) return [];
  const n = docs.length;
  const scored = docs.map((d, i) => {
    const tf = new Map(); toks[i].forEach(w => tf.set(w, (tf.get(w) || 0) + 1));
    let s = 0; for (const term of q) { const f = tf.get(term); if (!f) continue; const dfv = df.get(term);
      s += Math.log(1 + (n - dfv + 0.5) / (dfv + 0.5)) * (f * 2.4) / (f + 1.4 * (0.25 + 0.75 * toks[i].length / avg)); }
    return { p: d, score: s };
  }).filter(x => x.score > 0).sort((a, b) => b.score - a.score);
  const seen = new Set();
  return scored.filter(x => { const k = x.p.pageId + x.p.text.slice(0, 40); return !seen.has(k) && seen.add(k); }).slice(0, limit);
}

// ---------- Progress ----------
export const LEVELS = [['Beginner', 0], ['Learner', 200], ['Consistent Student', 600], ['Advanced Learner', 1500], ['Knowledge Master', 3000]];
export const XP = { CORRECT: 10, PARTLY: 5, CARD: 2, HARD_CARD: 4, CHALLENGE: 50 };
export function level(xp) { let l = LEVELS[0]; for (const x of LEVELS) if (xp >= x[1]) l = x; const i = LEVELS.indexOf(l);
  return { name: l[0], min: l[1], next: LEVELS[i + 1]?.[1] ?? null }; }
export function streak(activeDays, today) {
  const set = new Set(activeDays); let d = set.has(today) ? today : today - 1, n = 0; while (set.has(d)) { n++; d--; } return n;
}
export function readiness(attempted, correct, mastered, tracked, distinct, bank) {
  if (!attempted && !tracked) return 0;
  const acc = attempted ? correct / attempted : 0, mas = tracked ? mastered / tracked : 0, cov = bank ? distinct / bank : 0;
  return Math.max(0, Math.min(100, Math.round((0.5 * acc + 0.3 * mas + 0.2 * cov) * 100)));
}
export const epochDay = (ms = Date.now()) => Math.floor((ms - new Date(ms).getTimezoneOffset() * 60000) / 86400000);
