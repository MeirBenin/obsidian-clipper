import { parseTags, extractUrl, cleanUrl, cleanTitle, isYouTube, normTag, formatLine, b64enc, b64dec } from './lib.js';

const $ = id => document.getElementById(id);
const say = msg => ($('status').textContent = msg);
const cfg = JSON.parse(localStorage.cfg || '{}');
const isExt = !!globalThis.chrome?.tabs; // extension popup, not the PWA
let allTags = [], tabId = null;
const selected = new Set();

// --- settings ---
$('token').value = cfg.token || '';
$('repo').value = cfg.repo || '';
$('path').value = cfg.path || 'Clippings.md';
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

// --- tags ---
function renderTags() {
  $('tags').replaceChildren(...allTags.map(t => {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = '#' + t;
    b.className = selected.has(t) ? 'on' : '';
    b.setAttribute('aria-pressed', selected.has(t));
    b.onclick = () => { selected.has(t) ? selected.delete(t) : selected.add(t); renderTags(); };
    return b;
  }));
  $('newTag').oninput();
}
$('newTag').oninput = () => {
  const v = normTag($('newTag').value).toLowerCase();
  for (const b of $('tags').children) b.hidden = !!v && !b.textContent.toLowerCase().includes(v);
};
$('newTag').onkeydown = e => {
  const t = normTag($('newTag').value);
  if (e.key !== 'Enter' || !t) return; // Enter on an empty box saves the form
  e.preventDefault();
  const hit = allTags.find(x => x.toLowerCase() === t.toLowerCase()) || t;
  if (!allTags.includes(hit)) allTags.push(hit);
  selected.add(hit);
  $('newTag').value = '';
  renderTags();
};

// --- what to clip: share params (Android / context menu) or the active tab (popup) ---
const q = new URLSearchParams(location.search);
let url = q.get('url') || extractUrl(q.get('text'));
let title = q.get('title') || (q.get('text') || '').replace(url, '').trim();
$('note').value = q.get('note') || '';
if (!url && isExt) {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  ({ url, title, id: tabId } = tab);
}
url = cleanUrl(url || '');
$('url').value = url;
$('title').value = cleanTitle(title);
if (isYouTube(url)) {
  $('ytRow').hidden = !tabId;
  if (!$('title').value) // YouTube app shares only the link
    $('title').value = await fetch(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(url)}`)
      .then(r => r.json()).then(j => j.title).catch(() => '');
}

if (!cfg.token || !cfg.repo) {
  $('settings').open = true;
  say('Add your GitHub settings first.');
} else {
  readFile().then(({ text }) => { allTags = parseTags(text); renderTags(); }).catch(e => say(e.message));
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
    say('Saved ✓');
    setTimeout(() => window.close(), 800);
  } catch (err) {
    say(err.message);
    $('save').disabled = false;
  }
};
