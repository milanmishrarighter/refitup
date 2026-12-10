// ============ Store: saved references (links, images, text) ============
// entry = {id, kind:'link'|'image'|'text', created, updated, note, url, body, imgs:[imageIds], og:{title,desc,site,img,imageUrl}}

const IURL = new Map();
async function imgURL(id) {
  if (IURL.has(id)) return IURL.get(id);
  const r = await dbGet('images', id); if (!r) return null;
  const u = URL.createObjectURL(r.blob); IURL.set(id, u); return u;
}
const host = u => { try { return new URL(u).hostname.replace(/^www\./, '') } catch (e) { return u } };
const ICN = {
  link: '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1"/><path d="M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
  image: '<rect x="3" y="4" width="18" height="16" rx="3"/><circle cx="9" cy="10" r="2"/><path d="m21 16-5-5-9 9"/>',
  text: '<path d="M4 6h16M4 12h16M4 18h10"/>',
  open: '<path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/>',
  print: '<path d="M4 5c3-1 5-1 8 1v14c-3-2-5-2-8-1zM20 5c-3-1-5-1-8 1v14c3-2 5-2 8-1z"/>',
  edit: '<path d="M4 20h4L19 9l-4-4L4 16z"/>',
  copy: '<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/>',
  del: '<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>',
  x: '<path d="M6 6l12 12M18 6 6 18"/>', back: '<path d="M15 5l-7 7 7 7"/>', more: '<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>', plus: '<path d="M12 5v14M5 12h14"/>'
};
function dayLabel(t) {
  const d = new Date(t), now = new Date(); const day = x => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const diff = Math.round((day(now) - day(d)) / 864e5);
  if (diff === 0) return 'Today'; if (diff === 1) return 'Yesterday';
  return d.toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric', ...(d.getFullYear() !== now.getFullYear() ? { year: 'numeric' } : {}) });
}
const timeOf = t => new Date(t).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });

// ---------- tabs ----------
function setTab(t) {
  TAB = t; try { localStorage.setItem('folio-tab', t) } catch (e) { }
  document.querySelectorAll('#nav button').forEach(b => b.classList.toggle('on', b.dataset.tab === t));
  $('#home').classList.toggle('hide', t !== 'print'); $('#store').classList.toggle('hide', t !== 'store');
  if (t === 'print') showHome(); else renderStore();
}
document.querySelectorAll('#nav button').forEach(b => b.addEventListener('click', () => setTab(b.dataset.tab)));

