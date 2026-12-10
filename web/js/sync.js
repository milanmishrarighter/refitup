// ============ Sync via a private GitHub repo (e.g. you/folio-data) ============
// Layout in the repo:
//   folio/index.json            manifest {items:{'p:<id>'|'e:<id>':{u:updated}}, tombs:{id:{kind,t}}, images:{id:{w,h,name,type}}}
//   folio/projects/<id>.json    booklets
//   folio/entries/<id>.json     Store entries
//   folio/images/<id>           image bytes (immutable)
// Each sync = at most one commit (Git Data API). Newer edit wins per booklet / entry.

const MANI = 'folio/index.json';
const SYNC_KEY = 'folio-sync';
let SC = { repo: '', token: '', branch: '', last: 0 };
try { Object.assign(SC, JSON.parse(localStorage.getItem(SYNC_KEY) || '{}')) } catch (e) { }
const saveSC = () => { try { localStorage.setItem(SYNC_KEY, JSON.stringify(SC)) } catch (e) { } };
const SY = { busy: false, again: false, timer: 0, err: null };
const syncReady = () => !!(SC.repo && SC.token);

async function gh(path, { method = 'GET', body, raw } = {}) {
  const r = await fetch(`https://api.github.com/repos/${SC.repo}${path}`, {
    method, cache: 'no-store',
    headers: { Authorization: 'Bearer ' + SC.token, Accept: raw ? 'application/vnd.github.raw+json' : 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28', ...(body ? { 'Content-Type': 'application/json' } : {}) },
    body: body ? JSON.stringify(body) : undefined
  });
  if (!r.ok) { const e = new Error('GitHub ' + r.status); e.status = r.status; try { e.detail = (await r.json()).message } catch (_) { } throw e }
  return raw ? r : r.json();
}
const b64OfBlob = b => new Promise((res, rej) => { const fr = new FileReader(); fr.onload = () => res(String(fr.result).split(',')[1] || ''); fr.onerror = rej; fr.readAsDataURL(b) });
const b64OfText = t => b64OfBlob(new Blob([t], { type: 'text/plain' }));
const keyOf = (kind, id) => (kind === 'project' ? 'p:' : 'e:') + id;
const pathOf = key => key.startsWith('p:') ? `folio/projects/${key.slice(2)}.json` : `folio/entries/${key.slice(2)}.json`;

function syncErrText(e) {
  if (!e) return '';
  if (e.status === 401) return 'Token was rejected — it may have expired. Paste a new one.';
  if (e.status === 403) return 'Token can’t write to this repo. Give it “Contents: Read and write”.';
  if (e.status === 404) return 'Repo not found — check the name, and that the token has access to it.';
  if (!navigator.onLine || e instanceof TypeError) return 'Offline — will sync when you’re back online.';
  return (e.detail || e.message || 'Sync failed');
}
function setSyncUI() {
  const st = !syncReady() ? 'off' : SY.busy ? 'busy' : SY.err ? 'err' : 'ok';
  document.querySelectorAll('.sync').forEach(b => { b.classList.remove('off', 'busy', 'ok', 'err'); b.classList.add(st); b.title = st === 'off' ? 'Set up sync' : st === 'err' ? syncErrText(SY.err) : 'Synced ' + (SC.last ? ago(SC.last) : '') });
}
function syncSoon(ms = 8000) { if (!syncReady()) return; clearTimeout(SY.timer); SY.timer = setTimeout(() => syncNow(false), ms) }

async function syncNow(manual) {
  if (!syncReady()) { if (manual) syncSettings(); return false }
  if (SY.busy) { SY.again = true; return false }
  clearTimeout(SY.timer); SY.busy = true; SY.err = null; setSyncUI();
  let ok = false;
  try {
    for (let i = 0; i < 4; i++) { if ((await syncOnce()) !== 'retry') break }
    SC.last = Date.now(); saveSC(); ok = true; if (manual) toast('Synced');
  } catch (e) { SY.err = e; console.warn('sync', e); if (manual) toast(syncErrText(e)) }
  finally { SY.busy = false; setSyncUI(); if (SY.again) { SY.again = false; syncSoon(1500) } }
  return ok;
}

async function syncOnce() {
  if (!SC.branch) SC.branch = (await gh('')).default_branch || 'main';
  let head;
  try { head = (await gh(`/git/ref/heads/${SC.branch}`)).object.sha }
  catch (e) {
    if (e.status !== 404 && e.status !== 409) throw e; // brand-new empty repo: create the first commit
    await gh(`/contents/folio/README.md`, { method: 'PUT', body: { message: 'Set up ref-u-up sync', content: await b64OfText('# ref-u-up data\n\nSynced booklets and saved references. Managed by the ref-u-up app — avoid editing by hand.\n'), branch: SC.branch } });
    head = (await gh(`/git/ref/heads/${SC.branch}`)).object.sha;
  }
  const commit = await gh(`/git/commits/${head}`);
  const tree = await gh(`/git/trees/${commit.tree.sha}?recursive=1`);
  const T = new Map(tree.tree.filter(x => x.type === 'blob').map(x => [x.path, x.sha]));
  let man = { v: 1, items: {}, tombs: {}, images: {} };
  if (T.has(MANI)) man = Object.assign(man, JSON.parse(await (await gh(`/git/blobs/${T.get(MANI)}`, { raw: true })).text()));
  const nm = JSON.parse(JSON.stringify(man));
  const changes = []; let pulled = false;
  const openId = P && !$('#ed').classList.contains('hide') ? 'p:' + P.id : null;

  // local state
  const L = new Map();
  for (const p of await dbAll('projects')) L.set('p:' + p.id, p);
  for (const e of await dbAll('entries')) L.set('e:' + e.id, e);
  const lt = await dbAll('tombs');

  // 1) deletions
  const tombs = { ...man.tombs };
  for (const t of lt) if (!tombs[t.id] || tombs[t.id].t < t.t) tombs[t.id] = { kind: t.kind, t: t.t };
  for (const [id, tb] of Object.entries(tombs)) {
    const key = keyOf(tb.kind, id), loc = L.get(key);
    if (loc && (loc.updated || 0) > tb.t) { delete tombs[id]; await dbDel('tombs', id); continue } // edited after delete elsewhere: keep it
    if (loc && key !== openId) { await dbDel(tb.kind === 'project' ? 'projects' : 'entries', id); L.delete(key); pulled = true }
    if (!lt.find(x => x.id === id)) await dbPut('tombs', { id, kind: tb.kind, t: tb.t });
    if (nm.items[key]) delete nm.items[key];
    if (T.has(pathOf(key))) changes.push({ path: pathOf(key), mode: '100644', type: 'blob', sha: null });
  }
  nm.tombs = tombs;
  const dead = new Set(Object.entries(tombs).map(([id, tb]) => keyOf(tb.kind, id)));

  // 2) booklets + entries
  const keys = new Set([...L.keys(), ...Object.keys(man.items)]);
  for (const key of keys) {
    if (dead.has(key)) continue;
    const loc = L.get(key), R = man.items[key] && man.items[key].u, lu = loc ? (loc.updated || 0) : 0;
    if (R && (!loc || R > lu) && T.has(pathOf(key))) {
      if (key === openId) continue; // don't swap out the booklet you're editing; next sync resolves it
      const data = JSON.parse(await (await gh(`/git/blobs/${T.get(pathOf(key))}`, { raw: true })).text());
      await dbPut(key.startsWith('p:') ? 'projects' : 'entries', data); pulled = true;
    } else if (loc && (!R || lu > R)) {
      changes.push({ path: pathOf(key), mode: '100644', type: 'blob', content: JSON.stringify(loc) });
      nm.items[key] = { u: lu };
    }
  }

  // 3) images: upload what's missing remotely, download what's missing here
  const used = await usedImages();
  for (const id of used) {
    const path = 'folio/images/' + id; const loc = await dbGet('images', id);
    if (!T.has(path) && loc) {
      const sha = (await gh('/git/blobs', { method: 'POST', body: { content: await b64OfBlob(loc.blob), encoding: 'base64' } })).sha;
      changes.push({ path, mode: '100644', type: 'blob', sha }); nm.images[id] = { w: loc.w, h: loc.h, name: loc.name || '', type: loc.blob.type || '' };
    } else if (T.has(path) && !loc) {
      const meta = man.images[id] || {}; const r = await gh(`/git/blobs/${T.get(path)}`, { raw: true });
      const blob = new Blob([await r.arrayBuffer()], { type: meta.type || 'image/jpeg' });
      let w = meta.w, h = meta.h; if (!w) { try { const bm = await createImageBitmap(blob); w = bm.width; h = bm.height; bm.close && bm.close() } catch (e) { w = h = 1 } }
      await dbPut('images', { id, blob, w, h, name: meta.name || 'image', t: Date.now() }); pulled = true;
    }
  }

  // 4) commit
  if (changes.length) {
    changes.push({ path: MANI, mode: '100644', type: 'blob', content: JSON.stringify(nm) });
    const nt = await gh('/git/trees', { method: 'POST', body: { base_tree: commit.tree.sha, tree: changes } });
    const nc = await gh('/git/commits', { method: 'POST', body: { message: `Sync from ${NATIVE ? 'Android app' : 'website'}`, tree: nt.sha, parents: [head] } });
    try { await gh(`/git/refs/heads/${SC.branch}`, { method: 'PATCH', body: { sha: nc.sha } }) }
    catch (e) { if (e.status === 422 || e.status === 409) return 'retry'; throw e } // someone else synced in between
  }
  if (pulled) refreshAfterSync();
  return 'ok';
}
function refreshAfterSync() {
  if (!$('#ed').classList.contains('hide')) return;
  if (TAB === 'print') showHome(); else renderStore();
  const eid = $('#entry').dataset.id; if (eid) openEntry(eid);
}

// ---------- settings ----------
function syncSettings() {
  const body = document.createElement('div');
  const connected = syncReady();
  body.innerHTML = `
  <p style="margin:0;color:var(--mu);line-height:1.55;font-size:14px">Keeps booklets and saved references in sync between the app and the website, using a <b style="color:var(--ink)">private GitHub repo</b> you own.</p>
  ${connected ? `<div class="iss" style="align-items:center"><span class="dot" style="margin:0;background:${SY.err ? 'var(--err)' : 'var(--ok)'}"></span><span style="flex:1" id="sst"></span></div>` : ''}
  <label class="f"><span>Data repo (owner/name)</span><input type="text" id="srepo" placeholder="you/folio-data" autocapitalize="off" autocorrect="off" spellcheck="false"></label>
  <label class="f"><span>Access token</span><input type="text" id="stok" placeholder="${connected ? 'Saved · paste a new one to replace' : 'github_pat_…'}" autocapitalize="off" autocorrect="off" spellcheck="false" style="-webkit-text-security:disc"></label>
  <details style="font-size:13.5px;color:var(--mu);line-height:1.6"${connected ? '' : ' open'}><summary style="cursor:pointer;color:var(--ink);font-weight:600">How to get a token</summary>
  <ol style="margin:8px 0 0;padding-left:20px">
   <li>On github.com open <b>Settings → Developer settings → Personal access tokens → Fine-grained tokens</b> and tap <b>Generate new token</b>.</li>
   <li>Name it “ref-u-up”, pick an expiry (up to 1 year, or none).</li>
   <li><b>Repository access → Only select repositories →</b> your data repo.</li>
   <li><b>Permissions → Repository permissions → Contents → Read and write.</b></li>
   <li>Generate, copy, and paste it above. Do this once on each device.</li></ol></details>`;
  body.querySelector('#srepo').value = SC.repo || 'milanmishrarighter/folio-data';
  const st = body.querySelector('#sst'); if (st) st.textContent = SY.err ? syncErrText(SY.err) : SC.last ? 'Last synced ' + ago(SC.last) : 'Connected — not synced yet';
  const acts = [{ t: 'Close' }];
  if (connected) acts.unshift({ t: 'Disconnect', dan: 1, f: async () => { if (await ask('Disconnect sync', 'Stop syncing on this device? Your data stays here and in the repo.', 'Disconnect', 1)) { SC.token = ''; SC.last = 0; saveSC(); SY.err = null; setSyncUI() } } });
  acts.push({
    t: connected ? 'Save & sync' : 'Connect', pri: 1, keep: 1, f: async () => {
      const repo = body.querySelector('#srepo').value.trim().replace(/^https?:\/\/github\.com\//, '').replace(/\.git$/, '').replace(/\/$/, '');
      const tok = body.querySelector('#stok').value.trim();
      if (!/^[\w.-]+\/[\w.-]+$/.test(repo)) { toast('Repo should look like owner/name'); return false }
      if (!tok && !SC.token) { toast('Paste your token'); return false }
      if (repo !== SC.repo) SC.branch = '';
      SC.repo = repo; if (tok) SC.token = tok; saveSC();
      toast('Syncing…'); const ok = await syncNow(true); if (ok) closeModal(); else syncSettings();
    }
  });
  modal('Sync', body, acts);
}
document.querySelectorAll('.sync').forEach(b => b.addEventListener('click', () => syncSettings()));
window.addEventListener('online', () => syncSoon(1000));
document.addEventListener('visibilitychange', () => { if (!syncReady()) return; if (document.hidden) syncNow(false); else syncSoon(500) });
