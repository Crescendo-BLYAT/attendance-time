'use strict';
// Registers people from photos of the whole room. Faces are found on this computer by
// faces/worker.js. The photos stay in the window and are gone when it is closed.
const SMALL = 36; // the phone does not try to recognise a face below this many pixels either
const SHOWN = 2560; // the longer side of the copy of a photo that is shown
let G = null, finder = null, job = null, photoNo = 0; // G: the chosen photos and which one is open

const shot = () => G && G.list[G.at];
const newShot = (file) => ({ id: ++photoNo, file, url: '', faces: [], text: 'Looking for faces', error: '' });
const dropPhotos = () => { if (G) G.list.forEach((s) => s.url && URL.revokeObjectURL(s.url)); };
function open1(i) {
  G.at = i; $('#main').scrollTop = 0; draw(true); readNext();
  const s = shot();
  if (!s.text && !s.error) guess(s).then(() => draw(true)); // names given on other photos count now
}

acts.group = () => { G = G || { list: [], at: 0 }; view = 'group'; load(true); };
acts.groupdone = () => { dropPhotos(); G = null; view = 'people'; load(true); };
acts.grouppick = () => $('#gfile').click();
acts.groupnext = () => nextFace(-1);
acts.groupback = () => open1(G.at - 1);
acts.groupon = () => open1(G.at + 1);

const unnamed = (s = shot()) => s ? s.faces.filter((f) => !f.person && !f.small) : [];
views.group = () => {
  if (!G) return '';
  const s = shot(), faces = s ? s.faces : [], many = G.list.length > 1, last = G.at === G.list.length - 1;
  const small = faces.filter((f) => f.small).length, open = unnamed().length, all = faces.length - small;
  const named = G.list.some((x) => x.faces.some((f) => f.person));
  let h = `<div class="head"><h1>Add from a photo</h1><div class="act">${s && !s.text ? '<button class="btn" data-do="grouppick">Other photos</button>' : ''}<button class="btn ${named && !open && last ? 'go' : ''}" data-do="groupdone">${named ? 'Done' : 'Back'}</button></div></div><input type="file" id="gfile" accept="image/*" multiple hidden>`;
  if (!s) return h + `<div class="card empty">Choose photos of the room with everyone facing the camera. You can choose several at once.<br>Then say who each face is. The phones know them from then on.<br><br><button class="btn go" data-do="grouppick">Choose photos</button></div>
    <p class="sub" style="padding:0 4px">Faces are found on this device. The photos are not kept, only the faces you name.${S.initial ? '' : ' They start on the New page.'}</p>`;
  const tooSmall = small ? ` ${n(small, 'face is', 'faces are')} too small to recognise. Take a closer photo of them.` : '';
  const on = many && !last ? '<button class="btn go" data-do="groupon">Next photo</button>' : '';
  if (many) h += `<div class="turn"><button class="btn sm" data-do="groupback" ${G.at ? '' : 'disabled'}>Previous</button><b>Photo ${G.at + 1} of ${G.list.length}</b><button class="btn sm" data-do="groupon" ${last ? 'disabled' : ''}>Next</button></div>`;
  if (s.error) h += `<div class="note" role="status">${tile('find', 'hot')}<div><b>${esc(s.error)}</b></div>${on}</div>`;
  else if (s.text) h += `<div class="note" role="status">${tile('find')}<div><b>${esc(s.text)}</b></div></div>`;
  else if (!all) h += `<div class="note" role="status">${tile('find', 'hot')}<div><b>${small ? 'The faces are too small' : 'No faces found'}</b><p class="sub">Try a photo taken closer, with more light.</p></div>${on}</div>`;
  else h += `<div class="note" role="status">${tile(open ? 'people' : 'check')}<div><b>${all - open} of ${all} named</b><p class="sub">${open ? 'Choose a face in the photo, or go through them one by one. Faces you leave out are not saved.' : 'Everyone in this photo has a name.'}${tooSmall}</p></div>${open ? '<button class="btn go" data-do="groupnext">Name them</button>' : on}</div>`;
  if (!s.url) return h;
  const at = (v) => (v * 100).toFixed(2) + '%';
  return h + `<div class="group"><img src="${s.url}" alt="The photo you chose">${faces.map((f, i) => {
    const p = S.people.find((x) => x.id === (f.person || f.sure)), t = p ? called(p) + (f.person ? '' : '?') : f.small ? 'Too small to recognise' : 'Not named yet';
    return `<button data-gface="${i}" class="${f.person ? 'on' : f.small ? 'small' : ''}" style="left:${at(f.x)};top:${at(f.y)};width:${at(f.w)};height:${at(f.h)}" title="${esc(t)}" aria-label="Face ${i + 1}: ${esc(t)}" ${f.small ? 'disabled' : ''}>${p ? `<span>${esc(p.name.split(' ')[0] + (f.person ? '' : '?'))}</span>` : ''}</button>`;
  }).join('')}</div>`;
};