// ---------- feed ----------
let SQ = '';
$('#sq').addEventListener('input', ev => { SQ = ev.target.value.trim().toLowerCase(); renderStore() });
async function renderStore() {
  const all = (await dbAll('entries').catch(() => [])).sort((a, b) => b.created - a.created);
  const list = SQ ? all.filter(e => [e.note, e.body, e.url, e.og && e.og.title, e.og && e.og.desc, e.og && e.og.site].join(' ').toLowerCase().includes(SQ)) : all;
  $('#scount').textContent = all.length ? `${all.length} saved · newest first` : 'Links, screenshots and notes to come back to';
  const f = $('#feed'); f.innerHTML = '';
  if (!all.length) { f.innerHTML = `<div class="empty"><b>Nothing saved yet</b>Tap <b style="display:inline;color:var(--ac)">Add</b>, or press <b style="display:inline">Share → ref-u-up</b> in any app.</div>`; return }
  if (!list.length) { f.innerHTML = `<div class="empty">No matches.</div>`; return }
  let last = '';
  for (const en of list) {
    const dl = dayLabel(en.created); if (dl !== last) { last = dl; const h = document.createElement('div'); h.className = 'dh'; h.textContent = dl; f.appendChild(h) }
    f.appendChild(entryCard(en));
  }
}
function entryCard(en) {
  const c = document.createElement('button'); c.className = 'ent';
  c.appendChild(entryContent(en, false));
  if (en.note) { const n = document.createElement('div'); n.className = 'nt'; n.textContent = en.note; c.appendChild(n) }
  const m = document.createElement('div'); m.className = 'meta';
  m.innerHTML = svg(ICN[en.kind] || ICN.text) + `<span></span>`; m.lastChild.textContent = (en.kind === 'link' ? (en.og && en.og.site || host(en.url)) + ' · ' : '') + timeOf(en.created);
  c.appendChild(m);
  c.addEventListener('click', () => openEntry(en.id));
  return c;
}
function entryContent(en, full) {
  const w = document.createElement('div'); w.style.display = 'flex'; w.style.flexDirection = 'column'; w.style.gap = '10px';
  if (en.kind === 'image' && (en.imgs || []).length) {
    const ids = full ? en.imgs : en.imgs.slice(0, 1);
    for (const id of ids) {
      const box = document.createElement('div'); box.className = 'im'; const im = document.createElement('img'); im.alt = ''; im.loading = 'lazy'; box.appendChild(im);
      imgURL(id).then(u => { if (u) im.src = u; else box.style.minHeight = '120px' });
      if (!full && en.imgs.length > 1) box.insertAdjacentHTML('beforeend', `<span class="cnt">1 / ${en.imgs.length}</span>`);
      if (full) im.addEventListener('click', () => viewImage(id));
      w.appendChild(box);
    }
  }
  if (en.kind === 'link') {
    const og = en.og || {}; const lk = document.createElement('div'); lk.className = 'lk';
    if (og.img || og.imageUrl) { const im = document.createElement('img'); im.alt = ''; im.loading = 'lazy'; im.referrerPolicy = 'no-referrer'; im.onerror = () => im.remove(); if (og.img) imgURL(og.img).then(u => { if (u) im.src = u; else if (og.imageUrl) im.src = og.imageUrl }); else im.src = og.imageUrl; lk.appendChild(im); if (full && og.img) im.addEventListener('click', ev => { ev.stopPropagation(); viewImage(og.img) }) }
    const t = document.createElement('div'); t.innerHTML = '<small></small><b></b><p></p>';
    t.children[0].textContent = og.site || host(en.url); t.children[1].textContent = og.title || en.url; t.children[2].textContent = og.desc || '';
    if (!og.desc) t.children[2].remove(); lk.appendChild(t); w.appendChild(lk);
  }
  if (en.body) { const q = document.createElement('div'); q.className = 'qt'; q.textContent = en.body; w.appendChild(q) }
  return w;
}

// ---------- detail ----------
async function openEntry(id) {
  const en = await dbGet('entries', id); if (!en) return;
  const v = $('#entry'); v.innerHTML = ''; v.classList.remove('hide');
  const bar = document.createElement('div'); bar.className = 'bar';
  bar.innerHTML = `<button class="ib" data-a="back">${svg(ICN.back)}</button><span></span><button class="ib" data-a="edit" title="Edit">${svg(ICN.edit)}</button><button class="ib" data-a="del" title="Delete">${svg(ICN.del)}</button>`;
  bar.querySelector('span').textContent = dayLabel(en.created) + ' · ' + timeOf(en.created);
  bar.querySelector('[data-a=back]').addEventListener('click', closeEntry);
  bar.querySelector('[data-a=edit]').addEventListener('click', () => compose({ entry: en }));
  bar.querySelector('[data-a=del]').addEventListener('click', async () => { if (await ask('Delete', 'Delete this saved reference?', 'Delete', 1)) { await dbDel('entries', en.id); await tomb('entry', en.id); closeEntry(); renderStore(); gcImages() } });
  const body = document.createElement('div'); body.className = 'body';
  body.appendChild(entryContent(en, true));
  if (en.note) { const n = document.createElement('div'); n.className = 'nt'; n.style.fontSize = '16px'; n.textContent = en.note; body.appendChild(n) }
  const acts = document.createElement('div'); acts.className = 'acts';
  const mk = (t, ic, f, pri) => { const b = document.createElement('button'); b.className = 'btn' + (pri ? ' pri' : ''); b.innerHTML = svg(ic) + '<span></span>'; b.lastChild.textContent = t; b.addEventListener('click', f); acts.appendChild(b) };
  if (en.url) mk('Open', ICN.open, () => openLink(en.url), 1);
  mk('Send to Print', ICN.print, () => sendToPrint(en), !en.url);
  if (en.url || en.body) mk('Copy', ICN.copy, () => { navigator.clipboard.writeText(en.url || en.body).then(() => toast('Copied'), () => toast('Could not copy')) });
  body.appendChild(acts);
  if (en.url) { const u = document.createElement('small'); u.style.cssText = 'color:var(--mu);word-break:break-all'; u.textContent = en.url; body.appendChild(u) }
  v.append(bar, body); v.dataset.id = en.id;
}
function closeEntry() { $('#entry').classList.add('hide'); $('#entry').innerHTML = ''; delete $('#entry').dataset.id }
function openLink(u) { if (NATIVE && FolioNative.openUrl) FolioNative.openUrl(u); else window.open(u, '_blank', 'noopener') }
async function viewImage(id) { const u = await imgURL(id); if (!u) return; const v = $('#viewer'); v.innerHTML = `<img alt=""><button class="ib">${svg(ICN.x)}</button>`; v.firstChild.src = u; v.classList.remove('hide'); v.querySelector('button').addEventListener('click', () => v.classList.add('hide')) }

