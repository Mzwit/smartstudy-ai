// SmartStudy AI web app: screens and navigation. Hash routes, plain DOM, no build step.
import * as L from './library.js';
import { api } from './api.js';
import * as db from './store.js';
import { SRS, TYPE_LABEL, epochDay } from './engines.js';
import { DEFAULT_SITE } from './studyos.js';
import * as V from './voice.js';

const $ = (sel, root = document) => root.querySelector(sel);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const view = () => $('#view');
const ORIGIN = { LECTURE_MATERIAL: ['From your notes', 'green'], PRACTICE_FROM_NOTES: ['Practice from notes', 'blue'], AI_GENERATED: ['AI practice', 'violet'], PAST_PAPER: ['Past paper', 'amber'] };
const originChip = o => { const [t, c] = ORIGIN[o] || ['', '']; return t ? `<span class="chip ${c}">${t}</span>` : ''; };

export function toast(msg, ms = 3200) {
  const t = document.createElement('div'); t.className = 'toast'; t.setAttribute('role', 'status'); t.textContent = msg;
  document.body.append(t); setTimeout(() => t.remove(), ms);
}
function dialog(html, onMount) {
  const d = document.createElement('dialog'); d.innerHTML = html; document.body.append(d); d.showModal();
  d.addEventListener('close', () => d.remove()); d.querySelectorAll('[data-close]').forEach(b => b.onclick = () => d.close());
  onMount?.(d); return d;
}
const icon = {
  home: '<path d="M3 11 12 4l9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',
  modules: '<path d="M4 5a2 2 0 0 1 2-2h12v16H6a2 2 0 0 0-2 2z"/><path d="M4 19V5"/>',
  challenge: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1.5"/>',
  tutor: '<path d="M21 12a8 8 0 0 1-11.6 7.1L4 20l1-4.6A8 8 0 1 1 21 12z"/>',
  progress: '<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M4.2 4.2l2.1 2.1M17.7 17.7l2.1 2.1M2 12h3M19 12h3M4.2 19.8l2.1-2.1M17.7 6.3l2.1-2.1"/>',
  back: '<path d="M15 18l-6-6 6-6"/>',
};
const svg = (name, size = 22) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icon[name]}</svg>`;
const back = (href, title) => `<div class="row" style="margin-bottom:12px"><a class="icon-btn" href="${href}" aria-label="Back">${svg('back')}</a><h1 class="grow" style="font-size:20px">${esc(title)}</h1></div>`;

// ---------- Router ----------
const routes = [
  [/^#?\/?$|^#\/home$/, home], [/^#\/modules$/, modulesScreen], [/^#\/module\/([^/]+)(?:\/(\w+))?$/, moduleScreen],
  [/^#\/doc\/([^/]+)$/, docScreen], [/^#\/paper\/([^/]+)$/, paperScreen], [/^#\/challenge$/, challengeScreen],
  [/^#\/revise(?:\/([^/]+))?$/, reviseScreen], [/^#\/tutor$/, tutorScreen], [/^#\/lessons$/, lessonsScreen], [/^#\/lesson\/([^/]+)$/, lessonPlayer], [/^#\/progress$/, progressScreen], [/^#\/settings$/, settingsScreen],
];
async function route() {
  V.stop(); V.stopListening(); V.keepAwake(false);
  const s = await L.settings.get();
  if (!s.onboarded && location.hash !== '#/settings') return onboarding();
  const h = location.hash || '#/home';
  for (const [re, fn] of routes) { const m = h.match(re); if (m) { setTab(h); window.scrollTo(0, 0); try { await fn(...m.slice(1)); } catch (e) { console.error(e); view().innerHTML = `<div class="panel"><h2>Something went wrong</h2><p class="muted">${esc(e.message)}</p><a class="btn" href="#/home">Home</a></div>`; } return; } }
  location.hash = '#/home';
}
function setTab(h) {
  const tab = h.startsWith('#/module') || h.startsWith('#/doc') || h.startsWith('#/paper') || h.startsWith('#/revise') ? 'modules'
    : h.startsWith('#/lesson') ? 'tutor' : (h.match(/^#\/(\w+)/)?.[1] || 'home');
  document.querySelectorAll('nav.bottom a').forEach(a => { const on = a.dataset.tab === tab; a.classList.toggle('on', on); on ? a.setAttribute('aria-current', 'page') : a.removeAttribute('aria-current'); });
  $('nav.bottom').classList.toggle('hidden', false);
}

// ---------- Onboarding ----------
async function onboarding() {
  $('nav.bottom').classList.add('hidden');
  view().innerHTML = `
  <div class="stack" style="padding-top:24px">
    <div class="badge c0" style="width:64px;height:64px;font-size:22px">SS</div>
    <h1 style="font-size:28px">SmartStudy AI</h1>
    <p class="soft">Short learning cards from your notes, a daily past-paper challenge of at least 10 questions, revision that remembers what you forget, and an AI tutor that answers from your own notes.</p>
    <label class="stack tight"><span class="label">Your first name</span><input id="name" autocomplete="given-name" placeholder="e.g. Lindiwe"></label>
    <label class="stack tight"><span class="label">Daily challenge questions</span><input id="target" type="number" min="10" max="40" value="10"><span class="tiny muted">At least 10 every day.</span></label>
    <button class="btn full" id="go">Start</button>
    <p class="tiny muted center">Your notes and progress are saved in this browser. Nothing is uploaded unless you sign in to use AI.</p>
  </div>`;
  $('#go').onclick = async () => {
    await L.settings.set({ name: $('#name').value.trim(), target: Math.max(10, +$('#target').value || 10), onboarded: true });
    location.hash = '#/modules'; route();
    setTimeout(() => importDialog(true), 150);
  };
}

// ---------- Home ----------
async function home() {
  const [s, p, mods, ch, due, les] = await Promise.all([L.settings.get(), L.progress(), L.modules(), L.todaysChallenge(), L.dueCards(null, 500), L.todaysLessons()]);
  const hour = new Date().getHours(); const greet = hour < 12 ? 'Good morning' : hour < 18 ? 'Good afternoon' : 'Good evening';
  const answered = Object.keys(ch.done || {}).length; const total = ch.ids.length || ch.target;
  view().innerHTML = `
  <div class="stack">
    <div class="row between">
      <div><div class="small muted">${new Date().toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' })}</div>
      <h1>${greet}${s.name ? ', ' + esc(s.name) : ''}</h1></div>
      <a class="icon-btn" href="#/settings" aria-label="Settings">${svg('gear', 20)}</a>
    </div>
    <div class="row wrap"><span class="chip amber">🔥 ${p.streak}-day streak</span><span class="chip blue">${p.xp} XP · ${esc(p.level.name)}</span></div>
    <div id="install-slot"></div>
    ${mods.length ? '' : `<div class="panel stack"><h2>Add your modules</h2><p class="soft small">Import everything from StudyOS in one go, or add a module and upload your notes.</p>
      <div class="row wrap"><button class="btn" id="imp">Import from StudyOS</button><a class="btn ghost" href="#/modules">Add a module</a></div></div>`}
    <div class="panel hero stack">
      <div class="row between"><span class="label" style="color:var(--blue3)">Today's challenge</span><span class="chip blue">${answered}/${total}</span></div>
      <h2>${ch.completedAt ? 'Done for today. Well done!' : ch.ids.length ? `${total - answered} questions to go` : 'No questions yet'}</h2>
      <div class="bar"><i style="width:${total ? Math.round(100 * answered / total) : 0}%"></i></div>
      ${ch.shortfall ? `<p class="small soft">Only ${ch.ids.length} of ${ch.target} questions are available. Add notes or past papers, or make AI practice questions in the challenge.</p>` : ''}
      <a class="btn" href="#/challenge">${ch.completedAt ? 'Review answers' : answered ? 'Continue' : 'Start challenge'}</a>
    </div>
    ${les.chapters.length ? `<a class="panel row" href="#/lessons" style="border-color:#3B2F6B"><div class="badge c3" aria-hidden="true">🎧</div>
      <div class="grow"><div style="font-weight:600">Voice lessons · ${les.done}/${les.chapters.length} chapters today</div>
      <div class="small muted">${les.done >= les.chapters.length ? 'Done for today. Add another chapter if you like.' : esc(les.chapters.find(c => !c.done)?.name || '')}</div></div><span class="chip violet">${les.done >= les.chapters.length ? 'Done' : 'Start'}</span></a>` : ''}
    <div class="row" style="gap:12px">
      <a class="panel grow stack tight" href="#/revise"><span class="label">Revise</span><b style="font:600 24px var(--head)">${due.length}</b><span class="small muted">cards due</span></a>
      <a class="panel row grow" href="#/progress"><div class="ring sm" style="--p:${p.readiness}"><b>${p.readiness}%</b></div><div class="small muted">Exam<br>readiness</div></a>
    </div>
    ${mods.length ? `<h3 style="margin-top:6px">Your modules</h3><div class="list">${mods.slice(0, 6).map(moduleItem).join('')}</div>` : ''}
  </div>`;
  $('#imp')?.addEventListener('click', () => importDialog());
  showInstall();
}
const moduleItem = m => `<a class="item" href="#/module/${m.id}"><div class="badge c${m.color % 6}">${esc(m.code.slice(0, 6))}</div>
  <div class="grow"><div style="font-weight:600">${esc(m.name)}</div><div class="small muted">${m.cards} cards · ${m.questions} questions · ${m.mastered}% mastered</div></div>
  ${m.due ? `<span class="chip blue">${m.due} due</span>` : ''}</a>`;

// ---------- Modules ----------
async function modulesScreen() {
  const mods = await L.modules();
  view().innerHTML = `<div class="stack">
    <h1>My Modules</h1>
    ${mods.length ? `<div class="list">${mods.map(moduleItem).join('')}</div>` : `<div class="panel empty"><h3>No modules yet</h3><p>Import them from StudyOS or add them one by one.</p></div>`}
    <div class="row wrap"><button class="btn grow" id="imp">Import from StudyOS</button><button class="btn ghost grow" id="add">Add module</button></div>
    <p class="tiny muted">Open a module to add lecture notes (PDF, Word, PowerPoint, text) and past papers. Cards and questions are made from them automatically.</p>
  </div>`;
  $('#imp').onclick = () => importDialog(); $('#add').onclick = addModuleDialog;
}
function addModuleDialog() {
  dialog(`<form method="dialog" class="stack"><h2>Add module</h2>
    <input id="code" placeholder="Code, e.g. CSC411" required maxlength="20"><input id="mname" placeholder="Name, e.g. Integrative Programming" required maxlength="120">
    <label class="switch"><span>Programming module</span><input type="checkbox" id="prog"></label><p class="small" id="err" style="color:var(--red)"></p>
    <div class="row" style="justify-content:flex-end"><button type="button" class="btn text" data-close>Cancel</button><button class="btn" id="ok">Add</button></div></form>`, d => {
    $('#ok', d).onclick = async e => { e.preventDefault();
      try { const m = await L.addModule($('#code', d).value, $('#mname', d).value, $('#prog', d).checked); d.close(); location.hash = '#/module/' + m.id; }
      catch (x) { $('#err', d).textContent = x.message; } };
  });
}
export function importDialog(first = false) {
  dialog(`<div class="stack"><h2>Import from StudyOS</h2>
    <p class="small soft">${first ? 'Have a StudyOS site? ' : ''}Brings in your StudyOS modules, notes and past papers. Enter the passcode you use on StudyOS. It unlocks the content in this browser and is not saved.</p>
    <div id="form" class="stack"><input id="pass" type="password" autocomplete="off" placeholder="StudyOS passcode">
      <details><summary class="small muted">Different StudyOS address?</summary><input id="site" value="${DEFAULT_SITE}" style="margin-top:8px"></details>
      <p class="small" id="err" style="color:var(--red)"></p>
      <div class="row" style="justify-content:flex-end"><button class="btn text" data-close>${first ? 'Skip' : 'Cancel'}</button><button class="btn" id="go">Import</button></div></div>
    <div id="busy" class="row hidden"><div class="spinner"></div><span id="step">Starting…</span></div>
    <div id="done" class="stack hidden"><p id="sum"></p><button class="btn" data-close>Done</button></div></div>`, d => {
    const run = async () => {
      $('#form', d).classList.add('hidden'); $('#busy', d).classList.remove('hidden');
      try {
        const r = await L.importStudyOs($('#pass', d).value, $('#site', d).value, s => { $('#step', d).textContent = s; });
        $('#busy', d).classList.add('hidden'); $('#done', d).classList.remove('hidden');
        $('#sum', d).textContent = `Imported ${r.modules.join(', ')}: ${r.docs} units of notes and ${r.papers} past papers (${r.questions} questions).` +
          (r.skipped ? ` ${r.skipped} items were already here.` : '') + (api.signedIn ? ' More cards are being made with AI in the background.' : ' Sign in under Settings to have AI make more cards.');
        d.addEventListener('close', () => route(), { once: true });
        L.runAiQueue();
      } catch (e) { $('#busy', d).classList.add('hidden'); $('#form', d).classList.remove('hidden'); $('#err', d).textContent = e.message; }
    };
    $('#go', d).onclick = run; $('#pass', d).onkeydown = e => { if (e.key === 'Enter') run(); };
  });
}

async function moduleScreen(id, tab = 'notes') {
  const m = (await L.modules()).find(x => x.id === id); if (!m) { location.hash = '#/modules'; return; }
  const [docs, papers] = await Promise.all([L.documents(id), L.papers(id)]);
  view().innerHTML = `${back('#/modules', m.code)}
  <div class="stack"><p class="soft" style="margin:-6px 0 0">${esc(m.name)}</p>
    <div class="row wrap"><a class="btn grow" href="#/revise/${id}">Revise ${m.due ? `(${m.due} due)` : ''}</a><button class="btn ghost" id="del">Delete</button></div>
    <div class="tabs" role="tablist">${['notes', 'cards', 'papers'].map(t => `<button role="tab" aria-selected="${t === tab}" class="${t === tab ? 'on' : ''}" data-t="${t}">${{ notes: `Notes (${docs.length})`, cards: `Cards (${m.cards})`, papers: `Past papers (${papers.length})` }[t]}</button>`).join('')}</div>
    <div id="tab"></div></div>`;
  view().querySelectorAll('[data-t]').forEach(b => b.onclick = () => { location.hash = `#/module/${id}/${b.dataset.t}`; });
  $('#del').onclick = () => dialog(`<div class="stack"><h2>Delete ${esc(m.code)}?</h2><p class="soft">Its notes, cards, questions and progress are removed from this browser.</p>
    <div class="row" style="justify-content:flex-end"><button class="btn text" data-close>Cancel</button><button class="btn danger" id="yes">Delete</button></div></div>`,
    d => { $('#yes', d).onclick = async () => { await L.deleteModule(id); d.close(); location.hash = '#/modules'; }; });
  const t = $('#tab');
  if (tab === 'notes') {
    t.innerHTML = `<div class="stack"><div class="row wrap"><label class="btn grow">Upload notes<input type="file" id="file" class="hidden" multiple accept=".pdf,.docx,.pptx,.txt,.md"></label><button class="btn ghost grow" id="paste">Paste text</button></div>
      <div id="up" class="row hidden"><div class="spinner"></div><span id="upmsg"></span></div>
      ${docs.length ? `<div class="list">${docs.map(d => `<a class="item" href="#/doc/${d.id}"><div class="grow"><div style="font-weight:600">${esc(d.name)}</div><div class="small muted">${d.pageCount} page${d.pageCount === 1 ? '' : 's'}${d.source === 'studyos' ? ' · StudyOS' : ''}${d.aiDone ? ' · AI cards made' : ''}</div></div></a>`).join('')}</div>`
        : `<div class="panel empty"><h3>No notes yet</h3><p>Upload lecture notes or slides to get cards and questions.</p></div>`}</div>`;
    $('#file').onchange = async e => {
      const files = [...e.target.files]; $('#up').classList.remove('hidden');
      for (const f of files) {
        $('#upmsg').textContent = `Reading ${f.name}…`;
        try { const r = await L.readFile(f); const d = await L.addDocument(id, r.name, r.pages); toast(d ? `Added ${f.name}` : `${f.name} is already here`); }
        catch (x) { toast(`${f.name}: ${x.message}`, 5000); }
      }
      L.runAiQueue(); route();
    };
    $('#paste').onclick = () => dialog(`<div class="stack"><h2>Paste notes</h2><input id="t" placeholder="Title, e.g. Unit 3 - Sockets"><textarea id="x" placeholder="Paste the notes here"></textarea>
      <div class="row" style="justify-content:flex-end"><button class="btn text" data-close>Cancel</button><button class="btn" id="ok">Add</button></div></div>`, d => {
      $('#ok', d).onclick = async () => { try { await L.addDocument(id, $('#t', d).value.trim() || 'Pasted notes', $('#x', d).value.split(/\n{3,}/)); d.close(); L.runAiQueue(); route(); } catch (x) { toast(x.message); } };
    });
  } else if (tab === 'cards') {
    const cards = (await db.by('cards', 'moduleId', id)).sort((a, b) => a.createdAt - b.createdAt); const now = Date.now();
    t.innerHTML = cards.length ? `<div class="list">${cards.slice(0, 300).map(c => `<details class="panel"><summary style="cursor:pointer"><b>${esc(c.question)}</b>
      <div class="row wrap" style="margin-top:6px">${originChip(c.origin)}<span class="chip">${esc(SRS.status(c.srs, now))}</span></div></summary>
      <p class="soft" style="white-space:pre-line">${esc(c.answer)}</p></details>`).join('')}</div>${cards.length > 300 ? `<p class="small muted">Showing 300 of ${cards.length}.</p>` : ''}`
      : `<div class="panel empty"><h3>No cards yet</h3><p>Cards are made from the notes you add.</p></div>`;
  } else {
    t.innerHTML = `<div class="stack"><button class="btn ghost" id="addp">Add a past paper (paste its text)</button>
      ${papers.length ? `<div class="list">${papers.map(p => `<a class="item" href="#/paper/${p.id}"><div class="badge c2">${p.year}</div><div class="grow"><div style="font-weight:600">${esc(p.session)}</div><div class="small muted">${p.source === 'studyos' ? 'From StudyOS' : 'Added by you'}</div></div></a>`).join('')}</div>`
        : `<div class="panel empty"><h3>No past papers yet</h3><p>Past paper questions come first in your daily challenge.</p></div>`}</div>`;
    $('#addp').onclick = () => dialog(`<div class="stack"><h2>Add past paper</h2><div class="row"><input id="y" type="number" placeholder="Year" style="max-width:110px"><input id="s" placeholder="Session, e.g. Main Examination"></div>
      <textarea id="x" placeholder="Paste the paper's text. Questions should start like QUESTION 1 or 1. with parts a), b)…" style="min-height:220px"></textarea>
      <div class="row" style="justify-content:flex-end"><button class="btn text" data-close>Cancel</button><button class="btn" id="ok">Add</button></div></div>`, d => {
      $('#ok', d).onclick = async () => { try { const r = await L.addPaper(id, $('#x', d).value, { year: +$('#y', d).value || null, session: $('#s', d).value.trim() || null }); d.close(); toast(r ? `Added ${r.count} questions` : 'That paper is already here'); route(); } catch (x) { toast(x.message, 5000); } };
    });
  }
}

