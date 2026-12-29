'use strict';
const token = location.hash.slice(1) || sessionStorage.t; sessionStorage.t = token;
const machine = document.documentElement.dataset.machine === 'tablet' ? 'tablet' : 'PC';
const $ = (q) => document.querySelector(q);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => '&#' + c.charCodeAt(0) + ';');
let S = null, view = 'today', page = 'new', picked = new Set(), find = '', marks = [], shown = '', busy = false, plan = { oldMonths: 0, empty: true, leftovers: true, phones: false, log: true }, counts = null, dups = null, month = '', reviews = [], lastDraw = '', own = null, lost = false; // lost: a helper cannot reach its server

async function api(path, data) {
  const r = await fetch(path, { method: data === undefined ? 'GET' : 'POST', headers: { 'X-Token': token }, body: data === undefined ? undefined : JSON.stringify(data) });
  const j = await r.json();
  if (!r.ok) throw Object.assign(new Error(j.error || 'Something went wrong'), { code: j.code, status: r.status, body: j });
  return j;
}
let toastTimer;
function toast(t) { const e = $('#toast'); e.textContent = t; e.className = 'on'; clearTimeout(toastTimer); toastTimer = setTimeout(() => e.className = '', 3600); }

const hm = (m) => Math.floor(m / 60) + ':' + String(m % 60).padStart(2, '0');
const time = (ms) => { const d = new Date(ms); return d.getHours() + ':' + String(d.getMinutes()).padStart(2, '0'); };
const D = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'], M = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const ML = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const day = (s) => { const [y, m, d] = s.split('-').map(Number); return D[new Date(y, m - 1, d).getDay()] + ', ' + d + ' ' + M[m - 1] + ' ' + y; };
const short = (ms) => { const d = new Date(ms); return d.getDate() + ' ' + M[d.getMonth()] + ' ' + d.getFullYear(); };
const iso = (d) => d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
const size = (b) => b < 1048576 ? Math.max(1, Math.round(b / 1024)) + ' KB' : (b / 1048576).toFixed(1) + ' MB';
const n = (c, one, many) => c + ' ' + (c === 1 ? one : many || one + 's');

