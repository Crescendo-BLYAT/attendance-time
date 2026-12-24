'use strict';
const token = location.hash.slice(1) || sessionStorage.t; sessionStorage.t = token;
const $ = (q) => document.querySelector(q);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => '&#' + c.charCodeAt(0) + ';');
let S = null, view = 'today', page = 'new', picked = new Set(), find = '', marks = [], shown = '', busy = false, plan = { oldMonths: 0, empty: true, leftovers: true, phones: false, log: true }, counts = null, dups = null, month = '', lastDraw = '';

async function api(path, data) {
  const r = await fetch(path, { method: data === undefined ? 'GET' : 'POST', headers: { 'X-Token': token }, body: data === undefined ? undefined : JSON.stringify(data) });
  const j = await r.json();
  if (!r.ok) throw new Error(j.error || 'Something went wrong');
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
  today: '<path d="M4 6h16v14H4zM4 10h16M8 3v4M16 3v4"/>', people: '<circle cx="9" cy="8" r="3.500"/><path d="M3 20c0-3.500 2.500-6 6-6s6 2.500 6 6M16 5a3.200 3.200 0 0 1 0 6.200M17.500 14.300c2.200.8 3.500 2.900 3.500 5.700"/>',
  phones: '<rect x="7" y="2.500" width="10" height="19" rx="2.500"/><path d="M11 18.500h2"/>', sheets: '<path d="M4 4h16v16H4zM4 9.500h16M4 15h16M10 4v16"/>',
  care: '<ellipse cx="12" cy="5.500" rx="7.500" ry="3"/><path d="M4.500 5.500v13c0 1.700 3.400 3 7.500 3s7.500-1.300 7.500-3v-13M4.500 12c0 1.700 3.400 3 7.500 3s7.500-1.300 7.500-3"/>',
  settings: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>'
};
const cam = '<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3.500" y="4" width="17" height="16" rx="3.500"/><circle cx="9" cy="9.500" r="1.600"/><path d="M4 17l5-4.500 3.500 3 3-2.500 4.500 4"/></svg>';
const unknown = (p) => /^Unknown-\d+$/.test(p.name);
const photoBtn = (p) => p.hasPhoto ? `<button class="ph" data-photo="${p.id}" aria-label="Photo of ${esc(p.name)}" title="Photo">${cam}</button>` : '';
const tabs = [['today', 'Today'], ['people', 'People'], ['phones', 'Phones'], ['sheets', 'Sheets'], ['care', 'Maintenance'], ['settings', 'Settings']];
const by = (s) => S.people.filter((p) => p.status === s);
const today = () => iso(new Date(S.now));
const current = () => { const d = new Date(S.now), m = d.getHours() * 60 + d.getMinutes(), l = S.sessions.filter((x) => x.date === today()); return l.find((x) => !x.closed && x.start <= m && x.end > m) || l[0]; };

function drawNav() {
  const fresh = by('new').length;
  $('#nav').innerHTML = '<img class="logo" src="logo.jpg" alt="Attendance Time">' + tabs.map(([k, t]) =>
    `<button data-go="${k}" ${view === k ? 'aria-current="page"' : ''}><svg viewBox="0 0 24 24" aria-hidden="true">${icon[k]}</svg>${t}${k === 'people' && fresh ? `<span class="n" title="New people">${fresh}</span>` : ''}</button>`).join('') +
    `<div class="foot"><b>${esc(S.name)}</b><br>${S.ips.length ? 'Running at ' + esc(S.ips[0]) : 'Not on a network'}</div>`;
}