async function docScreen(id) {
  const d = await db.get('documents', id); if (!d) { history.back(); return; }
  const pages = await L.pagesOf(id);
  view().innerHTML = `${back('#/module/' + d.moduleId, d.name)}
    <div class="stack">${pages.map(p => `<section class="panel" id="p${p.number}"><div class="label" style="margin-bottom:8px">Page ${p.number}</div><div class="reader">${esc(p.text)}</div></section>`).join('')}
    <button class="btn danger" id="rm">Remove these notes</button></div>`;
  $('#rm').onclick = async () => { if (confirm('Remove these notes and the cards made from them?')) { await L.deleteDocument(id); location.hash = '#/module/' + d.moduleId; } };
}

async function paperScreen(id) {
  const p = await db.get('papers', id); const qs = await L.paperQuestions(id);
  view().innerHTML = `${back('#/module/' + p.moduleId + '/papers', `${p.session} ${p.year}`)}<div id="runner"></div>`;
  runQuestions(qs, $('#runner'), { title: `${qs.length} questions` });
}

// ---------- Question runner (challenge and papers) ----------
function runQuestions(qs, root, { title = '', onAnswered, startAt = 0, doneIds = {} } = {}) {
  let i = startAt;
  const render = () => {
    if (!qs.length) { root.innerHTML = `<div class="panel empty"><h3>No questions</h3></div>`; return; }
    if (i >= qs.length) { root.innerHTML = `<div class="panel stack center"><h2>All done</h2><p class="soft">${qs.length} questions answered.</p><a class="btn" href="#/progress">See progress</a></div>`; return; }
    const q = qs[i]; const mc = q.options?.length >= 2; const code = ['PROGRAMMING', 'CODE_DEBUGGING', 'CODE_COMPLETION', 'SQL_QUERY'].includes(q.type);
    root.innerHTML = `<div class="stack">
      <div class="row between"><span class="small muted">${esc(title)} · Question ${i + 1} of ${qs.length}</span>${doneIds[q.id] ? '<span class="chip green">Answered</span>' : ''}</div>
      <div class="bar"><i style="width:${Math.round(100 * i / qs.length)}%"></i></div>
      <div class="panel stack"><div class="row wrap">${originChip(q.origin)}<span class="chip">${TYPE_LABEL[q.type] || q.type}</span><span class="chip">${q.marks} mark${q.marks === 1 ? '' : 's'}</span>${q.number ? `<span class="chip">Q${esc(q.number)}${esc(q.sub)}</span>` : ''}</div>
        <div class="qtext">${esc(q.text)}</div></div>
      ${mc ? `<div class="list" id="opts">${q.options.map((o, k) => `<button class="option" data-k="${k}"><b>${'ABCD'[k] || k + 1}</b><span>${esc(o)}</span></button>`).join('')}</div>`
        : `<textarea id="ans" class="${code ? 'code' : ''}" placeholder="${code ? 'Write your code here' : 'Write your answer'}" spellcheck="${!code}"></textarea>`}
      <div class="row"><button class="btn ghost" id="skip">Skip</button><button class="btn grow" id="submit">Check answer</button></div>
      <div id="fb"></div></div>`;
    let selected = null;
    root.querySelectorAll('.option').forEach(b => b.onclick = () => { selected = +b.dataset.k; root.querySelectorAll('.option').forEach(x => x.classList.toggle('on', x === b)); });
    const ta = $('#ans', root); if (ta && code) ta.onkeydown = e => { if (e.key === 'Tab') { e.preventDefault(); ta.setRangeText('    ', ta.selectionStart, ta.selectionEnd, 'end'); } };
    $('#skip', root).onclick = () => { i++; render(); };
    $('#submit', root).onclick = async () => {
      const answer = ta?.value || (selected != null ? q.options[selected] : '');
      if (!answer.trim() && selected == null) { toast('Write an answer first, or tap Skip'); return; }
      const btn = $('#submit', root); btn.disabled = true; btn.innerHTML = '<div class="spinner"></div> Marking…';
      const r = await L.mark(q, answer, selected); const a = await L.recordAttempt(q, answer, r); q.attempts = (q.attempts || 0) + 1;
      doneIds[q.id] = a.id; await onAnswered?.(q, a);
      if (mc && q.correct != null) root.querySelectorAll('.option').forEach(b => { const k = +b.dataset.k; b.classList.toggle('right', k === q.correct); b.classList.toggle('wrong', k === selected && k !== q.correct); b.disabled = true; });
      $('#fb', root).innerHTML = `<div class="feedback ${r.correct ? 'good' : r.awarded > 0 ? '' : 'bad'} stack tight">
        <b>${r.awarded} / ${r.marks} marks${r.provisional ? ' (estimate)' : ''}</b><div>${esc(r.feedback)}</div>
        ${r.improved ? `<details><summary class="small">Model answer</summary><p class="soft" style="white-space:pre-wrap">${esc(r.improved)}</p></details>` : q.expected ? `<details><summary class="small">Model answer</summary><p class="soft" style="white-space:pre-wrap">${esc(q.expected)}</p></details>` : ''}
        <span class="tiny muted">Marked by ${r.evaluator === 'device' ? 'this device (key-term check)' : 'AI'}</span></div>
        <button class="btn full" id="next" style="margin-top:10px">${i + 1 < qs.length ? 'Next question' : 'Finish'}</button>`;
      btn.classList.add('hidden'); $('#skip', root).classList.add('hidden');
      $('#next', root).onclick = () => { i++; render(); };
    };
  };
  render();
}