const icon = {
  today: '<path d="M4 6h16v14H4zM4 10h16M8 3v4M16 3v4"/>', people: '<circle cx="9" cy="8" r="3.5"/><path d="M3 20c0-3.5 2.5-6 6-6s6 2.5 6 6M16 5a3.2 3.2 0 0 1 0 6.2M17.5 14.3c2.2.8 3.5 2.9 3.5 5.7"/>',
  rooms: '<path d="M5 21V4h14v17M3 21h18M14.5 12.5h.01"/>', pen: '<path d="M4 20l1-4L16 5l3 3L8 19zM14 7l3 3"/>', bin: '<path d="M5 7h14M9 7V4h6v3M7 7l1 13h8l1-13"/>',
  phones: '<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M11 18.5h2"/>', sheets: '<path d="M4 4h16v16H4zM4 9.5h16M4 15h16M10 4v16"/>',
  care: '<ellipse cx="12" cy="5.5" rx="7.5" ry="3"/><path d="M4.5 5.5v13c0 1.7 3.4 3 7.5 3s7.5-1.3 7.5-3v-13M4.5 12c0 1.7 3.4 3 7.5 3s7.5-1.3 7.5-3"/>',
  pc: '<rect x="5" y="5.5" width="14" height="9.5" rx="1.5"/><path d="M2.5 18.5h19"/>', clock: '<circle cx="12" cy="12" r="8"/><path d="M12 7.5V12l3 2"/>',
  shield: '<path d="M12 3.5l7 2.5v5.5c0 4.3-2.9 7.4-7 9-4.1-1.6-7-4.7-7-9V6zM9 12l2.2 2.2L15 10.3"/>', check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>', again: '<path d="M19 12a7 7 0 1 1-2.2-5.1M19 3.5V8h-4.5"/>',
  shrink: '<path d="M4 12h16M12 3v5.5M9 6l3 3 3-3M12 21v-5.5M9 18l3-3 3 3"/>', find: '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4 4"/>', save: '<path d="M12 4v11M8 11.5l4 4 4-4M5 20h14"/>', plus: '<path d="M12 5v14M5 12h14"/>',
  tag: '<path d="M4 5.5A1.5 1.5 0 0 1 5.5 4H12l8 8-8 8-8-8z"/><path d="M8.5 8.5h.01"/>', net: '<circle cx="12" cy="12" r="8"/><path d="M4 12h16M12 4c5 5 5 11 0 16M12 4c-5 5-5 11 0 16"/>',
  prev: '<path d="M15 5l-7 7 7 7"/>', next: '<path d="M9 5l7 7-7 7"/>',
  settings: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>'
};
const pic = (k) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${icon[k]}</svg>`;
const tile = (k, more = '') => `<span class="tile ${more}" aria-hidden="true">${pic(k)}</span>`;
const dot = (k) => `<span class="dot ${k || ''}"></span>`;
const cam = '<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3.5" y="4" width="17" height="16" rx="3.5"/><circle cx="9" cy="9.5" r="1.6"/><path d="M4 17l5-4.5 3.5 3 3-2.5 4.5 4"/></svg>';
const unknown = (p) => /^Unknown(-[A-Z][A-Z0-9]{1,2})?-\d+$/.test(p.name);
// Everyone's number tells people of the same name apart.
const pid = (n) => n ? 'AT-' + String(n).padStart(5, '0') : '';
const namesakes = new WeakMap();
function sharedName(p) {
  let m = namesakes.get(S.people);
  if (!m) { m = new Map(); S.people.forEach((x) => m.set(x.name.toLowerCase(), (m.get(x.name.toLowerCase()) || 0) + 1)); namesakes.set(S.people, m); }
  return m.get((p.name || '').toLowerCase()) > 1;
}
const idLine = (p) => p.num ? `<small class="pid">${pid(p.num)}</small>` : '';
/** The name as page content, with the number under it when someone else has that name too. */
/** A name someone typed, on one line and ending in "…" when it is too long. Pointing at it shows all of it. */
const cut = (s) => `<span class="cut" title="${esc(s)}">${esc(s)}</span>`;
const named = (p) => cut(p.name) + (sharedName(p) ? idLine(p) : '');
/** The same in plain words, for titles and messages. */
const called = (p) => p.name + (p.num && sharedName(p) ? ` (${pid(p.num)})` : '');
/** Whether a search finds this person: by part of the name, or by their number, old ones too. */
function finds(p, q) {
  q = q.trim().toLowerCase();
  const n = q.match(/^(?:at)?[- ]?0*(\d+)$/);
  return p.name.toLowerCase().includes(q) || !!n && (p.num === +n[1] || (p.was || []).includes(+n[1]));
}
/** Everyone a typed name or number can mean. */
function meant(list, text) {
  const t = text.trim().replace(/\s+/g, ' ').toLowerCase();
  if (!t) return [];
  const one = list.filter((x) => `${x.name} (${pid(x.num)})`.toLowerCase() === t || /^at-?\d+$/.test(t) && finds(x, t));
  return one.length ? one : list.filter((x) => x.name.toLowerCase() === t);
}
/** Someone in a list: their saved photo, or their initials when there is none. */
const face = (p) => `<span class="tile face${unknown(p) ? ' hot' : ''}" aria-hidden="true"${p.hasPhoto ? ` data-ph="${p.id}"` : ''}>${unknown(p) ? '?' : esc(p.name.split(' ').filter(Boolean).filter((w, i, l) => !i || i === l.length - 1).map((w) => [...w][0].toUpperCase()).join(''))}</span>`;
const photoBtn = (p) => p.hasPhoto ? `<button class="ph" data-photo="${p.id}" aria-label="Photo of ${esc(p.name)}" title="Photo">${cam}</button>` : '';
const tabs = [['today', 'Today'], ['rooms', 'Rooms'], ['people', 'People'], ['phones', 'Devices'], ['sheets', 'Sheets'], ['care', 'Maintenance'], ['settings', 'Settings']];
const by = (s) => S.people.filter((p) => p.status === s);
const today = () => iso(new Date(S.now));
const current = () => { const d = new Date(S.now), m = d.getHours() * 60 + d.getMinutes(), l = S.sessions.filter((x) => x.date === today()); return l.find((x) => !x.closed && x.start <= m && (x.end > m || x.reopened)) || l[0]; };
// Ended by hand, or its time has run out and nobody opened it again.
const over = (s) => { const d = new Date(S.now); return s.closed || !s.reopened && d.getHours() * 60 + d.getMinutes() >= s.end; };

// A helper's device has no backups, settings or pairing of its own.
const serverOnly = ['rooms', 'phones', 'care', 'settings'];
const open = () => tabs.filter(([k]) => !S.helper || !serverOnly.includes(k));

function drawNav() {
  const fresh = by('new').length + S.reviews;
  // A helper shows the server's pages, so it asks its own app which version it is.
  const v = S.helper ? own : S.version, ver = v ? `<span class="ver">Version ${esc(v)}</span>` : '';
  $('#nav').innerHTML = '<img class="logo" src="wall.jpg" alt="Attendance Time">' + open().map(([k, t]) =>
    `<button data-go="${k}" ${view === k || view === 'group' && k === 'people' ? 'aria-current="page"' : ''}><svg viewBox="0 0 24 24" aria-hidden="true">${icon[k]}</svg>${t}${k === 'people' && fresh ? `<span class="n" title="New people and faces to review">${fresh}</span>` : ''}</button>`).join('') +
    (S.helper ? `<div class="foot"><b title="${esc(S.name)}"><span class="dot ${lost ? 'lost' : 'on'}" role="img" aria-label="${lost ? 'Not connected to' : 'Connected to'}"></span><span>${esc(S.name)}</span></b><span title="${esc(S.helper)}">${lost ? 'Not connected' : 'You are ' + esc(S.helper)}</span>${ver}<button class="btn sm" data-do="disconnect">Disconnect</button></div>`
      : `<div class="foot"><b title="${esc(S.name)}"><span>${esc(S.name)}</span></b><span>${S.ips.length ? 'Running at ' + esc(S.ips[0]) : 'Not on a network'}</span>${ver}</div>`);
}

const views = {}; // pages.js fills this in

function draw(force) {
  if (!S) return;
  const html = `<div>${views[view]()}</div>`;
  if (!force && html === lastDraw) { drawNav(); return; }
  const a = document.activeElement, id = a && a.id, pos = id === 'find' ? a.selectionStart : 0;
  // Do not redraw under someone who is typing or choosing.
  if (!force && a && $('#main').contains(a) && /^(INPUT|SELECT)$/.test(a.tagName) && a.type !== 'checkbox' && a.id !== 'find') return;
  lastDraw = html; drawNav(); $('#main').innerHTML = html;
  document.querySelectorAll('[data-face]').forEach((i) => putPhoto(i, i.dataset.face, '/a/review/photo'));
  if (id === 'find') { const f = $('#find'); if (f) { f.focus(); f.setSelectionRange(pos, pos); } }
}

let missed = false; // told of a change while already fetching
async function load(force) {
  if (busy) { missed = true; return; }
  busy = true;
  try {
    S = await api('/a/state');
    ahead = S.now - Date.now();
    lost = false;
    if (S.helper && own === null) own = (await api('/local/state')).version || '';
    const s = shown && S.sessions.find((x) => x.id === shown) || current();
    marks = view === 'today' && s ? await api('/a/marks?session=' + s.id) : [];
    if (view === 'people' && page === 'review') reviews = await api('/a/reviews');
    if (view === 'care' && !counts) counts = await api('/a/clean', { ...plan, run: false });
  } catch (e) {
    if (e.status === 401) return location.reload(); // no longer a helper: back to the connect page
    toast(e.message === 'Failed to fetch' ? 'The server has stopped' : e.message);
    if (S && S.helper && (e.status === 502 || e.message === 'Failed to fetch')) { lost = true; drawNav(); }
  } finally { busy = false; }
  draw(force);
  if (missed) { missed = false; load(false); }
}
async function run(fn, ok) { try { const r = await fn(); if (ok) toast(typeof ok === 'function' ? ok(r) : ok); } catch (e) { toast(e.message); } counts = null; busy = false; await load(true); }

function dialog(html, onOk) {
  const d = $('#dlg'); d.innerHTML = '<form method="dialog">' + html + '</form>'; d.returnValue = '';
  d.onclose = () => { if (d.returnValue === 'ok' && onOk) onOk(d); };
  // Enter in a box saves. Left to the browser it presses the first button, which is Cancel.
  d.firstChild.addEventListener('keydown', (e) => {
    if (e.key !== 'Enter' || e.defaultPrevented || e.isComposing || e.target.tagName !== 'INPUT') return;
    e.preventDefault(); d.querySelector('button[value=ok]')?.click();
  });
  d.showModal(); return d;
}
const ask = (t, sub, ok, fn, warn) => dialog(`<h3>${t}</h3><p class="sub">${sub}</p><div class="end"><button class="btn" value="">Cancel</button><button class="btn ${warn ? 'warn' : 'go'}" value="ok">${ok}</button></div>`, fn);

// ---- one editor at a time ----
// An entry is held while its details are being typed or a box about it is open, and
// let go when that ends, after two idle minutes, or when this device drops off.
let holding = [], heldAt = 0, boxIds = [], touched = Date.now(), locking = false;
const editor = (id) => S && S.locks && S.locks[id];
['pointerdown', 'keydown', 'input'].forEach((e) => document.addEventListener(e, () => { touched = Date.now(); }, true));
function wanted() {
  if (Date.now() - touched > 120000) return [];
  if ($('#dlg').open && boxIds.length) return boxIds;
  const f = $('#details');
  const a = document.activeElement;
  return view === 'people' && f && (dirty || f.contains(a) && /^(INPUT|SELECT)$/.test(a.tagName)) ? [sel] : [];
}
async function keepLock() {
  if (!S || locking) return;
  const ids = wanted();
  if (ids.join() === holding.join() && (!ids.length || Date.now() - heldAt < 8000)) return;
  locking = true;
  try { await api('/a/lock', { ids }); holding = ids; heldAt = Date.now(); } catch (e) {
    if (e.status === 409) { // taken meanwhile, or taken over by the server
      holding = []; boxIds = []; dirty = false; toast(e.message);
      if ($('#dlg').open) $('#dlg').close(); else if (document.activeElement) document.activeElement.blur();
      load(true);
    }
  } finally { locking = false; }
}
/** Takes ids for a box about them, then opens it. Says who has them when that is not possible. */
async function hold(ids, box) {
  try { await api('/a/lock', { ids }); } catch (e) { toast(e.message); return load(true); }
  holding = ids; heldAt = touched = Date.now(); boxIds = ids; box();
}
$('#dlg').addEventListener('close', () => setTimeout(() => { if (!$('#dlg').open) { boxIds = []; keepLock(); } }));
document.addEventListener('focusin', keepLock);
document.addEventListener('focusout', () => setTimeout(keepLock, 300));
setInterval(keepLock, 1000);

// The month's Excel file, with every date or only the chosen ones.
function saveSheet(days) { run(() => api('/a/export', { month, days }), (r) => 'Saved to the Desktop as ' + r.file); }
const acts = {
  disconnect() { ask('Disconnect from ' + cut(S.name) + '?', 'To help again you need a new code from the server.', 'Disconnect', async () => { try { await api('/local/disconnect', {}); location.reload(); } catch (e) { toast(e.message); } }, true); },
  close() { const s = S.sessions.find((x) => x.id === shown) || current(); run(() => api('/a/session/close', { id: s.id, closed: !over(s) })); },
  delsession() { const s = S.sessions.find((x) => x.id === shown) || current(); ask('Delete this session?', `${day(s.date)}, ${hm(s.start)} till ${hm(s.end)}. ${n(s.count, 'person', 'people')} will no longer be counted for it. This cannot be undone.`, 'Delete', () => { shown = ''; run(() => api('/a/session/delete', { id: s.id }), 'Session deleted'); }, true); },
  endinitial() { ask('End the initial scan?', 'From now on, new people go to the New page.', 'End it', () => run(() => api('/a/initial/end', {}), 'Initial scan ended')); },
  move() { move([...picked]); },
  async dups() {
    let l; try { l = await api('/a/duplicates'); } catch (e) { return toast(e.message); }
    if (!l.length) return toast('No duplicates found');
    dialog(`<h3>Possible duplicates</h3><p class="sub">These faces look alike. Merging keeps the first name and joins their attendance. It cannot be undone, so check first.</p>${l.slice(0, 20).map((p) => `<div class="opt" style="align-items:center;justify-content:space-between;cursor:default"><span><b>${cut(p.a.name)}</b> ${pid(p.a.num)} and <b>${cut(p.b.name)}</b> ${pid(p.b.num)}</span><button type="button" class="btn sm" data-keep="${p.a.id}" data-drop="${p.b.id}">Merge</button></div>`).join('')}<div class="end"><button class="btn" value="">Done</button></div>`);
  },
  async pair() {
    let p; try { p = await api('/a/pair', {}); } catch (e) { return toast(e.message); }
    const had = S.devices.length;
    const d = dialog(`<h3>Pair a phone</h3><p class="sub">Open Attendance Time on the phone and scan this code. The phone must be on the same network.</p><img class="qr" src="${p.qr}" alt="Pairing code"><div class="code">${p.code}</div><p class="sub" id="left" style="text-align:center;margin:4px 0 0"></p>${p.ips.length ? `<p class="sub" style="text-align:center;margin:8px 0 0">Typing it in? Use address ${esc(p.ips[0])}</p>` : '<p class="bad" style="text-align:center">This PC is not on a network.</p>'}<div class="end"><button class="btn" value="">Close</button></div>`);
    const t = setInterval(() => {
      const left = Math.max(0, Math.round((p.until - Date.now()) / 1000)), e = $('#left');
      if (!d.open) { clearInterval(t); api('/a/pair/cancel', {}).catch(() => {}); return; }
      if (e) e.textContent = left ? `Works once, for ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}` : 'This code has expired. Close and make a new one.';
      if (S.devices.length > had) { d.close(); toast('Phone paired'); }
    }, 500);
  },
  firewall() { run(() => api('/a/firewall', {}), 'Windows is asking for permission'); },
  export() { saveSheet([]); }, // pages.js asks which days first
  compact() { run(() => api('/a/compact', {}), (r) => `Compacted from ${size(r.before)} to ${size(r.after)}`); },
  check() { run(() => api('/a/check', {}), 'No problems found'); },
  clean() {
    const c = counts, l = [[c.oldSessions, 'old session'], [c.empty, 'empty session'], [c.leftovers, 'removed name'], [c.phones, 'unused phone'], [c.log, 'activity line']].filter((x) => x[0]).map((x) => n(...x));
    ask('Clean up now?', 'This deletes ' + l.join(', ') + '. A backup is made first.', 'Clean up', () => run(() => api('/a/clean', { ...plan, run: true }), 'Cleanup finished'), true);
  },
  backup() { run(() => api('/a/backup', {}), 'Backup made'); },
  second() {
    dialog(`<h3>Second backup folder</h3><p class="sub">Every backup is also copied here. Type a folder on a USB drive or a shared folder. Leave it empty to turn this off.</p><label class="f">Folder<input class="in" name="d" autocomplete="off" spellcheck="false" placeholder="D:\\Attendance backups" value="${esc(S.backupFolder)}"></label><div class="end"><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => {
      const folder = d.querySelector('form').d.value; run(() => api('/a/backup/folder', { folder }), folder.trim() ? 'Backups are copied there too' : 'Second folder turned off');
    });
  },
  async code() {
    let c; try { c = await api('/a/backup/code'); } catch (e) { return toast(e.message); }
    dialog(`<h3>Recovery code</h3><p class="sub">Write this down and keep it away from the ${machine} and the USB drive. If this ${machine} breaks, a backup cannot be opened without it.</p><div class="code small">${esc(c.code)}</div><div class="end"><button class="btn go" value="">Done</button></div>`);
  },
  folder() { api('/a/open', {}).catch((e) => toast(e.message)); },
  startover() {
    dialog(`<h3>Start over</h3><p class="sub">This opens the initial scan again. A backup is made first and phones stay paired.</p>
    <label class="opt"><input type="radio" name="k" value="keep" checked><span><b>Keep people and attendance</b><br><span class="sub">New people go to Regular again</span></span></label>
    <label class="opt"><input type="radio" name="k" value="erase"><span><b>Erase everything</b><br><span class="sub">Deletes ${n(S.people.length, 'person', 'people')}, their faces and all attendance</span></span></label>
    <label class="f" id="conf" hidden>Type ERASE to confirm<input class="in" name="c" autocomplete="off"></label>
    <div class="end"><button class="btn" value="">Cancel</button><button class="btn warn" value="ok" id="so">Start over</button></div>`, (d) => {
      const f = d.querySelector('form'), keep = f.k.value === 'keep';
      run(() => api('/a/startover', { keep, confirm: f.c.value.trim() }), 'The initial scan is open');
    });
    const f = $('#dlg form'), up = () => { const er = f.k.value === 'erase'; $('#conf').hidden = !er; $('#conf').style.display = er ? '' : 'none'; $('#so').disabled = er && f.c.value.trim() !== 'ERASE'; };
    f.oninput = up; up();
  }
};
function move(ids) { const to = page === 'new' ? 'regular' : 'new'; picked.clear(); run(() => api('/a/move', { ids, status: to }), `${n(ids.length, 'person', 'people')} moved to ${to === 'new' ? 'New' : 'Regular'}`); }
function restore(name, code) {
  run(async () => {
    try { await api('/a/restore', { name, code }); toast('Backup restored'); } catch (e) {
      if (!e.code) throw e;
      dialog(`<h3>${code ? 'That code does not fit' : 'Recovery code'}</h3><p class="sub">This backup was made on another server. Type the recovery code shown there, under Maintenance.</p><label class="f">Code<input class="in" name="c" required autocomplete="off" spellcheck="false" placeholder="ABCD-2345-..."></label><div class="end"><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Restore</button></div>`, (d) => restore(name, d.querySelector('form').c.value));
    }
  });
}
function who(id) {
  const names = S.people;
  dialog(`<img class="photo sm" id="pimg" alt="Face to review"><h3>Who is this?</h3><button type="button" class="btn wide" id="known1">Pick from photos</button><p class="sub">Or type a name. Left empty, they are added as Unknown.</p><div class="namebox"><label class="f">Name<input class="in" name="n" maxlength="80" autocomplete="off" data-suggest="${id}" data-review="1"></label></div><div class="end"><button class="btn" value="">Cancel</button><button class="btn go" value="ok">Save and count</button></div>`, (d) => {
    const name = d.querySelector('form').n.value.trim().replace(/\s+/g, ' '), all = meant(names, name), same = all[0];
    if (all.length > 1) return setTimeout(() => pick(id, true, name));
    run(() => api('/a/review', { id, person: same ? same.id : '', name }), same ? 'Counted as ' + called(same) : 'Added and counted');
  });
  putPhoto($('#pimg'), id, '/a/review/photo');
  $('#known1').onclick = () => { $('#dlg').close(); same(id, true); };
}
async function putPhoto(img, id, path = '/a/photo') {
  try {
    const r = await fetch(path + '?id=' + id, { headers: { 'X-Token': token } });
    if (!r.ok) throw 0;
    const u = URL.createObjectURL(await r.blob()); img.onload = () => URL.revokeObjectURL(u); img.src = u;
  } catch (e) { img.remove(); }
}
function photo(id) {
  const p = S.people.find((x) => x.id === id);
  const d = dialog(`<img class="photo" id="pimg" alt="Photo of ${esc(p.name)}"><h3 style="text-align:center">${cut(p.name)}</h3>${p.num ? `<p class="sub" style="text-align:center">${pid(p.num)}</p>` : ''}<p class="sub" style="text-align:center">Taken ${short(p.createdAt)}, ${time(p.createdAt)}, ${cut(p.createdBy)}</p><div class="end"><button class="btn" value="">Close</button><button type="button" class="btn go" id="ped">Edit details</button></div>`);
  putPhoto($('#pimg'), id); $('#ped').onclick = () => { d.close(); edit(id); };
}
// Everyone registered, most alike first, to say who an Unknown person or a face to review is.
async function same(id, review) {
  if (!review) return hold([id], () => pick(id, review));
  return pick(id, review);
}
async function pick(id, review, typed = '') {
  let order; try { order = await api('/a/alike?id=' + id); } catch (e) { return toast(e.message); }
  const people = order.map((x) => S.people.find((p) => p.id === x)).filter(Boolean), who = review ? 'this face' : called(S.people.find((p) => p.id === id)), from = review ? '/a/review/photo' : '/a/photo';
  if (!people.length) return toast('Nobody is registered yet');
  const d = dialog(`<img class="photo sm" id="pimg" alt="Photo of ${esc(who)}"><h3 class="mid">Who is this?</h3><p class="sub mid">Most alike first. Not sure? Cancel and nothing changes.</p><input class="in" id="ps" type="search" placeholder="Search" aria-label="Search registered people" autocomplete="off"><div class="pickers">${people.map((p) => `<button type="button" data-same="${p.id}">${p.hasPhoto ? `<img alt="" data-lazy="${p.id}">` : face(p)}<span>${cut(p.name)}${idLine(p)}</span></button>`).join('')}</div><div class="end"><button class="btn" value="">Cancel</button></div>`);
  putPhoto($('#pimg'), id, from);
  d.querySelectorAll('[data-same]').forEach((b) => { const x = editor(b.dataset.same); if (x) { b.disabled = true; b.title = x + ' is editing this person'; } });
  const see = new IntersectionObserver((l) => l.forEach((x) => { if (x.isIntersecting) { see.unobserve(x.target); putPhoto(x.target, x.target.dataset.lazy); } }), { root: d.querySelector('.pickers'), rootMargin: '200px' });
  d.querySelectorAll('[data-lazy]').forEach((x) => see.observe(x));
  $('#ps').oninput = (e) => d.querySelectorAll('[data-same]').forEach((b) => b.hidden = !finds(people.find((x) => x.id === b.dataset.same), e.target.value));
  if (typed) { $('#ps').value = typed; $('#ps').oninput({ target: $('#ps') }); }
  $('#ps').onkeydown = (e) => { if (e.key === 'Enter') e.preventDefault(); };
  d.querySelectorAll('[data-same]').forEach((b) => b.onclick = () => {
    see.disconnect();
    const p = people.find((x) => x.id === b.dataset.same);
    d.onclose = null; d.close();
    confirmSame(id, review, p);
  });
}
/** Shows both faces and asks, because joining cannot be undone. */
function confirmSame(id, review, p) {
  const who = review ? 'this face' : called(S.people.find((x) => x.id === id)), from = review ? '/a/review/photo' : '/a/photo';
  hold(review ? [p.id] : [id, p.id], () => {
    dialog(`<div class="pair"><img class="photo" id="pa" alt="Photo of ${esc(who)}">${p.hasPhoto ? `<img class="photo" id="pb" alt="Photo of ${esc(p.name)}">` : ''}</div><h3>Is this ${cut(called(p))}?</h3><p class="sub">${review ? `They are counted as ${cut(called(p))}` : `${cut(who)} and their attendance move to ${cut(called(p))}`}, and the app learns this look. ${cut(called(p))} keeps their own name, birthday, gender and ID. That cannot be undone.</p><div class="end"><button class="btn" value="">No</button><button class="btn go" value="ok">Yes, same person</button></div>`,
      () => { dirty = false; run(() => review ? api('/a/review', { id, person: p.id }) : api('/a/merge', { keep: p.id, drop: id }), review ? 'Counted as ' + called(p) : 'Joined with ' + called(p)); });
    putPhoto($('#pa'), id, from); if (p.hasPhoto) putPhoto($('#pb'), p.id);
  });
}

