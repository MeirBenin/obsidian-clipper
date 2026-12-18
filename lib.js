// Pure helpers, shared by the extension popup and the Android PWA. Tested in test.mjs.

// Tags are words that start with # after whitespace. URL fragments (page#x) and headings ("# Title") are not tags.
export const parseTags = text =>
  [...new Set([...text.matchAll(/(?:^|\s)#([\p{L}\p{N}_\/-]*\p{L}[\p{L}\p{N}_\/-]*)/gu)].map(m => m[1]))].sort();

// Android apps often share "Some title https://..." in the text field, not in url.
export const extractUrl = s => (s || '').match(/https?:\/\/\S+/)?.[0] || '';

const JUNK = /^(utm_\w+|si|fbclid|gclid|igshid|feature|pp)$/;
export function cleanUrl(u) {
  try {
    const url = new URL(u);
    for (const k of [...url.searchParams.keys()]) if (JUNK.test(k)) url.searchParams.delete(k);
    if (url.hash.startsWith('#:~:')) url.hash = ''; // Chrome "link to highlight"
    return url.toString();
  } catch { return u; }
}

export const cleanTitle = t => (t || '').replace(/^\(\d+\)\s*/, '').replace(/\s+-\s+YouTube$/, '').trim();

export const isYouTube = u => /^https?:\/\/([\w-]+\.)?(youtube\.com|youtu\.be)\//.test(u);

export const normTag = t => t.trim().replace(/^#+/, '').replace(/\s+/g, '-');

export function formatLine({ date, title, url, note, tags }) {
  const t = (title || url).replace(/[\[\]]/g, '').trim();
  return [`- ${date} [${t}](${url.replace(/[()\s]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase().padStart(2, '0'))})`, note && `— ${note.trim()}`, ...tags.map(x => `#${x}`)]
    .filter(Boolean).join(' ');
}

export function b64enc(s) {
  let bin = '';
  for (const b of new TextEncoder().encode(s)) bin += String.fromCharCode(b);
  return btoa(bin);
}
export const b64dec = s => new TextDecoder().decode(Uint8Array.from(atob(s.replace(/\n/g, '')), c => c.charCodeAt(0)));

export const ytId = u => (u || '').match(/(?:youtu\.be\/|[?&]v=|\/shorts\/|\/live\/)([\w-]{11})/)?.[1] || '';
export const domain = u => { try { return new URL(u).hostname.replace(/^www\.|^m\./, ''); } catch { return ''; } };
