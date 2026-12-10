let TAB='print';
// ============ constants ============
const SIZES={'8.5x11':{w:8.5,h:11,label:'8.5″ × 11″ (Letter)'},'5.5x8.5':{w:5.5,h:8.5,label:'5.5″ × 8.5″'},'6x9':{w:6,h:9,label:'6″ × 9″'},'6x6':{w:6,h:6,label:'6″ × 6″'},'8x8':{w:8,h:8,label:'8″ × 8″'}};
const BLEED=9; // 0.125in in pt
const MIN_LINE=0.25;
const SYS_FONTS=['sans-serif','serif','monospace','cursive'];
const G_FONTS=['Inter','Roboto','Montserrat','Poppins','Space Grotesk','Archivo','Archivo Black','Oswald','Bebas Neue','Anton','Syne','Unbounded','Josefin Sans','Raleway','Playfair Display','DM Serif Display','Lora','Libre Baskerville','Cormorant Garamond','EB Garamond','Fraunces','Abril Fatface','Noto Serif','Noto Sans','Noto Sans Devanagari','Caveat','Dancing Script','Pacifico','Permanent Marker','JetBrains Mono','IBM Plex Mono','Space Mono'];
const SWATCH=['#ffffff','#f4efe6','#d9d4cb','#8a8f98','#3b3e44','#111111','#ff7a59','#e63946','#f4a261','#e9c46a','#2a9d8f','#457b9d','#264653','#7b2cbf'];
const $=s=>document.querySelector(s);
const uid=()=>Math.random().toString(36).slice(2,10)+Date.now().toString(36).slice(-4);
const clamp=(v,a,b)=>Math.max(a,Math.min(b,v));
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const NATIVE=!!(window.FolioNative&&window.FolioNative.isNative&&window.FolioNative.isNative());
const css=k=>getComputedStyle(document.documentElement).getPropertyValue(k).trim();
let ACC='#f2643c',PSH='rgba(0,0,0,.2)';const readTheme=()=>{ACC=css('--ac')||ACC;PSH=css('--pshadow')||PSH};readTheme();
matchMedia('(prefers-color-scheme: dark)').addEventListener('change',()=>{readTheme();render&&render()});

// ============ storage (IndexedDB) ============
let DB=null;const MEM={projects:new Map(),images:new Map(),fonts:new Map(),entries:new Map(),tombs:new Map()};
function openDB(){return new Promise(res=>{try{const r=indexedDB.open('folio-booklets',2);r.onupgradeneeded=()=>{const d=r.result;for(const [s,k] of [['projects','id'],['images','id'],['fonts','name'],['entries','id'],['tombs','id']])if(!d.objectStoreNames.contains(s))d.createObjectStore(s,{keyPath:k})};r.onsuccess=()=>{DB=r.result;res(true)};r.onerror=()=>res(false)}catch(e){res(false)}})}
function tx(store,mode,fn){if(!DB){return Promise.resolve(fn(null))}return new Promise((res,rej)=>{try{const t=DB.transaction(store,mode);const s=t.objectStore(store);const out=fn(s);t.oncomplete=()=>res(out instanceof IDBRequest?out.result:out);t.onerror=()=>rej(t.error)}catch(e){rej(e)}})}
const dbPut=(st,v)=>DB?tx(st,'readwrite',s=>s.put(v)):(MEM[st].set(v.id||v.name,v),Promise.resolve());
const dbGet=(st,k)=>DB?tx(st,'readonly',s=>s.get(k)):Promise.resolve(MEM[st].get(k));
const dbAll=st=>DB?tx(st,'readonly',s=>s.getAll()):Promise.resolve([...MEM[st].values()]);
const tomb=(kind,id)=>dbPut('tombs',{id,kind,t:Date.now()}).then(()=>window.syncSoon&&syncSoon());
const dbDel=(st,k)=>DB?tx(st,'readwrite',s=>s.delete(k)):(MEM[st].delete(k),Promise.resolve());

// ============ state ============
let P=null; // project
let cp=0;   // current page index
let sel=null; // element id
const S={zoom:1,px:0,py:0,spread:false,preview:false,guides:true,snap:true,grid:false,units:'in'};
try{Object.assign(S,JSON.parse(localStorage.getItem('folio-view')||'{}'));S.preview=false}catch(e){}
const saveView=()=>{try{localStorage.setItem('folio-view',JSON.stringify({spread:S.spread,guides:S.guides,snap:S.snap,grid:S.grid,units:S.units}))}catch(e){}};
const IMG=new Map(); // id -> {prev:ImageBitmap|canvas, w,h, full:null}
let clip=null; // copied element

const dims=p=>{const z=SIZES[p.size];return{W:z.w*72+BLEED*2,H:z.h*72+BLEED*2,tw:z.w*72,th:z.h*72,b:BLEED,s:p.safe*72}};
function label(i,n){if(i===0)return'Front cover';if(i===1)return'Inside front cover';if(i===n-1)return'Back cover';if(i===n-2)return'Inside back cover';return'Page '+(i-1)}
function shortLabel(i,n){if(i===0)return'Cover';if(i===1)return'Inside';if(i===n-1)return'Back';if(i===n-2)return'Inside';return String(i-1)}
const page=()=>P.pages[cp];
const findEl=id=>{for(const pg of P.pages){const e=pg.els.find(x=>x.id===id);if(e)return e}return null};
const selEl=()=>sel?page().els.find(e=>e.id===sel)||null:null;

// ============ history ============
let undo=[],redo=[],pend=null,pendT=0;
const snap=()=>JSON.stringify({pages:P.pages,pn:P.pn,safe:P.safe});
function restore(s){const o=JSON.parse(s);P.pages=o.pages;P.pn=o.pn;P.safe=o.safe;cp=clamp(cp,0,P.pages.length-1);if(sel&&!selEl())sel=null;changed(true)}
function commit(before){if(before!==null&&before!==snap()){undo.push(before);if(undo.length>100)undo.shift();redo=[]}updUndo()}
function act(fn,struct){flush();const b=snap();fn();commit(b);changed(struct)}
function live(fn){if(pend===null)pend=snap();fn();clearTimeout(pendT);pendT=setTimeout(flush,700);changed(false)}
function flush(){if(pend!==null){const b=pend;pend=null;commit(b)}}
function doUndo(){flush();if(!undo.length)return;redo.push(snap());restore(undo.pop());updUndo();openInspectorIfOpen()}
function doRedo(){flush();if(!redo.length)return;undo.push(snap());restore(redo.pop());updUndo();openInspectorIfOpen()}
function updUndo(){$('#bUndo').disabled=!undo.length;$('#bRedo').disabled=!redo.length}

let saveT=0;
function changed(struct){render();if(struct)buildStrip();thumbsSoon();clearTimeout(saveT);saveT=setTimeout(saveProject,600)}
async function saveProject(){if(!P)return;P.updated=Date.now();P.lastPage=cp;window.syncSoon&&syncSoon();try{await dbPut('projects',JSON.parse(JSON.stringify(P)))}catch(e){toast('Could not save — storage may be full. Back up your project.')}}

// ============ images ============
async function bitmapFrom(blob){try{return await createImageBitmap(blob)}catch(e){return await new Promise((res,rej)=>{const u=URL.createObjectURL(blob);const im=new Image();im.onload=()=>{res(im)};im.onerror=rej;im.src=u})}}
function scaled(bmp,max){const w=bmp.width,h=bmp.height,k=Math.min(1,max/Math.max(w,h));if(k===1)return bmp;const c=document.createElement('canvas');c.width=Math.round(w*k);c.height=Math.round(h*k);const x=c.getContext('2d');x.imageSmoothingQuality='high';x.drawImage(bmp,0,0,c.width,c.height);return c}
async function addImageBlob(blob,name){const bmp=await bitmapFrom(blob);const id=uid();const w=bmp.width,h=bmp.height;await dbPut('images',{id,blob,w,h,name:name||'image',t:Date.now()});const prev=scaled(bmp,2000);IMG.set(id,{prev,w,h});if(prev!==bmp&&bmp.close)bmp.close();return{id,w,h}}
async function loadImg(id){if(IMG.has(id))return IMG.get(id);const r=await dbGet('images',id);if(!r)return null;const bmp=await bitmapFrom(r.blob);const o={prev:scaled(bmp,2000),w:r.w,h:r.h};if(o.prev!==bmp&&bmp.close)bmp.close();IMG.set(id,o);return o}
async function loadFull(id){const r=await dbGet('images',id);if(!r)return null;return bitmapFrom(r.blob)}
async function preloadProject(){const ids=new Set();P.pages.forEach(p=>p.els.forEach(e=>e.type==='image'&&ids.add(e.img)));await Promise.all([...ids].map(loadImg));}

// ============ fonts ============
const customFonts=new Set();
async function loadCustomFonts(){const all=await dbAll('fonts').catch(()=>[]);for(const f of all){try{const ff=new FontFace(f.name,await f.blob.arrayBuffer());await ff.load();document.fonts.add(ff);customFonts.add(f.name)}catch(e){}}}
const fam=f=>SYS_FONTS.includes(f)?f:'"'+f+'"';
const fontStr=(e,size)=>`${e.italic?'italic ':''}${e.weight||400} ${size||e.size}px ${fam(e.font)}`;
function ensureFonts(list){return Promise.all(list.map(e=>document.fonts.load(fontStr(e,20),e.text||'Aa').catch(()=>{})))}
document.fonts&&document.fonts.addEventListener('loadingdone',()=>{LC.clear();if(P){P.pages.forEach(pg=>pg.els.forEach(fitText));render();thumbsSoon()}});

// ============ text layout ============
const mc=document.createElement('canvas').getContext('2d');const LC=new Map();
function applyCase(t,c){return c==='upper'?t.toUpperCase():c==='lower'?t.toLowerCase():c==='title'?t.replace(/\b\p{L}/gu,m=>m.toUpperCase()):t}
function layout(e){const tp=e.bgOn?(e.pad||0):0;const key=[e.text,e.font,e.size,e.weight,e.italic,e.ls,e.lh,e.w,e.case,tp].join('|');let L=LC.get(key);if(L)return L;
 mc.font=fontStr(e);try{mc.letterSpacing=(e.ls||0)+'px'}catch(_){}
 const maxW=Math.max(4,e.w-2*tp);const lines=[];const text=applyCase(e.text||'',e.case);
 for(const para of text.split('\n')){const words=para.split(/ +/);let cur='';
  if(!para){lines.push({t:'',end:true});continue}
  for(let w of words){const tryS=cur?cur+' '+w:w;if(mc.measureText(tryS).width<=maxW||!cur){
    if(!cur&&mc.measureText(w).width>maxW){ // break long word
      let chunk='';for(const ch of w){if(mc.measureText(chunk+ch).width>maxW&&chunk){lines.push({t:chunk});chunk=ch}else chunk+=ch}cur=chunk}
    else cur=tryS}
   else{lines.push({t:cur});cur=w;if(mc.measureText(w).width>maxW){let chunk='';for(const ch of w){if(mc.measureText(chunk+ch).width>maxW&&chunk){lines.push({t:chunk});chunk=ch}else chunk+=ch}cur=chunk}}}
  lines.push({t:cur,end:true})}
 for(const l of lines)l.w=mc.measureText(l.t).width;
 const lh=e.size*(e.lh||1.2);L={lines,lh,h:Math.max(lh,lines.length*lh)};try{mc.letterSpacing='0px'}catch(_){}
 if(LC.size>500)LC.clear();LC.set(key,L);return L}
function fitText(e){if(e.type==='text'){const L=layout(e);e.h=L.h+(e.bgOn?(e.pad||0)*2:0)}}

// ============ drawing ============
function rr(c,x,y,w,h,r){r=Math.max(0,Math.min(r,w/2,h/2));c.beginPath();if(c.roundRect)c.roundRect(x,y,w,h,r);else{c.moveTo(x+r,y);c.arcTo(x+w,y,x+w,y+h,r);c.arcTo(x+w,y+h,x,y+h,r);c.arcTo(x,y+h,x,y,r);c.arcTo(x,y,x+w,y,r);c.closePath()}}
function drawEl(c,e,o){if(e.hidden)return;c.save();c.translate(e.x+e.w/2,e.y+e.h/2);if(e.rot)c.rotate(e.rot*Math.PI/180);c.scale(e.fx?-1:1,e.fy?-1:1);c.globalAlpha=e.op??1;
 const w=e.w,h=e.h,x=-w/2,y=-h/2;
 if(e.type==='image'){const im=o.full&&o.full.get(e.img)||(IMG.get(e.img)||{}).prev;const meta=IMG.get(e.img);
  if(e.rad){rr(c,x,y,w,h,e.rad);c.clip()}
  if(im&&meta){const cr=e.crop||{l:0,t:0,r:0,b:0};const k=im.width/meta.w;const sx=cr.l*meta.w*k,sy=cr.t*meta.h*k,sw=(1-cr.l-cr.r)*meta.w*k,sh=(1-cr.t-cr.b)*meta.h*k;c.imageSmoothingQuality='high';c.drawImage(im,sx,sy,Math.max(1,sw),Math.max(1,sh),x,y,w,h)}
  else{c.fillStyle='#cfd2d6';c.fillRect(x,y,w,h)}
  if(e.sw>0){c.lineWidth=e.sw;c.strokeStyle=e.stroke;if(e.rad)rr(c,x+e.sw/2,y+e.sw/2,w-e.sw,h-e.sw,e.rad);else{c.beginPath();c.rect(x+e.sw/2,y+e.sw/2,w-e.sw,h-e.sw)}c.stroke()}}
 else if(e.type==='rect'||e.type==='ellipse'){c.beginPath();if(e.type==='rect')rr(c,x,y,w,h,e.rad||0);else c.ellipse(0,0,w/2,h/2,0,0,Math.PI*2);if(e.fillOn!==false){c.fillStyle=e.fill;c.fill()}if(e.sw>0){c.lineWidth=e.sw;c.strokeStyle=e.stroke;c.stroke()}}
 else if(e.type==='line'){c.beginPath();c.moveTo(x,0);c.lineTo(x+w,0);c.lineWidth=e.sw;c.strokeStyle=e.stroke;c.lineCap=e.cap||'butt';if(e.dash)c.setLineDash([e.sw*3,e.sw*2]);c.stroke()}
 else if(e.type==='draw'){c.translate(x,y);c.scale(w/e.dw0,h/e.dh0);drawStrokes(c,e.strokes||[])}
 else if(e.type==='text'){const L=layout(e);const pad=e.bgOn?(e.pad||0):0;
  if(e.bgOn){c.fillStyle=e.bg;rr(c,x,y,w,h,e.bgRad||0);c.fill()}
  c.font=fontStr(e);try{c.letterSpacing=(e.ls||0)+'px'}catch(_){}c.textBaseline='middle';
  if(e.shOn){c.shadowColor=e.shColor||'#0008';c.shadowBlur=(e.shBlur||4)*(o.scale||1);c.shadowOffsetX=(e.shX||0)*(o.scale||1);c.shadowOffsetY=(e.shY||2)*(o.scale||1)}
  const al=e.align||'left';const innerW=w-2*pad;const x0=x+pad;let yy=y+pad+L.lh/2;
  for(const ln of L.lines){let lx;const txt=ln.t;
   if(al==='justify'&&!ln.end&&txt.includes(' ')){const ws=txt.split(' ');const tw=ws.reduce((s,q)=>s+c.measureText(q).width,0);const gap=(innerW-tw)/(ws.length-1);let px=x0;c.textAlign='left';for(const q of ws){strokeFill(c,e,q,px,yy);px+=c.measureText(q).width+gap}if(e.ul||e.st)deco(c,e,x0,innerW,yy);yy+=L.lh;continue}
   c.textAlign=al==='justify'?'left':al;lx=al==='center'?0:al==='right'?x+w-pad:x0;
   strokeFill(c,e,txt,lx,yy);
   if((e.ul||e.st)&&ln.w>0){const sx=al==='center'?-ln.w/2:al==='right'?x+w-pad-ln.w:x0;deco(c,e,sx,ln.w,yy)}
   yy+=L.lh}
  try{c.letterSpacing='0px'}catch(_){}}
 c.restore()}