// ---------- Challenge ----------
async function challengeScreen() {
  const ch = await L.todaysChallenge();
  const done = ch.done || {}; const first = ch.questions.findIndex(q => !done[q.id]);
  view().innerHTML = `<div class="stack"><h1>Daily Challenge</h1>
    <p class="soft" style="margin-top:-6px">${ch.target} questions a day. Past paper questions come first, then questions due for revision.</p>
    ${ch.shortfall ? `<div class="panel stack"><b>${ch.shortfall} question${ch.shortfall === 1 ? '' : 's'} short of today's ${ch.target}</b>
      <p class="small soft">Add notes or past papers to a module${api.signedIn ? ', or make AI practice questions from your notes now' : '. Sign in under Settings to make AI practice questions'}.</p>
      ${api.signedIn ? `<button class="btn" id="top">Make ${ch.shortfall} AI practice questions</button>` : ''}</div>` : ''}
    <div id="runner"></div></div>`;
  $('#top')?.addEventListener('click', async e => { e.target.disabled = true; e.target.textContent = 'Making questions…';
    try { const n = await L.topUpChallenge(ch.shortfall + 2); toast(`Added ${n} practice questions`); route(); } catch (x) { toast(x.message, 5000); e.target.disabled = false; e.target.textContent = 'Try again'; } });
  runQuestions(ch.questions, $('#runner'), { title: 'Today', startAt: first < 0 ? 0 : first, doneIds: done,
    onAnswered: (q, a) => L.challengeAnswered(ch.day, q.id, a.id) });
}