const views = {
  today() {
    const s = shown && S.sessions.find((x) => x.id === shown) || current();
    const past = S.sessions.filter((x) => !s || x.id !== s.id).slice(0, 12);
    let h = `<div class="head"><h1>${s ? day(s.date) : 'Today'}</h1><div class="act">${s ? `<button class="btn" data-do="close">${s.closed ? 'Open again' : 'End session'}</button><button class="btn warn" data-do="delsession">Delete</button>` : ''}</div></div>`;
    if (S.initial) h += `<div class="note"><div><b>The initial scan is open</b><p class="sub">Everyone added now goes to the Regular page. It ends by itself after the first session.</p></div><button class="btn go" data-do="endinitial">End it now</button></div>`;
    if (!s) h += `<div class="card empty">No session yet today. Start counting on any paired phone.</div>`;
    else {
      const at = {}; marks.forEach((m) => { if (m.present) at[m.person] = m; });
      const ph = S.devices.filter((d) => d.counting === s.id);
      h += `<div class="card pad" style="display:flex;justify-content:space-between;align-items:flex-end;gap:20px"><div><div class="big"><span>${Object.keys(at).filter((id) => S.people.some((p) => p.id === id)).length}</span>of ${S.people.length} present</div><p class="sub">${hm(s.start)} till ${hm(s.end)}${s.room ? ', ' + esc(s.room) : ''}</p></div><p class="sub" style="text-align:right">${ph.length ? 'Counting now:<br>' + ph.map((d) => esc(d.name)).join(', ') : s.closed ? 'Session ended' : 'No phone is counting'}</p></div>`;
      h += ['regular', 'new'].map((k) => { const l = by(k); return l.length ? `<section><h2>${k === 'regular' ? 'Regular' : 'New'}</h2><div class="card names">${l.map((p) => `<div class="nm"><button data-mark="${p.id}" aria-pressed="${!!at[p.id]}" title="Click to correct"><span>${esc(p.name)}</span>${at[p.id] ? `<span class="sub" title="${esc(at[p.id].device)}">${at[p.id].manual ? 'By hand' : time(at[p.id].at)}</span>` : '<span class="sub bad">Not seen</span>'}</button>${photoBtn(p)}</div>`).join('')}</div></section>` : ''; }).join('');
    }
    if (past.length) h += `<section><h2>Other sessions</h2><div class="card">${past.map((x) => `<div class="row"><div><b>${day(x.date)}</b><p class="sub">${hm(x.start)} till ${hm(x.end)}${x.room ? ', ' + esc(x.room) : ''}</p></div><div style="display:flex;align-items:center;gap:16px"><span class="sub">${x.count} present</span><button class="btn sm" data-session="${x.id}">Open</button></div></div>`).join('')}</div></section>`;
    return h;
  },
  people() {
    const all = by(page), l = all.filter((p) => p.name.toLowerCase().includes(find.toLowerCase())), to = page === 'new' ? 'Regular' : 'New';
    picked = new Set([...picked].filter((id) => all.some((p) => p.id === id)));
    return `<div class="head"><h1>People</h1><div class="act"><input class="in search" id="find" type="search" placeholder="Search" aria-label="Search people" value="${esc(find)}"><button class="btn" data-do="dups">Find duplicates</button></div></div>
    <div class="head"><div class="seg"><button data-page="regular" aria-pressed="${page === 'regular'}">Regular ${by('regular').length}</button><button data-page="new" aria-pressed="${page === 'new'}">New ${by('new').length}</button></div>
    <button class="btn go" data-do="move" ${picked.size ? '' : 'disabled'}>Move ${picked.size || ''} to ${to}</button></div>
    <p class="sub" style="padding:0 18px;margin-top:-10px">${page === 'new' ? 'Seen after the initial scan. They stay on page 2 of the sheet until you move them.' : 'On page 1 of the sheet.'}</p>
    <div class="card">${l.length ? `<table><thead><tr><th><input type="checkbox" id="all" aria-label="Choose everyone" ${l.every((p) => picked.has(p.id)) ? 'checked' : ''}></th><th>Name</th><th>Birthday</th><th>Gender</th><th>Added</th><th></th></tr></thead><tbody>${l.map((p) => `<tr><td><input type="checkbox" data-pick="${p.id}" aria-label="Choose ${esc(p.name)}" ${picked.has(p.id) ? 'checked' : ''}></td><td><span class="who"><button class="t ${unknown(p) ? 'bad' : ''}" data-edit="${p.id}" title="Edit">${esc(p.name)}</button>${photoBtn(p)}</span></td><td>${p.birthday ? short(new Date(p.birthday + 'T00:00').getTime()) : '<span class="sub">Not set</span>'}</td><td>${{ male: 'Male', female: 'Female' }[p.gender] || '<span class="sub">Not set</span>'}</td><td class="sub">${short(p.createdAt)}, ${esc(p.createdBy)}</td><td style="white-space:nowrap"><button class="btn sm" data-edit="${p.id}">Edit</button> <button class="btn sm" data-one="${p.id}">Move to ${to}</button></td></tr>`).join('')}</tbody></table>`
      : `<div class="empty">${find ? 'Nobody matches that search.' : page === 'new' ? 'No new people. Anyone new after the initial scan shows up here.' : 'Nobody yet. Register people on a paired phone.'}</div>`}</div>`;
  },
  phones() {
    return `<div class="head"><h1>Phones</h1><button class="btn go" data-do="pair">Pair a phone</button></div>
    <div class="card">${S.devices.length ? S.devices.map((d) => `<div class="row"><div><b>${esc(d.name)}</b><p class="sub">${d.online ? d.counting ? 'Counting now' : 'Connected' : 'Last seen ' + short(d.lastSeen) + ', ' + time(d.lastSeen)}</p></div><div style="display:flex;align-items:center;gap:16px"><span class="${d.online ? 'ok' : 'sub'}">${d.online ? 'Online' : 'Offline'}</span><button class="btn sm" data-unpair="${d.id}">Unpair</button></div></div>`).join('') : '<div class="empty">No phones yet. Choose Pair a phone, then scan the code with the app.</div>'}</div>
    <div class="card"><div class="row"><div><b>Phones cannot connect?</b><p class="sub">Let this program through Windows Firewall on private networks. Windows will ask you to confirm.</p></div><button class="btn" data-do="firewall">Allow</button></div></div>`;
  },
  sheets() {
    if (!month) month = today().slice(0, 7);
    const [y, m] = month.split('-').map(Number), ss = S.sessions.filter((x) => x.date.startsWith(month));
    return `<div class="head"><h1>Sheets</h1></div>
    <div class="card"><div class="row"><button class="btn sm" data-month="-1" aria-label="Previous month">Previous</button><b style="font-size:19px;font-weight:600">${ML[m - 1]} ${y}</b><button class="btn sm" data-month="1" ${month >= today().slice(0, 7) ? 'disabled' : ''} aria-label="Next month">Next</button></div>
    <div class="row"><div><b>Page 1, Regular</b><p class="sub">${n(by('regular').length, 'person', 'people')}</p></div></div><div class="row"><div><b>Page 2, New</b><p class="sub">${n(by('new').length, 'person', 'people')}</p></div></div>
    <div class="row"><div><b>Days counted</b><p class="sub">${new Set(ss.map((x) => x.date)).size}</p></div><button class="btn go" data-do="export">Save as Excel</button></div></div>`;
  },
  care() {
    const c = counts || {}, box = (k, t, sub, v) => `<label class="pick"><input type="checkbox" data-plan="${k}" ${plan[k] ? 'checked' : ''}><span>${t}<br><span class="sub">${sub}</span></span><span class="c">${v ?? ''}</span></label>`;
    return `<div class="head"><h1>Maintenance</h1></div>
    <div class="two"><section><h2>Database</h2><div class="card"><div class="row"><div><b>Compact</b><p class="sub">Now ${size(S.size)}. Checks the file, then frees unused space.</p></div><button class="btn" data-do="compact">Compact</button></div>
    <div class="row"><div><b>Check for problems</b><p class="sub">Reads the whole file. Changes nothing.</p></div><button class="btn" data-do="check">Check</button></div></div></section>
    <section><h2>Initial scan</h2><div class="card"><div class="row"><div><b>${S.initial ? 'Open now' : 'Finished'}</b><p class="sub">${S.initial ? 'New people now go to Regular.' : 'New people now go to New.'}</p></div>${S.initial ? '<button class="btn" data-do="endinitial">End it now</button>' : ''}</div>
    <div class="row"><div><b>Start over</b><p class="sub">Goes back to the initial scan.</p></div><button class="btn warn" data-do="startover">Start over</button></div></div></section></div>
    <section><h2>Cleanup</h2><div class="card">
    <label class="pick"><input type="checkbox" data-plan="old" ${plan.oldMonths ? 'checked' : ''}><span>Old attendance<br><span class="sub">Deletes whole months, so save the sheets first</span></span><select id="months" aria-label="Older than">${[3, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === (plan.oldMonths || 12) ? 'selected' : ''}>Older than ${x} months</option>`).join('')}</select><span class="c">${counts ? n(c.oldSessions, 'session') : ''}</span></label>
    ${box('empty', 'Empty sessions', 'Past sessions where nobody was counted', counts && n(c.empty, 'session'))}${box('leftovers', 'Removed people', 'Names left behind with no attendance', counts && n(c.leftovers, 'name'))}${box('phones', 'Unused phones', 'Not connected for 90 days. They need pairing again', counts && n(c.phones, 'phone'))}${box('log', 'Old activity', 'Activity lines older than 90 days', counts && n(c.log, 'line'))}
    <div class="row"><p class="sub">A backup is made first.</p><button class="btn go" data-do="clean" ${counts && Object.values(counts).some(Boolean) ? '' : 'disabled'}>Clean up</button></div></div></section>
    <section><h2>Backups</h2><div class="card"><div class="row"><div><b>${S.backups.length ? 'Last backup ' + short(S.backups[0].at) + ', ' + time(S.backups[0].at) : 'No backup yet'}</b><p class="sub">Made every day by itself. The last 14 are kept.</p></div><div class="act"><button class="btn" data-do="folder">Open folder</button><button class="btn" data-do="backup">Back up now</button></div></div>
    ${S.backups.slice(0, 5).map((b) => `<div class="row"><div>${short(b.at)}, ${time(b.at)}<p class="sub">${esc(b.name.replace(/^\S+ \S+ /, '').replace('.db', '').replace(/^./, (x) => x.toUpperCase()))}, ${size(b.size)}</p></div><button class="btn sm" data-restore="${esc(b.name)}">Restore</button></div>`).join('')}</div></section>
    <section><h2>Activity</h2><div class="card">${S.log.length ? S.log.slice(0, 8).map((l) => `<div class="row" style="min-height:46px"><span>${esc(l.text)}</span><span class="sub" style="flex:none">${short(l.at)}, ${time(l.at)}</span></div>`).join('') : '<div class="empty">Nothing yet.</div>'}</div></section>`;
  },
  settings() {
    return `<div class="head"><h1>Settings</h1><button class="btn go" data-do="save">Save</button></div>
    <div class="card"><div class="row"><div><b>Server name</b><p class="sub">Shown on the phones</p></div><input class="in" id="sname" maxlength="40" value="${esc(S.name)}" aria-label="Server name"></div>
    <label class="row"><div><b>Start with Windows</b><p class="sub">Opens quietly in the tray</p></div><input type="checkbox" id="auto" ${S.autostart ? 'checked' : ''}></label>
    <div class="row"><div><b>Delete old attendance by itself</b><p class="sub">Checked once a day, after the backup</p></div><select id="automonths" aria-label="Delete old attendance">${[0, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === S.autoMonths ? 'selected' : ''}>${x ? 'After ' + x + ' months' : 'Never'}</option>`).join('')}</select></div></div>
    <div class="card"><div class="row"><div><b>Address</b><p class="sub">Phones find this by themselves after pairing</p></div><span>${S.ips.length ? esc(S.ips[0]) + ', port ' + S.port : 'Not on a network'}</span></div><div class="row"><div><b>Version</b></div><span>${esc(S.version)}</span></div></div>`;
  }
};