// ---- photos in lists ----

// Each photo is fetched once, and only when its row comes near the screen, so long lists stay quick.
const thumbs = new Map(); // id -> the picture's address, or '' while it is on the way
function showThumb(el, url) {
  if (el.querySelector('img')) return;
  const i = document.createElement('img'); i.alt = ''; i.src = url; el.append(i);
}
const nearby = new IntersectionObserver((l) => l.forEach(async (x) => {
  if (!x.isIntersecting) return;
  const el = x.target, id = el.dataset.ph;
  nearby.unobserve(el);
  if (thumbs.has(id)) { if (thumbs.get(id)) showThumb(el, thumbs.get(id)); else setTimeout(() => nearby.observe(el), 300); return; }
  thumbs.set(id, '');
  try {
    const r = await fetch('/a/photo?id=' + id, { headers: { 'X-Token': token } });
    if (!r.ok) throw 0;
    thumbs.set(id, URL.createObjectURL(await r.blob()));
    document.querySelectorAll(`[data-ph="${id}"]`).forEach((e) => showThumb(e, thumbs.get(id)));
  } catch (e) { thumbs.delete(id); } // the initials stay
}), { rootMargin: '200px' });
// Pages are redrawn as text, so new rows are noticed here. A photo already fetched goes in before anything is painted.
new MutationObserver((l) => l.forEach((m) => m.addedNodes.forEach((n) => {
  if (n.nodeType !== 1) return;
  [...(n.matches('[data-ph]') ? [n] : []), ...n.querySelectorAll('[data-ph]')].forEach((el) => thumbs.get(el.dataset.ph) ? showThumb(el, thumbs.get(el.dataset.ph)) : nearby.observe(el));
}))).observe(document.documentElement, { childList: true, subtree: true });

