// Run: node test.mjs
import assert from 'node:assert/strict';
import { parseTags, extractUrl, cleanUrl, cleanTitle, isYouTube, normTag, formatLine, b64enc, b64dec } from './lib.js';

const file = `# Clippings
- 2026-01-01 [A](https://x.com/page#frag) #ai #קריאה
- 2026-01-02 [B](https://y.com) — note #ai #dev/js #2026`;
assert.deepEqual(parseTags(file), ['ai', 'dev/js', 'קריאה']);

assert.equal(extractUrl('Cool video https://youtu.be/abc?si=XYZ'), 'https://youtu.be/abc?si=XYZ');
assert.equal(extractUrl('no link'), '');
assert.equal(cleanUrl('https://youtu.be/abc?si=XYZ&t=42'), 'https://youtu.be/abc?t=42');
assert.equal(cleanUrl('https://a.com/?utm_source=x&id=1'), 'https://a.com/?id=1');
assert.equal(cleanUrl('https://h.co/docs#:~:text=abc'), 'https://h.co/docs');
assert.equal(cleanTitle('(3) Great Talk - YouTube'), 'Great Talk');
assert.ok(isYouTube('https://m.youtube.com/watch?v=1') && isYouTube('https://youtu.be/1') && !isYouTube('https://notyoutube.com/'));
assert.equal(normTag(' #read later '), 'read-later');

assert.equal(
  formatLine({ date: '2026-12-18', title: 'A [b]', url: 'https://w.org/x_(y)', note: 'hi', tags: ['ai', 'dev'] }),
  '- 2026-12-18 [A b](https://w.org/x_%28y%29) — hi #ai #dev');
assert.equal(formatLine({ date: 'd', title: '', url: 'https://a.b', note: '', tags: [] }), '- d [https://a.b](https://a.b)');

assert.equal(b64dec(b64enc('שלום 👋\n')), 'שלום 👋\n');
console.log('ok');
