// ============ boot ============
const SITE_URL = 'https://milanmishrarighter.github.io/refitup/';
const APK_URL = 'https://github.com/milanmishrarighter/refitup/releases/latest/download/ref-u-up.apk';
const SHARE_MODE = new URLSearchParams(location.search).has('share');

function moreMenu() {
  const items = [
    ['Sync', '<path d="M20 12a8 8 0 0 1-14.3 4.9M4 12a8 8 0 0 1 14.3-4.9"/><path d="M18.5 3v4.2h-4.2M5.5 21v-4.2h4.2"/>', () => syncSettings()],
    ['Restore a booklet backup', '<path d="M12 15V3m0 0-4 4m4-4 4 4M4 17v3h16v-3"/>', () => $('#fBak').click()],
    NATIVE ? ['Open the website', ICN.open, () => openLink(SITE_URL)] : ['Get the Android app', '<rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/>', () => openLink(APK_URL)],
    ['About ref-u-up', '<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>', about],
  ];
  menu('ref-u-up', items);
}
function about() {
  modal('About ref-u-up', `<p style="margin:0;line-height:1.6;color:var(--mu)"><b style="color:var(--ink)">Print</b> makes print-ready saddle-stitch booklets: big (8.5″ × 11″) or small (5.5″ × 8.5″), exported as PDF with bleed and trim at 300 dpi.</p>
  <p style="margin:0;line-height:1.6;color:var(--mu)"><b style="color:var(--ink)">Store</b> keeps references — links, screenshots, text. On Android, tap <b>Share → ref-u-up</b> in any app. Open any entry and tap <b>Send to Print</b> to put it in a booklet.</p>
  <p style="margin:0;line-height:1.6;color:var(--mu)"><b style="color:var(--ink)">Tips</b><br>Draw with the S Pen (pressure-sensitive; fingers are ignored once a pen is used) · pinch to zoom · two fingers on an item to scale &amp; rotate · double-tap text or drawings to edit.</p>`, [{ t: 'Close', pri: 1 }]);
}
document.querySelectorAll('[data-more]').forEach(b => b.addEventListener('click', moreMenu));

// Android back button: close the top-most layer; false = leave the app.
window.folioBack = () => {
  if (!$('#viewer').classList.contains('hide')) { $('#viewer').classList.add('hide'); return true }
  if (!$('#mod').classList.contains('hide')) { if (!$('#mod').dataset.lock) { closeModal(); if (SHARE_MODE && NATIVE) FolioNative.close() } return true }
  if (!$('#draw').classList.contains('hide')) { $('#dX').click(); return true }
  if (SHARE_MODE) { if (NATIVE) FolioNative.close(); return true }
  if (!$('#entry').classList.contains('hide')) { closeEntry(); return true }
  if ($('#sheet').classList.contains('open')) { closeSheet(); return true }
  if (P && !$('#ed').classList.contains('hide')) { if (S.preview) { setPrev(false); return true } if (sel) { sel = null; onSel(); return true } $('#bBack').click(); return true }
  if (TAB === 'store') { setTab('print'); return true }
  return false;
};

(async () => {
  const ok = await openDB(); if (!ok) toast('Storage is unavailable here — changes last only for this session.');
  if (SHARE_MODE) {
    document.body.classList.add('share');
    const pl = NATIVE ? JSON.parse(FolioNative.ready() || '{}') : {};
    if (!NATIVE) { document.body.classList.remove('share'); await loadCustomFonts(); setTab('store') }
    const q = new URLSearchParams(location.search);
    compose({ share: pl.share || { subject: q.get('title') || '', text: [q.get('text'), q.get('url')].filter(Boolean).join(' ') } });
    return;
  }
  await loadCustomFonts();
  let t = 'print'; try { t = localStorage.getItem('folio-tab') || 'print' } catch (e) { }
  setTab(t === 'store' ? 'store' : 'print');
  setSyncUI();
  try { navigator.storage && navigator.storage.persist && navigator.storage.persist() } catch (e) { }
  if (NATIVE) { try { FolioNative.ready() } catch (e) { } }
  if (syncReady()) syncNow(false);
  // a reference saved from the share window while the app was in the background
  document.addEventListener('visibilitychange', () => { if (!document.hidden && $('#ed').classList.contains('hide') && TAB === 'store') renderStore() });
  if (!NATIVE && 'serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => { });
})();

// ---------- dialogs: text boxes grow with their text (up to a cap, then scroll); buttons always stay visible ----------
function autoSize(t) { t.style.height = 'auto'; t.style.height = (t.scrollHeight + 2) + 'px' }
function fitModalUI() {
  const b = $('#mbody'); if ($('#mod').classList.contains('hide')) return;
  b.querySelectorAll('textarea').forEach(autoSize);
  $('#mbox').classList.toggle('scrolls', b.scrollHeight > b.clientHeight + 1);
}
new MutationObserver(() => requestAnimationFrame(fitModalUI)).observe($('#mbody'), { childList: true, subtree: true });
$('#mbody').addEventListener('input', ev => { if (ev.target.tagName === 'TEXTAREA') { autoSize(ev.target); $('#mbox').classList.toggle('scrolls', $('#mbody').scrollHeight > $('#mbody').clientHeight + 1) } });
window.addEventListener('resize', () => requestAnimationFrame(fitModalUI));