function pickPhotos(files) {
  if (!G) return;
  dropPhotos();
  G = { list: files.map(newShot), at: 0 };
  open1(0);
}
// The photo is shown from a copy made here. In the tablet apps the chosen file itself does
// not load as a picture: all that showed was a broken image.
async function copyToShow(img) {
  const k = Math.min(1, SHOWN / Math.max(img.width, img.height)), c = new OffscreenCanvas(Math.round(img.width * k), Math.round(img.height * k)), g = c.getContext('2d');
  g.imageSmoothingQuality = 'high'; g.drawImage(img, 0, 0, c.width, c.height);
  return URL.createObjectURL(await c.convertToBlob({ type: 'image/jpeg', quality: 0.9 }));
}
// One photo at a time, the open one first.
async function readNext() {
  const s = shot();
  if (job || !s || !s.file) return;
  job = s;
  const mine = () => G && G.list.includes(s), shown = () => { if (shot() === s) draw(true); };
  const end = (error) => { s.text = ''; s.error = error || ''; s.file = null; job = null; shown(); readNext(); };
  let img;
  try {
    img = await createImageBitmap(s.file);
    const k = 6000 / Math.max(img.width, img.height);
    if (k < 1) { const b = await createImageBitmap(img, { resizeWidth: Math.round(img.width * k), resizeHeight: Math.round(img.height * k), resizeQuality: 'high' }); img.close(); img = b; }
    s.url = await copyToShow(img);
  } catch (e) { if (img) img.close(); return end('This photo cannot be opened. Save it as JPG or PNG first'); }
  if (!mine()) { URL.revokeObjectURL(s.url); img.close(); return end(); }
  shown();
  finder = finder || new Worker('faces/worker.js', { type: 'module' });
  finder.onerror = () => { finder = null; end('Faces cannot be found on this device'); };
  finder.onmessage = async ({ data: r }) => {
    if (r.id !== s.id) return;
    if (r.error) return end('The photo could not be read: ' + r.error);
    if (!r.faces) { s.text = `Looking at face ${r.done + 1} of ${r.of}`; return shown(); }
    // Row by row from the top, left to right. Faces that overlap in height are one row.
    const rows = [];
    for (const f of r.faces.sort((a, b) => a.y - b.y)) { const l = rows[rows.length - 1]; if (l && f.y + f.h / 2 < l[0].y + l[0].h) l.push(f); else rows.push([f]); }
    s.faces = rows.flatMap((l) => l.sort((a, b) => a.x - b.x));
    s.faces.forEach((f) => f.small = f.px < SMALL);
    if (mine()) await guess(s);
    end();
  };
  finder.postMessage({ id: s.id, img }, [img]);
}
// Who each face would be taken for now. Only a suggestion: nothing is saved before someone says so.
async function guess(s) {
  for (const f of unnamed(s)) try { f.sure = (await api('/a/group/closest', { face: f.vec })).sure; } catch (e) { return toast(e.message); }
}

const base64 = (blob) => new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok(r.result.split(',')[1]); r.onerror = no; r.readAsDataURL(blob); });
const nextFace = (after) => { const s = shot(), i = s ? s.faces.findIndex((f, k) => k > after && !f.person && !f.small) : -1; if (i >= 0) nameFace(i); };

function takeOff(f) {
  ask('Take this name off?', f.added ? 'They are removed from the list again, with their photo and face data.' : 'The app forgets this look again. The person stays registered.', 'Take it off', () => run(async () => {
    await api('/a/group/undo', { person: f.person, face: f.face || 0, added: !!f.added });
    f.person = f.added = f.face = null; await guess(shot());
  }), true);
}