function draw(force) {
  if (!S) return;
  const html = `<div>${views[view]()}</div>`;
  if (!force && html === lastDraw) { drawNav(); return; }
  const a = document.activeElement, id = a && a.id, pos = id === 'find' ? a.selectionStart : 0;
  // Do not redraw under someone who is typing or choosing.
  if (!force && a && $('#main').contains(a) && /^(INPUT|SELECT)$/.test(a.tagName) && a.type !== 'checkbox') return;
  lastDraw = html; drawNav(); $('#main').innerHTML = html;
  if (id === 'find') { const f = $('#find'); if (f) { f.focus(); f.setSelectionRange(pos, pos); } }
}

async function load(force) {
  if (busy) return; busy = true;
  try {
    S = await api('/a/state');
    const s = shown && S.sessions.find((x) => x.id === shown) || current();
    marks = view === 'today' && s ? await api('/a/marks?session=' + s.id) : [];
    if (view === 'care' && !counts) counts = await api('/a/clean', { ...plan, run: false });
  } catch (e) { toast(e.message === 'Failed to fetch' ? 'The server has stopped' : e.message); } finally { busy = false; }
  draw(force);
}
async function run(fn, ok) { try { const r = await fn(); if (ok) toast(typeof ok === 'function' ? ok(r) : ok); } catch (e) { toast(e.message); } counts = null; busy = false; await load(true); }