// ---------- Revision ----------
async function reviseScreen(moduleId) {
  const cards = await L.dueCards(moduleId || null, 40); let i = 0, shown = false; let reviewed = 0;
  const m = moduleId ? (await L.modules()).find(x => x.id === moduleId) : null;
  view().innerHTML = `${back(moduleId ? '#/module/' + moduleId : '#/home', m ? `Revise ${m.code}` : 'Revise')}<div id="rv"></div>`;
  const render = () => {
    const root = $('#rv');
    if (i >= cards.length) { root.innerHTML = `<div class="panel empty"><h3>${reviewed ? `Nice work: ${reviewed} cards reviewed` : 'Nothing due right now'}</h3><p>${reviewed ? 'Cards you found hard come back sooner.' : 'New cards appear when you add notes.'}</p><a class="btn" href="#/home">Home</a></div>`; return; }
    const c = cards[i];
    root.innerHTML = `<div class="stack"><div class="row between"><span class="small muted">${i + 1} of ${cards.length}</span>${originChip(c.origin)}</div>
      <div class="panel card-face" id="face" role="button" tabindex="0" aria-label="Show answer">
        ${c.topic ? `<span class="label">${esc(c.topic)}</span>` : ''}<div style="font-weight:600">${esc(c.question)}</div>
        ${shown ? `<div class="answer">${esc(c.answer)}${c.example ? `\n\nExample: ${esc(c.example)}` : ''}</div>` : '<span class="small muted">Tap to show the answer</span>'}</div>
      ${shown ? `<div class="rate"><button class="again" data-r="again">Again</button><button class="hard" data-r="hard">Hard</button><button class="good" data-r="good">Good</button><button class="easy" data-r="easy">Easy</button></div>` : ''}</div>`;
    const face = $('#face'); const flip = () => { if (!shown) { shown = true; render(); } };
    face.onclick = flip; face.onkeydown = e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); flip(); } };
    root.querySelectorAll('[data-r]').forEach(b => b.onclick = async () => { await L.rateCard(c, b.dataset.r); reviewed++; i++; shown = false; render(); });
  };
  render();
}