// ---------- link previews ----------
const PV = new Map();
window.__folioPreview = (id, json) => { const f = PV.get(id); if (f) { PV.delete(id); f(json) } };
async function fetchPreview(url) {
  let og = null;
  if (NATIVE && FolioNative.preview) {
    og = await new Promise(res => { const id = uid(); PV.set(id, res); FolioNative.preview(url, id); setTimeout(() => { if (PV.has(id)) { PV.delete(id); res(null) } }, 20000) });
    if (og && og.local) { try { const b = await (await fetch(og.local)).blob(); if (b.size) { const m = await addImageBlob(b, 'preview'); og.img = m.id } } catch (e) { } delete og.local }
  } else {
    try {
      const r = await fetch('https://api.microlink.io/?url=' + encodeURIComponent(url)); const j = await r.json();
      if (j.status === 'success') { const d = j.data; og = { title: d.title || '', desc: d.description || '', site: d.publisher || host(url), imageUrl: (d.image && d.image.url) || '' } }
    } catch (e) { }
    if (og && og.imageUrl) { try { const r = await fetch(og.imageUrl, { mode: 'cors' }); const b = await r.blob(); if (r.ok && b.type.startsWith('image/')) { const m = await addImageBlob(b, 'preview'); og.img = m.id } } catch (e) { } }
  }
  if (og) for (const k of ['title', 'desc', 'site']) if (og[k]) og[k] = String(og[k]).trim().slice(0, k === 'desc' ? 600 : 300);
  return og && (og.title || og.desc || og.img || og.imageUrl) ? og : null;
}
const URL_RE = /https?:\/\/[^\s<>"']+/i;

// ---------- add / edit / share window ----------
// opts: {entry} edit · {share:{text,subject,images:[urls]}} from Android share · {} manual add
async function compose(opts = {}) {
  const ed = opts.entry; const st = ed ? JSON.parse(JSON.stringify(ed)) : { kind: 'link', url: '', body: '', note: '', imgs: [], og: null };
  if (opts.share) {
    const sh = opts.share; const txt = [sh.subject, sh.text].filter(Boolean).join('\n').trim();
    if (sh.images && sh.images.length) {
      st.kind = 'image'; st.note = txt;
      for (const u of sh.images) { try { const b = await (await fetch(u)).blob(); const m = await addImageBlob(b, 'shared'); st.imgs.push(m.id) } catch (e) { } }
    } else {
      const m = txt.match(URL_RE);
      if (m) { st.kind = 'link'; st.url = m[0].replace(/[).,]+$/, ''); const rest = txt.replace(m[0], '').trim(); if (rest && rest !== sh.subject) st.body = rest }
      else { st.kind = 'text'; st.body = txt }
    }
  }
  let pvSeq = 0, pvBusy = null;
  const body = document.createElement('div');
  const segW = document.createElement('div');
  if (!ed && !opts.share) {
    const sg = document.createElement('div'); sg.className = 'seg';
    for (const [v, t] of [['link', 'Link'], ['text', 'Text'], ['image', 'Image']]) { const x = document.createElement('button'); x.innerHTML = svg(ICN[v]) + '<span></span>'; x.lastChild.textContent = t; x.style.cssText = 'display:flex;gap:6px'; x.classList.toggle('on', st.kind === v); x.addEventListener('click', () => { st.kind = v; sg.querySelectorAll('button').forEach(y => y.classList.toggle('on', y === x)); draw() }); sg.appendChild(x) }
    segW.appendChild(sg);
  }
  const main = document.createElement('div'); main.className = 'stk';
  const noteL = document.createElement('label'); noteL.className = 'f'; noteL.innerHTML = '<span>Note</span><textarea placeholder="Why you saved this, ideas, where to use it…" style="min-height:80px"></textarea>';
  const note = noteL.querySelector('textarea'); note.value = st.note || ''; note.addEventListener('input', () => st.note = note.value);
  body.append(segW, main, noteL);
  const runPreview = async () => {
    const u = (st.url || '').trim(); if (!/^https?:\/\//i.test(u)) { st.og = null; renderPv(); return }
    const my = ++pvSeq; st.og = null; renderPv(true);
    pvBusy = fetchPreview(u); const og = await pvBusy; pvBusy = null; if (my !== pvSeq) return; st.og = og; renderPv();
  };
  let pvBox = null;
  function renderPv(loading) {
    if (!pvBox) return; pvBox.innerHTML = '';
    if (loading) { pvBox.innerHTML = '<div style="color:var(--mu);font-size:13px"><span class="spin"></span>&nbsp; Fetching preview…</div>'; return }
    if (st.og) pvBox.appendChild(entryContent({ kind: 'link', url: st.url, og: st.og }, false));
    else if (st.url) pvBox.innerHTML = '<div style="color:var(--mu);font-size:13px">No preview available — the link will still be saved.</div>';
  }
  function draw() {
    main.innerHTML = ''; pvBox = null;
    if (st.kind === 'link') {
      const l = document.createElement('label'); l.className = 'f'; l.innerHTML = '<span>Link</span><input type="text" inputmode="url" placeholder="https://…">';
      const i = l.querySelector('input'); i.value = st.url || ''; let t = 0;
      i.addEventListener('input', () => { st.url = i.value.trim(); clearTimeout(t); t = setTimeout(runPreview, 700) });
      pvBox = document.createElement('div'); main.append(l, pvBox); renderPv(); if (st.url && !st.og) runPreview();
      if (st.body) { const q = document.createElement('label'); q.className = 'f'; q.innerHTML = '<span>Shared text</span><textarea style="min-height:60px"></textarea>'; const ta = q.querySelector('textarea'); ta.value = st.body; ta.addEventListener('input', () => st.body = ta.value); main.appendChild(q) }
    } else if (st.kind === 'text') {
      const l = document.createElement('label'); l.className = 'f'; l.innerHTML = '<span>Text</span><textarea placeholder="Paste or write the reference" style="min-height:120px"></textarea>';
      const ta = l.querySelector('textarea'); ta.value = st.body || ''; ta.addEventListener('input', () => st.body = ta.value); main.appendChild(l);
    } else {
      const th = document.createElement('div'); th.className = 'thumbs';
      const fill = async () => {
        th.innerHTML = '';
        for (const id of st.imgs) { const d = document.createElement('div'); d.innerHTML = `<img alt=""><button>${svg(ICN.x)}</button>`; imgURL(id).then(u => d.firstChild.src = u || ''); d.querySelector('button').addEventListener('click', () => { st.imgs = st.imgs.filter(x => x !== id); fill() }); th.appendChild(d) }
        const a = document.createElement('button'); a.className = 'addt'; a.innerHTML = svg(ICN.plus); a.addEventListener('click', () => {
          const inp = document.createElement('input'); inp.type = 'file'; inp.accept = 'image/*'; inp.multiple = true;
          inp.addEventListener('change', async () => { for (const f of inp.files) { try { const m = await addImageBlob(f, f.name); st.imgs.push(m.id) } catch (e) { toast('Could not read ' + f.name) } } fill() }); inp.click()
        }); th.appendChild(a);
      };
      fill(); main.appendChild(th);
    }
  }
  draw();
  const finish = () => { if (opts.share) { if (NATIVE && FolioNative.close) FolioNative.close(); else location.replace(location.pathname) } };
  modal(ed ? 'Edit reference' : opts.share ? 'Save to ref-u-up' : 'New reference', body, [
    { t: 'Cancel', f: () => { finish() } },
    {
      t: 'Save', pri: 1, f: async () => {
        if (pvBusy) { toast('Finishing preview…'); await Promise.race([pvBusy, new Promise(r => setTimeout(r, 6000))]) }
        if (st.kind === 'link' && !/^https?:\/\//i.test(st.url || '')) { if (st.url && !/\s/.test(st.url)) st.url = 'https://' + st.url; else { toast('Add a link first'); return false } }
        if (st.kind === 'text' && !(st.body || '').trim()) { toast('Write some text first'); return false }
        if (st.kind === 'image' && !st.imgs.length) { toast('Add an image first'); return false }
        const now = Date.now(); const en = { id: ed ? ed.id : uid(), kind: st.kind, created: ed ? ed.created : now, updated: now, note: (st.note || '').trim(), url: st.kind === 'link' ? st.url : '', body: st.kind === 'image' ? '' : (st.body || '').trim(), imgs: st.kind === 'image' ? st.imgs : [], og: st.kind === 'link' ? st.og : null };
        await dbPut('entries', en); window.syncSoon && syncSoon();
        if (opts.share) { toast('Saved to ref-u-up'); setTimeout(finish, 700); return }
        toast(ed ? 'Updated' : 'Saved'); renderStore(); if (ed) openEntry(en.id);
      }
    }]);
}
$('#sNew').addEventListener('click', () => compose());

// ---------- Store → Print ----------
async function sendToPrint(en) {
  const list = (await dbAll('projects').catch(() => [])).sort((a, b) => b.updated - a.updated);
  const go = async id => { closeEntry(); await openProject(id); await placeEntry(en) };
  menu('Send to which booklet?', [...list.slice(0, 8).map(p => [p.name, '<path d="M6 3h9l4 4v14H6z"/><path d="M15 3v4h4"/>', () => go(p.id)]),
  ['New booklet…', ICN.plus, () => newDialogThen(go)]]);
}
function newDialogThen(cb) { // reuse the template dialog, then place
  let done = false;
  window.__afterCreate = async id => { if (done) return; done = true; await cb(id) };
  newDialog(true);
}
function textEl(text, size, opts = {}) {
  const d = dims(P); const e = { id: uid(), type: 'text', text, font: 'Inter', size, weight: opts.weight || 400, italic: false, ul: false, st: false, align: 'left', color: '#111111', lh: 1.3, ls: 0, case: 'none', sw: 0, stroke: '#ffffff', op: 1, rot: 0, w: d.tw - 2 * d.s, h: 20, x: d.b + d.s, y: 0 }; fitText(e); return e;
}
async function placeEntry(en) {
  const d = dims(P); const files = [];
  const ids = en.kind === 'image' ? en.imgs : en.og && en.og.img ? [en.og.img] : [];
  for (const id of ids) { const r = await dbGet('images', id); if (r) files.push(new File([r.blob], r.name || 'image', { type: r.blob.type || 'image/jpeg' })) }
  if (files.length) await importFiles(files);
  const lines = en.kind === 'link' ? [(en.og && en.og.title) || '', en.url].filter(Boolean).join('\n') : en.kind === 'text' ? en.body : '';
  if (lines) {
    const e = textEl(lines, en.kind === 'text' ? 14 : 10, {});
    e.y = files.length ? d.H - d.b - d.s - e.h : d.b + d.s;
    if (files.length === 1) { const im = selEl(); if (im && im.type === 'image') act(() => { const B = { x: d.b + d.s, y: d.b + d.s, w: d.tw - 2 * d.s, h: d.th - 2 * d.s - e.h - 14 }; const k = Math.min(B.w / im.w, B.h / im.h); im.w *= k; im.h *= k; im.x = B.x + (B.w - im.w) / 2; im.y = B.y }) }
    if (files.length <= 1) { act(() => page().els.push(e)); sel = e.id; onSel() }
  }
  toast('Placed on ' + label(cp, P.pages.length));
}
