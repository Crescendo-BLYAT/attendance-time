'use strict';
const token = location.hash.slice(1) || sessionStorage.t; sessionStorage.t = token;
const machine = document.documentElement.dataset.machine || 'PC';
const $ = (q) => document.querySelector(q);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => '&#' + c.charCodeAt(0) + ';');
let S = null, view = 'today', page = 'new', picked = new Set(), find = '', marks = [], shown = '', busy = false, plan = { oldMonths: 0, empty: true, leftovers: true, phones: false, log: true }, counts = null, dups = null, month = '', reviews = [], lastDraw = '';

async function api(path, data) {
  const r = await fetch(path, { method: data === undefined ? 'GET' : 'POST', headers: { 'X-Token': token }, body: data === undefined ? undefined : JSON.stringify(data) });
  const j = await r.json();
  if (!r.ok) throw Object.assign(new Error(j.error || 'Something went wrong'), { code: j.code });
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
const unknown = (p) => /^Unknown-\d+$/.test(p.name);
const face = (p) => unknown(p) ? '<span class="tile face hot" aria-hidden="true">?</span>' : `<span class="tile face" aria-hidden="true">${esc(p.name.split(' ').filter(Boolean).filter((w, i, l) => !i || i === l.length - 1).map((w) => [...w][0].toUpperCase()).join(''))}</span>`;
const photoBtn = (p) => p.hasPhoto ? `<button class="ph" data-photo="${p.id}" aria-label="Photo of ${esc(p.name)}" title="Photo">${cam}</button>` : '';
const tabs = [['today', 'Today'], ['people', 'People'], ['phones', 'Phones'], ['sheets', 'Sheets'], ['care', 'Maintenance'], ['settings', 'Settings']];
const by = (s) => S.people.filter((p) => p.status === s);
const today = () => iso(new Date(S.now));
const current = () => { const d = new Date(S.now), m = d.getHours() * 60 + d.getMinutes(), l = S.sessions.filter((x) => x.date === today()); return l.find((x) => !x.closed && x.start <= m && x.end > m) || l[0]; };

function drawNav() {
  const fresh = by('new').length + S.reviews;
  $('#nav').innerHTML = '<img class="logo" src="logo.jpg" alt="Attendance Time">' + tabs.map(([k, t]) =>
    `<button data-go="${k}" ${view === k || view === 'group' && k === 'people' ? 'aria-current="page"' : ''}><svg viewBox="0 0 24 24" aria-hidden="true">${icon[k]}</svg>${t}${k === 'people' && fresh ? `<span class="n" title="New people and faces to review">${fresh}</span>` : ''}</button>`).join('') +
    `<div class="foot"><b>${esc(S.name)}</b><br>${S.ips.length ? 'Running at ' + esc(S.ips[0]) : 'Not on a network'}</div>`;
}

const views = {
  today() {
    const s = shown && S.sessions.find((x) => x.id === shown) || current();
    const past = S.sessions.filter((x) => !s || x.id !== s.id).slice(0, 12);
    let h = `<div class="head"><h1>${s ? day(s.date) : 'Today'}</h1><div class="act">${s ? `<button class="btn" data-do="close">${s.closed ? 'Open again' : 'End session'}</button><button class="btn warn" data-do="delsession">Delete</button>` : ''}</div></div>`;
    if (S.initial) h += `<div class="note">${tile('people', 'hot')}<div><b>The initial scan is open</b><p class="sub">Everyone added now goes to the Regular page. It ends by itself after the first session.</p></div><button class="btn go" data-do="endinitial">End it now</button></div>`;
    if (!s) h += `<div class="card empty">No session yet today. Start counting on any paired phone.</div>`;
    else {
      const at = {}; marks.forEach((m) => { if (m.present) at[m.person] = m; });
      const ph = S.devices.filter((d) => d.counting === s.id);
      h += `<div class="card pad hero">${tile('people', 'xl')}<div><div class="big"><span>${Object.keys(at).filter((id) => S.people.some((p) => p.id === id)).length}</span>of ${S.people.length} present</div><p class="sub">${hm(s.start)} till ${hm(s.end)}${s.room ? ', ' + esc(s.room) : ''}</p></div><div class="sub st">${dot(ph.length ? 'on' : '')}<span>${ph.length ? 'Counting now:<br>' + ph.map((d) => esc(d.name)).join(', ') : s.closed ? 'Session ended' : 'No phone is counting'}</span></div></div>`;
      h += ['regular', 'new'].map((k) => { const l = by(k); return l.length ? `<section><h2>${k === 'regular' ? 'Regular' : 'New'}</h2><div class="card names">${l.map((p) => `<div class="nm"><button data-mark="${p.id}" aria-pressed="${!!at[p.id]}" title="Click to correct"><span class="who">${dot(at[p.id] ? 'on' : '')}<span>${esc(p.name)}</span></span>${at[p.id] ? `<span class="sub" title="${esc(at[p.id].device)}">${at[p.id].manual ? 'By hand' : time(at[p.id].at)}</span>` : '<span class="sub bad">Not seen</span>'}</button>${photoBtn(p)}</div>`).join('')}</div></section>` : ''; }).join('');
    }
    if (past.length) h += `<section><h2>Other sessions</h2><div class="card">${past.map((x) => `<div class="row">${tile('today')}<div><b>${day(x.date)}</b><p class="sub">${hm(x.start)} till ${hm(x.end)}${x.room ? ', ' + esc(x.room) : ''}</p></div><div style="display:flex;align-items:center;gap:16px"><span class="sub">${x.count} present</span><button class="btn sm" data-session="${x.id}">Open</button></div></div>`).join('')}</div></section>`;
    return h;
  },
  people() {
    const all = by(page), l = all.filter((p) => p.name.toLowerCase().includes(find.toLowerCase())), to = page === 'new' ? 'Regular' : 'New';
    picked = new Set([...picked].filter((id) => all.some((p) => p.id === id)));
    const tab = (k, t, c) => `<button data-page="${k}" aria-pressed="${page === k}">${t} ${c}</button>`;
    const seg = `<div class="seg">${tab('regular', 'Regular', by('regular').length)}${tab('new', 'New', by('new').length)}${tab('review', 'Review', S.reviews)}</div>`;
    if (page === 'review') return `<div class="head"><h1>People</h1></div><div class="head">${seg}</div>
    <p class="sub" style="padding:0 4px;margin-top:-8px">Faces a phone was not sure about. They are not counted until you decide, and stay here until then.</p>
    ${reviews.length ? `<div class="faces">${reviews.map((x) => { const m = S.people.find((p) => p.id === x.maybe); return `<div class="card look"><img data-face="${x.id}" alt="Face to review"><div><b>${m ? 'Looks like ' + esc(m.name) : 'Nobody similar'}</b><p class="sub">${m && x.counted ? 'Already counted that day. ' : ''}${short(x.at)}, ${time(x.at)}${x.device ? ', ' + esc(x.device) : ''}</p></div><div class="act">${m ? `<button class="btn sm go" data-is="${m.id}" data-review="${x.id}">Yes, count</button>` : ''}<button class="btn sm" data-who="${x.id}">${m ? 'Someone else' : 'Who is it?'}</button><button class="btn sm warn" data-drop-review="${x.id}">Remove</button></div></div>`; }).join('')}</div>` : '<div class="card empty">No faces to review.</div>'}`;
    return `<div class="head"><h1>People</h1><div class="act"><input class="in search" id="find" type="search" placeholder="Search" aria-label="Search people" value="${esc(find)}"><button class="btn" data-do="dups">${pic('find')}Find duplicates</button><button class="btn go" data-do="group">${pic('people')}Add from a photo</button></div></div>
    <div class="head">${seg}
    <button class="btn go" data-do="move" ${picked.size ? '' : 'disabled'}>Move ${picked.size || ''} to ${to}</button></div>
    <p class="sub" style="padding:0 4px;margin-top:-8px">${page === 'new' ? 'Seen after the initial scan. They stay on page 2 of the sheet until you move them.' : 'On page 1 of the sheet.'}</p>
    <div class="card">${l.length ? `<table><thead><tr><th><input type="checkbox" id="all" aria-label="Choose everyone" ${l.every((p) => picked.has(p.id)) ? 'checked' : ''}></th><th>Name</th><th>Birthday</th><th>Gender</th><th>Added</th><th></th></tr></thead><tbody>${l.map((p) => `<tr><td><input type="checkbox" data-pick="${p.id}" aria-label="Choose ${esc(p.name)}" ${picked.has(p.id) ? 'checked' : ''}></td><td><span class="who">${face(p)}<button class="t ${unknown(p) ? 'bad' : ''}" data-edit="${p.id}" title="Edit">${esc(p.name)}</button>${photoBtn(p)}</span></td><td>${p.birthday ? short(new Date(p.birthday + 'T00:00').getTime()) : '<span class="sub">Not set</span>'}</td><td>${{ male: 'Male', female: 'Female' }[p.gender] || '<span class="sub">Not set</span>'}</td><td class="sub">${short(p.createdAt)}, ${esc(p.createdBy)}</td><td style="white-space:nowrap"><button class="btn sm" data-edit="${p.id}">Edit</button> ${unknown(p) ? `<button class="btn sm" data-merge="${p.id}">Merge</button> ` : ''}<button class="btn sm" data-one="${p.id}">Move to ${to}</button></td></tr>`).join('')}</tbody></table>`
      : `<div class="empty">${find ? 'Nobody matches that search.' : page === 'new' ? 'No new people. Anyone new after the initial scan shows up here.' : 'Nobody yet. Choose Add from a photo to name everyone in a photo of the room, or start counting on a paired phone.'}</div>`}</div>`;
  },
  phones() {
    return `<div class="head"><h1>Phones</h1><button class="btn go" data-do="pair">${pic('plus')}Pair a phone</button></div>
    <div class="card">${S.devices.length ? S.devices.map((d) => `<div class="row">${tile('phones')}<div><b>${esc(d.name)}</b><p class="sub">${d.online ? d.counting ? 'Counting now' : 'Connected' : 'Last seen ' + short(d.lastSeen) + ', ' + time(d.lastSeen)}</p></div><div style="display:flex;align-items:center;gap:16px"><span class="st ${d.online ? 'ok' : 'sub'}">${dot(d.online ? 'on' : '')}${d.online ? 'Online' : 'Offline'}</span><button class="btn sm" data-unpair="${d.id}">Unpair</button></div></div>`).join('') : '<div class="empty">No phones yet. Choose Pair a phone, then scan the code with the app.</div>'}</div>
    <div class="card"><div class="row">${tile('shield', 'hot')}<div><b>Phones cannot connect?</b><p class="sub">Let this program through Windows Firewall on private networks. Windows will ask you to confirm.</p></div><button class="btn" data-do="firewall">Allow</button></div></div>`;
  },
  sheets() {
    if (!month) month = today().slice(0, 7);
    const [y, m] = month.split('-').map(Number), ss = S.sessions.filter((x) => x.date.startsWith(month));
    return `<div class="head"><h1>Sheets</h1></div>
    <div class="card"><div class="row"><button class="btn arrow" data-month="-1" aria-label="Previous month">${pic('prev')}</button><b style="font-size:19px;font-weight:700">${ML[m - 1]} ${y}</b><button class="btn arrow" data-month="1" ${month >= today().slice(0, 7) ? 'disabled' : ''} aria-label="Next month">${pic('next')}</button></div>
    <div class="row">${tile('people')}<div><b>Page 1, Regular</b><p class="sub">${n(by('regular').length, 'person', 'people')}</p></div></div><div class="row">${tile('people', 'hot')}<div><b>Page 2, New</b><p class="sub">${n(by('new').length, 'person', 'people')}</p></div></div>
    <div class="row">${tile('today')}<div><b>Days counted</b><p class="sub">${new Set(ss.map((x) => x.date)).size}</p></div><button class="btn go" data-do="export">${pic('save')}Save as Excel</button></div></div>`;
  },
  care() {
    const c = counts || {}, box = (k, t, sub, v) => `<label class="pick"><input type="checkbox" data-plan="${k}" ${plan[k] ? 'checked' : ''}><span>${t}<br><span class="sub">${sub}</span></span><span class="c">${v ?? ''}</span></label>`;
    return `<div class="head"><h1>Maintenance</h1></div>
    <div class="two"><section><h2>Database</h2><div class="card"><div class="row">${tile('shrink')}<div><b>Compact</b><p class="sub">Now ${size(S.size)}. Checks the file, then frees unused space.</p></div><button class="btn" data-do="compact">Compact</button></div>
    <div class="row">${tile('check')}<div><b>Check for problems</b><p class="sub">Reads the whole file. Changes nothing.</p></div><button class="btn" data-do="check">Check</button></div></div></section>
    <section><h2>Initial scan</h2><div class="card"><div class="row">${tile('people')}<div><b>${S.initial ? 'Open now' : 'Finished'}</b><p class="sub">${S.initial ? 'New people now go to Regular.' : 'New people now go to New.'}</p></div>${S.initial ? '<button class="btn" data-do="endinitial">End it now</button>' : ''}</div>
    <div class="row">${tile('again', 'hot')}<div><b>Start over</b><p class="sub">Goes back to the initial scan.</p></div><button class="btn warn" data-do="startover">Start over</button></div></div></section></div>
    <section><h2>Cleanup</h2><div class="card">
    <label class="pick"><input type="checkbox" data-plan="old" ${plan.oldMonths ? 'checked' : ''}><span>Old attendance<br><span class="sub">Deletes whole months, so save the sheets first</span></span><select id="months" aria-label="Older than">${[3, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === (plan.oldMonths || 12) ? 'selected' : ''}>Older than ${x} months</option>`).join('')}</select><span class="c">${counts ? n(c.oldSessions, 'session') : ''}</span></label>
    ${box('empty', 'Empty sessions', 'Past sessions where nobody was counted', counts && n(c.empty, 'session'))}${box('leftovers', 'Removed people', 'Names left behind with no attendance', counts && n(c.leftovers, 'name'))}${box('phones', 'Unused phones', 'Not connected for 90 days. They need pairing again', counts && n(c.phones, 'phone'))}${box('log', 'Old activity', 'Activity lines older than 90 days', counts && n(c.log, 'line'))}
    <div class="row"><p class="sub">A backup is made first.</p><button class="btn go" data-do="clean" ${counts && Object.values(counts).some(Boolean) ? '' : 'disabled'}>Clean up</button></div></div></section>
    <section><h2>Backups</h2><div class="card"><div class="row">${tile('care')}<div><b>${S.backups.length ? 'Last backup ' + short(S.backups[0].at) + ', ' + time(S.backups[0].at) : 'No backup yet'}</b><p class="sub">Made every day by itself. The last 14 are kept.</p></div><div class="act"><button class="btn" data-do="folder">Open folder</button><button class="btn" data-do="backup">Back up now</button></div></div>
    <div class="row">${tile('sheets')}<div><b>Second folder</b><p class="sub ${S.backupFolder && !S.backupFolderOk ? 'bad' : ''}">${!S.backupFolder ? 'Not set. Use a USB drive or another PC, so a broken disk does not take everything' : esc(S.backupFolder) + (S.backupFolderOk ? '' : '. Not found, plug the drive in. Copies are caught up then')}</p></div><button class="btn" data-do="second">${S.backupFolder ? 'Change' : 'Set up'}</button></div>
    <div class="row">${tile('shield', 'hot')}<div><b>Recovery code</b><p class="sub">Backups are encrypted. Another PC needs this code to open them, so write it down</p></div><button class="btn" data-do="code">Show</button></div>
    ${S.backups.slice(0, 5).map((b) => `<div class="row"><div>${short(b.at)}, ${time(b.at)}<p class="sub">${esc(b.name.replace(/^\S+ \S+ /, '').replace(/\.(db|attbak)$/, '').replace(/^./, (x) => x.toUpperCase()))}, ${size(b.size)}${b.away ? ', in the second folder' : ''}</p></div><button class="btn sm" data-restore="${esc(b.name)}">Restore</button></div>`).join('')}</div></section>
    <section><h2>Activity</h2><div class="card">${S.log.length ? S.log.slice(0, 8).map((l) => `<div class="row" style="min-height:46px"><span>${esc(l.text)}</span><span class="sub" style="flex:none">${short(l.at)}, ${time(l.at)}</span></div>`).join('') : '<div class="empty">Nothing yet.</div>'}</div></section>`;
  },
  settings() {
    return `<div class="head"><h1>Settings</h1><button class="btn go" data-do="save">${pic('check')}Save</button></div>
    <div class="card"><div class="row">${tile('pc')}<div><b>Server name</b><p class="sub">Shown on the phones</p></div><input class="in" id="sname" maxlength="40" value="${esc(S.name)}" aria-label="Server name"></div>
    <label class="row">${tile('clock', 'hot')}<div><b>Start with Windows</b><p class="sub">Opens quietly in the tray</p></div><input type="checkbox" class="sw" role="switch" id="auto" ${S.autostart ? 'checked' : ''}></label>
    <label class="row">${tile('settings', 'hot')}<div><b>Debug logging</b><p class="sub">Writes server.log in the data folder. Only needed when looking for a problem. Turning it off deletes the file</p></div><input type="checkbox" class="sw" role="switch" id="debug" ${S.debug ? 'checked' : ''}></label>
    <div class="row">${tile('today', 'hot')}<div><b>Delete old attendance by itself</b><p class="sub">Checked once a day, after the backup</p></div><select id="automonths" aria-label="Delete old attendance">${[0, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === S.autoMonths ? 'selected' : ''}>${x ? 'After ' + x + ' months' : 'Never'}</option>`).join('')}</select></div></div>
    <div class="card"><div class="row">${tile('net')}<div><b>Address</b><p class="sub">Phones find this by themselves after pairing</p></div><span>${S.ips.length ? esc(S.ips[0]) + ', port ' + S.port : 'Not on a network'}</span></div><div class="row">${tile('tag')}<div><b>Version</b></div><span>${esc(S.version)}</span></div></div>`;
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
  document.querySelectorAll('[data-face]').forEach((i) => putPhoto(i, i.dataset.face, '/a/review/photo'));
  if (id === 'find') { const f = $('#find'); if (f) { f.focus(); f.setSelectionRange(pos, pos); } }
}

async function load(force) {
  if (busy) return; busy = true;
  try {
    S = await api('/a/state');
    const s = shown && S.sessions.find((x) => x.id === shown) || current();
    marks = view === 'today' && s ? await api('/a/marks?session=' + s.id) : [];
    if (view === 'people' && page === 'review') reviews = await api('/a/reviews');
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
  },
  save() { run(() => api('/a/settings', { name: $('#sname').value, autoMonths: +$('#automonths').value, autostart: $('#auto').checked, debug: $('#debug').checked }), 'Saved'); }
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
  dialog(`<img class="photo sm" id="pimg" alt="Face to review"><h3>Who is this?</h3><button type="button" class="btn wide" id="known1">Pick from photos</button><p class="sub">Or type a name. Left empty, they are added as Unknown.</p><label class="f">Name<input class="in" name="n" maxlength="80" list="known" autocomplete="off"></label><datalist id="known">${names.map((x) => `<option value="${esc(x.name)}">`).join('')}</datalist><div class="end"><button class="btn" value="">Cancel</button><button class="btn go" value="ok">Save and count</button></div>`, (d) => {
    const name = d.querySelector('form').n.value.trim().replace(/\s+/g, ' '), same = names.find((x) => x.name.toLowerCase() === name.toLowerCase());
    run(() => api('/a/review', { id, person: same ? same.id : '', name }), same ? 'Counted as ' + same.name : 'Added and counted');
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
  const d = dialog(`<img class="photo" id="pimg" alt="Photo of ${esc(p.name)}"><h3 style="text-align:center">${esc(p.name)}</h3><p class="sub" style="text-align:center">Taken ${short(p.createdAt)}, ${time(p.createdAt)}, ${esc(p.createdBy)}</p><div class="end"><button class="btn" value="">Close</button><button type="button" class="btn go" id="ped">Edit details</button></div>`);
  putPhoto($('#pimg'), id); $('#ped').onclick = () => { d.close(); edit(id); };
}
// Everyone registered, most alike first, to say who an Unknown person or a face to review is.
async function same(id, review) {
  let order; try { order = await api('/a/alike?id=' + id); } catch (e) { return toast(e.message); }
  const people = order.map((x) => S.people.find((p) => p.id === x)).filter(Boolean), who = review ? 'this face' : S.people.find((p) => p.id === id).name, from = review ? '/a/review/photo' : '/a/photo';
  if (!people.length) return toast('Nobody is registered yet');
  const d = dialog(`<img class="photo sm" id="pimg" alt="Photo of ${esc(who)}"><h3 class="mid">Who is this?</h3><p class="sub mid">Most alike first. Not sure? Cancel and nothing changes.</p><input class="in" id="ps" type="search" placeholder="Search" aria-label="Search registered people" autocomplete="off"><div class="pickers">${people.map((p) => `<button type="button" data-same="${p.id}">${p.hasPhoto ? `<img alt="" data-lazy="${p.id}">` : face(p)}<span>${esc(p.name)}</span></button>`).join('')}</div><div class="end"><button class="btn" value="">Cancel</button></div>`);
  putPhoto($('#pimg'), id, from);
  const see = new IntersectionObserver((l) => l.forEach((x) => { if (x.isIntersecting) { see.unobserve(x.target); putPhoto(x.target, x.target.dataset.lazy); } }), { root: d.querySelector('.pickers'), rootMargin: '200px' });
  d.querySelectorAll('[data-lazy]').forEach((x) => see.observe(x));
  $('#ps').oninput = (e) => d.querySelectorAll('[data-same]').forEach((b) => b.hidden = !b.textContent.toLowerCase().includes(e.target.value.trim().toLowerCase()));
  $('#ps').onkeydown = (e) => { if (e.key === 'Enter') e.preventDefault(); };
  d.querySelectorAll('[data-same]').forEach((b) => b.onclick = () => {
    see.disconnect();
    const p = people.find((x) => x.id === b.dataset.same);
    d.onclose = null; d.close();
    dialog(`<div class="pair"><img class="photo" id="pa" alt="Photo of ${esc(who)}">${p.hasPhoto ? `<img class="photo" id="pb" alt="Photo of ${esc(p.name)}">` : ''}</div><h3>Is this ${esc(p.name)}?</h3><p class="sub">${review ? `They are counted as ${esc(p.name)}` : `${esc(who)} and their attendance move to ${esc(p.name)}`}, and the app learns this look. That cannot be undone.</p><div class="end"><button class="btn" value="">No</button><button class="btn go" value="ok">Yes, same person</button></div>`,
      () => run(() => review ? api('/a/review', { id, person: p.id }) : api('/a/merge', { keep: p.id, drop: id }), review ? 'Counted as ' + p.name : 'Joined with ' + p.name));
    putPhoto($('#pa'), id, from); if (p.hasPhoto) putPhoto($('#pb'), p.id);
  });
}
function edit(id) {
  const p = S.people.find((x) => x.id === id), others = S.people.filter((x) => x.id !== id && !unknown(x));
  const d = dialog(`${p.hasPhoto ? '<img class="photo sm" id="pimg" alt="Photo of this person">' : ''}<h3>${unknown(p) ? 'Who is this?' : 'Edit person'}</h3>${unknown(p) && others.length ? '<button type="button" class="btn wide" id="known1">Already registered? Pick from photos</button>' : ''}<label class="f">Name<input class="in" name="n" maxlength="80" required value="${unknown(p) ? '' : esc(p.name)}" placeholder="${esc(p.name)}" list="known" autocomplete="off"></label><datalist id="known">${others.map((x) => `<option value="${esc(x.name)}">`).join('')}</datalist><label class="f">Birthday<input class="in" type="date" name="b" value="${esc(p.birthday)}"></label><label class="f">Gender<select name="g"><option value="">Not set</option><option value="male" ${p.gender === 'male' ? 'selected' : ''}>Male</option><option value="female" ${p.gender === 'female' ? 'selected' : ''}>Female</option></select></label>
  <div class="end"><button type="button" class="btn warn left" id="rm">Remove</button><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => {
    const f = d.querySelector('form'); saveDetails(id, f.n.value, f.b.value, f.g.value);
  });
  if (p.hasPhoto) putPhoto($('#pimg'), id);
  if ($('#known1')) $('#known1').onclick = () => { d.close(); same(id); };
  $('#rm').onclick = () => { d.close(); removePerson(p); };
}
function saveDetails(id, name, birthday, gender) {
  const data = { id, name, birthday, gender }, plain = name.trim().replace(/\s+/g, ' ').toLowerCase();
  const same = S.people.find((x) => x.id !== id && !unknown(x) && x.name.toLowerCase() === plain);
  if (!same) return run(() => api('/a/person', data), 'Saved');
  const e = dialog(`<h3>${esc(same.name)} already exists</h3><p class="sub">If this is the same person, both entries and their attendance are joined. That cannot be undone.</p><div class="end"><button class="btn" value="">Cancel</button><button type="button" class="btn" id="diff">Different person</button><button class="btn go" value="ok">Same person</button></div>`, () => run(() => api('/a/merge', { keep: same.id, drop: id }), 'Joined'));
  $('#diff').onclick = () => { e.close(); run(() => api('/a/person', data), 'Saved'); };
}
function removePerson(p) { ask('Remove ' + esc(p.name) + '?', 'Their photo and face data are deleted right away. Days already counted keep the name.', 'Remove', () => run(() => api('/a/person/remove', { id: p.id }), 'Removed'), true); }

document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset;
  if (d.go) { view = d.go; shown = ''; counts = null; $('#main').scrollTop = 0; load(true); }
  else if (d.do) acts[d.do]();
  else if (d.page) { page = d.page; picked.clear(); page === 'review' ? load(true) : draw(true); }
  else if (d.one) move([d.one]);
  else if (d.is) run(() => api('/a/review', { id: d.review, person: d.is }), 'Counted');
  else if (d.who) who(d.who);
  else if (d.dropReview) ask('Remove this face?', 'The photo and face data are deleted and nobody is counted.', 'Remove', () => run(() => api('/a/review', { id: d.dropReview, drop: true }), 'Removed'), true);
  else if (d.edit) edit(d.edit);
  else if (d.merge) same(d.merge);
  else if (d.photo) photo(d.photo);
  else if (d.session) { shown = d.session; $('#main').scrollTop = 0; load(true); }
  else if (d.mark) { const s = S.sessions.find((x) => x.id === shown) || current(); run(() => api('/a/mark', { session: s.id, person: d.mark, present: b.getAttribute('aria-pressed') !== 'true' })); }
  else if (d.unpair) { const x = S.devices.find((y) => y.id === d.unpair); ask('Unpair ' + esc(x.name) + '?', 'It stops counting and has to be paired again.', 'Unpair', () => run(() => api('/a/unpair', { id: d.unpair }), 'Unpaired'), true); }
  else if (d.restore) ask('Restore this backup?', 'Everything goes back to how it was then. Today’s data is backed up first and phones stay paired.', 'Restore', () => restore(d.restore), true);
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