// ---------- Tutor ----------
const chat = [];
async function tutorScreen() {
  const mods = await L.modules();
  view().innerHTML = `<div class="stack" style="min-height:calc(100dvh - 140px)"><h1>AI Tutor</h1>
    <a class="panel row" href="#/lessons" style="border-color:#3B2F6B"><div class="badge c3" aria-hidden="true">🎧</div><div class="grow"><div style="font-weight:600">Voice lessons</div>
      <div class="small muted">The tutor teaches you 2 chapters a day out loud. Ask questions any time by voice.</div></div><span class="chip violet">Open</span></a>
    <div class="row"><select id="mod" class="grow"><option value="">All modules</option>${mods.map(m => `<option value="${m.id}">${esc(m.code)} · ${esc(m.name)}</option>`).join('')}</select></div>
    ${api.signedIn ? '' : `<div class="panel small soft">You are not signed in, so the tutor shows the most relevant passages from your notes instead of an AI answer. <a href="#/settings">Sign in</a> for full answers.</div>`}
    <div id="msgs" class="stack" style="flex:1">${chat.length ? '' : `<div class="empty"><h3>Ask about your modules</h3><p>Answers come from your own notes, with the pages they used.</p></div>`}</div>
    <div class="row wrap" id="modes">${[['normal', 'Explain'], ['simpler', 'Simpler'], ['example', 'Example'], ['test_me', 'Test me'], ['five_minutes', '5-minute revision']].map(([k, v], n) => `<button class="chip ${n ? '' : 'blue'}" data-m="${k}">${v}</button>`).join('')}</div>
    <div class="row"><textarea id="q" placeholder="Ask a question…" style="min-height:48px;height:48px" rows="1"></textarea>${V.canListen ? '<button class="btn ghost" id="mic" aria-label="Ask by voice">🎤</button>' : ''}<button class="btn" id="send" aria-label="Send">Send</button></div></div>`;
  let mode = 'normal';
  view().querySelectorAll('[data-m]').forEach(b => b.onclick = () => { mode = b.dataset.m; view().querySelectorAll('[data-m]').forEach(x => x.classList.toggle('blue', x === b)); });
  const msgs = $('#msgs');
  const paint = () => { if (chat.length) msgs.innerHTML = chat.map(t => `<div class="msg ${t.role === 'student' ? 'me' : 'ai'}">${esc(t.text)}${t.cites?.length ? `<div>${t.cites.map(c => `<span class="cite">${esc(c)}</span>`).join('')}</div>` : ''}${t.supplementary ? '<div class="tiny muted" style="margin-top:6px">Includes explanation beyond your notes.</div>' : ''}</div>`).join(''); msgs.lastElementChild?.scrollIntoView({ block: 'end' }); };
  paint();
  const send = async () => {
    const text = $('#q').value.trim(); if (!text) return; $('#q').value = '';
    chat.push({ role: 'student', text }); paint(); $('#send').disabled = true;
    const r = await L.tutor(text, chat.slice(0, -1).map(t => ({ role: t.role, text: t.text })), mode, $('#mod').value || null);
    const cites = r.passages.map(p => `${p.document_name} · p.${p.page_number}`);
    if (r.reply) chat.push({ role: 'tutor', text: r.reply + (r.notice ? `\n\n(${r.notice})` : ''), cites: (r.citations?.length ? r.citations : cites).slice(0, 4), supplementary: r.supplementary });
    else chat.push({ role: 'tutor', text: (r.error ? r.error + '\n\n' : '') + (r.passages.length ? 'From your notes:\n\n' + r.passages.slice(0, 3).map(p => `${p.document_name}, page ${p.page_number}:\n${p.text.slice(0, 600)}`).join('\n\n') : 'Nothing in your notes matches that yet. Add notes to this module first.'), cites: [] });
    paint(); $('#send').disabled = false;
  };
  $('#mic')?.addEventListener('click', async () => {
    const b = $('#mic'); b.textContent = '…'; b.disabled = true;
    try { const said = await V.listen({ onPartial: t => { $('#q').value = t; } }); if (said) { $('#q').value = said; await send(); } }
    catch (e) { toast(e.message, 5000); } finally { b.textContent = '🎤'; b.disabled = false; }
  });
  $('#send').onclick = send; $('#q').onkeydown = e => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(); } };
}

// ---------- Voice lessons ----------
async function lessonsScreen() {
  const plan = await L.todaysLessons(); const s = await L.settings.get();
  V.prefs.voiceURI = s.voiceURI || null; V.prefs.rate = s.voiceRate || 1; V.prefs.lang = s.voiceLang || 'en-US';
  const resume = plan.pos && plan.chapters.find(c => c.id === plan.pos.docId && !c.done);
  view().innerHTML = `${back('#/tutor', 'Voice lessons')}<div class="stack" id="lw">
    <p class="soft" style="margin-top:-6px">Your tutor teaches at least ${L.MIN_LESSONS} chapters a day from your own notes, out loud. Interrupt any time to ask a question.</p>
    ${!V.canSpeak ? '<div class="panel small" style="color:var(--amber)">This browser cannot speak. Use Chrome, Edge or Safari.</div>' : ''}
    ${!V.canListen ? '<div class="panel small soft">Voice questions need Chrome or Edge. Here you can type your questions instead.</div>' : ''}
    ${!api.signedIn ? '<div class="panel small soft">Not signed in: the tutor reads your notes aloud. <a href="#/settings">Sign in</a> for a real spoken lesson that explains, gives examples and answers your questions.</div>' : ''}
    <div class="panel hero stack"><div class="row between"><span class="label" style="color:var(--blue3)">Today</span><span class="chip violet">${plan.done}/${plan.chapters.length} chapters</span></div>
      <div class="bar"><i style="width:${plan.chapters.length ? Math.round(100 * plan.done / plan.chapters.length) : 0}%;background:var(--violet)"></i></div>
      ${plan.chapters.length ? `<div class="list">${plan.chapters.map(c => `<button class="item" data-doc="${c.id}">
        <div class="badge c${(c.module?.color || 0) % 6}">${esc((c.module?.code || '').slice(0, 6))}</div><div class="grow"><div style="font-weight:600">${esc(c.name.replace(/^\S+\s/, ''))}</div>
        <div class="small muted">${c.done ? 'Taught ✓ · tap to hear again' : resume?.id === c.id ? `Continue from part ${plan.pos.part + 1}` : `${c.pageCount} page${c.pageCount === 1 ? '' : 's'}`}</div></div>${c.done ? '<span class="chip green">Done</span>' : '<span class="chip violet">▶ Start</span>'}</button>`).join('')}</div>`
        : `<p class="soft">${plan.remaining ? '' : 'Every chapter in your notes has been taught. '}Add lecture notes to a module, or import them from StudyOS.</p>`}
      ${plan.done >= plan.chapters.length && plan.remaining ? '<button class="btn ghost" id="more">Teach one more chapter today</button>' : ''}</div>
    <label class="switch panel"><span><b>Hands-free</b><br><span class="small muted">After each part I listen: say "continue", ask a question, or answer my question.</span></span><input type="checkbox" id="hf" ${s.handsFree !== false && V.canListen ? 'checked' : ''} ${V.canListen ? '' : 'disabled'}></label>
    <a class="btn text" href="#/settings">Voice and speed settings</a></div>`;
  $('#hf').onchange = e => L.settings.set({ handsFree: e.target.checked });
  $('#more')?.addEventListener('click', async () => { const d = await L.addLessonToday(); if (d) route(); });
  view().querySelectorAll('[data-doc]').forEach(b => b.onclick = () => { location.hash = '#/lesson/' + b.dataset.doc; });
}