function strokeFill(c,e,t,x,y){if(e.sw>0){c.save();c.shadowColor='transparent';c.lineJoin='round';c.lineWidth=e.sw*2;c.strokeStyle=e.stroke;c.strokeText(t,x,y);c.restore()}c.fillStyle=e.color;c.fillText(t,x,y);c.shadowColor='transparent'}
function deco(c,e,x,w,y){c.save();c.shadowColor='transparent';c.fillStyle=e.color;const t=Math.max(.5,e.size*.06);if(e.ul)c.fillRect(x,y+e.size*.42,w,t);if(e.st)c.fillRect(x,y+e.size*.02,w,t);c.restore()}
function pnStyle(){return Object.assign({type:'text',font:'Inter',size:9,weight:400,color:'#333333',lh:1.2,ls:0},P.pn||{})}
function drawPage(c,pg,i,o){const d=dims(P);c.fillStyle=pg.bg||'#ffffff';c.fillRect(0,0,d.W,d.H);
 for(const e of pg.els)drawEl(c,e,o);
 const n=P.pages.length;if(P.pn&&P.pn.on&&i>=2&&i<=n-3){const num=i-1;const st=pnStyle();const t={...st,text:String(num),w:60,x:0,y:0,align:'center'};const L=layout(t);t.h=L.h;
  const yb=d.H-d.b-d.s/2;t.y=P.pn.pos==='top'?d.b+d.s/2-t.h/2:yb-t.h/2;
  let pos=P.pn.align||'outside';const right=num%2===1;
  if(pos==='center')t.x=d.W/2-30;else{const outer=(pos==='outside')===right;t.x=outer?d.W-d.b-d.s-60:d.b+d.s;t.align=outer?'right':'left'}
  drawEl(c,t,o)}}

// ============ view / layout ============
const cv=$('#cv');const cx=cv.getContext('2d');let dpr=1,CW=0,CH=0;
function views(){const d=dims(P);if(!S.spread)return[{i:cp,ox:0,oy:0}];const n=P.pages.length;
 if(cp===0||cp===n-1)return[{i:cp,ox:0,oy:0}];
 const l=cp%2===1?cp:cp-1;return l+1<n-1?[{i:l,ox:0,oy:0},{i:l+1,ox:d.W+14,oy:0}]:[{i:l,ox:0,oy:0}]}
function viewSize(){const d=dims(P);const v=views();return{w:Math.max(...v.map(q=>q.ox+d.W)),h:d.H}}
function fit(){resize();const vs=viewSize();const pad=CW<600?20:48;S.zoom=Math.min((CW-pad*2)/vs.w,(CH-pad*2-(sel?50:0))/vs.h);S.px=(CW-vs.w*S.zoom)/2;S.py=(CH-vs.h*S.zoom)/2-(sel?20:0);render()}
function resize(){const r=$('#stage').getBoundingClientRect();dpr=window.devicePixelRatio||1;CW=r.width;CH=r.height;cv.width=Math.round(CW*dpr);cv.height=Math.round(CH*dpr)}
const toPage=(sx,sy,v)=>({x:(sx-S.px)/S.zoom-v.ox,y:(sy-S.py)/S.zoom-v.oy});
const toScr=(x,y,v)=>({x:(x+v.ox)*S.zoom+S.px,y:(y+v.oy)*S.zoom+S.py});
let guides=[];let raf=0;
function render(){if(!raf)raf=requestAnimationFrame(draw)}
function draw(){raf=0;if(!P||$('#ed').classList.contains('hide'))return;const d=dims(P);const c=cx;c.setTransform(1,0,0,1,0,0);c.clearRect(0,0,cv.width,cv.height);
 const vs=views();const se=selEl();
 for(const v of vs){const pg=P.pages[v.i];c.setTransform(dpr*S.zoom,0,0,dpr*S.zoom,dpr*(S.px+v.ox*S.zoom),dpr*(S.py+v.oy*S.zoom));
  // shadow
  c.save();c.shadowColor=PSH;c.shadowBlur=18*dpr;c.shadowOffsetY=4*dpr;c.fillStyle='#fff';
  if(S.preview)c.fillRect(d.b,d.b,d.tw,d.th);else c.fillRect(0,0,d.W,d.H);c.restore();
  // overflow ghosts
  if(!S.preview){c.save();c.globalAlpha=.22;for(const e of pg.els)if(e.id===sel)drawEl(c,e,{});c.restore()}
  c.save();c.beginPath();if(S.preview)c.rect(d.b,d.b,d.tw,d.th);else c.rect(0,0,d.W,d.H);c.clip();drawPage(c,pg,v.i,{scale:S.zoom*dpr});
  if(S.grid&&!S.preview){c.strokeStyle='rgba(70,194,255,.18)';c.lineWidth=1/S.zoom;c.beginPath();const g=18;for(let x=d.b;x<=d.W;x+=g){c.moveTo(x,0);c.lineTo(x,d.H)}for(let y=d.b;y<=d.H;y+=g){c.moveTo(0,y);c.lineTo(d.W,y)}c.stroke()}
  if(S.guides&&!S.preview){c.fillStyle='rgba(255,70,80,.13)';c.beginPath();c.rect(0,0,d.W,d.H);c.rect(d.b,d.b,d.tw,d.th);c.fill('evenodd');
   c.lineWidth=1/S.zoom;c.strokeStyle='rgba(255,80,90,.9)';c.strokeRect(d.b,d.b,d.tw,d.th);
   c.setLineDash([5/S.zoom,4/S.zoom]);c.strokeStyle='rgba(70,194,255,.9)';c.strokeRect(d.b+d.s,d.b+d.s,d.tw-2*d.s,d.th-2*d.s);c.setLineDash([])}
  c.restore();
  if(v.i===cp&&vs.length>1&&!S.preview){c.strokeStyle=ACC;c.lineWidth=2/S.zoom;c.strokeRect(-3/S.zoom,-3/S.zoom,d.W+6/S.zoom,d.H+6/S.zoom)}
 }
 // selection
 c.setTransform(dpr,0,0,dpr,0,0);
 if(se&&!S.preview){const v=vs.find(q=>q.i===cp)||vs[0];const pts=corners(se).map(p=>toScr(p.x,p.y,v));c.strokeStyle=se.locked?'#8d929a':ACC;c.lineWidth=1.5;c.beginPath();pts.forEach((p,i)=>i?c.lineTo(p.x,p.y):c.moveTo(p.x,p.y));c.closePath();c.stroke();
  if(!se.locked){for(const h of handles(se,v)){c.beginPath();if(h.k==='rot'){c.moveTo(h.ax,h.ay);c.lineTo(h.x,h.y);c.stroke();c.beginPath();c.arc(h.x,h.y,7,0,7);c.fillStyle=ACC;c.fill()}else{c.arc(h.x,h.y,h.edge?5:6.5,0,7);c.fillStyle='#fff';c.fill();c.stroke()}}}}
 // guides
 if(guides.length){const v=vs.find(q=>q.i===cp)||vs[0];c.strokeStyle='#ff3df2';c.lineWidth=1;c.beginPath();for(const g of guides){if(g.x!==undefined){const a=toScr(g.x,-20,v),b=toScr(g.x,d.H+20,v);c.moveTo(a.x,a.y);c.lineTo(b.x,b.y)}else{const a=toScr(-20,g.y,v),b=toScr(d.W+20,g.y,v);c.moveTo(a.x,a.y);c.lineTo(b.x,b.y)}}c.stroke()}
 // chip
 const n=P.pages.length;$('#chip').textContent=(vs.length>1?vs.map(v=>label(v.i,n)).join('  ·  '):label(cp,n))+'   '+(cp+1)+'/'+n;
}
function corners(e){const cx_=e.x+e.w/2,cy_=e.y+e.h/2,a=(e.rot||0)*Math.PI/180,co=Math.cos(a),si=Math.sin(a);return[[-1,-1],[1,-1],[1,1],[-1,1]].map(([sx,sy])=>{const lx=sx*e.w/2,ly=sy*e.h/2;return{x:cx_+lx*co-ly*si,y:cy_+lx*si+ly*co}})}
function aabb(e){const p=corners(e);const xs=p.map(q=>q.x),ys=p.map(q=>q.y);return{x1:Math.min(...xs),y1:Math.min(...ys),x2:Math.max(...xs),y2:Math.max(...ys)}}
function handles(e,v){const a=(e.rot||0)*Math.PI/180,co=Math.cos(a),si=Math.sin(a);const cx_=e.x+e.w/2,cy_=e.y+e.h/2;const L=(lx,ly)=>toScr(cx_+lx*co-ly*si,cy_+lx*si+ly*co,v);const out=[];
 let set=[[-1,-1],[1,-1],[1,1],[-1,1],[0,-1],[1,0],[0,1],[-1,0]];if(e.type==='text')set=[[-1,-1],[1,-1],[1,1],[-1,1],[1,0],[-1,0]];if(e.type==='line')set=[[1,0],[-1,0]];
 for(const [hx,hy] of set){const p=L(hx*e.w/2,hy*e.h/2);out.push({k:'rs',hx,hy,x:p.x,y:p.y,edge:!hx||!hy})}
 const top=L(0,-e.h/2);const off=28;out.push({k:'rot',ax:top.x,ay:top.y,x:top.x+si*off,y:top.y-co*off});return out}

// ============ hit testing ============
function hitEl(pg,p){const tol=6/S.zoom;for(let k=pg.els.length-1;k>=0;k--){const e=pg.els[k];if(e.hidden)continue;const cx_=e.x+e.w/2,cy_=e.y+e.h/2,a=-(e.rot||0)*Math.PI/180;const dx=p.x-cx_,dy=p.y-cy_;const lx=dx*Math.cos(a)-dy*Math.sin(a),ly=dx*Math.sin(a)+dy*Math.cos(a);const hh=e.type==='line'?Math.max(e.h/2,14/S.zoom):e.h/2;if(Math.abs(lx)<=e.w/2+tol&&Math.abs(ly)<=hh+tol)return e}return null}
function viewAt(sx,sy){const d=dims(P);const vs=views();for(const v of vs){const p=toPage(sx,sy,v);if(p.x>=-10&&p.x<=d.W+10&&p.y>=-10&&p.y<=d.H+10)return v}return null}

// ============ snapping ============
function snapTargets(e){const d=dims(P);const X=[0,d.b,d.b+d.s,d.W/2,d.W-d.b-d.s,d.W-d.b,d.W],Y=[0,d.b,d.b+d.s,d.H/2,d.H-d.b-d.s,d.H-d.b,d.H];
 for(const o of page().els){if(o.id===e.id||o.hidden)continue;const b=aabb(o);X.push(b.x1,(b.x1+b.x2)/2,b.x2);Y.push(b.y1,(b.y1+b.y2)/2,b.y2)}return{X,Y}}
function snapMove(e){guides=[];if(!S.snap)return;const T=snapTargets(e);const b=aabb(e);const thr=8/S.zoom;
 const best=(cands,tg)=>{let r=null;for(const c of cands)for(const t of tg){const dd=t-c;if(Math.abs(dd)<thr&&(!r||Math.abs(dd)<Math.abs(r.d)))r={d:dd,t}}return r};
 const bx=best([b.x1,(b.x1+b.x2)/2,b.x2],T.X),by=best([b.y1,(b.y1+b.y2)/2,b.y2],T.Y);
 if(bx){e.x+=bx.d;guides.push({x:bx.t})}else if(S.grid){const g=18,d=dims(P);const nx=Math.round((b.x1-d.b)/g)*g+d.b;if(Math.abs(nx-b.x1)<thr)e.x+=nx-b.x1}
 if(by){e.y+=by.d;guides.push({y:by.t})}else if(S.grid){const g=18,d=dims(P);const ny=Math.round((b.y1-d.b)/g)*g+d.b;if(Math.abs(ny-b.y1)<thr)e.y+=ny-b.y1}}
function snapVal(v,tg){const thr=8/S.zoom;let r=null;for(const t of tg){if(Math.abs(t-v)<thr&&(r===null||Math.abs(t-v)<Math.abs(r-v)))r=t}return r}

