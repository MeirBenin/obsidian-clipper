// Right-click menu: page, link, selected text, video. Opens the small toolbar popup with that data.
chrome.runtime.onInstalled.addListener(() =>
  chrome.contextMenus.create({ id: 'clip', title: 'Save to Obsidian', contexts: ['page', 'link', 'selection', 'video'] }));

chrome.contextMenus.onClicked.addListener((info, tab) => {
  const link = info.linkUrl;
  const clip = { url: link || info.pageUrl, title: link ? '' : tab.title, note: info.selectionText || '' };
  chrome.storage.session.set({ clip }); // no await: openPopup must run inside the click
  chrome.action.openPopup().catch(() => // older Chrome: fall back to a small window
    chrome.windows.create({ url: 'index.html?' + new URLSearchParams(clip), type: 'popup', width: 420, height: 560 }));
});