async function lessonPlayer(docId) {
  const [doc, s, plan] = await Promise.all([db.get('documents', docId), L.settings.get(), L.todaysLessons()]);
  if (!doc) { location.hash = '#/lessons'; return; }
  V.prefs.voiceURI = s.voiceURI || null; V.prefs.rate = s.voiceRate || 1; V.prefs.lang = s.voiceLang || 'en-US';
  const c = plan.chapters.find(x => x.id === docId);
  const module = (await db.get('modules', doc.moduleId));
  runLesson({ ...doc, module }, plan.pos?.docId === docId && !c?.done ? plan.pos.part : 0, s.handsFree !== false && V.canListen);
}

async function runLesson(doc, startPart, handsFree) {
  const parts = await L.lessonParts(doc.id); if (!parts.length) { toast('This chapter has no text to teach'); return; }
  const history = []; let part = Math.min(startPart, parts.length - 1), stopped = false, busy = false; const cache = new Map();
  V.keepAwake(true);
  view().innerHTML = `${back('#/lessons', doc.module?.code || 'Lesson')}<div class="stack">
    <div><div style="font:600 18px var(--head)">${esc(doc.name.replace(/^\S+\s/, ''))}</div><div class="small muted" id="partlbl"></div></div>
    <div class="bar"><i id="pbar" style="width:0%;background:var(--violet)"></i></div>
    <div class="panel stack" style="min-height:260px"><div class="row"><div class="orb" id="orb" aria-hidden="true"></div><span class="small muted" id="state" role="status">Getting ready…</span></div>
      <div id="captions" class="reader captions" aria-live="polite"></div></div>
    <div id="heard" class="small soft"></div>
    <div class="row wrap"><button class="btn grow" id="ask">🎤 Ask a question</button><button class="btn ghost" id="pause">Pause</button></div>
    <div class="row wrap"><button class="btn ghost grow" id="repeat">Repeat part</button><button class="btn ghost grow" id="skip">Next part</button><button class="btn danger grow" id="end">End</button></div>
    <div class="row"><input id="typed" placeholder="Or type a question…"><button class="btn ghost" id="typedgo">Ask</button></div></div>`;
  const st = t => { const e = $('#state'); if (e) e.textContent = t; }; const orb = m => { const e = $('#orb'); if (e) e.className = 'orb ' + m; };
  const showText = (text, active = -1) => { const c = $('#captions'); if (!c) return; const ps = V.pieces(text);
    c.innerHTML = ps.map((p, i) => `<span class="${i === active ? 'now' : i < active ? 'said' : ''}">${esc(p)} </span>`).join(''); c.querySelector('.now')?.scrollIntoView({ block: 'nearest' }); };
  const say = async text => { orb('talk'); const ok = await V.speak(text, i => showText(text, i)); orb(''); return ok; };
  const fetchPart = i => { if (!cache.has(i)) cache.set(i, L.teachPart(doc, parts, i, history)); return cache.get(i); };
  if (!V.canListen) $('#ask').classList.add('hidden');

  const answer = async question => {
    busy = true; history.push({ role: 'student', text: question }); $('#heard').textContent = `You: ${question}`; st('Thinking…'); orb('think');
    const reply = await L.askInLesson(doc, parts, part, question, history); history.push({ role: 'tutor', text: reply });
    st('Answering'); showText(reply); await say(reply); busy = false;
  };
  /** After a part: listen for "continue", a question, an answer, "repeat" or "stop". */
  const conversation = async () => {
    for (let turn = 0; turn < 4 && !stopped; turn++) {
      st('Listening… say "continue", or ask a question'); orb('listen'); let said = '';
      try { said = await V.listen({ timeout: 10000, onPartial: t => { $('#heard').textContent = t ? `You: ${t}` : ''; } }); }
      catch (e) { toast(e.message, 5000); return 'next'; }
      orb('');
      if (stopped) return 'stop';
      if (!said || V.meansContinue(said)) return 'next';
      if (V.meansStop(said)) return 'stop';
      if (V.meansRepeat(said)) return 'repeat';
      await answer(said);
    }
    return 'next';
  };
  const teach = async gen => {
    while (part < parts.length && !stopped && gen === restart.gen) {
      $('#partlbl').textContent = `Part ${part + 1} of ${parts.length}`; $('#pbar').style.width = Math.round(100 * part / parts.length) + '%';
      L.saveLessonPos(doc.id, part); st('Preparing this part…'); orb('think');
      const lesson = await fetchPart(part); if (stopped || gen !== restart.gen) return;
      if (part + 1 < parts.length) fetchPart(part + 1); // get the next part ready while this one is spoken
      if (lesson.notice) toast(lesson.notice, 5000);
      st(lesson.ai ? 'Teaching' : 'Reading your notes'); showText(lesson.text);
      const finished = await say(lesson.text);
      if (stopped || gen !== restart.gen) return; if (!finished) return;
      history.push({ role: 'tutor', text: lesson.text });
      const next = handsFree && V.canListen ? await conversation() : 'next';
      if (stopped || gen !== restart.gen) return;
      if (next === 'stop') return endLesson(false);
      if (next === 'repeat') { history.pop(); continue; }
      part++;
    }
    if (!stopped && gen === restart.gen && part >= parts.length) endLesson(true);
  };
  const endLesson = async completed => {
    stopped = true; V.stop(); V.stopListening(); V.keepAwake(false);
    if (completed) { await L.finishLesson(doc.id); $('#pbar').style.width = '100%';
      view().querySelectorAll('#ask,#pause,#repeat,#skip,#end,#typed,#typedgo,#heard').forEach(e => e.closest('.row')?.classList.add('hidden')); st('Chapter complete'); orb('');
      $('#captions').innerHTML = `<b>Well done!</b> That chapter is taught. +30 XP<div class="row wrap" style="margin-top:14px"><a class="btn" href="#/lessons">Next chapter</a><a class="btn ghost" href="#/revise/${doc.moduleId}">Revise its cards</a></div>`;
      V.speak('Well done. That is the end of this chapter.'); }
    else location.hash = '#/lessons';
  };
  // One teaching loop at a time: anything that interrupts bumps the generation, then starts a fresh loop.
  const restart = () => { const gen = ++restart.gen; setTimeout(() => { if (!stopped && gen === restart.gen) teach(gen); }, 50); };
  restart.gen = 0;
  const interrupt = async question => { restart.gen++; V.stop(); V.stopListening(); if (question) await answer(question); };
  $('#ask').onclick = async () => {
    if (busy) return; restart.gen++; V.stop(); V.stopListening(); busy = true; orb('listen'); st('Listening… ask your question'); let q = '';
    try { q = await V.listen({ timeout: 15000, onPartial: t => { $('#heard').textContent = t ? `You: ${t}` : ''; } }); } catch (e) { toast(e.message, 5000); }
    busy = false; if (q && !V.meansContinue(q)) await answer(q);
    if (!stopped) restart(); // the interrupted part is told again, now knowing your question
  };
  const ask = async () => { const q = $('#typed').value.trim(); if (!q || busy) return; $('#typed').value = ''; await interrupt(q); if (!stopped) restart(); };
  $('#typedgo').onclick = ask; $('#typed').onkeydown = e => { if (e.key === 'Enter') ask(); };
  let paused = false;
  $('#pause').onclick = () => { paused = !paused; paused ? V.pause() : V.resume(); $('#pause').textContent = paused ? 'Resume' : 'Pause'; st(paused ? 'Paused' : 'Teaching'); };
  $('#repeat').onclick = () => { restart.gen++; V.stop(); V.stopListening(); restart(); };
  $('#skip').onclick = () => { restart.gen++; V.stop(); V.stopListening(); part = Math.min(part + 1, parts.length); if (part >= parts.length) endLesson(true); else restart(); };
  $('#end').onclick = () => endLesson(false);
  restart();
}