// ============ pointer interaction ============
const ptrs=new Map();let G=null;let lastTap={t:0,id:null};
cv.addEventListener('pointerdown',ev=>{if(!P)return;cv.setPointerCapture(ev.pointerId);const r=cv.getBoundingClientRect();const sx=ev.clientX-r.left,sy=ev.clientY-r.top;ptrs.set(ev.pointerId,{x:sx,y:sy});
 if(ptrs.size===1){const se=selEl();const v0=views().find(q=>q.i===cp)||views()[0];
  if(se&&!se.locked&&!S.preview){for(const h of handles(se,v0)){if(Math.hypot(h.x-sx,h.y-sy)<(ev.pointerType==='mouse'?10:22)){G={m:h.k==='rot'?'rot':'rs',h,v:v0,before:snap(),e0:{...se},sx,sy};return}}}
  const v=viewAt(sx,sy);
  if(v&&!S.preview){if(v.i!==cp){cp=v.i;sel=null;highlightStrip()}const p=toPage(sx,sy,v);const hit=hitEl(page(),p);
   if(hit){const now=Date.now();const dbl=now-lastTap.t<350&&lastTap.id===hit.id;lastTap={t:now,id:hit.id};
    if(sel!==hit.id){sel=hit.id;onSel()}
    if(dbl){if(hit.type==='text')openInspector('text');else if(hit.type==='draw'&&!hit.locked)openDraw(hit);else openInspector();G=null;ptrs.delete(ev.pointerId);return}
    G=hit.locked?{m:'pan',sx,sy,px:S.px,py:S.py}:{m:'move',v,before:snap(),e0:{...hit},p0:p,moved:false,sx,sy};render();return}}
  if(sel){sel=null;onSel()}G={m:'pan',sx,sy,px:S.px,py:S.py,tap:true};render()}
 else if(ptrs.size===2){const [a,b]=[...ptrs.values()];const se=selEl();const dist=Math.hypot(a.x-b.x,a.y-b.y),ang=Math.atan2(b.y-a.y,b.x-a.x),mx=(a.x+b.x)/2,my=(a.y+b.y)/2;
  if(G&&(G.m==='move')&&se){G={m:'pinchEl',before:G.before,e0:{...se},dist,ang,mx,my}}
  else{G={m:'pinch',before:G&&G.before||null,dist,mx,my,z0:S.zoom,px:S.px,py:S.py}}}});
cv.addEventListener('pointermove',ev=>{if(!ptrs.has(ev.pointerId)||!G)return;const r=cv.getBoundingClientRect();const sx=ev.clientX-r.left,sy=ev.clientY-r.top;ptrs.set(ev.pointerId,{x:sx,y:sy});const se=selEl();
 if(G.m==='pan'){if(Math.hypot(sx-G.sx,sy-G.sy)>4)G.tap=false;S.px=G.px+sx-G.sx;S.py=G.py+sy-G.sy;render()}
 else if(G.m==='move'&&se){if(!G.moved&&Math.hypot(sx-G.sx,sy-G.sy)<4)return;G.moved=true;const p=toPage(sx,sy,G.v);se.x=G.e0.x+p.x-G.p0.x;se.y=G.e0.y+p.y-G.p0.y;snapMove(se);render()}
 else if(G.m==='rot'&&se){const v=G.v;const c=toScr(se.x+se.w/2,se.y+se.h/2,v);let a=Math.atan2(sy-c.y,sx-c.x)*180/Math.PI+90;a=((a%360)+360)%360;if(a>180)a-=360;
  if(S.snap){for(const t of [-180,-135,-90,-45,0,45,90,135,180])if(Math.abs(a-t)<4)a=t}se.rot=Math.round(a*10)/10;render()}
 else if(G.m==='rs'&&se){resizeTo(se,G,sx,sy);render()}
 else if(G.m==='pinch'&&ptrs.size>=2){const [a,b]=[...ptrs.values()];const dist=Math.hypot(a.x-b.x,a.y-b.y),mx=(a.x+b.x)/2,my=(a.y+b.y)/2;const z=clamp(G.z0*dist/G.dist,.05,20);const wx=(G.mx-G.px)/G.z0,wy=(G.my-G.py)/G.z0;S.zoom=z;S.px=mx-wx*z;S.py=my-wy*z;render()}
 else if(G.m==='pinchEl'&&se&&ptrs.size>=2){const [a,b]=[...ptrs.values()];const dist=Math.hypot(a.x-b.x,a.y-b.y),ang=Math.atan2(b.y-a.y,b.x-a.x),mx=(a.x+b.x)/2,my=(a.y+b.y)/2;const k=clamp(dist/G.dist,.05,40);const e0=G.e0;
  const cx0=e0.x+e0.w/2+(mx-G.mx)/S.zoom,cy0=e0.y+e0.h/2+(my-G.my)/S.zoom;se.w=e0.w*k;if(se.type==='text'){se.size=Math.max(2,e0.size*k);fitText(se)}else se.h=e0.type==='line'?e0.h:e0.h*k;
  let r=(e0.rot||0)+(ang-G.ang)*180/Math.PI;if(S.snap)for(const t of [-180,-90,0,90,180])if(Math.abs(r-t)<4)r=t;se.rot=Math.round(r*10)/10;se.x=cx0-se.w/2;se.y=cy0-se.h/2;render()}});
function endPtr(ev){if(!ptrs.has(ev.pointerId))return;ptrs.delete(ev.pointerId);if(ptrs.size===0&&G){if(G.before){commit(G.before);if(G.before!==snap()){changed(false);refreshInspector()}}guides=[];G=null;render()}else if(ptrs.size===1&&G&&(G.m==='pinch'||G.m==='pinchEl')){const before=G.before;const [p]=[...ptrs.values()];G=G.m==='pinch'?{m:'pan',before,sx:p.x,sy:p.y,px:S.px,py:S.py}:{m:'idle',before}}}
cv.addEventListener('pointerup',endPtr);cv.addEventListener('pointercancel',endPtr);
cv.addEventListener('wheel',ev=>{ev.preventDefault();const r=cv.getBoundingClientRect();const mx=ev.clientX-r.left,my=ev.clientY-r.top;if(ev.ctrlKey||!ev.shiftKey&&Math.abs(ev.deltaY)>0&&!ev.deltaX){const z=clamp(S.zoom*Math.exp(-ev.deltaY*(ev.ctrlKey?.01:.0015)),.05,20);const wx=(mx-S.px)/S.zoom,wy=(my-S.py)/S.zoom;S.zoom=z;S.px=mx-wx*z;S.py=my-wy*z}else{S.px-=ev.deltaX||ev.deltaY;}render()},{passive:false});
function resizeTo(e,g,sx,sy){const e0=g.e0,h=g.h;const a=(e0.rot||0)*Math.PI/180,co=Math.cos(a),si=Math.sin(a);const dx=(sx-g.sx)/S.zoom,dy=(sy-g.sy)/S.zoom;const lx=dx*co+dy*si,ly=-dx*si+dy*co;
 const corner=h.hx&&h.hy;const keep=corner&&(e.type==='image'||e.keepAR||e.type==='text'||e.type==='draw');let w=e0.w,hh=e0.h;
 if(keep){const s=1+(lx*h.hx*e0.w+ly*h.hy*e0.h)/(e0.w*e0.w+e0.h*e0.h);const k=Math.max(s,4/Math.min(e0.w,e0.h));w=e0.w*k;hh=e0.h*k}
 else{if(h.hx)w=Math.max(4,e0.w+h.hx*lx);if(h.hy)hh=Math.max(e.type==='line'?e0.h:4,e0.h+h.hy*ly)}
 // snapping edges (unrotated only)
 guides=[];if(S.snap&&!(e0.rot)){const T=snapTargets(e);
  if(h.hx){const edge=h.hx>0?e0.x+w:e0.x+e0.w-w;const t=snapVal(edge,T.X);if(t!==null){const nw=h.hx>0?t-e0.x:e0.x+e0.w-t;if(nw>4){if(keep){hh=hh*nw/w}w=nw;guides.push({x:t})}}}
  if(h.hy&&!(keep&&h.hx&&guides.length)){const edge=h.hy>0?e0.y+hh:e0.y+e0.h-hh;const t=snapVal(edge,T.Y);if(t!==null){const nh=h.hy>0?t-e0.y:e0.y+e0.h-t;if(nh>4){if(keep){w=w*nh/hh}hh=nh;guides.push({y:t})}}}}
 if(e.type==='text'){if(corner){e.size=Math.max(2,e0.size*w/e0.w)}e.w=w;fitText(e);hh=e.h}
 e.w=w;e.h=hh;
 const dw=w-e0.w,dh=hh-e0.h;const ox=h.hx*dw/2,oy=h.hy*dh/2;const cx0=e0.x+e0.w/2+ox*co-oy*si,cy0=e0.y+e0.h/2+ox*si+oy*co;e.x=cx0-w/2;e.y=cy0-hh/2}

// keyboard
document.addEventListener('keydown',ev=>{if(!P||$('#ed').classList.contains('hide'))return;const tag=(ev.target.tagName||'').toLowerCase();if(tag==='input'||tag==='textarea'||tag==='select'||ev.target.isContentEditable)return;const se=selEl();const mod=ev.ctrlKey||ev.metaKey;
 if(mod&&ev.key.toLowerCase()==='z'){ev.preventDefault();ev.shiftKey?doRedo():doUndo()}else if(mod&&ev.key.toLowerCase()==='y'){ev.preventDefault();doRedo()}
 else if(se&&(ev.key==='Delete'||ev.key==='Backspace')){ev.preventDefault();delSel()}
 else if(se&&mod&&ev.key.toLowerCase()==='d'){ev.preventDefault();dupSel()}
 else if(se&&mod&&ev.key.toLowerCase()==='c'){clip=JSON.parse(JSON.stringify(se));toast('Copied element')}
 else if(mod&&ev.key.toLowerCase()==='v'&&clip&&!ev.shiftKey){/* paste event handles images; element paste: */setTimeout(()=>{if(!pastedImage)pasteEl();pastedImage=false},60)}
 else if(se&&ev.key.startsWith('Arrow')&&!se.locked){ev.preventDefault();const st=ev.shiftKey?9:1;live(()=>{if(ev.key==='ArrowLeft')se.x-=st;if(ev.key==='ArrowRight')se.x+=st;if(ev.key==='ArrowUp')se.y-=st;if(ev.key==='ArrowDown')se.y+=st})}
 else if(!se&&ev.key==='ArrowRight'){goPage(cp+1)}else if(!se&&ev.key==='ArrowLeft'){goPage(cp-1)}
 else if(ev.key==='Escape'){sel=null;onSel();closeSheet()}});

// ============ elements ============
function addEl(e,silentSel){act(()=>{page().els.push(e)});sel=e.id;onSel();if(!silentSel)render()}
function centerIn(e){const d=dims(P);e.x=d.W/2-e.w/2;e.y=d.H/2-e.h/2}
function newText(){const d=dims(P);const e={id:uid(),type:'text',text:'Your title',font:'Inter',size:36,weight:700,italic:false,ul:false,st:false,align:'center',color:'#111111',lh:1.15,ls:0,case:'none',sw:0,stroke:'#ffffff',op:1,rot:0,w:d.tw-2*d.s,h:40,x:0,y:0};fitText(e);centerIn(e);ensureFonts([e]).then(()=>{LC.clear();fitText(e);render()});addEl(e);openInspector('text')}
function newShape(kind){const d=dims(P);const e={id:uid(),type:kind,op:1,rot:0,w:kind==='line'?d.tw/2:144,h:kind==='line'?2:144,x:0,y:0,fill:'#ff7a59',fillOn:true,stroke:'#111111',sw:kind==='line'?2:0,rad:0};centerIn(e);addEl(e)}
function imageEl(m){return{id:uid(),type:'image',img:m.id,x:0,y:0,w:100,h:100*m.h/m.w,op:1,rot:0,crop:{l:0,t:0,r:0,b:0},rad:0,sw:0,stroke:'#ffffff'}}
function boxOf(kind){const d=dims(P);if(kind==='bleed')return{x:0,y:0,w:d.W,h:d.H};if(kind==='trim')return{x:d.b,y:d.b,w:d.tw,h:d.th};return{x:d.b+d.s,y:d.b+d.s,w:d.tw-2*d.s,h:d.th-2*d.s}}
function fitEl(e,kind,mode){const B=boxOf(kind);
 if(e.type==='image'){const m=IMG.get(e.img);if(!m)return;
  if(mode==='fill'){const ia=m.w/m.h,ba=B.w/B.h;let cr={l:0,t:0,r:0,b:0};if(ia>ba){const f=(1-ba/ia)/2;cr.l=cr.r=f}else{const f=(1-ia/ba)/2;cr.t=cr.b=f}e.crop=cr;e.rot=0;Object.assign(e,{x:B.x,y:B.y,w:B.w,h:B.h});return}
  const cr=e.crop||{l:0,t:0,r:0,b:0};const iw=m.w*(1-cr.l-cr.r),ih=m.h*(1-cr.t-cr.b);const k=Math.min(B.w/iw,B.h/ih);e.w=iw*k;e.h=ih*k;e.rot=0;e.x=B.x+(B.w-e.w)/2;e.y=B.y+(B.h-e.h)/2;return}
 if(e.type==='text'){const T=boxOf(kind==='bleed'?'safe':kind);e.w=T.w;e.rot=0;fitText(e);e.x=T.x;e.y=T.y+(T.h-e.h)/2;return}
 if(false){e.rot=0;fitText(e);e.x=B.x;e.y=B.y+(B.h-e.h)/2;return}
 if(mode==='fill'||e.type!=='line'){Object.assign(e,{x:B.x,y:B.y,w:B.w,h:e.type==='line'?e.h:B.h,rot:0});if(e.type==='line')e.y=B.y+B.h/2-e.h/2}}
function alignEl(e,how,kind){const B=boxOf(kind);const b=aabb(e);const w=b.x2-b.x1,h=b.y2-b.y1;let dx=0,dy=0;
 if(how==='l')dx=B.x-b.x1;if(how==='c')dx=B.x+B.w/2-(b.x1+w/2);if(how==='r')dx=B.x+B.w-b.x2;if(how==='t')dy=B.y-b.y1;if(how==='m')dy=B.y+B.h/2-(b.y1+h/2);if(how==='b')dy=B.y+B.h-b.y2;e.x+=dx;e.y+=dy}