// ---- names suggested under the field while it is typed in ----

const SUGGESTED = 5;
/** Lists the registered people whose name or ID holds what was typed, the most alike face first. */
function suggest(input) {
  let s = input.suggest;
  if (!s) {
    const id = input.dataset.suggest, box = document.createElement('div');
    box.className = 'sugg'; box.hidden = true;
    input.closest('.namebox').append(box);
    box.onmousedown = (e) => e.preventDefault(); // the field keeps the focus, so the list stays
    s = input.suggest = { box, rows: new Map(), order: [], at: -1 };
    api('/a/alike?id=' + id).then((o) => { s.order = o; suggest(input); }).catch(() => {});
    input.addEventListener('blur', () => { box.hidden = true; });
    input.addEventListener('focus', () => suggest(input));
    input.addEventListener('keydown', (e) => {
      const l = [...box.querySelectorAll('button')];
      if (box.hidden || !l.length) return;
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') s.at = (Math.max(s.at, e.key === 'ArrowDown' ? -1 : 0) + (e.key === 'ArrowDown' ? 1 : l.length - 1)) % l.length;
      else if (e.key === 'Enter' && s.at >= 0) l[s.at].click();
      else if (e.key === 'Escape') box.hidden = true;
      else return;
      e.preventDefault();
      l.forEach((b, i) => b.classList.toggle('on', i === s.at));
    });
  }
  const id = input.dataset.suggest, q = input.value.trim().replace(/\s+/g, ' ').toLowerCase();
  const rank = new Map(s.order.map((x, i) => [x, i]));
  const all = q ? S.people.filter((p) => p.id !== id && !unknown(p) && finds(p, q)).sort((a, b) => (rank.has(a.id) ? rank.get(a.id) : Infinity) - (rank.has(b.id) ? rank.get(b.id) : Infinity) || a.name.localeCompare(b.name)) : [];
  s.at = -1; s.box.hidden = !all.length || document.activeElement !== input;
  s.box.replaceChildren(...all.slice(0, SUGGESTED).map((p) => {
    let b = s.rows.get(p.id);
    if (!b) {
      b = document.createElement('button'); b.type = 'button';
      b.innerHTML = `${face(p)}<span><span class="nm"></span><small class="pid">${[pid(p.num), p.birthday && 'born ' + day(p.birthday).replace(/^\D+, /, '')].filter(Boolean).join(' · ')}</small></span>`;
      b.onclick = () => {
        const d = $('#dlg'), x = editor(p.id);
        if (x) return toast(x + ' is editing this person');
        if (d.open) { d.onclose = null; d.close(); }
        s.box.hidden = true; input.blur();
        confirmSame(id, !!input.dataset.review, p);
      };
      s.rows.set(p.id, b);
    }
    const i = p.name.toLowerCase().indexOf(q);
    b.querySelector('.nm').innerHTML = i < 0 ? esc(p.name) : esc(p.name.slice(0, i)) + '<mark>' + esc(p.name.slice(i, i + q.length)) + '</mark>' + esc(p.name.slice(i + q.length));
    b.classList.remove('on');
    return b;
  }));
  if (all.length > SUGGESTED) s.box.insertAdjacentHTML('beforeend', `<p class="sub">${all.length - SUGGESTED} more. Keep typing.</p>`);
}
document.addEventListener('input', (e) => { if (e.target.dataset.suggest) suggest(e.target); });