function dialog(html, onOk) {
  const d = $('#dlg'); d.innerHTML = '<form method="dialog">' + html + '</form>'; d.returnValue = '';
  d.onclose = () => { if (d.returnValue === 'ok' && onOk) onOk(d); };
  d.showModal(); return d;
}
const ask = (t, sub, ok, fn, warn) => dialog(`<h3>${t}</h3><p class="sub">${sub}</p><div class="end"><button class="btn" value="">Cancel</button><button class="btn ${warn ? 'warn' : 'go'}" value="ok">${ok}</button></div>`, fn);

const acts = {
  close() { const s = S.sessions.find((x) => x.id === shown) || current(); run(() => api('/a/session/close', { id: s.id, closed: !s.closed })); },
  delsession() { const s = S.sessions.find((x) => x.id === shown) || current(); ask('Delete this session?', `${day(s.date)}, ${hm(s.start)} till ${hm(s.end)}. ${n(s.count, 'person', 'people')} will no longer be counted for it. This cannot be undone.`, 'Delete', () => { shown = ''; run(() => api('/a/session/delete', { id: s.id }), 'Session deleted'); }, true); },
  endinitial() { ask('End the initial scan?', 'From now on, new people go to the New page.', 'End it', () => run(() => api('/a/initial/end', {}), 'Initial scan ended')); },
  move() { move([...picked]); },
  async dups() {
    let l; try { l = await api('/a/duplicates'); } catch (e) { return toast(e.message); }
    if (!l.length) return toast('No duplicates found');
    dialog(`<h3>Possible duplicates</h3><p class="sub">These faces look alike. Merging keeps the first name and joins their attendance. It cannot be undone, so check first.</p>${l.slice(0, 20).map((p) => `<div class="opt" style="align-items:center;justify-content:space-between;cursor:default"><span><b>${esc(p.a.name)}</b> and <b>${esc(p.b.name)}</b></span><button type="button" class="btn sm" data-keep="${p.a.id}" data-drop="${p.b.id}">Merge</button></div>`).join('')}<div class="end"><button class="btn" value="">Done</button></div>`);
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
  export() { run(() => api('/a/export', { month }), (r) => 'Saved in Downloads as ' + r.file); },
  compact() { run(() => api('/a/compact', {}), (r) => `Compacted from ${size(r.before)} to ${size(r.after)}`); },
  check() { run(() => api('/a/check', {}), 'No problems found'); },
  clean() {
    const c = counts, l = [[c.oldSessions, 'old session'], [c.empty, 'empty session'], [c.leftovers, 'removed name'], [c.phones, 'unused phone'], [c.log, 'activity line']].filter((x) => x[0]).map((x) => n(...x));
    ask('Clean up now?', 'This deletes ' + l.join(', ') + '. A backup is made first.', 'Clean up', () => run(() => api('/a/clean', { ...plan, run: true }), 'Cleanup finished'), true);
  },
  backup() { run(() => api('/a/backup', {}), 'Backup made'); },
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
  },
  save() { run(() => api('/a/settings', { name: $('#sname').value, autoMonths: +$('#automonths').value, autostart: $('#auto').checked }), 'Saved'); }
};
function move(ids) { const to = page === 'new' ? 'regular' : 'new'; picked.clear(); run(() => api('/a/move', { ids, status: to }), `${n(ids.length, 'person', 'people')} moved to ${to === 'new' ? 'New' : 'Regular'}`); }
async function putPhoto(img, id) {
  try {
    const r = await fetch('/a/photo?id=' + id, { headers: { 'X-Token': token } });
    if (!r.ok) throw 0;
    const u = URL.createObjectURL(await r.blob()); img.onload = () => URL.revokeObjectURL(u); img.src = u;
  } catch (e) { img.remove(); }
}
function photo(id) {
  const p = S.people.find((x) => x.id === id);
  const d = dialog(`<img class="photo" id="pimg" alt="Photo of ${esc(p.name)}"><h3 style="text-align:center">${esc(p.name)}</h3><p class="sub" style="text-align:center">Taken ${short(p.createdAt)}, ${time(p.createdAt)}, ${esc(p.createdBy)}</p><div class="end"><button class="btn" value="">Close</button><button type="button" class="btn go" id="ped">Edit details</button></div>`);
  putPhoto($('#pimg'), id); $('#ped').onclick = () => { d.close(); edit(id); };
}
function edit(id) {
  const p = S.people.find((x) => x.id === id), others = S.people.filter((x) => x.id !== id && !unknown(x));
  const d = dialog(`${p.hasPhoto ? '<img class="photo sm" id="pimg" alt="Photo of this person">' : ''}<h3>${unknown(p) ? 'Who is this?' : 'Edit person'}</h3><label class="f">Name<input class="in" name="n" maxlength="80" required value="${unknown(p) ? '' : esc(p.name)}" placeholder="${esc(p.name)}" list="known" autocomplete="off"></label><datalist id="known">${others.map((x) => `<option value="${esc(x.name)}">`).join('')}</datalist><label class="f">Birthday<input class="in" type="date" name="b" value="${esc(p.birthday)}"></label><label class="f">Gender<select name="g"><option value="">Not set</option><option value="male" ${p.gender === 'male' ? 'selected' : ''}>Male</option><option value="female" ${p.gender === 'female' ? 'selected' : ''}>Female</option></select></label>
  <div class="end"><button type="button" class="btn warn left" id="rm">Remove</button><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => {
    const f = d.querySelector('form'), data = { id, name: f.n.value, birthday: f.b.value, gender: f.g.value };
    const same = others.find((x) => x.name.toLowerCase() === data.name.trim().replace(/\s+/g, ' ').toLowerCase());
    if (!same) return run(() => api('/a/person', data), 'Saved');
    const e = dialog(`<h3>${esc(same.name)} already exists</h3><p class="sub">If this is the same person, both entries and their attendance are joined. That cannot be undone.</p><div class="end"><button class="btn" value="">Cancel</button><button type="button" class="btn" id="diff">Different person</button><button class="btn go" value="ok">Same person</button></div>`, () => run(() => api('/a/merge', { keep: same.id, drop: id }), 'Joined'));
    $('#diff').onclick = () => { e.close(); run(() => api('/a/person', data), 'Saved'); };
  });
  if (p.hasPhoto) putPhoto($('#pimg'), id);
  $('#rm').onclick = () => { d.close(); ask('Remove ' + esc(p.name) + '?', 'Their photo and face data are deleted right away. Days already counted keep the name.', 'Remove', () => run(() => api('/a/person/remove', { id }), 'Removed'), true); };
}

document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset;
  if (d.go) { view = d.go; shown = ''; counts = null; $('#main').scrollTop = 0; load(true); }
  else if (d.do) acts[d.do]();
  else if (d.page) { page = d.page; picked.clear(); draw(true); }
  else if (d.one) move([d.one]);
  else if (d.edit) edit(d.edit);
  else if (d.photo) photo(d.photo);
  else if (d.session) { shown = d.session; $('#main').scrollTop = 0; load(true); }
  else if (d.mark) { const s = S.sessions.find((x) => x.id === shown) || current(); run(() => api('/a/mark', { session: s.id, person: d.mark, present: b.getAttribute('aria-pressed') !== 'true' })); }
  else if (d.unpair) { const x = S.devices.find((y) => y.id === d.unpair); ask('Unpair ' + esc(x.name) + '?', 'It stops counting and has to be paired again.', 'Unpair', () => run(() => api('/a/unpair', { id: d.unpair }), 'Unpaired'), true); }
  else if (d.restore) ask('Restore this backup?', 'Everything goes back to how it was then. Today’s data is backed up first and phones stay paired.', 'Restore', () => run(() => api('/a/restore', { name: d.restore }), 'Backup restored'), true);
  else if (d.month) { const [y, m] = month.split('-').map(Number); month = iso(new Date(y, m - 1 + +d.month, 1)).slice(0, 7); draw(true); }
  else if (d.keep) { $('#dlg').close(); run(() => api('/a/merge', { keep: d.keep, drop: d.drop }), 'Merged'); }
});
document.addEventListener('input', (e) => { if (e.target.id === 'find') { find = e.target.value; draw(true); } });
document.addEventListener('change', async (e) => {
  const t = e.target, d = t.dataset;
  if (d.pick) { t.checked ? picked.add(d.pick) : picked.delete(d.pick); draw(true); }
  else if (t.id === 'all') { by(page).filter((p) => p.name.toLowerCase().includes(find.toLowerCase())).forEach((p) => t.checked ? picked.add(p.id) : picked.delete(p.id)); draw(true); }
  else if (d.plan || t.id === 'months') {
    if (d.plan === 'old') plan.oldMonths = t.checked ? +$('#months').value : 0; else if (t.id === 'months') { if (plan.oldMonths) plan.oldMonths = +t.value; else return; } else plan[d.plan] = t.checked;
    try { counts = await api('/a/clean', { ...plan, run: false }); } catch (x) { toast(x.message); } t.blur(); draw(true);
  }
});
load(true);
setInterval(() => { if (!document.hidden) load(false); }, 1500);
