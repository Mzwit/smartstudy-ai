// Speech in and out with the browser's own engines (free, no server):
// speechSynthesis reads the tutor aloud; SpeechRecognition hears the student's questions.

const synth = 'speechSynthesis' in window ? window.speechSynthesis : null;
const Rec = window.SpeechRecognition || window.webkitSpeechRecognition || null;
export const canSpeak = !!synth;
export const canListen = !!Rec;

let voices = [];
function loadVoices() { voices = synth ? synth.getVoices().filter(v => /^en/i.test(v.lang)) : []; }
if (synth) { loadVoices(); synth.addEventListener?.('voiceschanged', loadVoices); }

/** English voices, most natural first (neural/online voices sound far better than the old robotic ones). */
export function englishVoices() {
  const score = v => (/natural|neural|online|premium|enhanced/i.test(v.name) ? 40 : 0) + (/google/i.test(v.name) ? 25 : 0)
    + (/en[-_](ZA|GB)/i.test(v.lang) ? 8 : /en[-_]US/i.test(v.lang) ? 5 : 0) + (v.localService ? 0 : 3);
  return [...voices].sort((a, b) => score(b) - score(a));
}
export const prefs = { voiceURI: null, rate: 1, lang: 'en-US' };
function pickVoice() { const list = englishVoices(); return list.find(v => v.voiceURI === prefs.voiceURI) || list[0] || null; }

/** Splits text into sentence-sized pieces: long utterances get cut off in some browsers. */
export function pieces(text) {
  const clean = text.replace(/[*#_`>|]+/g, '').replace(/\[p:[^\]]*\]/g, '').replace(/\s*\n+\s*/g, '. ').replace(/\.\s*\./g, '.').trim();
  const out = []; let cur = '';
  for (const s of clean.split(/(?<=[.!?;:])\s+/)) {
    if ((cur + ' ' + s).length > 220 && cur) { out.push(cur); cur = s; } else cur = cur ? cur + ' ' + s : s;
    while (cur.length > 260) { const cut = cur.lastIndexOf(',', 240) > 80 ? cur.lastIndexOf(',', 240) + 1 : 240; out.push(cur.slice(0, cut)); cur = cur.slice(cut).trim(); }
  }
  if (cur) out.push(cur);
  return out.filter(p => /\w/.test(p));
}

let speakingToken = 0;
/** Speaks text; resolves true when finished, false if stopped. onPiece(i, piece) lets the screen highlight captions. */
export function speak(text, onPiece = () => {}) {
  if (!synth) return Promise.resolve(false);
  stop(); const token = ++speakingToken; const parts = pieces(text);
  return new Promise(resolve => {
    let i = 0;
    const next = () => {
      if (token !== speakingToken) return resolve(false);
      if (i >= parts.length) return resolve(true);
      const u = new SpeechSynthesisUtterance(parts[i]); const v = pickVoice();
      if (v) { u.voice = v; u.lang = v.lang; } u.rate = prefs.rate; u.pitch = 1;
      onPiece(i, parts[i]);
      u.onend = () => { i++; next(); };
      u.onerror = e => { if (e.error === 'interrupted' || e.error === 'canceled') return resolve(false); i++; next(); };
      synth.speak(u);
      // Chrome on Android sometimes stalls without firing onend; nudge it.
      const guard = setInterval(() => { if (token !== speakingToken || !synth.speaking) clearInterval(guard); else if (synth.paused) synth.resume(); }, 5000);
    };
    next();
  });
}
export function stop() { speakingToken++; synth?.cancel(); }
export function pause() { synth?.pause(); }
export function resume() { synth?.resume(); }
export const isSpeaking = () => !!synth?.speaking;

let rec = null;
/** Listens once. Resolves with what was said, or '' after silence/timeout. onPartial shows live words. */
export function listen({ timeout = 12000, onPartial = () => {} } = {}) {
  if (!Rec) return Promise.reject(new Error('Voice input is not supported in this browser. Use Chrome or Edge, or type your question.'));
  stopListening();
  return new Promise((resolve, reject) => {
    const r = new Rec(); rec = r; r.lang = prefs.lang; r.interimResults = true; r.continuous = false; r.maxAlternatives = 1;
    let finalText = '', settled = false;
    const finish = v => { if (!settled) { settled = true; clearTimeout(t); resolve(v.trim()); } };
    const t = setTimeout(() => { try { r.stop(); } catch { /* already stopped */ } }, timeout);
    r.onresult = e => {
      let interim = '';
      for (let i = e.resultIndex; i < e.results.length; i++) { const x = e.results[i]; if (x.isFinal) finalText += x[0].transcript + ' '; else interim += x[0].transcript; }
      onPartial((finalText + interim).trim());
    };
    r.onerror = e => {
      if (e.error === 'no-speech' || e.error === 'aborted') return finish('');
      settled = true; clearTimeout(t);
      reject(new Error(e.error === 'not-allowed' ? 'Microphone permission was refused. Allow the microphone for this site, then try again.'
        : e.error === 'network' ? 'Voice recognition needs an internet connection.' : 'Could not hear that (' + e.error + ').'));
    };
    r.onend = () => finish(finalText);
    try { r.start(); } catch (e) { reject(e); }
  });
}
export function stopListening() { try { rec?.abort(); } catch { /* ignore */ } rec = null; }

/** True when the student is just saying to carry on. */
export const meansContinue = t => /^(yes|yeah|yep|ok(ay)?|sure|continue|carry on|go on|next|go ahead|proceed|keep going|move on|no questions?|nothing|i'?m (ready|good|fine)|ready)\b/i.test(t.trim());
export const meansStop = t => /^(stop|pause|that'?s (all|enough)|end (the )?lesson|finish|quit)\b/i.test(t.trim());
export const meansRepeat = t => /^(repeat|say (that|it) again|again|come again|pardon)\b/i.test(t.trim());

let wake = null;
export async function keepAwake(on) {
  try { if (on && 'wakeLock' in navigator) wake = await navigator.wakeLock.request('screen'); else { await wake?.release(); wake = null; } } catch { /* not allowed */ }
}
