// ============ Draw window: pen / marker / eraser with pressure (S Pen, Apple Pencil, mouse) ============
// Strokes are vectors: {m:'pen'|'marker', c:color, w:base width, p:[x,y,pressure, ...]} in drawing-window px.
// On Done they become a 'draw' element with a transparent background, scaled to the page.

function strokeWidth(st, pr) { return st.m === 'marker' ? st.w : st.w * (0.2 + 1.1 * Math.pow(pr, 0.85)) }
function drawStroke(c, st) {
  const p = st.p, n = p.length / 3; if (!n) return;
  c.save(); c.lineCap = 'round'; c.lineJoin = 'round'; c.strokeStyle = st.c; c.fillStyle = st.c;
  if (st.m === 'marker') {
    c.globalAlpha *= 0.38; c.lineWidth = st.w; c.beginPath(); c.moveTo(p[0], p[1]);
    if (n === 1) c.lineTo(p[0] + .01, p[1]);
    for (let i = 1; i < n; i++) { const x0 = p[(i - 1) * 3], y0 = p[(i - 1) * 3 + 1], x1 = p[i * 3], y1 = p[i * 3 + 1]; c.quadraticCurveTo(x0, y0, (x0 + x1) / 2, (y0 + y1) / 2) }
    c.lineTo(p[(n - 1) * 3], p[(n - 1) * 3 + 1]); c.stroke(); c.restore(); return
  }
  if (n === 1) { c.beginPath(); c.arc(p[0], p[1], strokeWidth(st, p[2]) / 2, 0, 7); c.fill(); c.restore(); return }
  // variable width: midpoint-to-midpoint quadratic segments, each with its own width
  let mx = p[0], my = p[1];
  for (let i = 1; i < n; i++) {
    const x0 = p[(i - 1) * 3], y0 = p[(i - 1) * 3 + 1], x1 = p[i * 3], y1 = p[i * 3 + 1];
    const nx = i === n - 1 ? x1 : (x0 + x1) / 2, ny = i === n - 1 ? y1 : (y0 + y1) / 2;
    c.lineWidth = strokeWidth(st, (p[(i - 1) * 3 + 2] + p[i * 3 + 2]) / 2);
    c.beginPath(); c.moveTo(mx, my); c.quadraticCurveTo(x0, y0, nx, ny); c.stroke(); mx = nx; my = ny;
  }
  c.restore();
}
function drawStrokes(c, list) { for (const st of list) drawStroke(c, st) }
function strokesBox(list) {
  let x1 = Infinity, y1 = Infinity, x2 = -Infinity, y2 = -Infinity;
  for (const st of list) { const pad = (st.m === 'marker' ? st.w : st.w * 1.3) / 2 + 1; for (let i = 0; i < st.p.length; i += 3) { x1 = Math.min(x1, st.p[i] - pad); y1 = Math.min(y1, st.p[i + 1] - pad); x2 = Math.max(x2, st.p[i] + pad); y2 = Math.max(y2, st.p[i + 1] + pad) } }
  return { x1, y1, x2, y2, w: x2 - x1, h: y2 - y1 }
}

const DR = { strokes: [], redo: [], hist: [], tool: 'pen', color: '#17171a', size: { pen: 3, marker: 18, eraser: 24 }, el: null, penSeen: false, cur: null, dpr: 1 };
try { Object.assign(DR, JSON.parse(localStorage.getItem('folio-draw') || '{}'), { strokes: [], redo: [], el: null, cur: null }) } catch (e) { }
const DCOL = ['#17171a', '#ffffff', '#8a8f98', '#e0434b', '#f2643c', '#e9b949', '#2a9d8f', '#3a7bd5', '#7b2cbf'];
const dcv = $('#dcv'), dcx = dcv.getContext('2d');

function openDraw(el) {
  if (!P) return;
  DR.el = el || null; DR.redo = []; DR.hist = []; DR.strokes = [];
  $('#draw').classList.remove('hide'); closeSheet(); drawResize();
  if (el) { // re-centre the existing strokes in the window
    const W = dcv.clientWidth, H = dcv.clientHeight, ox = (W - el.dw0) / 2, oy = (H - el.dh0) / 2;
    DR.strokes = JSON.parse(JSON.stringify(el.strokes)).map(st => { for (let i = 0; i < st.p.length; i += 3) { st.p[i] += ox; st.p[i + 1] += oy } return st });
  }
  buildDrawTools(); drawAll(); drawHint();
}
function drawHint() { $('#dhint').textContent = DR.strokes.length ? '' : (DR.penSeen ? 'Write or draw with your pen · fingers are ignored' : 'Write or draw · the background is removed when you finish') }
function closeDraw() { $('#draw').classList.add('hide'); DR.el = null; DR.strokes = []; DR.redo = [] }
function saveDrawPrefs() { try { localStorage.setItem('folio-draw', JSON.stringify({ tool: DR.tool, color: DR.color, size: DR.size, penSeen: DR.penSeen })) } catch (e) { } }