function delSel(){const se=selEl();if(!se)return;act(()=>{page().els=page().els.filter(e=>e.id!==se.id)});sel=null;onSel()}
function dupSel(){const se=selEl();if(!se)return;const c=JSON.parse(JSON.stringify(se));c.id=uid();c.x+=18;c.y+=18;addEl(c)}
function pasteEl(){if(!clip)return;const c=JSON.parse(JSON.stringify(clip));c.id=uid();if(page().els.some(e=>e.x===c.x&&e.y===c.y)){c.x+=18;c.y+=18}addEl(c);toast('Pasted element')}
function order(dir){const se=selEl();if(!se)return;act(()=>{const a=page().els;const i=a.indexOf(se);a.splice(i,1);const j=dir==='front'?a.length:dir==='back'?0:dir==='up'?Math.min(a.length,i+1):Math.max(0,i-1);a.splice(j,0,se)})}

// ============ importing images ============
let pastedImage=false;
async function importFiles(files,opts={}){files=[...files].filter(f=>f.type.startsWith('image/')||/\.(jpe?g|png|webp|gif|bmp|avif)$/i.test(f.name||''));if(!files.length){toast('No images found');return}
 toast(files.length>1?`Importing ${files.length} images…`:'Importing image…');const metas=[];for(const f of files){try{metas.push(await addImageBlob(f,f.name))}catch(e){toast('Could not read '+(f.name||'image'))}}if(!metas.length)return;
 if(opts.replace){const se=selEl();if(se&&se.type==='image'){act(()=>{const m=metas[0];const old={w:se.w,h:se.h,x:se.x,y:se.y};se.img=m.id;se.crop={l:0,t:0,r:0,b:0};const k=Math.min(old.w/m.w,old.h/m.h);se.w=m.w*k;se.h=m.h*k;se.x=old.x+(old.w-se.w)/2;se.y=old.y+(old.h-se.h)/2});refreshInspector()}return}
 if(metas.length===1){const e=imageEl(metas[0]);fitEl(e,'safe','fit');addEl(e);hintDpi(e);return}
 placeMany(metas)}
function hintDpi(e){const d=effDpi(e);if(d<300)toast(`Heads up: this image prints at ~${Math.round(d)} dpi at this size (300 recommended).`)}
function placeMany(metas){let mode='one',fitm='safe';
 const body=document.createElement('div');body.innerHTML=`<p style="margin:0;color:var(--mu)">Placing ${metas.length} images.</p>
 <div class="sec"><h4>Layout</h4><div class="seg" id="pmM"><button data-v="one" class="on">One per page</button><button data-v="grid">All on this page</button></div></div>
 <div class="sec"><h4>Size on page</h4><div class="seg" id="pmF"><button data-v="bleed">Full bleed</button><button data-v="trim">Fit trim</button><button data-v="safe" class="on">Fit safe area</button></div></div>
 <p style="margin:0;font-size:13px;color:var(--mu)" id="pmN"></p>`;
 const upd=()=>{const free=P.pages.length-2-Math.max(cp,2);body.querySelector('#pmN').textContent=mode==='one'?`Starts on ${label(Math.max(cp,0),P.pages.length)}. ${metas.length>Math.max(0,P.pages.length-cp)?'Pages will be added in sets of 4 as needed.':''}`:''};
 body.querySelectorAll('.seg').forEach(sg=>sg.addEventListener('click',ev=>{const b=ev.target.closest('button');if(!b)return;sg.querySelectorAll('button').forEach(x=>x.classList.toggle('on',x===b));if(sg.id==='pmM')mode=b.dataset.v;else fitm=b.dataset.v;upd()}));upd();
 modal('Place images',body,[{t:'Cancel'},{t:'Place',pri:1,f:()=>{act(()=>{
  if(mode==='grid'){const B=boxOf(fitm==='bleed'?'bleed':fitm);const n=metas.length;const cols=Math.ceil(Math.sqrt(n*B.w/B.h));const rows=Math.ceil(n/cols);const gap=fitm==='bleed'?0:9;const cw=(B.w-gap*(cols-1))/cols,ch=(B.h-gap*(rows-1))/rows;
   metas.forEach((m,i)=>{const e=imageEl(m);const c=i%cols,r=Math.floor(i/cols);const k=Math.min(cw/m.w,ch/m.h);e.w=m.w*k;e.h=m.h*k;e.x=B.x+c*(cw+gap)+(cw-e.w)/2;e.y=B.y+r*(ch+gap)+(ch-e.h)/2;page().els.push(e)})}
  else{let i=cp;const inner=cp<P.pages.length-2;let left=0;for(const m of metas){if(inner&&i>=P.pages.length-2)insertPages(P.pages.length-2,4);if(i>=P.pages.length){left++;continue}const e=imageEl(m);fitEl(e,fitm,fitm==='bleed'?'fill':'fit');if(fitm==='bleed')P.pages[i].els.unshift(e);else P.pages[i].els.push(e);i++}if(left)setTimeout(()=>toast(left+' image(s) did not fit after the back cover'),50)}
 },true);sel=null;onSel()}}])}
$('#fImg').addEventListener('change',ev=>{importFiles(ev.target.files);ev.target.value=''});
$('#fRep').addEventListener('change',ev=>{importFiles(ev.target.files,{replace:true});ev.target.value=''});
document.addEventListener('paste',ev=>{if(!P||$('#ed').classList.contains('hide'))return;const items=[...(ev.clipboardData?.items||[])];const files=items.filter(i=>i.kind==='file'&&i.type.startsWith('image/')).map(i=>i.getAsFile()).filter(Boolean);
 if(files.length){ev.preventDefault();pastedImage=true;closeModal();importFiles(files);return}
 const html=ev.clipboardData?.getData('text/html')||'';const m=html.match(/src="(data:image\/[^"]+)"/);if(m){ev.preventDefault();pastedImage=true;closeModal();fetch(m[1]).then(r=>r.blob()).then(b=>importFiles([new File([b],'pasted.png',{type:b.type})]));return}
 const t=ev.target;if(t&&t.id==='pastebox'){ev.preventDefault();const txt=ev.clipboardData?.getData('text/plain');if(txt){closeModal();newText();const se=selEl();se.text=txt;fitText(se);changed(false);openInspector('text')}else toast('Clipboard has no image')}});
$('#stage').addEventListener('dragover',ev=>{ev.preventDefault()});$('#stage').addEventListener('drop',ev=>{ev.preventDefault();if(ev.dataTransfer.files.length)importFiles(ev.dataTransfer.files)});
async function pasteFlow(){
 if(NATIVE){try{const r=JSON.parse(FolioNative.readClipboard());
  if(r.type==='image'){const b=await (await fetch(r.url)).blob();importFiles([new File([b],'pasted',{type:b.type||'image/png'})]);return}
  if(r.type==='text'){newText();const se=selEl();se.text=r.text;fitText(se);changed(false);openInspector('text');return}
  if(clip){pasteEl();return}toast('Clipboard is empty — copy an image first');return}catch(e){}}
 try{if(navigator.clipboard&&navigator.clipboard.read){const items=await navigator.clipboard.read();for(const it of items){const ty=it.types.find(t=>t.startsWith('image/'));if(ty){const b=await it.getType(ty);importFiles([new File([b],'pasted',{type:ty})]);return}}}}catch(e){}
 const body=document.createElement('div');body.innerHTML=`<div id="pastebox" contenteditable="true">Long-press here and tap <b>&nbsp;Paste&nbsp;</b><br><small>or press Ctrl/Cmd + V</small></div>`+(clip?`<button class="btn" id="pbEl" style="width:100%">Paste copied element</button>`:'');
 modal('Paste',body,[{t:'Close'}]);setTimeout(()=>{const pb=$('#pastebox');pb&&pb.focus();const b=$('#pbEl');b&&b.addEventListener('click',()=>{closeModal();pasteEl()})},50)}

// ============ pages ============
function newPage(){return{id:uid(),bg:'#ffffff',els:[]}}
function insertPages(at,n){for(let k=0;k<n;k++)P.pages.splice(at,0,newPage())}
function goPage(i){i=clamp(i,0,P.pages.length-1);if(i===cp)return;cp=i;sel=null;onSel();highlightStrip();if(S.spread)fit();render();if(sheetMode==='page'||sheetMode==='layers')openInspector(sheetMode)}
function countNote(){const n=P.pages.length;return n%4===0&&n>=8?`${n} pages · ready for saddle stitch`:`${n} pages · ${n<8?'needs at least 8':'add '+(4-n%4)+' more to reach a multiple of 4'}`}

// ============ thumbnails / strip ============
const thumbCache=new Map();let thT=0;
function thumbsSoon(){clearTimeout(thT);thT=setTimeout(drawThumbs,250)}
function drawThumb(cnv,i,hpx){const d=dims(P);const h=hpx,w=Math.round(h*d.tw/d.th);const r=Math.min(2,window.devicePixelRatio||1);cnv.width=w*r;cnv.height=h*r;cnv.style.width=w+'px';cnv.style.height=h+'px';const c=cnv.getContext('2d');const k=w*r/d.tw;c.setTransform(k,0,0,k,-d.b*k,-d.b*k);drawPage(c,P.pages[i],i,{scale:k})}
function drawThumbs(){if(!P)return;document.querySelectorAll('#strip canvas[data-i]').forEach(cnv=>{const i=+cnv.dataset.i;const pg=P.pages[i];if(!pg)return;const key=JSON.stringify(pg)+'|'+i+'|'+JSON.stringify(P.pn)+P.pages.length;if(cnv._k===key)return;cnv._k=key;drawThumb(cnv,i,64)})}
function groups(n){const g=[[0]];for(let i=1;i<n-1;i+=2)g.push(i+1<n-1?[i,i+1]:[i]);if(n>1)g.push([n-1]);return g}
function buildStrip(){const n=P.pages.length;const st=$('#strip');st.innerHTML='';$('#ttls').textContent=`${n} pages · ${SIZES[P.size].label.split(' (')[0]}`;$('#ttls').style.color=n%4===0&&n>=8?'':'var(--warn)';
 for(const g of groups(n)){const gd=document.createElement('div');gd.className='sg';for(const i of g){const b=document.createElement('button');b.className='pt';b.dataset.i=i;b.innerHTML=`<canvas data-i="${i}"></canvas><span>${shortLabel(i,n)}</span>`;b.title=label(i,n);b.addEventListener('click',()=>{if(i===cp)openInspector('page');else goPage(i)});gd.appendChild(b)}st.appendChild(gd)}
 const add=document.createElement('button');add.className='pt';add.innerHTML='<div class="addbox"><svg class="ic" viewBox="0 0 24 24"><path d="M12 5v14M5 12h14"/></svg></div><span>+4 pages</span>';add.addEventListener('click',()=>{act(()=>insertPages(P.pages.length-2,4),true);toast('Added 4 pages before the inside back cover')});st.appendChild(add);
 highlightStrip();drawThumbs()}
function highlightStrip(){document.querySelectorAll('#strip .pt').forEach(b=>{const on=+b.dataset.i===cp&&b.dataset.i!==undefined;b.classList.toggle('cur',on);if(on)b.scrollIntoView({block:'nearest',inline:'nearest'})})}

// ============ UI helpers ============
let toastT=0;function toast(t){const el=$('#toast');el.textContent=t;el.classList.remove('hide');clearTimeout(toastT);toastT=setTimeout(()=>el.classList.add('hide'),2800)}
function modal(title,body,actions){$('#mt').textContent=title;const mb=$('#mbody');mb.innerHTML='';if(typeof body==='string')mb.innerHTML=body;else mb.appendChild(body);if(typeof body!=='string'&&!body.className)body.className='stk';const ma=$('#mact');ma.innerHTML='';for(const a of actions||[]){const b=document.createElement('button');b.className='btn'+(a.pri?' pri':'')+(a.dan?' dan':'');b.textContent=a.t;b.addEventListener('click',async()=>{if(a.f){const r=await a.f();if(r===false)return}if(!a.keep)closeModal()});ma.appendChild(b)}$('#mod').classList.remove('hide')}
function closeModal(){$('#mod').classList.add('hide');$('#mbox').style.width=''}
$('#mod').addEventListener('pointerdown',ev=>{if(ev.target.id==='mod'&&!$('#mod').dataset.lock)closeModal()});
function ask(title,text,okT,dan){return new Promise(res=>{modal(title,`<p style="margin:0">${esc(text)}</p>`,[{t:'Cancel',f:()=>res(false)},{t:okT||'OK',pri:!dan,dan,f:()=>res(true)}])})}
function promptText(title,val){return new Promise(res=>{const b=document.createElement('div');b.innerHTML=`<input type="text" id="pt">`;b.querySelector('input').value=val||'';modal(title,b,[{t:'Cancel',f:()=>res(null)},{t:'Save',pri:1,f:()=>res($('#pt').value.trim())}]);setTimeout(()=>{$('#pt').focus();$('#pt').select()},50)})}
const IC={al:'<path d="M4 4v16M8 8h10M8 16h6"/>',ac:'<path d="M12 4v16M6 8h12M8 16h8"/>',ar:'<path d="M20 4v16M6 8h10M10 16h6"/>',at:'<path d="M4 4h16M8 8v10M16 8v6"/>',am:'<path d="M4 12h16M8 6v12M16 8v8"/>',ab:'<path d="M4 20h16M8 6v10M16 10v6"/>'};
const svg=p=>`<svg class="ic" viewBox="0 0 24 24">${p}</svg>`;

// unit conversions (display relative to trim)
const U=()=>S.units==='mm'?{k:25.4/72,s:'mm',st:.5}:{k:1/72,s:'in',st:.01};
const fmt=v=>{const u=U();return +(v*u.k).toFixed(S.units==='mm'?1:3)};

// ============ inspector ============
let sheetMode=null;
function openSheet(t){$('#sht').textContent=t;$('#sheet').classList.add('open');if(innerWidth>=900)$('#ed').classList.add('wide');setTimeout(()=>{resize();if(innerWidth<900)ensureVisible();render()},240)}
function ensureVisible(){const se=selEl();if(!se)return;const v=views().find(q=>q.i===cp)||views()[0];const b=aabb(se);const sh=$('#sheet').getBoundingClientRect();const st=$('#stage').getBoundingClientRect();const avail=sh.top-st.top;if(avail<120)return;
 const top=toScr(b.x1,b.y1,v),bot=toScr(b.x2,b.y2,v);const h=bot.y-top.y;if(h>avail-20){const k=(avail-40)/(h/S.zoom);const cxs=(top.x+bot.x)/2;const wx=(cxs-S.px)/S.zoom;S.zoom=Math.min(S.zoom,k);S.px=cxs-wx*S.zoom}
 const t2=toScr(b.x1,b.y1,v),b2=toScr(b.x2,b.y2,v);const mid=(t2.y+b2.y)/2;S.py+=avail/2-mid}
