'use strict';
// Registers people from one photo of the whole room. Faces are found on this computer by
// faces/worker.js. The photo stays in the window and is gone when it is closed.
const SMALL = 36; // the phone does not try to recognise a face below this many pixels either
let G = null, finder = null, photoNo = 0;

acts.group = () => { G = G || { faces: [], text: '' }; view = 'group'; $('#main').scrollTop = 0; load(true); };
acts.groupdone = () => { if (G && G.url) URL.revokeObjectURL(G.url); photoNo++; G = null; view = 'people'; page = S.initial ? 'regular' : 'new'; load(true); };
acts.grouppick = () => $('#gfile').click();
acts.groupnext = () => nextFace(-1);

const unnamed = () => G.faces.filter((f) => !f.person && !f.small);
views.group = () => {
  if (!G) return '';
  const small = G.faces.filter((f) => f.small).length, open = unnamed().length, all = G.faces.length - small;
  let h = `<div class="head"><h1>Add from a photo</h1><div class="act">${G.url && !G.text ? '<button class="btn" data-do="grouppick">Another photo</button>' : ''}<button class="btn ${all && !open ? 'go' : ''}" data-do="groupdone">${all > open ? 'Done' : 'Back'}</button></div></div><input type="file" id="gfile" accept="image/*" hidden>`;
  if (!G.url) return h + `<div class="card empty">Choose one photo of the room with everyone facing the camera.<br>Then say who each face is. The phones know them from then on.<br><br><button class="btn go" data-do="grouppick">Choose a photo</button></div>
    <p class="sub" style="padding:0 4px">Faces are found on this device. The photo is not kept, only the faces you name.${S.initial ? '' : ' They start on the New page.'}</p>`;
  const tooSmall = small ? ` ${n(small, 'face is', 'faces are')} too small to recognise. Take a closer photo of them.` : '';
  if (G.text) h += `<div class="note" role="status">${tile('find')}<div><b>${esc(G.text)}</b></div></div>`;
  else if (!all) h += `<div class="note" role="status">${tile('find', 'hot')}<div><b>${small ? 'The faces are too small' : 'No faces found'}</b><p class="sub">Try a photo taken closer, with more light.</p></div></div>`;
  else h += `<div class="note" role="status">${tile(open ? 'people' : 'check')}<div><b>${all - open} of ${all} named</b><p class="sub">${open ? 'Choose a face in the photo, or go through them one by one. Faces you leave out are not saved.' : 'Everyone in this photo has a name.'}${tooSmall}</p></div>${open ? '<button class="btn go" data-do="groupnext">Name them</button>' : ''}</div>`;
  const at = (v) => (v * 100).toFixed(2) + '%';
  return h + `<div class="group"><img src="${G.url}" alt="The photo you chose">${G.faces.map((f, i) => {
    const p = S.people.find((x) => x.id === (f.person || f.sure)), t = p ? called(p) + (f.person ? '' : '?') : f.small ? 'Too small to recognise' : 'Not named yet';
    return `<button data-gface="${i}" class="${f.person ? 'on' : f.small ? 'small' : ''}" style="left:${at(f.x)};top:${at(f.y)};width:${at(f.w)};height:${at(f.h)}" title="${esc(t)}" aria-label="Face ${i + 1}: ${esc(t)}" ${f.small ? 'disabled' : ''}>${p ? `<span>${esc(p.name.split(' ')[0] + (f.person ? '' : '?'))}</span>` : ''}</button>`;
  }).join('')}</div>`;
};