async function nameFace(i) {
  const g = G, f = shot().faces[i];
  if (f.person) return takeOff(f);
  let r; try { r = await api('/a/group/closest', { face: f.vec }); } catch (e) { return toast(e.message); }
  if (g !== G) return;
  const people = r.order.map((x) => S.people.find((p) => p.id === x)).filter(Boolean), sure = S.people.find((p) => p.id === r.sure), url = URL.createObjectURL(f.photo);
  const gender = f.gender ?? (f.male >= 0.5 ? 'male' : 'female'), option = (v, t) => `<option value="${v}" ${gender === v ? 'selected' : ''}>${t}</option>`;
  const d = dialog(`<img class="photo sm" src="${url}" alt="Face from the photo"><h3 class="mid">Who is this?</h3>${sure ? `<button type="button" class="btn go wide" data-known="${sure.id}">This is ${esc(called(sure))}</button>` : ''}
    <label class="f">Name<input class="in" name="n" maxlength="80" autocomplete="off" ${sure ? '' : 'autofocus'}></label>
    <label class="f">Gender, a guess from the photo<select name="g">${option('', 'Not set')}${option('male', 'Male')}${option('female', 'Female')}</select></label>
    ${people.length ? `<p class="sub" style="margin:0">Already registered? Pick them, most alike first.</p><div class="pickers">${people.map((p) => `<button type="button" data-known="${p.id}">${p.hasPhoto ? `<img alt="" data-lazy="${p.id}">` : face(p)}<span>${esc(p.name)}${idLine(p)}</span></button>`).join('')}</div>` : ''}
    <div class="end"><button type="button" class="btn left" id="gclose">Close</button><button type="button" class="btn" id="gskip">Skip</button><button class="btn go" value="ok">Save</button></div>`);
  const form = d.querySelector('form'), words = () => form.n.value.trim().replace(/\s+/g, ' ');
  const see = new IntersectionObserver((l) => l.forEach((x) => { if (x.isIntersecting) { see.unobserve(x.target); putPhoto(x.target, x.target.dataset.lazy); } }), { root: d.querySelector('.pickers'), rootMargin: '200px' });
  d.querySelectorAll('[data-lazy]').forEach((x) => see.observe(x));
  const shut = () => { d.onclose = null; see.disconnect(); URL.revokeObjectURL(url); if (d.open) d.close(); };
  d.onclose = shut;
  form.g.onchange = () => { f.gender = form.g.value; }; // kept when the face is skipped and opened again

  // Only someone new takes the gender from here; someone already registered keeps their own.
  const save = async (data) => {
    try {
      const x = await api('/a/group/face', { face: f.vec, photo: await base64(f.photo), gender: form.g.value, ...data });
      f.person = x.person; f.added = x.added; f.face = x.face;
    } catch (e) {
      const p = e.code && S.people.find((y) => y.id === e.code);
      return p ? twin(p, 'This face looks like theirs.', data.name) : toast(e.message);
    }
    busy = false; await load(true); nextFace(i);
  };
  const twin = (p, why, name, all = [p]) => {
    const which = all.length > 1 ? `<label class="f">Which one<select name="w">${all.map((x) => `<option value="${x.id}">${pid(x.num)}${x.birthday ? ', born ' + day(x.birthday) : ''}</option>`).join('')}</select></label>` : `<p class="sub">${pid(p.num)}</p>`;
    const e = dialog(`<h3>Is this ${esc(p.name)}?</h3>${which}<p class="sub">${why} If it is the same person, the app learns this look too.</p><div class="end"><button class="btn" value="">Cancel</button><button type="button" class="btn" id="diff">Different person</button><button class="btn go" value="ok">Same person</button></div>`, (d) => { const w = d.querySelector('[name=w]'); save({ person: w ? w.value : p.id }); });
    $('#diff').onclick = () => { e.onclose = null; e.close(); save({ name, force: true }); };
  };
  // Typing narrows the photos down, so one field serves both a new name and a known one.
  form.n.oninput = () => d.querySelectorAll('.pickers [data-known]').forEach((b) => b.hidden = !finds(people.find((x) => x.id === b.dataset.known) || sure, words()));
  form.onsubmit = (e) => {
    e.preventDefault();
    const name = words(), all = meant(S.people, name), p = all[0];
    if (!name) return form.n.focus();
    // A typed number means that one person; it is never a new name.
    if (/^at-?\d+$/i.test(name)) { if (!p) return toast('Nobody has that ID'); shut(); return save({ person: p.id }); }
    shut();
    if (p) twin(p, 'Someone with that name is already registered.', name, all); else save({ name });
  };
  d.querySelectorAll('[data-known]').forEach((b) => b.onclick = () => { shut(); save({ person: b.dataset.known }); });
  $('#gskip').onclick = () => { shut(); nextFace(i); };
  $('#gclose').onclick = shut;
}

document.addEventListener('click', (e) => { const b = e.target.closest('[data-gface]'); if (b) nameFace(+b.dataset.gface); });
document.addEventListener('change', (e) => { const t = e.target; if (t.id !== 'gfile' || !t.files.length) return; const files = [...t.files]; t.value = ''; pickPhotos(files); });