function closeSheet(){$('#sheet').classList.remove('open');$('#ed').classList.remove('wide');sheetMode=null;setTimeout(()=>{resize();render()},240)}
$('#shx').addEventListener('click',closeSheet);
function openInspectorIfOpen(){if(sheetMode)openInspector(sheetMode==='text'||sheetMode==='el'?(selEl()?sheetMode:null):sheetMode)}
function refreshInspector(){if(sheetMode&&!$('#shb').contains(document.activeElement))openInspector(sheetMode)}
function onSel(){const se=selEl();buildCtx();if(se&&sheetMode==='page')closeSheet();if(sheetMode==='el'||sheetMode==='text'){if(se)openInspector(se.type==='text'&&sheetMode==='text'?'text':'el');else closeSheet()}if(sheetMode==='layers')openInspector('layers');render()}
function buildCtx(){const se=selEl();const c=$('#ctx');if(!se||S.preview){c.classList.add('hide');return}c.classList.remove('hide');
 const B=[];if(se.type==='text')B.push(['Edit text',()=>openInspector('text')]);if(se.type==='image')B.push(['Replace',()=>$('#fRep').click()]);if(se.type==='draw')B.push(['Edit drawing',()=>openDraw(se)]);
 B.push(['Style',()=>openInspector('el')],['Fill page',()=>act(()=>fitEl(se,'bleed','fill'))],['Fit safe',()=>act(()=>fitEl(se,'safe','fit'))],['Center',()=>act(()=>{alignEl(se,'c','trim');alignEl(se,'m','trim')})],['Duplicate',dupSel],['Copy',()=>{clip=JSON.parse(JSON.stringify(se));toast('Copied — use Paste on any page')}],[se.locked?'Unlock':'Lock',()=>act(()=>{se.locked=!se.locked;buildCtx()})],['Delete',delSel,'dan']);
 c.innerHTML='';for(const [t,f,cl] of B){const b=document.createElement('button');b.textContent=t;if(cl)b.className=cl;b.addEventListener('click',()=>{f();buildCtx();refreshInspector()});c.appendChild(b)}}

function H(html){const d=document.createElement('div');d.className='sec';d.innerHTML=html;return d}
function slider(lbl,min,max,step,get,set,suffix=''){const d=document.createElement('div');d.className='sl';d.innerHTML=`<span>${lbl}</span><input type="range" min="${min}" max="${max}" step="${step}"><output></output>`;const r=d.querySelector('input'),o=d.querySelector('output');const upd=()=>{o.textContent=(+(+get()).toFixed(2))+suffix};r.value=get();upd();r.addEventListener('input',()=>{live(()=>set(+r.value));upd()});r.addEventListener('change',flush);return d}
function colorRow(get,set){const d=document.createElement('div');d.className='row nf';const ci=document.createElement('input');ci.type='color';ci.value=get();ci.addEventListener('input',()=>live(()=>set(ci.value)));ci.addEventListener('change',flush);d.appendChild(ci);const sw=document.createElement('div');sw.className='sw';sw.style.flex='1';
 const used=new Set();P.pages.forEach(p=>{used.add(p.bg);p.els.forEach(e=>{e.color&&used.add(e.color);e.fill&&used.add(e.fill)})});const list=[...new Set([...SWATCH,...[...used].filter(Boolean)])].slice(0,20);
 for(const col of list){const b=document.createElement('button');b.style.background=col;b.title=col;b.addEventListener('click',()=>{act(()=>set(col));ci.value=col});sw.appendChild(b)}d.appendChild(sw);return d}
function seg(opts,get,set){const d=document.createElement('div');d.className='seg';for(const [v,t] of opts){const b=document.createElement('button');b.innerHTML=t;b.classList.toggle('on',get()===v);b.addEventListener('click',()=>{act(()=>set(v));d.querySelectorAll('button').forEach(x=>x.classList.remove('on'));b.classList.add('on')});d.appendChild(b)}return d}
function toggleTile(t,get,set){const b=document.createElement('button');b.className='tile';const upd=()=>{b.style.color=get()?'var(--ac)':'';b.style.borderColor=get()?'var(--ac)':''};b.innerHTML=t;upd();b.addEventListener('click',()=>{act(()=>set(!get()));upd()});return b}
function tile(t,f){const b=document.createElement('button');b.className='tile';b.innerHTML=t;b.addEventListener('click',f);return b}
function numIn(lbl,get,set){const l=document.createElement('label');l.className='f';l.innerHTML=`<span>${lbl}</span><input type="number" step="any">`;const i=l.querySelector('input');i.value=get();i.addEventListener('input',()=>{if(i.value!==''&&isFinite(+i.value))live(()=>set(+i.value))});i.addEventListener('change',()=>{flush()});return l}
let alignRef='safe';

function openInspector(mode){const se=selEl();if(!mode)mode=se?'el':'page';if((mode==='el'||mode==='text')&&!se)mode='page';sheetMode=mode;const b=$('#shb');const keepScroll=b.scrollTop;b.innerHTML='';const n=P.pages.length;const d=dims(P);
 if(mode==='page'){openSheet(label(cp,n));const pg=page();
  b.appendChild(H(`<h4>Page background</h4>`)).appendChild(colorRow(()=>pg.bg||'#ffffff',v=>pg.bg=v));
  const s2=H(`<h4>Pages</h4><p style="margin:0;font-size:13px;color:${n%4===0&&n>=8?'var(--ok)':'var(--warn)'}">${countNote()}</p>`);const g=document.createElement('div');g.className='g2';
  g.append(tile('Add 4 pages',()=>{act(()=>insertPages(n-2,4),true);openInspector('page')}),tile('Insert page after',()=>{act(()=>insertPages(cp+1,1),true);goPage(cp+1)}),tile('Duplicate page',()=>{act(()=>{const c=JSON.parse(JSON.stringify(page()));c.id=uid();c.els.forEach(e=>e.id=uid());P.pages.splice(cp+1,0,c)},true);goPage(cp+1)}),tile('Clear page',async()=>{if(await ask('Clear page','Remove everything on '+label(cp,n)+'?','Clear',1)){act(()=>{page().els=[]});sel=null;onSel()}}),
   tile('◀ Move earlier',()=>{if(cp===0)return;act(()=>{const [p]=P.pages.splice(cp,1);P.pages.splice(cp-1,0,p)},true);cp--;highlightStrip();openInspector('page')}),tile('Move later ▶',()=>{if(cp>=n-1)return;act(()=>{const [p]=P.pages.splice(cp,1);P.pages.splice(cp+1,0,p)},true);cp++;highlightStrip();openInspector('page')}),
   tile('<span style="color:var(--err)">Delete page</span>',async()=>{if(n<=1)return;if(await ask('Delete page','Delete '+label(cp,n)+'? Remember the final count must be a multiple of 4.','Delete',1)){act(()=>{P.pages.splice(cp,1)},true);cp=clamp(cp,0,P.pages.length-1);sel=null;onSel();openInspector('page')}}),
   tile('Delete 4 pages here',async()=>{if(n<12){toast('Keep at least 8 pages');return}const st=clamp(cp,2,n-6);if(await ask('Delete 4 pages',`Delete ${label(st,n)} – ${label(st+3,n)}?`,'Delete',1)){act(()=>P.pages.splice(st,4),true);cp=clamp(st,0,P.pages.length-1);sel=null;onSel();openInspector('page')}}));
  s2.appendChild(g);b.appendChild(s2);
  b.appendChild(H(`<h4>Covers & order</h4><p style="margin:0;font-size:13px;color:var(--mu);line-height:1.5">Page 1 of the file is the front cover, page 2 the inside front cover, the second-last is the inside back cover and the last is the back cover. Inside covers can stay blank but must be included. Page 1 of the interior sits on the right, facing the inside front cover.</p>`))}
 else if(mode==='layers'){openSheet('Layers · '+label(cp,n));const pg=page();if(!pg.els.length)b.appendChild(H('<p style="margin:0;color:var(--mu)">Nothing on this page yet. Add an image, text or shape below.</p>'));
  [...pg.els].reverse().forEach(e=>{const r=document.createElement('div');r.className='li'+(e.id===sel?' on':'');const nm=e.type==='text'?'“'+(e.text||'').slice(0,30)+'”':e.type==='image'?'Image':e.type==='draw'?'Drawing':e.type==='rect'?'Rectangle':e.type==='ellipse'?'Ellipse':'Line';
   r.innerHTML=`<span></span><button class="ib" data-a="up" title="Forward">${svg('<path d="m6 15 6-6 6 6"/>')}</button><button class="ib" data-a="dn" title="Backward">${svg('<path d="m6 9 6 6 6-6"/>')}</button><button class="ib" data-a="hide" title="Show/hide">${svg(e.hidden?'<path d="M3 3l18 18M10.6 6.1A10 10 0 0 1 22 12s-1.3 2.3-3.6 4.3M6.6 6.6C3.7 8.4 2 12 2 12s4 7 10 7c1.8 0 3.4-.5 4.8-1.3"/>':'<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>')}</button><button class="ib" data-a="lock" title="Lock">${svg(e.locked?'<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>':'<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 7.5-2"/>')}</button>`;
   r.querySelector('span').textContent=nm;r.querySelector('span').addEventListener('click',()=>{sel=e.id;buildCtx();render();openInspector('layers')});
   r.querySelectorAll('button').forEach(x=>x.addEventListener('click',()=>{const a=x.dataset.a;sel=e.id;if(a==='up')order('up');if(a==='dn')order('down');if(a==='hide')act(()=>e.hidden=!e.hidden);if(a==='lock')act(()=>e.locked=!e.locked);buildCtx();openInspector('layers')}));b.appendChild(r)})}
 else if(mode==='text'){openSheet('Text');const e=se;
  const s=H(`<h4>Text</h4>`);const ta=document.createElement('textarea');ta.value=e.text;ta.addEventListener('input',()=>live(()=>{e.text=ta.value;fitText(e)}));s.appendChild(ta);b.appendChild(s);setTimeout(()=>{if(innerWidth>=900)ta.focus()},260);
  textControls(b,e)}
 else{const e=se;openSheet(e.type==='text'?'Text style':e.type==='image'?'Image':e.type==='draw'?'Drawing':'Shape');
  if(e.type==='draw'){const s=H('<h4>Drawing</h4>');const g=document.createElement('div');g.className='g2';g.append(tile('Edit drawing',()=>openDraw(e)),tile('Recolour…',()=>recolourDraw(e)));s.appendChild(g);b.appendChild(s)}
  if(e.type==='text'){const s=H(`<h4>Text</h4>`);const ta=document.createElement('textarea');ta.value=e.text;ta.style.minHeight='60px';ta.addEventListener('input',()=>live(()=>{e.text=ta.value;fitText(e)}));s.appendChild(ta);b.appendChild(s);textControls(b,e)}
  if(e.type==='image'){const m=IMG.get(e.img);const dpi=Math.round(effDpi(e));const col=dpi>=300?'var(--ok)':dpi>=200?'var(--warn)':'var(--err)';
   const s=H(`<h4>Print resolution</h4><div class="row nf" style="gap:10px"><span class="dot" style="background:${col};margin:0"></span><span><b>${dpi} dpi</b> at this size${m?` · ${m.w}×${m.h}px`:''}</span></div><p style="margin:0;font-size:12px;color:var(--mu)">300 dpi recommended. Max size for 300 dpi: ${m?fmt(m.w*(1-(e.crop?.l||0)-(e.crop?.r||0))/300*72)+' × '+fmt(m.h*(1-(e.crop?.t||0)-(e.crop?.b||0))/300*72)+' '+U().s:'—'}</p>`);b.appendChild(s);
   const f=H('<h4>Fit</h4>');const g=document.createElement('div');g.className='g2';g.append(tile('Fill bleed (crop)',()=>{act(()=>fitEl(e,'bleed','fill'));openInspector('el')}),tile('Fill trim (crop)',()=>{act(()=>fitEl(e,'trim','fill'));openInspector('el')}),tile('Fit in trim',()=>{act(()=>fitEl(e,'trim','fit'));openInspector('el')}),tile('Fit in safe area',()=>{act(()=>fitEl(e,'safe','fit'));openInspector('el')}),tile('Fill safe area (crop)',()=>{act(()=>fitEl(e,'safe','fill'));openInspector('el')}),tile('Replace image',()=>$('#fRep').click()));f.appendChild(g);b.appendChild(f);
   const c=H('<h4>Crop</h4>');e.crop=e.crop||{l:0,t:0,r:0,b:0};
   const cropS=(lab,k)=>slider(lab,0,.9,.005,()=>e.crop[k],v=>{const o=k==='l'?'r':k==='r'?'l':k==='t'?'b':'t';v=Math.min(v,.95-e.crop[o]);const m2=IMG.get(e.img);const old=e.crop[k];const span0=(k==='l'||k==='r')?1-e.crop.l-e.crop.r:1-e.crop.t-e.crop.b;e.crop[k]=v;const span1=(k==='l'||k==='r')?1-e.crop.l-e.crop.r:1-e.crop.t-e.crop.b;
     if(k==='l'||k==='r'){const nw=e.w*span1/span0;if(k==='l')e.x+=e.w-nw;e.w=nw}else{const nh=e.h*span1/span0;if(k==='t')e.y+=e.h-nh;e.h=nh}},'');
   c.append(cropS('Left','l'),cropS('Right','r'),cropS('Top','t'),cropS('Bottom','b'));const cr=tile('Reset crop',()=>{act(()=>{const m2=IMG.get(e.img);const cr0=e.crop;const sx=e.w/(1-cr0.l-cr0.r),sy=e.h/(1-cr0.t-cr0.b);e.x-=cr0.l*sx;e.y-=cr0.t*sy;e.w=sx;e.h=sy;e.crop={l:0,t:0,r:0,b:0}});openInspector('el')});c.appendChild(cr);b.appendChild(c);
   const st=H('<h4>Frame</h4>');st.append(slider('Corner radius',0,144,1,()=>e.rad||0,v=>e.rad=v,'pt'),slider('Border',0,24,.25,()=>e.sw||0,v=>e.sw=v,'pt'));st.appendChild(colorRow(()=>e.stroke||'#ffffff',v=>e.stroke=v));b.appendChild(st)}
  if(e.type==='rect'||e.type==='ellipse'||e.type==='line'){const s=H(`<h4>${e.type==='line'?'Line':'Fill'}</h4>`);
   if(e.type!=='line'){const row=document.createElement('div');row.className='g2';row.appendChild(toggleTile('Fill on',()=>e.fillOn!==false,v=>e.fillOn=v));row.appendChild(toggleTile('Keep proportions',()=>!!e.keepAR,v=>e.keepAR=v));s.appendChild(row);s.appendChild(colorRow(()=>e.fill||'#000000',v=>e.fill=v))}
   b.appendChild(s);const s2=H(`<h4>Stroke</h4>`);s2.appendChild(slider('Width',0,36,.25,()=>e.sw||0,v=>{e.sw=v;if(e.type==='line')e.h=Math.max(v,1)},'pt'));s2.appendChild(colorRow(()=>e.stroke||'#000000',v=>e.stroke=v));
   if(e.type==='rect')s2.appendChild(slider('Corner radius',0,144,1,()=>e.rad||0,v=>e.rad=v,'pt'));
   if(e.type==='line'){const r=document.createElement('div');r.className='g2';r.append(toggleTile('Dashed',()=>!!e.dash,v=>e.dash=v),toggleTile('Round caps',()=>e.cap==='round',v=>e.cap=v?'round':'butt'));s2.appendChild(r)}
   b.appendChild(s2)}
  // align
  const a=H(`<h4>Align to</h4>`);a.appendChild(seg([['safe','Safe area'],['trim','Trim'],['bleed','Bleed edge']],()=>alignRef,v=>alignRef=v));const ag=document.createElement('div');ag.className='g3';for(const [k,ic] of [['l','al'],['c','ac'],['r','ar'],['t','at'],['m','am'],['b','ab']])ag.appendChild(tile(svg(IC[ic]),()=>{act(()=>alignEl(e,k,alignRef));refreshInspector()}));a.appendChild(ag);b.appendChild(a);
  // position
  const u=U();const p=H(`<h4>Position & size (${u.s}, from trim edge)</h4>`);const g=document.createElement('div');g.className='g2';
  g.append(numIn('X',()=>fmt(e.x-d.b),v=>e.x=v/u.k+d.b),numIn('Y',()=>fmt(e.y-d.b),v=>e.y=v/u.k+d.b),numIn('Width',()=>fmt(e.w),v=>{const nw=Math.max(1,v/u.k);if(e.type==='image'||e.keepAR)e.h*=nw/e.w;e.w=nw;fitText(e)}),numIn(e.type==='text'?'Height (auto)':'Height',()=>fmt(e.h),v=>{if(e.type==='text')return;const nh=Math.max(.25,v/u.k);if(e.type==='image'||e.keepAR)e.w*=nh/e.h;e.h=nh}));p.appendChild(g);
  p.appendChild(slider('Rotation',-180,180,.5,()=>e.rot||0,v=>e.rot=v,'°'));p.appendChild(slider('Opacity',0,1,.01,()=>e.op??1,v=>e.op=v));
  const fl=document.createElement('div');fl.className='g2';fl.append(toggleTile('Flip horizontal',()=>!!e.fx,v=>e.fx=v),toggleTile('Flip vertical',()=>!!e.fy,v=>e.fy=v));p.appendChild(fl);b.appendChild(p);
  const ar=H('<h4>Arrange</h4>');const ag2=document.createElement('div');ag2.className='g4';ag2.append(tile('Front',()=>order('front')),tile('Forward',()=>order('up')),tile('Backward',()=>order('down')),tile('Back',()=>order('back')));ar.appendChild(ag2);
  const ag3=document.createElement('div');ag3.className='g3';ag3.append(tile('Duplicate',dupSel),toggleTile(e.locked?'Locked':'Lock',()=>!!e.locked,v=>{e.locked=v;buildCtx()}),tile('<span style="color:var(--err)">Delete</span>',delSel));ar.appendChild(ag3);
  const cpA=tile('Copy to every interior page',async()=>{if(await ask('Copy to all interior pages','Place a copy of this element on every interior page?','Copy')){act(()=>{for(let i=2;i<P.pages.length-2;i++){if(i===cp)continue;const c=JSON.parse(JSON.stringify(e));c.id=uid();P.pages[i].els.push(c)}});toast('Copied to interior pages')}});ar.appendChild(cpA);b.appendChild(ar)}
 b.scrollTop=keepScroll}