function drawResize() {
  const r = dcv.getBoundingClientRect(); DR.dpr = window.devicePixelRatio || 1;
  dcv.width = Math.round(r.width * DR.dpr); dcv.height = Math.round(r.height * DR.dpr); drawAll();
}
function drawAll() { dcx.setTransform(1, 0, 0, 1, 0, 0); dcx.fillStyle = '#fff'; dcx.fillRect(0, 0, dcv.width, dcv.height); dcx.setTransform(DR.dpr, 0, 0, DR.dpr, 0, 0); drawStrokes(dcx, DR.strokes); if (DR.cur) drawStroke(dcx, DR.cur) }

function buildDrawTools() {
  const T = $('#dtl'); T.innerHTML = '';
  const tools = [['pen', 'Pen', '<path d="M3 21c3-1 4-3 4-3L17.5 7.5a2.1 2.1 0 0 0-3-3L4 15s-2 1-1 6z"/>'], ['marker', 'Marker', '<path d="m9 15-5 5h5l2-2"/><path d="m8.5 14.5 6-9.5 5 5-9.5 6z"/>'], ['eraser', 'Eraser', '<path d="m7 21-4-4L14 6l7 7-8 8z"/><path d="M10 10l7 7M7 21h14"/>']];
  for (const [k, t, ic] of tools) { const b = document.createElement('button'); b.className = 'tl' + (DR.tool === k ? ' on' : ''); b.title = t; b.innerHTML = svg(ic); b.addEventListener('click', () => { DR.tool = k; saveDrawPrefs(); buildDrawTools() }); T.appendChild(b) }
  const sz = document.createElement('div'); sz.className = 'sz'; const dot = document.createElement('i'); sz.appendChild(dot);
  const r = document.createElement('input'); r.type = 'range'; r.min = DR.tool === 'marker' ? 6 : 1; r.max = DR.tool === 'marker' ? 60 : DR.tool === 'eraser' ? 80 : 24; r.step = .5; r.value = DR.size[DR.tool];
  const upd = () => { const v = Math.min(24, +r.value); dot.style.width = dot.style.height = Math.max(3, v) + 'px'; dot.style.background = DR.tool === 'eraser' ? '#c9c9c9' : DR.color };
  r.addEventListener('input', () => { DR.size[DR.tool] = +r.value; upd(); saveDrawPrefs() }); upd(); T.append(r, sz);
  const C = $('#dcl'); C.innerHTML = ''; C.style.display = DR.tool === 'eraser' ? 'none' : '';
  for (const col of DCOL) { const b = document.createElement('button'); b.className = 'cl' + (col === DR.color ? ' on' : ''); b.style.background = col; b.addEventListener('click', () => { DR.color = col; saveDrawPrefs(); buildDrawTools() }); C.appendChild(b) }
  const ci = document.createElement('input'); ci.type = 'color'; ci.value = DR.color; ci.addEventListener('change', () => { DR.color = ci.value; saveDrawPrefs(); buildDrawTools() }); C.appendChild(ci);
}

// --- input ---
let dPtr = null;
function dPos(ev) { const r = dcv.getBoundingClientRect(); const pr = ev.pointerType === 'pen' ? (ev.pressure || .5) : ev.pointerType === 'mouse' ? .55 : .5; return [ev.clientX - r.left, ev.clientY - r.top, pr] }
function eraseAt(x, y) {
  const rad = DR.size.eraser / 2; const keep = [], gone = [];
  for (const st of DR.strokes) { let hit = false; const tol = rad + st.w / 2; for (let i = 0; i < st.p.length; i += 3) if (Math.hypot(st.p[i] - x, st.p[i + 1] - y) < tol) { hit = true; break } (hit ? gone : keep).push(st) }
  if (gone.length) { DR.strokes = keep; DR.cur.gone.push(...gone); drawAll() }
}
dcv.addEventListener('pointerdown', ev => {
  if (ev.pointerType === 'pen') { if (!DR.penSeen) { DR.penSeen = true; saveDrawPrefs(); drawHint() } }
  else if (ev.pointerType === 'touch' && DR.penSeen) return; // palm rejection once a stylus has been used
  if (dPtr !== null) return; dPtr = ev.pointerId; dcv.setPointerCapture(ev.pointerId);
  const eraser = DR.tool === 'eraser' || ev.button === 5 || (ev.buttons & 32); // pen eraser end / S Pen button
  const [x, y, pr] = dPos(ev);
  if (eraser) { DR.cur = { erase: true, gone: [] }; eraseAt(x, y); return }
  DR.cur = { m: DR.tool, c: DR.color, w: DR.size[DR.tool], p: [x, y, pr] }; drawAll(); $('#dhint').textContent = '';
});
dcv.addEventListener('pointermove', ev => {
  if (ev.pointerId !== dPtr || !DR.cur) return;
  const evs = ev.getCoalescedEvents ? ev.getCoalescedEvents() : [ev];
  for (const e of (evs.length ? evs : [ev])) {
    const [x, y, pr] = dPos(e);
    if (DR.cur.erase) { eraseAt(x, y); continue }
    const p = DR.cur.p, lx = p[p.length - 3], ly = p[p.length - 2]; if (Math.hypot(x - lx, y - ly) < .6) continue;
    p.push(x, y, pr);
  }
  if (!DR.cur.erase) {
    if (DR.cur.m === 'marker') drawAll(); // translucent: redraw whole stroke so overlaps don't darken
    else { const p = DR.cur.p, n = p.length / 3; if (n >= 3) { dcx.setTransform(DR.dpr, 0, 0, DR.dpr, 0, 0); drawStroke(dcx, { ...DR.cur, p: p.slice((n - 3) * 3) }) } else drawAll() }
  }
});
function dEnd(ev) {
  if (ev.pointerId !== dPtr) return; dPtr = null; const cur = DR.cur; DR.cur = null;
  if (cur && !cur.erase && cur.p.length) { DR.strokes.push(cur); DR.hist.push({ add: [cur] }); DR.redo = [] }
  if (cur && cur.erase && cur.gone.length) { DR.hist.push({ del: cur.gone }); DR.redo = [] }
  drawAll();
}
dcv.addEventListener('pointerup', dEnd); dcv.addEventListener('pointercancel', dEnd);
new ResizeObserver(() => { if (!$('#draw').classList.contains('hide')) drawResize() }).observe(dcv);

