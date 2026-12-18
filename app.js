import { parseTags, extractUrl, cleanUrl, cleanTitle, isYouTube, normTag, formatLine, b64enc, b64dec } from './lib.js';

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
$('gear').onclick = () => ($('settings').open = !$('settings').open);
$('saveCfg').onclick = () => {
  localStorage.cfg = JSON.stringify({ token: $('token').value.trim(), repo: $('repo').value.trim(), path: $('path').value.trim() || 'Clippings.md' });
  location.reload();
};

// --- GitHub contents API ---
// ponytail: one file, read whole. The contents API stops returning content past 1 MB (~10k clips); switch to the blobs API then.
const api = (method, body) => fetch(`https://api.github.com/repos/${cfg.repo}/contents/${encodeURI(cfg.path)}`, {
  method, cache: 'no-store', body: body && JSON.stringify(body),
  headers: { Authorization: `Bearer ${cfg.token}`, Accept: 'application/vnd.github+json' },
});
const fail = async r => new Error(`GitHub ${r.status}: ${(await r.json().catch(() => ({}))).message || ''}`);
async function readFile() {
  const r = await api('GET');
  if (r.status === 404) return { text: '', sha: undefined };
  if (!r.ok) throw await fail(r);
  const j = await r.json();
  return { text: b64dec(j.content), sha: j.sha };
}

// --- tags: chips for the picked ones, a dropdown for the rest ---
const btn = (text, onclick, attrs = {}) => Object.assign(document.createElement('button'), { type: 'button', textContent: text, onclick, ...attrs });
function pick(t) {
  t = allTags.find(x => x.toLowerCase() === t.toLowerCase()) || t;
  if (!allTags.includes(t)) allTags.unshift(t);
  selected.add(t);
  $('newTag').value = '';
  render();
  $('newTag').focus();
}
function render() {
  $('picked').replaceChildren(...[...selected].map(t =>
    btn(`#${t} ×`, () => { selected.delete(t); render(); }, { ariaLabel: `Remove tag ${t}` })));
  const v = normTag($('newTag').value);
  const opts = allTags.filter(t => !selected.has(t) && t.toLowerCase().includes(v.toLowerCase()))
    .map(t => btn('#' + t, () => pick(t), { role: 'option' }));
  if (v && !allTags.some(t => t.toLowerCase() === v.toLowerCase())) opts.push(btn(`+ New tag: #${v}`, () => pick(v), { role: 'option' }));
  $('menu').replaceChildren(...opts);
}
const combo = $('combo');
combo.addEventListener('focusin', () => ($('menu').hidden = false));
combo.addEventListener('focusout', e => { if (!combo.contains(e.relatedTarget)) $('menu').hidden = true; });
$('newTag').oninput = render;
$('newTag').onkeydown = e => {
  if (e.key === 'ArrowDown') { e.preventDefault(); $('menu').firstChild?.focus(); }
  if (e.key === 'Enter' && normTag($('newTag').value)) { e.preventDefault(); pick(normTag($('newTag').value)); } // empty Enter saves
};
$('menu').onkeydown = e => {
  const to = { ArrowDown: 'nextSibling', ArrowUp: 'previousSibling' }[e.key];
  if (to) { e.preventDefault(); (e.target[to] || $('newTag')).focus(); }
};
render();

// --- what to clip: page params (PWA share), right-click data, or the active tab ---
const q = new URLSearchParams(location.search);
let clip = { url: q.get('url') || extractUrl(q.get('text')), title: q.get('title') || '', note: q.get('note') || '' };
if (!q.get('url') && q.get('text')) clip.note ||= q.get('text').replace(clip.url, '').trim(); // Chrome Android: highlighted text
if (isExt) {
  const { clip: fromMenu } = await chrome.storage.session.get('clip');
  chrome.storage.session.remove('clip');
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (!clip.url) clip = fromMenu || { url: tab.url, title: tab.title, note: '' };
  if (tab && cleanUrl(tab.url) === cleanUrl(clip.url)) tabId = tab.id; // for the YouTube time
}
const url = cleanUrl(clip.url || '');
$('url').value = url;
$('title').value = cleanTitle(clip.title);
$('note').value = clip.note;
if (isYouTube(url)) {
  $('ytRow').hidden = !tabId;
  if (!$('title').value) // YouTube app shares only the link
    $('title').value = await fetch(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(url)}`)
      .then(r => r.json()).then(j => j.title).catch(() => '');
}

if (!cfg.token || !cfg.repo) {
  $('settings').open = true;
  say('Add your GitHub settings first (⚙).');
} else {
  readFile().then(({ text }) => { allTags = [...new Set([...allTags, ...parseTags(text)])]; render(); }).catch(e => say(e.message));
  $('newTag').focus();
}

// --- save ---
$('f').onsubmit = async e => {
  e.preventDefault();
  $('save').disabled = true;
  say('Saving…');
  try {
    const extra = normTag($('newTag').value);
    if (extra) selected.add(extra);
    let u = $('url').value.trim();
    if ($('ytTime').checked) {
      const [{ result }] = await chrome.scripting.executeScript({ target: { tabId }, func: () => Math.floor(document.querySelector('video')?.currentTime || 0) });
      const x = new URL(u); x.searchParams.set('t', result + 's'); u = x.toString();
    }
    const line = formatLine({ date: new Date().toLocaleDateString('sv'), title: $('title').value, url: u, note: $('note').value, tags: [...selected] });
    for (let i = 0; ; i++) { // retry once if the file changed under us (409)
      const { text, sha } = await readFile();
      const r = await api('PUT', { message: `clip: ${$('title').value || u}`, sha, content: b64enc(text + (text && !text.endsWith('\n') ? '\n' : '') + line + '\n') });
      if (r.ok) break;
      if (r.status !== 409 || i) throw await fail(r);
    }
    localStorage.tags = JSON.stringify([...new Set([...selected, ...recent])].slice(0, 100));
    say('Saved ✓');
    setTimeout(() => window.close(), 800);
  } catch (err) {
    say(err.message);
    $('save').disabled = false;
  }
};
