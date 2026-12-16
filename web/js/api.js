// Client for the SmartStudy AI server (accounts and AI). Same API as the Android app.
// Tokens are kept in this browser's localStorage under ss: keys.

export const DEFAULT_SERVER = 'https://smartstudy-ai-api.onrender.com';
const K = { server: 'ss:server', access: 'ss:access', refresh: 'ss:refresh', email: 'ss:email' };
const ls = {
  get: k => { try { return localStorage.getItem(k); } catch { return null; } },
  set: (k, v) => { try { v == null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch { /* private mode */ } },
};

export class ApiError extends Error {
  constructor(status, message, offline = false) { super(message); this.status = status; this.offline = offline; }
}

export const api = {
  get server() { return ls.get(K.server) || DEFAULT_SERVER; },
  set server(v) { ls.set(K.server, v && v.replace(/\/+$/, '')); },
  get signedIn() { return !!ls.get(K.refresh); },
  get email() { return ls.get(K.email); },

  async call(path, { method = 'GET', body, auth = true, timeout = 70000 } = {}, retried = false) {
    const ctrl = new AbortController(); const timer = setTimeout(() => ctrl.abort(), timeout);
    const headers = { 'Content-Type': 'application/json' };
    if (auth && ls.get(K.access)) headers.Authorization = 'Bearer ' + ls.get(K.access);
    let res;
    try {
      res = await fetch(this.server + path, { method, headers, body: body ? JSON.stringify(body) : undefined, signal: ctrl.signal });
    } catch (e) {
      if (e.name === 'AbortError') throw new ApiError(0, 'The server is waking up. Try again in a minute.', true);
      throw new ApiError(0, navigator.onLine ? 'The server cannot be reached right now.' : 'You are offline.', true);
    } finally { clearTimeout(timer); }
    if (res.status === 401 && auth && !retried && ls.get(K.refresh)) {
      if (await this.refresh()) return this.call(path, { method, body, auth, timeout }, true);
    }
    if (res.status === 204) return null;
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      const d = data.detail; const msg = typeof d === 'string' ? d : Array.isArray(d) ? d.map(x => x.msg).join('; ') : `Server error ${res.status}`;
      throw new ApiError(res.status, msg);
    }
    return data;
  },
  async refresh() {
    try {
      const t = await this.call('/auth/refresh', { method: 'POST', body: { refresh_token: ls.get(K.refresh) }, auth: false }, true);
      this.keep(t); return true;
    } catch (e) { if (!e.offline) this.signOut(); return false; }
  },
  keep(t) { ls.set(K.access, t.access_token); ls.set(K.refresh, t.refresh_token); },
  async register(email, password, name) { this.keep(await this.call('/auth/register', { method: 'POST', body: { email, password, display_name: name }, auth: false })); ls.set(K.email, email); },
  async login(email, password) { this.keep(await this.call('/auth/login', { method: 'POST', body: { email, password }, auth: false })); ls.set(K.email, email); },
  signOut() { ls.set(K.access, null); ls.set(K.refresh, null); ls.set(K.email, null); },
  health() { return this.call('/health', { auth: false, timeout: 75000 }); },

  extract(name, pages) { return this.call('/ai/extract', { method: 'POST', body: { document_name: name.slice(0, 255), pages } }); },
  mark(body) { return this.call('/ai/mark', { method: 'POST', body }); },
  tutor(body) { return this.call('/ai/tutor', { method: 'POST', body }); },
  generate(body) { return this.call('/ai/generate-questions', { method: 'POST', body }); },
  run(language, code, stdin = '') { return this.call('/code/run', { method: 'POST', body: { language, code, stdin } }); },
};