// --- history: list of {add:[strokes]} / {del:[strokes]} actions ---
function dApply(a, fwd) { const add = fwd ? a.add : a.del, del = fwd ? a.del : a.add; if (del) DR.strokes = DR.strokes.filter(x => !del.includes(x)); if (add) DR.strokes.push(...add); drawAll(); drawHint() }
function dUndo() { const a = DR.hist.pop(); if (a) { dApply(a, false); DR.redo.push(a) } }
function dRedo() { const a = DR.redo.pop(); if (a) { dApply(a, true); DR.hist.push(a) } }
$('#dU').addEventListener('click', dUndo); $('#dR').addEventListener('click', dRedo);
$('#dC').addEventListener('click', async () => { if (!DR.strokes.length) return; if (await ask('Clear drawing', 'Remove everything you drew?', 'Clear', 1)) { DR.hist.push({ del: DR.strokes.slice() }); DR.redo = []; DR.strokes = []; drawAll(); drawHint() } });
$('#dX').addEventListener('click', async () => { if (DR.strokes.length && !DR.el && !(await ask('Discard drawing', 'Close without adding this drawing?', 'Discard', 1))) return; closeDraw() });
$('#dOk').addEventListener('click', () => {
  const list = DR.strokes; const el = DR.el;
  if (!list.length) { if (el) { act(() => { page().els = page().els.filter(e => e.id !== el.id) }); sel = null; onSel() } closeDraw(); return }
  const b = strokesBox(list);
  const strokes = list.map(st => { const q = { ...st, p: st.p.slice() }; for (let i = 0; i < q.p.length; i += 3) { q.p[i] = +(q.p[i] - b.x1).toFixed(2); q.p[i + 1] = +(q.p[i + 1] - b.y1).toFixed(2); q.p[i + 2] = +q.p[i + 2].toFixed(3) } return q });
  if (el && findEl(el.id)) {
    act(() => { const s = el.w / el.dw0, cx = el.x + el.w / 2, cy = el.y + el.h / 2; el.strokes = strokes; el.dw0 = b.w; el.dh0 = b.h; el.w = b.w * s; el.h = b.h * s; el.x = cx - el.w / 2; el.y = cy - el.h / 2 });
    sel = el.id; onSel();
  } else {
    // the full drawing-window width maps to the page's trim width
    const d = dims(P); const k = d.tw / dcv.clientWidth;
    const e = { id: uid(), type: 'draw', strokes, dw0: b.w, dh0: b.h, w: b.w * k, h: b.h * k, x: d.b + b.x1 * k, y: 0, op: 1, rot: 0 };
    e.y = d.b + (d.th - e.h) / 2 + (b.y1 + b.h / 2 - dcv.clientHeight / 2) * k; e.y = clamp(e.y, 0, d.H - e.h);
    addEl(e);
  }
  closeDraw(); toast('Drawing added — drag, pinch or double-tap to edit');
});
function recolourDraw(e) {
  const body = document.createElement('div'); body.appendChild(colorRow(() => (e.strokes[0] && e.strokes[0].c) || '#17171a', v => { e.strokes.forEach(s => s.c = v) }));
  modal('Recolour drawing', body, [{ t: 'Done', pri: 1 }]);
}
$('#tDraw').addEventListener('click', () => openDraw());