function textControls(b,e){
 const f=H('<h4>Font</h4>');const fb=document.createElement('button');fb.className='tile';fb.style.justifyContent='space-between';fb.style.padding='0 12px';fb.innerHTML=`<span style="font-family:${esc(fam(e.font))};font-size:17px"></span><span style="color:var(--mu)">Change ▸</span>`;fb.firstChild.textContent=e.font;fb.addEventListener('click',()=>fontPicker(e));f.appendChild(fb);
 f.appendChild(slider('Size',4,300,.5,()=>e.size,v=>{e.size=v;fitText(e)},'pt'));
 const wsel=document.createElement('select');for(const [v,t] of [[100,'Thin'],[200,'Extra light'],[300,'Light'],[400,'Regular'],[500,'Medium'],[600,'Semibold'],[700,'Bold'],[800,'Extra bold'],[900,'Black']]){const o=document.createElement('option');o.value=v;o.textContent=t+' '+v;wsel.appendChild(o)}wsel.value=e.weight||400;wsel.addEventListener('change',()=>{act(()=>{e.weight=+wsel.value});ensureFonts([e]).then(()=>{LC.clear();fitText(e);render()})});
 const r=document.createElement('div');r.className='g4';r.append(toggleTile('<b>B</b>',()=>(e.weight||400)>=600,v=>{e.weight=v?700:400;wsel.value=e.weight;ensureFonts([e]).then(()=>{LC.clear();render()})}),toggleTile('<i>I</i>',()=>!!e.italic,v=>{e.italic=v;ensureFonts([e])}),toggleTile('<u>U</u>',()=>!!e.ul,v=>e.ul=v),toggleTile('<s>S</s>',()=>!!e.st,v=>e.st=v));f.append(wsel,r);b.appendChild(f);
 const a=H('<h4>Paragraph</h4>');a.appendChild(seg([['left',svg('<path d="M4 6h16M4 10h10M4 14h16M4 18h10"/>')],['center',svg('<path d="M4 6h16M7 10h10M4 14h16M7 18h10"/>')],['right',svg('<path d="M4 6h16M10 10h10M4 14h16M10 18h10"/>')],['justify',svg('<path d="M4 6h16M4 10h16M4 14h16M4 18h16"/>')]],()=>e.align,v=>e.align=v));
 a.appendChild(slider('Line height',.7,3,.01,()=>e.lh||1.2,v=>{e.lh=v;fitText(e)},'×'));a.appendChild(slider('Letter spacing',-5,40,.1,()=>e.ls||0,v=>{e.ls=v;fitText(e)},'pt'));
 a.appendChild(seg([['none','Aa'],['upper','AA'],['lower','aa'],['title','Title']],()=>e.case||'none',v=>{e.case=v;fitText(e)}));b.appendChild(a);
 const c=H('<h4>Colour</h4>');c.appendChild(colorRow(()=>e.color,v=>e.color=v));b.appendChild(c);
 const o=H('<h4>Outline</h4>');o.appendChild(slider('Width',0,10,.25,()=>e.sw||0,v=>e.sw=v,'pt'));o.appendChild(colorRow(()=>e.stroke||'#ffffff',v=>e.stroke=v));b.appendChild(o);
 const bg=H('<h4>Highlight box</h4>');bg.appendChild(toggleTile('Background behind text',()=>!!e.bgOn,v=>{e.bgOn=v;if(v&&e.pad==null)e.pad=6;if(!e.bg)e.bg='#ffffff';fitText(e)}));bg.appendChild(slider('Padding',0,48,.5,()=>e.pad||0,v=>{e.pad=v;fitText(e)},'pt'));bg.appendChild(slider('Radius',0,48,.5,()=>e.bgRad||0,v=>e.bgRad=v,'pt'));bg.appendChild(colorRow(()=>e.bg||'#ffffff',v=>e.bg=v));b.appendChild(bg);
 const sh=H('<h4>Shadow</h4>');sh.appendChild(toggleTile('Drop shadow',()=>!!e.shOn,v=>e.shOn=v));sh.appendChild(slider('Blur',0,30,.5,()=>e.shBlur??4,v=>e.shBlur=v,'pt'));sh.appendChild(slider('Offset X',-20,20,.5,()=>e.shX||0,v=>e.shX=v,'pt'));sh.appendChild(slider('Offset Y',-20,20,.5,()=>e.shY??2,v=>e.shY=v,'pt'));sh.appendChild(colorRow(()=>(e.shColor||'#000000').slice(0,7),v=>e.shColor=v+'99'));b.appendChild(sh);
 const sm=(e.size<6||(e.sw>0&&e.sw<MIN_LINE));if(sm)b.appendChild(H(`<p style="margin:0;color:var(--warn);font-size:13px">Very fine text or outlines may not print cleanly (minimum line weight is 0.25 pt).</p>`))}
function fontPicker(e){const all=[...customFonts,...G_FONTS,...SYS_FONTS];const body=document.createElement('div');body.innerHTML=`<input type="text" placeholder="Search fonts" id="fq"><div class="fontlist" id="fl"></div><button class="btn" id="fimp">Import a font file (.ttf / .otf)</button>`;
 const sample=(e.text||'Aa').split('\n')[0].slice(0,24)||'Aa';
 const fill=q=>{const fl=body.querySelector('#fl');fl.innerHTML='';for(const f of all.filter(x=>x.toLowerCase().includes(q.toLowerCase()))){const b=document.createElement('button');b.style.fontFamily=fam(f);b.textContent=sample;const s=document.createElement('small');s.textContent=f+(customFonts.has(f)?' · imported':SYS_FONTS.includes(f)?' · device font':'');b.appendChild(s);b.classList.toggle('on',f===e.font);b.addEventListener('click',()=>{act(()=>{e.font=f;fitText(e)});ensureFonts([e]).then(()=>{LC.clear();fitText(e);render();thumbsSoon()});closeModal();openInspector(sheetMode)});fl.appendChild(b)}};
 fill('');body.querySelector('#fq').addEventListener('input',ev=>fill(ev.target.value));body.querySelector('#fimp').addEventListener('click',()=>{fontTarget=e;$('#fFont').click()});
 modal('Font',body,[{t:'Close'}])}
let fontTarget=null;
$('#fFont').addEventListener('change',async ev=>{const f=ev.target.files[0];ev.target.value='';if(!f)return;const name=f.name.replace(/\.[^.]+$/,'').replace(/[^\w\s-]/g,'').trim()||'Custom font';try{const ff=new FontFace(name,await f.arrayBuffer());await ff.load();document.fonts.add(ff);customFonts.add(name);await dbPut('fonts',{name,blob:f});toast('Added font: '+name);if(fontTarget&&findEl(fontTarget.id)){const e=fontTarget;act(()=>{e.font=name;fitText(e)});closeModal();openInspector(sheetMode)}}catch(e){toast('That font file could not be loaded')}});

// ============ menus ============
function viewMenu(){const body=document.createElement('div');const items=[['spread','Two-page spread view','See facing pages together, like the printed booklet'],['guides','Bleed, trim & safe guides','Red = trim line and bleed area, blue dashed = safe area'],['snap','Snapping','Snap to edges, centres, guides and other items'],['grid','Grid (0.25″)','Show a grid and snap to it']];
 for(const [k,t,s] of items){const r=document.createElement('button');r.className='iss';r.innerHTML=`<span style="flex:1"><b style="font-weight:600">${t}</b><br><small style="color:var(--mu)">${s}</small></span><span class="swc${S[k]?' on':''}"></span>`;r.addEventListener('click',()=>{S[k]=!S[k];saveView();if(k==='spread')fit();render();viewMenu()});body.appendChild(r)}
 const u=document.createElement('div');u.className='sec';u.innerHTML='<h4>Units</h4>';u.appendChild(seg([['in','Inches'],['mm','Millimetres']],()=>S.units,v=>{S.units=v;saveView();openInspectorIfOpen()}));body.appendChild(u);
 const g=document.createElement('div');g.className='g2';g.append(tile('All pages overview',()=>{closeModal();overview()}),tile('Page numbers…',()=>{closeModal();pageNums()}),tile('Booklet settings…',()=>{closeModal();projSettings()}),tile('Back up project',()=>{closeModal();backup(P)}),tile('Import font file',()=>{fontTarget=null;$('#fFont').click()}),tile('Export check',()=>{closeModal();exportFlow()}));body.appendChild(g);
 modal('View & tools',body,[{t:'Done',pri:1}])}
function pageNums(){P.pn=P.pn||{on:false,pos:'bottom',align:'outside',font:'Inter',size:9,weight:400,color:'#333333'};const pn=P.pn;const body=document.createElement('div');
 body.appendChild(toggleTile('Show page numbers on interior pages',()=>!!pn.on,v=>pn.on=v));
 const s=document.createElement('div');s.className='sec';s.innerHTML='<h4>Position</h4>';s.appendChild(seg([['bottom','Bottom'],['top','Top']],()=>pn.pos,v=>pn.pos=v));s.appendChild(seg([['outside','Outside corner'],['center','Centre'],['inside','Inside corner']],()=>pn.align,v=>pn.align=v));body.appendChild(s);
 const t=document.createElement('div');t.className='sec';t.innerHTML='<h4>Style</h4>';const fsel=document.createElement('select');for(const f of [...customFonts,...G_FONTS,...SYS_FONTS]){const o=document.createElement('option');o.value=f;o.textContent=f;fsel.appendChild(o)}fsel.value=pn.font;fsel.addEventListener('change',()=>{act(()=>pn.font=fsel.value);ensureFonts([pnStyle()]).then(()=>{LC.clear();render();thumbsSoon()})});t.appendChild(fsel);
 t.appendChild(slider('Size',5,24,.5,()=>pn.size,v=>pn.size=v,'pt'));t.appendChild(colorRow(()=>pn.color,v=>pn.color=v));body.appendChild(t);
 body.appendChild(H('<p style="margin:0;font-size:13px;color:var(--mu)">Numbers start at 1 on the first interior page (right-hand side) and are placed inside the safe area. Covers are never numbered.</p>'));
 modal('Page numbers',body,[{t:'Done',f:()=>{changed(false)}}]);ensureFonts([pnStyle()])}
