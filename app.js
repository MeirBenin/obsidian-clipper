import { parseTags, extractUrl, cleanUrl, cleanTitle, isYouTube, normTag, formatLine, b64enc, b64dec, ytId, domain } from './lib.js';

const $ = id => document.getElementById(id);
const say = msg => ($('status').textContent = msg);
const cfg = JSON.parse(localStorage.cfg || '{}');
const isExt = !!globalThis.chrome?.storage?.session; // extension popup, not the PWA
const recent = JSON.parse(localStorage.tags || '[]'); // tags used on this device, newest first
let allTags = [...recent], tabId = null;
const selected = new Set();

// --- settings ---
$('token').value = cfg.token || '';
$('repo').value = cfg.repo || '';
$('path').value = cfg.path || 'Clippings.md';
const showSettings = on => { $('settings').hidden = !on; $('gear').setAttribute('aria-expanded', on); };
$('gear').onclick = () => showSettings($('settings').hidden);
$('saveCfg').onclick = () => {
  localStorage.cfg = JSON.stringify({ token: $('token').value.trim(), repo: $('repo').value.trim(), path: $('path').value.trim() || 'Clippings.md' });
  location.reload();
};

// --- GitHub contents API ---
// ponytail: one file, read whole. The contents API stops returning content past 1 MB (~10k clips); switch to the blobs API then.
const api = (method, body) => fetch(`https://api.github.com/repos/${cfg.repo}/contents/${encodeURI(cfg.path)}`, {
  method, cache: 'no-store', body: body && JSON.stringify(body),
  headers: { Authorization: `Bearer ${cfg.token}`, Accept: 'application/vnd.github+json' },
}).catch(() => { throw new Error('No connection. Try again in a moment.'); });
const FRIENDLY = {
  401: 'GitHub did not accept the key. Check it in settings (⚙).',
  403: 'The key cannot write to this vault. Give it Contents “Read and write”.',
  404: 'Vault not found. Check the repository name in settings (⚙).',
};
const fail = async r => new Error(FRIENDLY[r.status] || `GitHub error ${r.status}: ${(await r.json().catch(() => ({}))).message || ''}`);
async function readFile() {
  const r = await api('GET');
  if (r.status === 404 && (await fetchRepoOk())) return { text: '', sha: undefined }; // repo is fine, file is new
  if (!r.ok) throw await fail(r);
  const j = await r.json();
  return { text: b64dec(j.content), sha: j.sha };
}
const fetchRepoOk = () => fetch(`https://api.github.com/repos/${cfg.repo}`, { headers: { Authorization: `Bearer ${cfg.token}` } }).then(r => r.ok, () => false);

// --- tags: tap chips for your usual tags, the box for the rest or a new one ---
const btn = (text, onclick, attrs = {}) => Object.assign(document.createElement('button'), { type: 'button', textContent: text, onclick, ...attrs });
function pick(t) {
  t = allTags.find(x => x.toLowerCase() === t.toLowerCase()) || t;
  if (!allTags.includes(t)) allTags.unshift(t);
  selected.add(t);
  $('newTag').value = '';
  render();
}
function render() {
  const shown = [...new Set([...selected, ...allTags.slice(0, 10)])];
  $('chips').replaceChildren(...shown.map(t => {
    const b = btn('#' + t, () => { selected.has(t) ? selected.delete(t) : selected.add(t); render(); }, { className: 'chip' });
    b.setAttribute('aria-pressed', selected.has(t));
    return b;
  }));
  const v = normTag($('newTag').value);
  const opts = allTags.filter(t => !selected.has(t) && t.toLowerCase().includes(v.toLowerCase()))
    .map(t => btn('#' + t, () => { pick(t); $('newTag').focus(); }, { role: 'option' }));
  if (v && !allTags.some(t => t.toLowerCase() === v.toLowerCase())) opts.push(btn(`Create “${v}”`, () => { pick(v); $('newTag').focus(); }, { role: 'option' }));
  $('menu').replaceChildren(...opts);
}
const combo = $('combo');
combo.addEventListener('focusin', () => ($('menu').hidden = false));
combo.addEventListener('focusout', e => { if (!combo.contains(e.relatedTarget)) $('menu').hidden = true; });
$('newTag').oninput = render;
$('newTag').onkeydown = e => {
  if (e.key === 'ArrowDown') { e.preventDefault(); $('menu').firstChild?.focus(); }
  if (e.key === 'Escape') $('newTag').blur();
  if (e.key === 'Enter' && normTag($('newTag').value)) { e.preventDefault(); pick(normTag($('newTag').value)); } // empty Enter saves
};
$('menu').onkeydown = e => {
  const to = { ArrowDown: 'nextSibling', ArrowUp: 'previousSibling' }[e.key];
  if (to) { e.preventDefault(); (e.target[to] || $('newTag')).focus(); }
};
for (const id of ['title', 'note']) // Enter saves, Shift+Enter adds a line
  $(id).onkeydown = e => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); $('f').requestSubmit(); } };