async function readPhoto(file) {
  const no = ++photoNo;
  let img;
  try {
    img = await createImageBitmap(file);
    const k = 6000 / Math.max(img.width, img.height);
    if (k < 1) { const b = await createImageBitmap(img, { resizeWidth: Math.round(img.width * k), resizeHeight: Math.round(img.height * k), resizeQuality: 'high' }); img.close(); img = b; }
  } catch (e) { return toast('This photo cannot be opened. Save it as JPG or PNG first'); }
  if (no !== photoNo || !G) return img.close();
  if (G.url) URL.revokeObjectURL(G.url);
  G = { url: URL.createObjectURL(file), faces: [], text: 'Looking for faces' }; draw(true);
  const stop = (t) => { if (G) { URL.revokeObjectURL(G.url); G = { faces: [], text: '' }; draw(true); toast(t); } };
  finder = finder || new Worker('faces/worker.js', { type: 'module' });
  finder.onerror = () => { finder = null; stop('Faces cannot be found on this device'); };
  finder.onmessage = async ({ data: r }) => {
    if (r.id !== photoNo || !G) return;
    if (r.error) return stop('The photo could not be read: ' + r.error);
    if (!r.faces) { G.text = `Looking at face ${r.done + 1} of ${r.of}`; return draw(true); }
    // Row by row from the top, left to right. Faces that overlap in height are one row.
    const rows = [];
    for (const f of r.faces.sort((a, b) => a.y - b.y)) { const l = rows[rows.length - 1]; if (l && f.y + f.h / 2 < l[0].y + l[0].h) l.push(f); else rows.push([f]); }
    G.faces = rows.flatMap((l) => l.sort((a, b) => a.x - b.x));
    G.faces.forEach((f) => f.small = f.px < SMALL);
    await guess();
    if (r.id === photoNo && G) { G.text = ''; draw(true); }
  };
  finder.postMessage({ id: no, img }, [img]);
}
// Who each face would be taken for now. Only a suggestion: nothing is saved before someone says so.
async function guess() {
  for (const f of unnamed()) try { f.sure = (await api('/a/group/closest', { face: f.vec })).sure; } catch (e) { return toast(e.message); }
}

const base64 = (blob) => new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok(r.result.split(',')[1]); r.onerror = no; r.readAsDataURL(blob); });
const nextFace = (after) => { const i = G ? G.faces.findIndex((f, k) => k > after && !f.person && !f.small) : -1; if (i >= 0) nameFace(i); };

function takeOff(f) {
  ask('Take this name off?', f.added ? 'They are removed from the list again, with their photo and face data.' : 'The app forgets this look again. The person stays registered.', 'Take it off', () => run(async () => {
    await api('/a/group/undo', { person: f.person, face: f.face || 0, added: !!f.added });
    f.person = f.added = f.face = null; await guess();
  }), true);
}

async function nameFace(i) {
  const g = G, f = g.faces[i];
  if (f.person) return takeOff(f);
  let r; try { r = await api('/a/group/closest', { face: f.vec }); } catch (e) { return toast(e.message); }
  if (g !== G) return;
  const people = r.order.map((x) => S.people.find((p) => p.id === x)).filter(Boolean), sure = S.people.find((p) => p.id === r.sure), url = URL.createObjectURL(f.photo);
  const d = dialog(`<img class="photo sm" src="${url}" alt="Face from the photo"><h3 class="mid">Who is this?</h3>${sure ? `<button type="button" class="btn go wide" data-known="${sure.id}">This is ${esc(called(sure))}</button>` : ''}
    <label class="f">Name<input class="in" name="n" maxlength="80" autocomplete="off" ${sure ? '' : 'autofocus'}></label>
    ${people.length ? `<p class="sub" style="margin:0">Already registered? Pick them, most alike first.</p><div class="pickers">${people.map((p) => `<button type="button" data-known="${p.id}">${p.hasPhoto ? `<img alt="" data-lazy="${p.id}">` : face(p)}<span>${esc(p.name)}${idLine(p)}</span></button>`).join('')}</div>` : ''}
    <div class="end"><button type="button" class="btn left" id="gclose">Close</button><button type="button" class="btn" id="gskip">Skip</button><button class="btn go" value="ok">Save</button></div>`);
  const form = d.querySelector('form'), words = () => form.n.value.trim().replace(/\s+/g, ' ');
  const see = new IntersectionObserver((l) => l.forEach((x) => { if (x.isIntersecting) { see.unobserve(x.target); putPhoto(x.target, x.target.dataset.lazy); } }), { root: d.querySelector('.pickers'), rootMargin: '200px' });
  d.querySelectorAll('[data-lazy]').forEach((x) => see.observe(x));
  const shut = () => { d.onclose = null; see.disconnect(); URL.revokeObjectURL(url); if (d.open) d.close(); };
  d.onclose = shut;

  const save = async (data) => {
    try {
      const x = await api('/a/group/face', { face: f.vec, photo: await base64(f.photo), ...data });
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
document.addEventListener('change', (e) => { const t = e.target, f = t.id === 'gfile' && t.files[0]; if (f) { t.value = ''; readPhoto(f); } });