function projSettings(){const body=document.createElement('div');let size=P.size,safe=P.safe;
 body.innerHTML=`<label class="f"><span>Trim size</span><select id="psz">${Object.entries(SIZES).map(([k,v])=>`<option value="${k}">${v.label}</option>`).join('')}</select></label>
 <div class="sec"><h4>Safe margin (inside the trim line)</h4><div class="seg" id="psf"><button data-v="0.375">0.375″ · template</button><button data-v="0.25">0.25″</button><button data-v="0.125">0.125″ · minimum</button></div></div>
 <p style="margin:0;font-size:13px;color:var(--mu)">Every page gets 0.125″ bleed on all sides, so an 8.5″ × 11″ booklet is exported at 8.75″ × 11.25″. Changing the size keeps items where they are; you may need to refit them.</p>`;
 body.querySelector('#psz').value=size;body.querySelector('#psz').addEventListener('change',ev=>size=ev.target.value);
 body.querySelectorAll('#psf button').forEach(b=>{b.classList.toggle('on',+b.dataset.v===safe);b.addEventListener('click',()=>{safe=+b.dataset.v;body.querySelectorAll('#psf button').forEach(x=>x.classList.toggle('on',x===b))})});
 modal('Booklet settings',body,[{t:'Cancel'},{t:'Apply',pri:1,f:()=>{act(()=>{P.size=size;P.safe=safe},true);fit()}}])}
function overview(){const body=document.createElement('div');body.className='ov';const n=P.pages.length;
 for(const g of groups(n)){const wrap=document.createElement('div');wrap.style.display='flex';wrap.style.flexDirection='column';wrap.style.alignItems='center';wrap.style.gap='6px';const gd=document.createElement('div');gd.className='sg';for(const i of g){const c=document.createElement('canvas');c.style.cursor='pointer';c.style.background='#fff';drawThumb(c,i,110);c.addEventListener('click',()=>{closeModal();goPage(i)});gd.appendChild(c)}const t=document.createElement('small');t.style.color='var(--mu)';t.textContent=g.map(i=>label(i,n)).join(' · ');wrap.append(gd,t);body.appendChild(wrap)}
 $('#mbox').style.width='min(900px,100%)';modal('All pages · '+countNote(),body,[{t:'Close',f:()=>{$('#mbox').style.width=''}}])}

// ============ preflight & export ============
function effDpi(e){const m=IMG.get(e.img);if(!m)return 0;const cr=e.crop||{l:0,t:0,r:0,b:0};return Math.min(m.w*(1-cr.l-cr.r)/(e.w/72),m.h*(1-cr.t-cr.b)/(e.h/72))}
function preflight(){const d=dims(P);const n=P.pages.length;const out=[];const blank=[];
 if(n%4!==0||n<8)out.push({lv:'err',t:`Page count is ${n}. Saddle-stitch booklets need a multiple of 4 (at least 8), including the 4 cover pages.`});
 P.pages.forEach((pg,i)=>{const L=label(i,n);
  if(!pg.els.length&&(pg.bg||'#ffffff').toLowerCase()==='#ffffff'&&i!==1&&i!==n-2)blank.push(i);
  for(const e of pg.els){if(e.hidden)continue;const b=aabb(e);const nm=e.type==='text'?'Text':e.type==='image'?'Image':e.type==='draw'?'Drawing':'Shape';
   if(b.x2<0||b.y2<0||b.x1>d.W||b.y1>d.H){out.push({lv:'warn',t:`${L}: ${nm} is entirely off the page.`,i,id:e.id});continue}
   if(e.type==='image'){const dp=effDpi(e);if(dp<150)out.push({lv:'err',t:`${L}: image prints at ${Math.round(dp)} dpi — will look blurry (300 recommended).`,i,id:e.id});else if(dp<290)out.push({lv:'warn',t:`${L}: image prints at ${Math.round(dp)} dpi (300 recommended).`,i,id:e.id})}
   const pastTrim=[b.x1<d.b-.5,b.y1<d.b-.5,b.x2>d.W-d.b+.5,b.y2>d.H-d.b+.5],toEdge=[b.x1<=0.5,b.y1<=0.5,b.x2>=d.W-.5,b.y2>=d.H-.5];
   if(e.type!=='text'&&pastTrim.some((p,k)=>p&&!toEdge[k]))out.push({lv:'warn',t:`${L}: ${nm.toLowerCase()} goes past the trim line but stops short of the bleed edge — a thin white line may show. Extend it to the bleed edge.`,i,id:e.id});
   const inSafe=b.x1>=d.b+d.s-.5&&b.y1>=d.b+d.s-.5&&b.x2<=d.W-d.b-d.s+.5&&b.y2<=d.H-d.b-d.s+.5;const full=toEdge.every(Boolean);
   if(e.type==='text'&&!inSafe)out.push({lv:'warn',t:`${L}: text reaches outside the safe area and may be trimmed.`,i,id:e.id});
   else if(e.type!=='text'&&!inSafe&&!full&&!pastTrim.some(Boolean))out.push({lv:'info',t:`${L}: ${nm.toLowerCase()} sits between the safe line and the trim — fine for decoration, risky for anything important.`,i,id:e.id});
   if(e.sw>0&&e.sw<MIN_LINE)out.push({lv:'warn',t:`${L}: a ${e.sw}pt line is thinner than the 0.25 pt printing minimum.`,i,id:e.id})}});
 if(blank.length)out.push({lv:'info',t:`Blank: ${blank.map(i=>label(i,n)).join(', ')}.`,i:blank[0]});
 return out}
function exportFlow(){flush();const iss=preflight();const body=document.createElement('div');const d=dims(P);let dpi=300,q=.92;
 const errs=iss.filter(x=>x.lv==='err').length,warns=iss.filter(x=>x.lv==='warn').length;
 body.innerHTML=`<div class="sec"><h4>File</h4><p style="margin:0;font-size:14px;line-height:1.6">${P.pages.length} single pages in reading order · ${(d.W/72).toFixed(2)}″ × ${(d.H/72).toFixed(2)}″ each (${SIZES[P.size].label.split(' (')[0]} trim + 0.125″ bleed) · TrimBox &amp; BleedBox set · no password.</p></div>
 <div class="sec"><h4>Quality</h4><div class="seg" id="xq"><button data-d="300" data-q=".92" class="on">300 dpi · print</button><button data-d="300" data-q=".98">300 dpi · max</button><button data-d="150" data-q=".85">150 dpi · proof</button></div></div>
 <div class="sec"><h4>Check · ${errs?`<span style="color:var(--err)">${errs} problem${errs>1?'s':''}</span>`:warns?`<span style="color:var(--warn)">${warns} warning${warns>1?'s':''}</span>`:'<span style="color:var(--ok)">looks good</span>'}</h4><div id="xi" style="display:flex;flex-direction:column;gap:6px"></div></div>
 <div class="sec"><h4>Colour</h4><p style="margin:0;font-size:13px;color:var(--mu);line-height:1.5">The PDF is RGB; the printer converts it to CMYK (Fogra 39), so very bright greens, blues and neons can shift slightly.</p></div>
 <div id="xp" class="hide"><div class="prog"><i></i></div><p style="margin:6px 0 0;font-size:13px;color:var(--mu)" id="xpt"></p></div>`;
 const xi=body.querySelector('#xi');if(!iss.length)xi.innerHTML='<p style="margin:0;font-size:14px;color:var(--mu)">No problems found.</p>';
 for(const it of iss.slice(0,40)){const b=document.createElement('button');b.className='iss';b.innerHTML=`<span class="dot" style="background:${it.lv==='err'?'var(--err)':it.lv==='warn'?'var(--warn)':'#6b7079'}"></span><span></span>`;b.lastChild.textContent=it.t;if(it.i!=null)b.addEventListener('click',()=>{closeModal();goPage(it.i);if(it.id){sel=it.id;onSel()}});xi.appendChild(b)}
 if(iss.length>40)xi.insertAdjacentHTML('beforeend',`<small style="color:var(--mu)">…and ${iss.length-40} more</small>`);
 body.querySelectorAll('#xq button').forEach(b=>b.addEventListener('click',()=>{dpi=+b.dataset.d;q=+b.dataset.q;body.querySelectorAll('#xq button').forEach(x=>x.classList.toggle('on',x===b))}));
 modal('Export print PDF',body,[{t:'Close'},{t:'Export PDF',pri:1,keep:1,f:async()=>{const btns=[...$('#mact').children];btns.forEach(x=>x.disabled=true);$('#mod').dataset.lock=1;try{await doExport(dpi,q)}finally{delete $('#mod').dataset.lock;btns.forEach(x=>x.disabled=false)}}}])}
async function doExport(dpi,q){const d=dims(P);const n=P.pages.length;const pw=Math.round(d.W/72*dpi),ph=Math.round(d.H/72*dpi);const prog=$('#xp');prog.classList.remove('hide');const bar=prog.querySelector('i'),pt=$('#xpt');
 const allText=[];P.pages.forEach(p=>p.els.forEach(e=>e.type==='text'&&allText.push(e)));if(P.pn&&P.pn.on)allText.push(pnStyle());pt.textContent='Loading fonts…';await ensureFonts(allText);if(document.fonts)await document.fonts.ready;
 const c=document.createElement('canvas');c.width=pw;c.height=ph;const x=c.getContext('2d');const jpgs=[];
 for(let i=0;i<n;i++){pt.textContent=`Rendering ${label(i,n)} (${i+1}/${n})…`;bar.style.width=(i/n*100)+'%';const pg=P.pages[i];const full=new Map();
  for(const e of pg.els)if(e.type==='image'&&!e.hidden&&!full.has(e.img)){await loadImg(e.img);const bm=await loadFull(e.img);if(bm)full.set(e.img,bm)}
  x.setTransform(1,0,0,1,0,0);x.fillStyle='#fff';x.fillRect(0,0,pw,ph);const k=pw/d.W;x.setTransform(k,0,0,k,0,0);drawPage(x,pg,i,{full,scale:k});
  for(const bm of full.values())bm.close&&bm.close();
  const blob=await new Promise(r=>c.toBlob(r,'image/jpeg',q));if(!blob){toast('Rendering failed — try 150 dpi');return}jpgs.push(blob);await new Promise(r=>setTimeout(r,0))}
 c.width=c.height=1;pt.textContent='Building PDF…';bar.style.width='100%';
 const pdf=buildPdf(jpgs,pw,ph,d.W,d.H,d.b,P.name);const name=(P.name||'booklet').replace(/[^\w\- ]+/g,'').trim().replace(/\s+/g,'-')+`-${n}p-${P.size}.pdf`;
 const mb=(pdf.size/1048576).toFixed(1);
 if(NATIVE){pt.textContent='Preparing file…';let id;try{id=await stageFile(name,pdf)}catch(e){pt.textContent='Could not prepare the file — try 150 dpi.';return}
  bar.style.background='var(--ok)';pt.innerHTML=`<b style="color:var(--ink)">Ready · ${esc(name)}</b> · ${mb} MB<br>Upload it to the printer and choose ${n} pages.`;
  const ma=$('#mact');ma.innerHTML='';const mk=(t,cls,f)=>{const b=document.createElement('button');b.className='btn'+cls;b.textContent=t;b.addEventListener('click',f);ma.appendChild(b)};
  mk('Done','',closeModal);mk('Share','',()=>FolioNative.shareFile(id));mk('Save to device',' pri',async()=>{const ok=await nativeSave(id);toast(ok?'PDF saved':'Save cancelled')});return}
 pt.textContent=`${mb} MB · saving…`;const ok=await saveFile(name,pdf);pt.textContent=ok?`Saved ${name} (${mb} MB). Upload it and choose ${n} pages.`:pt.textContent;if(ok)toast('PDF exported')}
function buildPdf(jpgs,pw,ph,W,H,b,title){const enc=new TextEncoder();const parts=[];let pos=0;const off=[];
 const add=p=>{if(typeof p==='string')p=enc.encode(p);parts.push(p);pos+=p.size!==undefined?p.size:p.length};
 const n=jpgs.length;const f=v=>(+v.toFixed(3)).toString();
 add(new Uint8Array([37,80,68,70,45,49,46,52,10,37,226,227,207,211,10]));
 const obj=(id,s)=>{off[id]=pos;add(`${id} 0 obj\n${s}\nendobj\n`)};
 const info=3+n*3;
 obj(1,'<< /Type /Catalog /Pages 2 0 R >>');
 obj(2,`<< /Type /Pages /Count ${n} /Kids [${jpgs.map((_,i)=>`${3+i*3} 0 R`).join(' ')}] >>`);
 jpgs.forEach((jb,i)=>{const po=3+i*3,co=po+1,io=po+2;
  obj(po,`<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(W)} ${f(H)}] /BleedBox [0 0 ${f(W)} ${f(H)}] /TrimBox [${f(b)} ${f(b)} ${f(W-b)} ${f(H-b)}] /Resources << /XObject << /Im0 ${io} 0 R >> >> /Contents ${co} 0 R >>`);
  const cs=`q ${f(W)} 0 0 ${f(H)} 0 0 cm /Im0 Do Q`;obj(co,`<< /Length ${cs.length} >>\nstream\n${cs}\nendstream`);
  off[io]=pos;add(`${io} 0 obj\n<< /Type /XObject /Subtype /Image /Width ${pw} /Height ${ph} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jb.size} >>\nstream\n`);add(jb);add('\nendstream\nendobj\n')});
 const t=(title||'Booklet').replace(/[()\\]/g,'');obj(info,`<< /Title (${t}) /Creator (Folio Booklets) /Producer (Folio Booklets) >>`);
 const xref=pos;let s=`xref\n0 ${info+1}\n0000000000 65535 f \n`;for(let i=1;i<=info;i++)s+=String(off[i]).padStart(10,'0')+' 00000 n \n';
 s+=`trailer\n<< /Size ${info+1} /Root 1 0 R /Info ${info} 0 R >>\nstartxref\n${xref}\n%%EOF\n`;add(s);return new Blob(parts,{type:'application/pdf'})}