render();

// --- what to clip: page params (PWA share), right-click data, or the active tab ---
const q = new URLSearchParams(location.search);
let clip = { url: q.get('url') || extractUrl(q.get('text')), title: q.get('title') || '', note: q.get('note') || '' };
if (!q.get('url') && q.get('text')) clip.note ||= q.get('text').replace(clip.url, '').trim(); // Chrome Android: highlighted text
let favicon = '';
if (isExt) {
  const { clip: fromMenu } = await chrome.storage.session.get('clip');
  chrome.storage.session.remove('clip');
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (!clip.url) clip = fromMenu || { url: tab.url, title: tab.title, note: '' };
  if (tab && cleanUrl(tab.url) === cleanUrl(clip.url)) { tabId = tab.id; favicon = tab.favIconUrl || ''; }
}

function showLink(u) {
  $('url').value = u;
  $('domain').textContent = domain(u);
  $('site').hidden = !domain(u);
  $('url').hidden = !!domain(u);
  const id = ytId(u);
  $('thumb').hidden = !id;
  if (id) $('thumb').src = `https://i.ytimg.com/vi/${id}/mqdefault.jpg`;
  $('fav').hidden = !favicon;
  if (favicon) $('fav').src = favicon;
}
$('site').onclick = () => { $('url').hidden = false; $('url').focus(); };
$('url').onchange = () => showLink(cleanUrl($('url').value.trim()));

const url = cleanUrl(clip.url || '');
showLink(url);
$('title').value = cleanTitle(clip.title);
$('note').value = clip.note;
if (isYouTube(url)) {
  $('ytRow').hidden = !tabId;
  if (!$('title').value) // YouTube app shares only the link
    $('title').value = await fetch(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(url)}`)
      .then(r => r.json()).then(j => j.title).catch(() => '');
}

if (!cfg.token || !cfg.repo) {
  showSettings(true);
  say('First, connect your vault below.');
} else {
  readFile().then(({ text }) => { allTags = [...new Set([...allTags, ...parseTags(text)])]; render(); }).catch(e => say(e.message));
}

// --- save ---
$('f').onsubmit = async e => {
  e.preventDefault();
  if (!cfg.token) return showSettings(true);
  $('save').disabled = true;
  $('save').textContent = 'Saving…';
  say('');
  try {
    const extra = normTag($('newTag').value);
    if (extra) selected.add(extra);
    let u = $('url').value.trim();
    if ($('ytTime').checked) {
      const [{ result }] = await chrome.scripting.executeScript({ target: { tabId }, func: () => Math.floor(document.querySelector('video')?.currentTime || 0) });
      const x = new URL(u); x.searchParams.set('t', result + 's'); u = x.toString();
    }
    const title = $('title').value.replace(/\s+/g, ' ');
    const line = formatLine({ date: new Date().toLocaleDateString('sv'), title, url: u, note: $('note').value.replace(/\s+/g, ' '), tags: [...selected] });
    for (let i = 0; ; i++) { // retry once if the file changed under us (409)
      const { text, sha } = await readFile();
      const r = await api('PUT', { message: `clip: ${title || u}`, sha, content: b64enc(text + (text && !text.endsWith('\n') ? '\n' : '') + line + '\n') });
      if (r.ok) break;
      if (r.status !== 409 || i) throw await fail(r);
    }
    localStorage.tags = JSON.stringify([...new Set([...selected, ...recent])].slice(0, 100));
    $('save').textContent = 'Saved to your vault ✓';
    $('save').classList.add('done');
    setTimeout(() => window.close(), 900);
  } catch (err) {
    say(err.message);
    $('save').textContent = 'Save';
    $('save').disabled = false;
  }
};
