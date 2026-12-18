// Right-click menu: page, link, selected text, video. Opens the same clipper page with share-style params.
chrome.runtime.onInstalled.addListener(() =>
  chrome.contextMenus.create({ id: 'clip', title: 'Save to Obsidian', contexts: ['page', 'link', 'selection', 'video'] }));

chrome.contextMenus.onClicked.addListener((info, tab) => {
  const link = info.linkUrl;
  const q = new URLSearchParams({
    url: link || info.pageUrl,
    title: link ? '' : tab.title,
    note: info.selectionText || '',
  });
  chrome.windows.create({ url: 'index.html?' + q, type: 'popup', width: 420, height: 560 });
});