const fileWait=new Map();window.__folioFileDone=(id,ok)=>{const f=fileWait.get(id);if(f){fileWait.delete(id);f(ok)}};
async function stageFile(name,blob){const id=FolioNative.beginFile(name,blob.type||'application/octet-stream');const CH=768*1024;
 for(let o=0;o<blob.size;o+=CH){const b64=await new Promise((res,rej)=>{const fr=new FileReader();fr.onload=()=>res(String(fr.result).split(',')[1]||'');fr.onerror=rej;fr.readAsDataURL(blob.slice(o,o+CH))});if(!FolioNative.appendFile(id,b64))throw new Error('write failed')}
 return id}
function nativeSave(id){return new Promise(res=>{fileWait.set(id,res);FolioNative.saveFile(id)})}
async function saveFile(name,blob){
 if(NATIVE){try{const id=await stageFile(name,blob);const ok=await nativeSave(id);toast(ok?'Saved':'Save cancelled');return ok}catch(e){toast('Could not save the file');return false}}
 fallbackSave(name,blob);return true}
function fallbackSave(name,blob){const u=URL.createObjectURL(blob);const a=document.createElement('a');a.href=u;a.download=name;document.body.appendChild(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(u),60000)}

// ============ backup ============
async function backup(p){toast('Preparing backup…');const ids=new Set();p.pages.forEach(pg=>pg.els.forEach(e=>e.type==='image'&&ids.add(e.img)));const images={};
 for(const id of ids){const r=await dbGet('images',id);if(r)images[id]={w:r.w,h:r.h,name:r.name,data:await new Promise(res=>{const fr=new FileReader();fr.onload=()=>res(fr.result);fr.readAsDataURL(r.blob)})}}
 const json=JSON.stringify({app:'folio-booklets',v:1,project:p,images});await saveFile((p.name||'booklet').replace(/[^\w\- ]+/g,'').trim().replace(/\s+/g,'-')+'.folio.json',new Blob([json],{type:'application/json'}))}
$('#fBak').addEventListener('change',async ev=>{const f=ev.target.files[0];ev.target.value='';if(!f)return;try{const o=JSON.parse(await f.text());if(o.app!=='folio-booklets')throw 0;for(const [id,im] of Object.entries(o.images||{})){const blob=await (await fetch(im.data)).blob();await dbPut('images',{id,blob,w:im.w,h:im.h,name:im.name})}const p=o.project;const ex=await dbGet('projects',p.id);if(ex){p.id=uid();p.name+=' (restored)'}await dbPut('projects',p);toast('Restored '+p.name);showHome()}catch(e){toast('That file isn’t a Folio backup')}});

// ============ projects / home ============
function newProject(name,size,pages,safe){const p={id:uid(),name,size,safe,pages:[],pn:{on:false,pos:'bottom',align:'outside',font:'Inter',size:9,weight:400,color:'#333333'},created:Date.now(),updated:Date.now()};for(let i=0;i<pages;i++)p.pages.push({id:uid(),bg:'#ffffff',els:[]});return p}
async function showHome(){P=null;closeSheet();closeModal();$('#ed').classList.add('hide');$('#nav').classList.remove('hide');if(TAB!=='print'){$('#home').classList.add('hide');renderStore();return}$('#home').classList.remove('hide');const list=(await dbAll('projects').catch(()=>[])).sort((a,b)=>b.updated-a.updated);const g=$('#plist');g.innerHTML='';
 $('#hcount').textContent=list.length?`${list.length} booklet${list.length>1?'s':''} · saved on this device`:'Make print-ready saddle-stitch booklets';
 if(!list.length){g.innerHTML=`<div class="empty"><b>No booklets yet</b>Tap <b style="display:inline;color:var(--ac)">New</b> to start from the big or small template.</div>`}
 for(const p of list){const c=document.createElement('div');c.className='card';const z=SIZES[p.size];
  c.innerHTML=`<div class="th"><div class="pg" style="aspect-ratio:${z.w/z.h}"><canvas></canvas></div></div><b></b><small>${p.pages.length} pages · ${esc(z.label.split(' (')[0])}</small><small style="font-size:12px">${ago(p.updated)}</small><button class="ib more" title="Options">${svg('<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>')}</button>`;
  c.querySelector('b').textContent=p.name;c.querySelector('.th').addEventListener('click',()=>openProject(p.id));c.querySelector('b').addEventListener('click',()=>openProject(p.id));
  c.querySelector('.more').addEventListener('click',()=>projMenu(p));g.appendChild(c);
  (async()=>{try{const ids=new Set(p.pages[0].els.filter(e=>e.type==='image').map(e=>e.img));await Promise.all([...ids].map(loadImg));await ensureFonts(p.pages[0].els.filter(e=>e.type==='text'));if(P)return;const cnv=c.querySelector('canvas');P=p;try{LC.clear();p.pages[0].els.forEach(fitText);drawThumb(cnv,0,240)}finally{P=null}cnv.style.width='100%';cnv.style.height='100%'}catch(e){}})()}}
function ago(t){const s=(Date.now()-t)/1000;if(s<60)return'just now';if(s<3600)return Math.floor(s/60)+'m ago';if(s<86400)return Math.floor(s/3600)+'h ago';if(s<86400*7)return Math.floor(s/86400)+'d ago';return new Date(t).toLocaleDateString(undefined,{month:'short',day:'numeric'})}
function menu(title,items){const body=document.createElement('div');body.className='mlist';for(const [t,ic,f,dan] of items){const b=document.createElement('button');if(dan)b.className='dan';b.innerHTML=svg(ic)+'<span></span>';b.lastChild.textContent=t;b.addEventListener('click',()=>{closeModal();f()});body.appendChild(b)}modal(title,body,[])}
function projMenu(p){menu(p.name,[
 ['Open','<path d="M6 3h9l4 4v14H6z"/><path d="M15 3v4h4"/>',()=>openProject(p.id)],
 ['Rename','<path d="M4 20h4L19 9l-4-4L4 16z"/>',async()=>{const n=await promptText('Rename',p.name);if(n){p.name=n;await dbPut('projects',p);showHome()}}],
 ['Duplicate','<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/>',async()=>{const c=JSON.parse(JSON.stringify(p));c.id=uid();c.name+=' copy';c.updated=Date.now();await dbPut('projects',c);showHome()}],
 ['Back up','<path d="M12 3v12m0 0-4-4m4 4 4-4M4 17v3h16v-3"/>',()=>backup(p)],
 ['Delete','<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>',async()=>{if(await ask('Delete booklet',`Delete “${p.name}”? This can’t be undone.`,'Delete',1)){await dbDel('projects',p.id);await tomb('project',p.id);gcImages();showHome()}},1]])}
async function gcImages(){try{const used=await usedImages();const ims=await dbAll('images');for(const im of ims)if(!used.has(im.id)&&Date.now()-(im.t||0)>36e5)await dbDel('images',im.id)}catch(e){}}
async function usedImages(){const used=new Set();(await dbAll('projects')).forEach(p=>p.pages.forEach(pg=>pg.els.forEach(e=>e.img&&used.add(e.img))));(await dbAll('entries')).forEach(en=>{(en.imgs||[]).forEach(i=>used.add(i));if(en.og&&en.og.img)used.add(en.og.img)});return used}
const TEMPLATES={big:{size:'8.5x11',pages:12,title:'Big booklet',sub:'8.5″ × 11″ · Letter',cover:64},small:{size:'5.5x8.5',pages:8,title:'Small booklet',sub:'5.5″ × 8.5″ · half letter',cover:40}};
function fromTemplate(kind,name){const T=TEMPLATES[kind];const p=newProject(name,T.size,T.pages,.375);const d=dims(p);
 p.pages[0].bg='#1c1c1e';p.pages[0].els.push({id:uid(),type:'text',text:name,font:'Playfair Display',size:T.cover,weight:700,italic:false,align:'left',color:'#f4efe6',lh:1.02,ls:-1,case:'none',sw:0,stroke:'#ffffff',op:1,rot:0,w:d.tw-2*d.s,h:T.cover*1.2,x:d.b+d.s,y:d.b+d.s+T.cover*.6},
  {id:uid(),type:'line',x:d.b+d.s,y:d.H-d.b-d.s-10,w:72,h:2,sw:2,stroke:'#ff7a59',op:1,rot:0});return p}
function newDialog(keep){if(keep!==true)window.__afterCreate=null;const body=document.createElement('div');let kind='big',pages=12;
 const pv=(k)=>{const z=SIZES[TEMPLATES[k].size];const h=k==='big'?92:72;return `<div style="width:${Math.round(h*z.w/z.h)}px;height:${h}px;background:#1c1c1e;border-radius:3px;box-shadow:0 4px 14px -4px var(--pshadow);margin:0 auto 10px;padding:8px 7px;text-align:left"><div style="height:${k==='big'?7:5}px;width:70%;background:#f4efe6;border-radius:2px"></div><div style="height:${k==='big'?7:5}px;width:45%;background:#f4efe6;border-radius:2px;margin-top:3px"></div></div>`};
 body.innerHTML=`<label class="f"><span>Name</span><input type="text" id="nn" value="" placeholder="e.g. Spring references"></label>
 <div class="sec"><h4>Template</h4><div class="g2" id="tpl">${Object.entries(TEMPLATES).map(([k,T])=>`<button class="tplc${k==='big'?' on':''}" data-k="${k}">${pv(k)}<b>${T.title}</b><small>${T.sub}</small></button>`).join('')}</div></div>
 <div class="sec"><h4>Pages (including 4 cover pages)</h4><div class="row nf" style="gap:12px"><button class="ib" id="nm" style="background:var(--p2)">${svg('<path d="M5 12h14"/>')}</button><b id="np" style="font-size:22px;min-width:40px;text-align:center">12</b><button class="ib" id="na" style="background:var(--p2)">${svg('<path d="M5 12h14M12 5v14"/>')}</button><small style="color:var(--mu)" id="ni"></small></div></div>`;
 const upd=()=>{body.querySelector('#np').textContent=pages;body.querySelector('#ni').textContent=`${pages/4} sheets · ${pages-4} inside pages`};upd();
 body.querySelector('#nm').addEventListener('click',()=>{pages=Math.max(8,pages-4);upd()});body.querySelector('#na').addEventListener('click',()=>{pages=Math.min(200,pages+4);upd()});
 body.querySelectorAll('.tplc').forEach(b=>b.addEventListener('click',()=>{kind=b.dataset.k;pages=TEMPLATES[kind].pages;upd();body.querySelectorAll('.tplc').forEach(x=>x.classList.toggle('on',x===b))}));
 modal('New booklet',body,[{t:'Cancel'},{t:'Create',pri:1,f:async()=>{const name=body.querySelector('#nn').value.trim()||(kind==='big'?'Big booklet':'Small booklet');const p=fromTemplate(kind,name);
  while(p.pages.length<pages)p.pages.splice(p.pages.length-2,0,{id:uid(),bg:'#ffffff',els:[]});while(p.pages.length>pages)p.pages.splice(p.pages.length-3,1);
  await dbPut('projects',p);window.syncSoon&&syncSoon();const cb=window.__afterCreate;window.__afterCreate=null;if(cb)cb(p.id);else openProject(p.id)}}])}
async function openProject(id,page){const p=await dbGet('projects',id);if(!p){toast('Project not found');return}P=p;cp=clamp(page??p.lastPage??0,0,p.pages.length-1);sel=null;undo=[];redo=[];pend=null;LC.clear();
 $('#home').classList.add('hide');$('#nav').classList.add('hide');$('#ed').classList.remove('hide');$('#ttl').textContent=P.name;updUndo();buildCtx();
 await preloadProject();const txt=[];P.pages.forEach(pg=>pg.els.forEach(e=>e.type==='text'&&txt.push(e)));ensureFonts(txt).then(()=>{LC.clear();P.pages.forEach(pg=>pg.els.forEach(fitText));render();thumbsSoon()});
 buildStrip();fit();setPrev(false)}

// ============ wiring ============
$('#hNew').addEventListener('click',newDialog);
$('#bBack').addEventListener('click',async()=>{flush();await saveProject();showHome()});
$('#ttl').addEventListener('click',async()=>{const n=await promptText('Rename booklet',P.name);if(n){P.name=n;$('#ttl').textContent=n;saveProject()}});
$('#bUndo').addEventListener('click',doUndo);$('#bRedo').addEventListener('click',doRedo);
function setPrev(v){S.preview=v;$('#bPrev').classList.toggle('on',v);if(v){sel=null;buildCtx()}render()}
$('#bPrev').addEventListener('click',()=>{setPrev(!S.preview);toast(S.preview?'Preview: trimmed page, no guides':'Editing')});
$('#bMenu').addEventListener('click',viewMenu);$('#exp').addEventListener('click',exportFlow);
$('#zIn').addEventListener('click',()=>zoomBy(1.25));$('#zOut').addEventListener('click',()=>zoomBy(.8));$('#zFit').addEventListener('click',fit);
function zoomBy(k){const mx=CW/2,my=CH/2;const z=clamp(S.zoom*k,.05,20);const wx=(mx-S.px)/S.zoom,wy=(my-S.py)/S.zoom;S.zoom=z;S.px=mx-wx*z;S.py=my-wy*z;render()}
$('#tImg').addEventListener('click',()=>$('#fImg').click());$('#tPaste').addEventListener('click',pasteFlow);$('#tText').addEventListener('click',newText);
$('#tShape').addEventListener('click',()=>{const body=document.createElement('div');body.className='g3';for(const [k,t,ic] of [['rect','Rectangle','<rect x="4" y="5" width="16" height="14" rx="1"/>'],['ellipse','Ellipse','<circle cx="12" cy="12" r="8"/>'],['line','Line','<path d="M4 12h16"/>']]){const b=tile(svg(ic)+t,()=>{closeModal();newShape(k)});b.style.flexDirection='column';b.style.height='80px';body.appendChild(b)}modal('Add shape',body,[{t:'Cancel'}])});
$('#tPage').addEventListener('click',()=>openInspector('page'));$('#tLayers').addEventListener('click',()=>openInspector('layers'));
new ResizeObserver(()=>{if(P){const z=S.zoom;resize();render()}}).observe($('#stage'));
window.addEventListener('beforeunload',()=>{flush();saveProject()});
document.addEventListener('visibilitychange',()=>{if(document.hidden){flush();saveProject()}});