// ---------- Progress ----------
async function progressScreen() {
  const p = await L.progress(); const max = Math.max(1, ...p.week.map(w => w.count)); const today = epochDay();
  view().innerHTML = `<div class="stack"><h1>Progress</h1>
    <div class="panel row"><div class="ring" style="--p:${p.readiness}"><b>${p.readiness}%</b></div><div class="stack tight"><b style="font:600 18px var(--head)">Exam readiness</b><span class="small muted">Accuracy 50% · cards mastered 30% · question bank covered 20%</span></div></div>
    <div class="row wrap">
      <div class="panel stat"><span class="small muted">Streak</span><b>${p.streak} day${p.streak === 1 ? '' : 's'}</b></div>
      <div class="panel stat"><span class="small muted">Level</span><b>${esc(p.level.name)}</b><span class="tiny muted">${p.xp} XP${p.level.next ? ` · ${p.level.next - p.xp} to next` : ''}</span></div>
      <div class="panel stat"><span class="small muted">Answered</span><b>${p.answered}</b><span class="tiny muted">${p.accuracy == null ? 'no answers yet' : p.accuracy + '% correct'}</span></div>
      <div class="panel stat"><span class="small muted">Cards mastered</span><b>${p.mastered} / ${p.cards}</b></div>
    </div>
    <div class="panel stack"><b>This week</b><div class="week">${p.week.map(w => `<div><i style="height:${Math.round(90 * w.count / max)}%"></i><span>${w.day === today ? 'Today' : new Date(w.day * 86400000).toLocaleDateString(undefined, { weekday: 'short' })}</span></div>`).join('')}</div></div>
    <h3>By module</h3>
    <div class="list">${p.byModule.map(m => `<a class="item" href="#/module/${m.id}"><div class="grow"><div style="font-weight:600">${esc(m.code)}</div><div class="small muted">${m.attempts} answered${m.accuracy == null ? '' : ` · ${m.accuracy}% correct`} · ${m.mastered}% cards mastered</div>
      <div class="bar" style="margin-top:8px"><i style="width:${m.accuracy ?? 0}%"></i></div></div>${m.weak ? `<span class="chip red">${m.weak} weak</span>` : ''}</a>`).join('') || '<p class="muted">Add modules to see progress here.</p>'}</div></div>`;
}