function edit(id) { hold([id], () => editBox(id)); }
function editBox(id) {
  const p = S.people.find((x) => x.id === id), was = seen(p), others = S.people.filter((x) => x.id !== id && !unknown(x));
  const d = dialog(`${p.hasPhoto ? '<img class="photo sm" id="pimg" alt="Photo of this person">' : ''}<h3>${unknown(p) ? 'Who is this?' : 'Edit person'}</h3>${unknown(p) && others.length ? '<button type="button" class="btn wide" id="known1">Already registered? Pick from photos</button>' : ''}<div class="namebox"><label class="f">Name<input class="in" name="n" maxlength="80" required value="${unknown(p) ? '' : esc(p.name)}" placeholder="${esc(p.name)}" ${unknown(p) ? `data-suggest="${id}"` : 'list="known"'} autocomplete="off"></label></div><datalist id="known">${others.map((x) => `<option value="${esc(x.name)}">`).join('')}</datalist><label class="f">Birthday<input class="in" type="date" name="b" value="${esc(p.birthday)}"></label><label class="f">Gender<select name="g"><option value="">Not set</option><option value="male" ${p.gender === 'male' ? 'selected' : ''}>Male</option><option value="female" ${p.gender === 'female' ? 'selected' : ''}>Female</option></select></label>
  <div class="end"><button type="button" class="btn warn left" id="rm">Remove</button><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => {
    const f = d.querySelector('form'); saveDetails(id, f.n.value, f.b.value, f.g.value, was);
  });
  if (p.hasPhoto) putPhoto($('#pimg'), id);
  if ($('#known1')) $('#known1').onclick = () => { d.close(); same(id); };
  $('#rm').onclick = () => { d.close(); removePerson(p); };
}
/** What was on screen when typing began, so a later change by someone else is not overwritten unseen. */
const seen = (p) => ({ name: p.name, birthday: p.birthday, gender: p.gender });
function saveDetails(id, name, birthday, gender, was) {
  const data = { id, name, birthday, gender, was }, plain = name.trim().replace(/\s+/g, ' ').toLowerCase();
  // Two people can share a name: only ask when the name is being changed to one that is taken.
  const sames = was && was.name.toLowerCase() === plain ? [] : meant(S.people.filter((x) => x.id !== id && !unknown(x)), plain);
  const save = (d) => run(async () => {
    try { await api('/a/person', d); toast('Saved'); } catch (e) {
      if (e.code !== 'stale') throw e;
      const t = e.body.now, line = (x) => cut(x.name) + (x.birthday ? ', born ' + day(x.birthday) : '') + (x.gender ? ', ' + x.gender : '');
      hold([id], () => dialog(`<h3>${cut(e.body.by)} changed this person first</h3><p class="sub">Your change is not saved yet.</p><p><b>Now</b><br>${line(t)}</p><p><b>Yours</b><br>${line(d)}</p><div class="end"><button class="btn" value="">Keep theirs</button><button class="btn go" value="ok">Save mine instead</button></div>`, () => save({ ...d, was: t })));
    }
  });
  if (!sames.length) return save(data);
  const same = sames[0], born = (x) => pid(x.num) + (x.birthday ? ', born ' + day(x.birthday) : '');
  hold([...sames.map((x) => x.id), id], () => {
    const which = sames.length > 1 ? `<label class="f">Which one<select name="w">${sames.map((x) => `<option value="${x.id}">${esc(born(x))}</option>`).join('')}</select></label>` : `<p class="sub">${esc(born(same))}</p>`;
    const e = dialog(`<h3>${cut(same.name)} already exists</h3>${which}<p class="sub">If this is the same person, both entries and their attendance are joined. That cannot be undone.</p><div class="end"><button class="btn" value="">Cancel</button><button type="button" class="btn" id="diff">Different person</button><button class="btn go" value="ok">Same person</button></div>`, (d) => {
      const w = d.querySelector('[name=w]');
      run(() => api('/a/merge', { keep: w ? w.value : same.id, drop: id }), 'Joined');
    });
    $('#diff').onclick = () => { e.close(); save(data); };
  });
}
function removePerson(p) { hold([p.id], () => ask('Remove ' + cut(called(p)) + '?', 'Their photo and face data are deleted right away. Days already counted keep the name.', 'Remove', () => run(() => api('/a/person/remove', { id: p.id }), 'Removed'), true)); }

document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset;
  if (d.go) { view = d.go; shown = ''; counts = null; load(true); }
  else if (d.do) acts[d.do]();
  else if (d.page) { page = d.page; picked.clear(); page === 'review' ? load(true) : draw(true); }
  else if (d.one) move([d.one]);
  else if (d.is) run(() => api('/a/review', { id: d.review, person: d.is }), 'Counted');
  else if (d.who) who(d.who);
  else if (d.dropReview) ask('Remove this face?', 'The photo and face data are deleted and nobody is counted.', 'Remove', () => run(() => api('/a/review', { id: d.dropReview, drop: true }), 'Removed'), true);
  else if (d.edit) edit(d.edit);
  else if (d.merge) same(d.merge);
  else if (d.photo) photo(d.photo);
  else if (d.session) { shown = d.session; load(true); }
  else if (d.mark) { const s = S.sessions.find((x) => x.id === shown) || current(); run(() => api('/a/mark', { session: s.id, person: d.mark, present: b.getAttribute('aria-pressed') !== 'true' })); }
  else if (d.unpair) { const x = S.devices.find((y) => y.id === d.unpair); ask('Unpair ' + cut(x.name) + '?', 'It stops counting and has to be paired again.', 'Unpair', () => run(() => api('/a/unpair', { id: d.unpair }), 'Unpaired'), true); }
  else if (d.restore) ask('Restore this backup?', 'Everything goes back to how it was then. Today’s data is backed up first and phones stay paired.', 'Restore', () => restore(d.restore), true);
  else if (d.month) { const [y, m] = month.split('-').map(Number); month = iso(new Date(y, m - 1 + +d.month, 1)).slice(0, 7); draw(true); }
  else if (d.keep) { $('#dlg').close(); run(() => api('/a/merge', { keep: d.keep, drop: d.drop }), 'Merged'); }
});
document.addEventListener('input', (e) => { if (e.target.id === 'find') { find = e.target.value; draw(true); } });
document.addEventListener('change', async (e) => {
  const t = e.target, d = t.dataset;
  if (d.pick) { t.checked ? picked.add(d.pick) : picked.delete(d.pick); draw(true); }
  else if (t.id === 'all') { by(page).filter((p) => finds(p, find)).forEach((p) => t.checked ? picked.add(p.id) : picked.delete(p.id)); draw(true); }
  else if (d.plan || t.id === 'months') {
    if (d.plan === 'old') plan.oldMonths = t.checked ? +$('#months').value : 0; else if (t.id === 'months') { if (plan.oldMonths) plan.oldMonths = +t.value; else return; } else plan[d.plan] = t.checked;
    try { counts = await api('/a/clean', { ...plan, run: false }); } catch (x) { toast(x.message); } t.blur(); draw(true);
  }
});
// ---- told, not asking ----
// One call stays open and the server writes a line on it when something changed. Only
// then is anything fetched. An empty line also comes every 10 seconds, so a dead one is noticed.
let ahead = 0, line = null, wake = () => {}; // ahead: the server's clock next to this one
const changed = () => { load(false); if (mine()) loadX(false); };
async function listen() {
  let wait = 1000;
  for (;;) {
    while (document.hidden) await new Promise((ok) => { wake = ok; });
    const stop = line = new AbortController();
    let quiet, silence = 25000; // how long without a line before the server counts as gone
    const alive = () => { clearTimeout(quiet); quiet = setTimeout(() => stop.abort(), silence); };
    try {
      alive();
      const r = await fetch('/a/events', { headers: { 'X-Token': token }, signal: stop.signal });
      if (r.status === 401) return location.reload(); // no longer a helper
      if (!r.ok) throw new Error('no line');
      if (!r.headers.get('X-Beat')) silence = 150000; // an older server speaks only once a minute
      alive();
      for (const reader = r.body.getReader(); ;) {
        const { value, done } = await reader.read();
        if (done) break;
        alive(); wait = 1000;
        if (value.some((c) => c !== 10)) changed(); // an empty line only says "still here"
      }
    } catch (e) { /* tried again below */ }
    clearTimeout(quiet);
    if (document.hidden) continue;
    changed(); // says so when the server is gone
    await new Promise((ok) => { wake = ok; setTimeout(ok, wait); });
    wait = Math.min(wait * 2, 5000); // soon back after the server is
  }
}
addEventListener('online', () => wake());
document.addEventListener('visibilitychange', () => { if (document.hidden) line?.abort(); else wake(); });
// What moves with the clock alone, such as which session is on, is drawn again from what is here.
setInterval(() => { if (S && !document.hidden) { S.now = Date.now() + ahead; draw(false); } }, 2000);
// The pages come from scripts that follow this one.
addEventListener('DOMContentLoaded', () => { load(true); listen(); });