// ---------- Settings ----------
async function settingsScreen() {
  const s = await L.settings.get();
  view().innerHTML = `${back('#/home', 'Settings')}<div class="stack">
    <div class="panel stack"><h3>Account and AI</h3>
      ${api.signedIn ? `<p class="soft small">Signed in as <b>${esc(api.email || 'your account')}</b>. AI makes cards, marks answers and powers the tutor.</p><button class="btn ghost" id="out">Sign out</button>`
        : `<p class="soft small">Sign in to use AI (card making, marking and the tutor). Without it, everything else works on this device.</p>
        <input id="email" type="email" autocomplete="email" placeholder="Email"><input id="pw" type="password" autocomplete="current-password" placeholder="Password (10+ characters)">
        <input id="dn" placeholder="Name (new accounts only)" value="${esc(s.name)}"><p class="small" id="aerr" style="color:var(--red)"></p>
        <div class="row"><button class="btn grow" id="in">Sign in</button><button class="btn ghost grow" id="up">Create account</button></div>
        <p class="tiny muted">The first request after a quiet spell can take up to a minute while the free server wakes up.</p>`}
      <label class="switch"><span>Use AI when signed in</span><input type="checkbox" id="ai" ${s.aiEnabled ? 'checked' : ''}></label>
    </div>
    <div class="panel stack"><h3>Study</h3><label class="stack tight"><span class="small muted">Daily challenge questions (at least 10)</span><input id="target" type="number" min="10" max="40" value="${s.target}"></label>
      <label class="stack tight"><span class="small muted">Your name</span><input id="name" value="${esc(s.name)}"></label></div>
    <div class="panel stack"><h3>Voice tutor</h3>
      <label class="stack tight"><span class="small muted">Chapters to teach a day (at least 2)</span><input id="lpd" type="number" min="2" max="6" value="${Math.max(2, s.lessonsPerDay || 2)}"></label>
      <label class="stack tight"><span class="small muted">Voice</span><select id="voice">${V.englishVoices().map(v => `<option value="${esc(v.voiceURI)}" ${v.voiceURI === s.voiceURI ? 'selected' : ''}>${esc(v.name)} (${esc(v.lang)})</option>`).join('') || '<option>Default voice</option>'}</select></label>
      <label class="stack tight"><span class="small muted">Speaking speed: <b id="ratev">${(s.voiceRate || 1).toFixed(2)}×</b></span><input id="rate" type="range" min="0.7" max="1.4" step="0.05" value="${s.voiceRate || 1}" style="padding:0"></label>
      <label class="stack tight"><span class="small muted">Your accent (for hearing your questions)</span><select id="vlang">${[['en-US', 'English (US)'], ['en-GB', 'English (UK)'], ['en-ZA', 'English (South Africa)'], ['en-KE', 'English (Kenya)'], ['en-NG', 'English (Nigeria)']].map(([k, n]) => `<option value="${k}" ${k === (s.voiceLang || 'en-US') ? 'selected' : ''}>${n}</option>`).join('')}</select></label>
      <button class="btn ghost" id="vtest">Test the voice</button>
      <p class="tiny muted">Voices come from your device. On Android, Google voices sound the most natural; on Windows, choose an "Online (Natural)" voice in Edge.</p></div>
    <div class="panel stack"><h3>StudyOS</h3><p class="small soft">Bring in modules, notes and past papers from your StudyOS website. Run it again any time to add what is new.</p><button class="btn ghost" id="imp">Import from StudyOS</button></div>
    <div class="panel stack"><h3>Install</h3><div id="install-slot2"></div></div>
    <div class="panel stack"><h3>Your data</h3><p class="small soft">Saved only in this browser on this device. Back it up to move it to another device.</p>
      <div class="row wrap"><button class="btn ghost grow" id="exp">Download backup</button><label class="btn ghost grow">Restore backup<input type="file" id="restore" accept=".json" class="hidden"></label></div>
      <button class="btn danger" id="wipe">Delete all data in this browser</button></div>
    <details class="panel"><summary class="small muted">Advanced</summary><label class="stack tight" style="margin-top:10px"><span class="small muted">Server address</span><input id="server" value="${esc(api.server)}"></label></details>
    <p class="tiny muted center">SmartStudy AI web · cards and progress stay on this device</p></div>`;
  const save = async () => { await L.settings.set({ target: Math.max(10, +$('#target').value || 10), name: $('#name').value.trim(), aiEnabled: $('#ai').checked }); };
  ['#target', '#name', '#ai'].forEach(sel => $(sel).onchange = async () => { if (+$('#target').value < 10) $('#target').value = 10; await save(); toast('Saved'); });
  const applyVoice = () => { V.prefs.voiceURI = $('#voice').value; V.prefs.rate = +$('#rate').value; V.prefs.lang = $('#vlang').value; };
  $('#lpd').onchange = async () => { $('#lpd').value = Math.max(2, +$('#lpd').value || 2); await L.settings.set({ lessonsPerDay: +$('#lpd').value }); toast('Saved'); };
  $('#voice').onchange = async () => { applyVoice(); await L.settings.set({ voiceURI: $('#voice').value }); };
  $('#rate').oninput = () => { $('#ratev').textContent = (+$('#rate').value).toFixed(2) + '×'; };
  $('#rate').onchange = async () => { applyVoice(); await L.settings.set({ voiceRate: +$('#rate').value }); };
  $('#vlang').onchange = async () => { applyVoice(); await L.settings.set({ voiceLang: $('#vlang').value }); };
  $('#vtest').onclick = () => { applyVoice(); V.speak(`Hello${s.name ? ' ' + s.name : ''}. I'm your SmartStudy tutor. Today we'll cover two chapters together, and you can stop me any time to ask a question.`); };
  $('#server').onchange = () => { api.server = $('#server').value.trim(); toast('Server address saved'); };
  $('#imp').onclick = () => importDialog();
  $('#out')?.addEventListener('click', () => { api.signOut(); route(); });
  const auth = async kind => {
    const btns = view().querySelectorAll('#in,#up'); btns.forEach(b => b.disabled = true); $('#aerr').textContent = 'Contacting the server…';
    try { kind === 'in' ? await api.login($('#email').value.trim(), $('#pw').value) : await api.register($('#email').value.trim(), $('#pw').value, $('#dn').value.trim() || 'Student');
      toast('Signed in'); L.runAiQueue(); route(); }
    catch (e) { $('#aerr').textContent = e.message; btns.forEach(b => b.disabled = false); }
  };
  $('#in')?.addEventListener('click', () => auth('in')); $('#up')?.addEventListener('click', () => auth('up'));
  $('#exp').onclick = async () => { const blob = new Blob([JSON.stringify(await db.exportAll())], { type: 'application/json' }); const a = document.createElement('a');
    a.href = URL.createObjectURL(blob); a.download = `smartstudy-backup-${new Date().toISOString().slice(0, 10)}.json`; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 5000); };
  $('#restore').onchange = async e => { try { await db.importAll(JSON.parse(await e.target.files[0].text())); toast('Backup restored'); route(); } catch (x) { toast(x.message, 5000); } };
  $('#wipe').onclick = () => dialog(`<div class="stack"><h2>Delete everything?</h2><p class="soft">All modules, notes, cards and progress in this browser are removed. Download a backup first if you may want them back.</p>
    <div class="row" style="justify-content:flex-end"><button class="btn text" data-close>Cancel</button><button class="btn danger" id="yes">Delete all</button></div></div>`,
    d => { $('#yes', d).onclick = async () => { await db.wipe(); d.close(); location.hash = '#/home'; route(); }; });
  showInstall();
}

// ---------- Install (PWA) ----------
let deferred = null;
window.addEventListener('beforeinstallprompt', e => { e.preventDefault(); deferred = e; showInstall(); });
window.addEventListener('appinstalled', () => { deferred = null; toast('SmartStudy AI is installed'); showInstall(); });
const standalone = () => matchMedia('(display-mode: standalone)').matches || navigator.standalone;
function showInstall() {
  const ios = /iphone|ipad|ipod/i.test(navigator.userAgent);
  const html = standalone() ? '<p class="small soft">Installed. Open SmartStudy AI from your home screen.</p>'
    : deferred ? `<div class="panel row between" style="border-color:#2A4A8C"><div><b>Install SmartStudy AI</b><div class="small muted">Opens like an app and works offline.</div></div><button class="btn" data-install>Install</button></div>`
    : ios ? '<p class="small soft">On iPhone: tap <b>Share</b> then <b>Add to Home Screen</b>.</p>'
    : '<p class="small soft">In Chrome: open the ⋮ menu and choose <b>Install app</b> or <b>Add to Home screen</b>.</p>';
  const home = $('#install-slot'); if (home) home.innerHTML = deferred && !standalone() ? html : '';
  const set = $('#install-slot2'); if (set) set.innerHTML = html;
  document.querySelectorAll('[data-install]').forEach(b => b.onclick = async () => { deferred.prompt(); await deferred.userChoice; deferred = null; showInstall(); });
}

// ---------- Start ----------
window.addEventListener('hashchange', route);
document.addEventListener('DOMContentLoaded', () => {
  $('nav.bottom .in').innerHTML = [['home', 'Home'], ['modules', 'My Modules'], ['challenge', 'Challenge'], ['tutor', 'AI Tutor'], ['progress', 'Progress']]
    .map(([k, v]) => `<a href="#/${k}" data-tab="${k}">${svg(k)}${v}</a>`).join('');
  L.settings.get().then(s => { V.prefs.voiceURI = s.voiceURI || null; V.prefs.rate = s.voiceRate || 1; V.prefs.lang = s.voiceLang || 'en-US'; });
  route();
  if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => {});
  setTimeout(() => L.runAiQueue(), 4000);
});
