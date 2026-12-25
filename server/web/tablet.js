'use strict';
// The tablet version of the pages. It keeps the calls and dialogs of app.js and extra.js, lays
// the pages out for a large touch screen, and asks the Android app around it (window.Tablet)
// for what only Android can do.
const App = window.Tablet || { state: () => '{}', set() {}, battery() {}, stop() {}, folder() {}, noFolder() {}, choose() {}, forget() {}, sheet() {}, share() {}, copied() {}, black() {} };
const os = () => { try { return JSON.parse(App.state()); } catch (e) { return {}; } };
let sel = '', dirty = false, pairing = null, sheet = null, sheetKey = '', sheetPage = 'regular', seenAt = { roll: '', people: {} };

icon.moon = '<path d="M19.500 14.500A8 8 0 0 1 9.500 4.500a8 8 0 1 0 10 10z"/>';
icon.power = '<path d="M12 3.500v8M7 6.500a7.500 7.500 0 1 0 10 0"/>';
icon.lock = '<rect x="5" y="10.500" width="14" height="10" rx="2.500"/><path d="M8 10.500V8a4 4 0 0 1 8 0v2.500"/>';
icon.tablet = '<rect x="3" y="4.500" width="18" height="15" rx="2.500"/><path d="M10.500 16.500h3"/>';
icon.move = '<path d="M4 8h14M14 4l4 4-4 4M20 16H6M10 12l-4 4 4 4"/>';
icon.folder = '<path d="M3.500 6.500h6l2 2.500h9v10.500h-17z"/>';
icon.more = '<path stroke-width="3.500" d="M5 12h.01M12 12h.01M19 12h.01"/>';

const row = (t, title, sub, end = '') => `<div class="row">${t}<div><b>${title}</b><p class="sub">${sub}</p></div>${end}</div>`;
const flip = (t, title, sub, key, on, more = '') => `<label class="row">${t}<div><b>${title}</b><p class="sub">${sub}</p></div><input type="checkbox" class="sw" role="switch" data-app="${key}" ${on ? 'checked' : ''} ${more}></label>`;
const btn = (t, act, c = 'sm', k = '') => `<button class="btn ${c}" data-do="${act}">${k ? pic(k) : ''}${t}</button>`;
const part = (t, body) => `<section><h2>${t}</h2>${body}</section>`;
const card = (body, c = '') => `<div class="card ${c}">${body}</div>`;
const meter = (a, b) => `<div class="bar"><i style="width:${b ? Math.round(100 * a / b) : 0}%"></i></div>`;
const when = (ms) => (iso(new Date(ms)) === today() ? 'today' : short(ms)) + ', ' + time(ms);

views.today = () => {
  const s = shown && S.sessions.find((x) => x.id === shown) || current(), past = S.sessions.filter((x) => !s || x.id !== s.id).slice(0, 12);
  let h = `<div class="head"><h1>${s ? day(s.date) : 'Today'}</h1><div class="act">${shown ? btn('Back to today', 'now', '') : ''}${s ? btn(s.closed ? 'Open again' : 'End session', 'close', '') + btn('Delete', 'delsession', 'warn') : ''}</div></div>`;
  if (S.initial) h += `<div class="note">${tile('people', 'hot')}<div><b>The initial scan is open</b><p class="sub">Everyone added now goes to the Regular page. It ends by itself after the first session.</p></div>${btn('End it now', 'endinitial', 'go')}</div>`;
  if (os().battery === false) h += `<div class="note">${tile('shield', 'hot')}<div><b>Android may stop the server</b><p class="sub">Let it run without battery limits, so phones can reach it while the screen is off.</p></div>${btn('Allow', 'battery', 'go')}</div>`;
  const others = past.length ? part('Other sessions', card(past.map((x) => row(tile('today'), day(x.date), `${hm(x.start)} till ${hm(x.end)}${x.room ? ', ' + esc(x.room) : ''}`, `<span class="sub">${x.count} present</span><button class="btn sm" data-session="${x.id}">Open</button>`)).join(''))) : '';
  if (!s) return h + `<div class="card empty">No session yet today. ${S.devices.length ? 'Start counting on any paired phone.' : 'Pair a phone first, under Phones.'}</div>` + others;
  const at = {}; marks.forEach((m) => { if (m.present) at[m.person] = m; });
  const here = S.people.filter((p) => at[p.id]), ph = S.devices.filter((d) => d.counting === s.id);
  const name = (p) => { const m = at[p.id]; return `<div class="nm"><button data-mark="${p.id}" aria-pressed="${!!m}"><span class="who">${dot(m ? 'on' : '')}<span>${esc(p.name)}</span></span><span class="sub ${m ? '' : 'bad'}">${m ? m.manual ? 'By hand' : time(m.at) : 'Not seen'}</span></button></div>`; };
  const last = here.filter((p) => !at[p.id].manual).sort((a, b) => at[b.id].at - at[a.id].at).slice(0, 4);
  h += `<div class="split today"><div class="col">${card(`${tile('people', 'xl')}<div><div class="big"><span>${here.length}</span>of ${S.people.length} present</div><p class="sub">${hm(s.start)} till ${hm(s.end)}${s.room ? ', ' + esc(s.room) : ''}</p>${meter(here.length, S.people.length)}</div>`, 'pad hero')}`;
  h += ['regular', 'new'].map((k) => { const l = by(k); return l.length ? part(k === 'regular' ? 'Regular' : 'New', card(l.map(name).join(''), 'names')) : ''; }).join('') + (here.length ? '<p class="sub" style="padding:0 6px;margin-top:-8px">Tap a name to correct it.</p>' : '') + '</div>';
  h += `<div class="col side">${part('Counting now', ph.length ? card(ph.map((d) => row(tile('phones'), esc(d.name), 'Counting', `<span class="st ok">${dot('on')}On</span>`)).join('')) : '<div class="card empty">No phone is counting.</div>')}`;
  h += `${last.length ? part('Just counted', card(last.map((p) => row(face(p), esc(p.name), esc(at[p.id].device), `<span class="sub">${time(at[p.id].at)}</span>`)).join(''))) : ''}</div></div>`;
  return h + others;
};
acts.now = () => { shown = ''; load(true); };

const review = views.people;
views.people = () => {
  if (page === 'review') return review();
  const all = by(page), l = all.filter((p) => p.name.toLowerCase().includes(find.toLowerCase())), to = page === 'new' ? 'Regular' : 'New';
  picked = new Set([...picked].filter((id) => all.some((p) => p.id === id)));
  if (!l.some((p) => p.id === sel)) sel = l.length ? l[0].id : '';
  const p = person(sel), tab = (k, t, c) => `<button data-page="${k}" aria-pressed="${page === k}">${t} ${c}</button>`;
  let h = `<div class="head"><h1>People</h1><div class="act"><input class="in search" id="find" type="search" placeholder="Search" aria-label="Search people" value="${esc(find)}">${btn('Find duplicates', 'dups', '', 'find')}${btn('Add from a photo', 'group', 'go', 'people')}</div></div>`;
  h += `<div class="split people"><div class="col"><div class="seg full">${tab('regular', 'Regular', by('regular').length)}${tab('new', 'New', by('new').length)}${tab('review', 'Review', S.reviews)}</div>`;
  if (picked.size) h += btn(`Move ${picked.size} to ${to}`, 'move', 'go', 'move');
  h += l.length ? card(l.map((x) => `<div class="${x.id === sel ? 'on' : ''}"><button data-sel="${x.id}" aria-pressed="${x.id === sel}">${face(x)}<span><b>${esc(x.name)}</b><span class="sub">Added ${when(x.createdAt)}</span></span></button><input type="checkbox" data-pick="${x.id}" aria-label="Choose ${esc(x.name)}" ${picked.has(x.id) ? 'checked' : ''}></div>`).join(''), 'plist')
    : `<div class="card empty">${find ? 'Nobody matches that search.' : page === 'new' ? 'No new people. Anyone new after the initial scan shows up here.' : 'Nobody yet. Choose Add from a photo to name everyone in a photo of the room, or start counting on a paired phone.'}</div>`;
  h += `<p class="sub" style="padding:0 6px">${page === 'new' ? 'Seen after the initial scan. They stay on page 2 of the sheet until you move them to Regular.' : 'On page 1 of the sheet.'}</p></div>`;
  if (p) h += card(`<div style="display:flex;gap:22px;align-items:center"><div class="pic ${unknown(p) && !p.hasPhoto ? 'hot' : ''}" id="dpic">${p.hasPhoto ? `<img id="dphoto" alt="Photo of ${esc(p.name)}">` : unknown(p) ? '?' : esc(face(p).replace(/<[^>]*>/g, ''))}</div><div class="col" style="gap:12px;align-items:flex-start"><div><div class="title">${esc(p.name)}</div><p class="sub">First seen ${when(p.createdAt)}${p.createdBy ? '<br>by ' + esc(p.createdBy) : ''}</p></div><button class="btn sm" data-one="${p.id}">${pic('move')}Move to ${to}</button></div></div>${unknown(p) ? `<button class="btn" style="width:100%;margin-top:20px" data-merge="${p.id}">Already registered? Pick from photos</button>` : ''}
  <form id="details"><div class="who2"><label class="f">Name<input class="in" name="n" maxlength="80" required autocomplete="off" value="${unknown(p) ? '' : esc(p.name)}" placeholder="${unknown(p) ? 'Who is this?' : ''}"></label><label class="f">Birthday<input class="in" type="date" name="b" value="${esc(p.birthday)}"></label><label class="f">Gender, a guess from the photo<select name="g"><option value="">Not set</option><option value="male" ${p.gender === 'male' ? 'selected' : ''}>Male</option><option value="female" ${p.gender === 'female' ? 'selected' : ''}>Female</option></select></label></div>
  <p class="sub" style="margin-top:16px">Type a name that already exists to join the two.</p><div style="display:flex;justify-content:space-between;margin-top:22px"><button type="button" class="btn warn" data-do="drop">Remove</button><button class="btn go">${pic('check')}Save</button></div></form>`, 'pad');
  return h + '</div>';
};
acts.drop = () => { const p = person(sel); if (p) { dirty = false; removePerson(p); } };
document.addEventListener('input', (e) => { if (e.target.closest('#details')) dirty = true; });
document.addEventListener('submit', (e) => {
  if (e.target.id !== 'details') return;
  e.preventDefault(); const f = e.target; dirty = false; if (document.activeElement) document.activeElement.blur();
  saveDetails(sel, f.n.value, f.b.value, f.g.value);
});
/** Runs fn, after asking when typed details would be lost. */
function leave(fn) {
  if (!dirty) return fn();
  ask('Leave without saving?', 'The details you typed for ' + esc((person(sel) || {}).name) + ' are not saved yet.', 'Leave', () => { dirty = false; fn(); }, true);
}

views.roll = () => {
  if (!X) return '<div class="head"><h1>Roll call</h1></div>';
  const r = X.roll, past = X.rolls.filter((x) => !r || x.id !== r.id);
  let h = `<div class="head"><h1>Roll call</h1>${r ? btn('End roll call', 'rollend', '') : `<button class="btn go" data-do="rollstart" ${X.here.length ? '' : 'disabled'}>Start roll call</button>`}</div>`;
  if (r) {
    const t = tally(r), ok = !t.missing.length;
    h += card(`${tile('roll', 'xl' + (ok ? '' : ' hot'))}<div><div class="big"><span>${t.found.length}</span>of ${t.all} found</div>${meter(t.found.length, t.all)}</div><div style="text-align:right;max-width:40%"><b class="${ok ? 'ok' : 'bad'}" style="font-size:20px;line-height:28px">${ok ? 'Everyone is accounted for' : n(t.missing.length, 'person', 'people') + ' still missing'}</b><p class="sub">${ok ? 'In ' + spent(lastFound(r) - r.started) : 'Started by ' + esc(r.by) + ' at ' + time(r.started)}</p></div>`, 'pad hero');
    if (!ok) h += part('Still missing', `<div class="miss">${t.missing.map((x) => { const p = person(x.person) || { name: 'Removed' }, m = seenAt.people[x.person]; return card(`<div style="display:flex;gap:16px;align-items:center">${face(p)}<div style="min-width:0"><b>${esc(p.name)}</b><p class="sub">${m ? 'Counted today at ' + time(m) : 'Counted today'}</p></div></div><button class="btn" data-roll="${x.person}" data-found="1">${pic('check')}Here</button>`); }).join('')}</div>`);
    h += rollList('Found', t.found, true) + rollList('Also there, not counted today', t.extra, true);
  } else h += `<div class="card empty">${X.here.length ? `Checks that ${X.here.length === 1 ? 'the 1 person' : 'all ' + X.here.length + ' people'} counted today ${X.here.length === 1 ? 'is' : 'are'} still with you, for a fire drill, a bus or the end of a trip.<br>Start it here or on any phone, then point the phones at the group. Attendance is not changed.` : 'A roll call checks everyone counted today. Nobody has been counted yet.'}</div>`;
  if (past.length) h += part('Earlier', card(past.map((x) => { const t = tally(x); return row(tile('roll', t.missing.length ? 'hot' : ''), `${short(x.started)}, ${time(x.started)}`, t.missing.length ? 'Not found: ' + t.missing.map((p) => esc((person(p.person) || {}).name)).join(', ') : 'Everyone found in ' + spent(lastFound(x) - x.started), `<span class="${t.missing.length ? 'bad' : 'ok'}" style="flex:none">${t.found.length} of ${t.all}</span>`); }).join('')));
  return h;
};

views.moments = () => {
  if (!X) return '<div class="head"><h1>Moments</h1></div>';
  const m = X.notice, line = (id, sub, end) => person(id) ? row(face(person(id)), esc(person(id).name), sub, `<span class="sub" style="flex:none">${end}</span>`) : '';
  const list = (t, l, none) => part(t, l.length ? card(l.join('')) : `<div class="card empty">${none}</div>`);
  let h = '<div class="head"><h1>Moments</h1></div>';
  if (m.on) {
    const top = m.streak.filter((x) => x.days >= 5 && person(x.id)).sort((a, b) => b.days - a.days).slice(0, 5);
    h += `<div class="two">${list('Missing lately', m.away.map((x) => line(x.id, 'Last here ' + day(x.last), n(x.missed, 'day') + ' missed')), 'Nobody who usually comes has been missing. It takes about two weeks of counting to learn who usually comes.')}${list('Birthdays this week', m.birthdays.map((x) => line(x.id, 'Turns ' + x.age, x.date === today() ? 'Today' : day(x.date).replace(/ \d+$/, ''))), 'No birthdays in the next seven days.')}</div>`;
    h += part('Longest runs', top.length ? card(top.map((x) => `<div>${face(person(x.id))}<div><div class="d">${x.days}</div><p class="sub">in a row</p></div><b style="font-weight:600;overflow-wrap:anywhere">${esc(person(x.id).name)}</b></div>`).join(''), 'runs') : '<div class="card empty">Runs of five days or more show up here.</div>');
  }
  return h + card(`<label class="row">${tile('moments', 'hot')}<div><b>Notice moments</b><p class="sub">Birthdays, welcome back, runs and who is missing, here and on the paired phones. Worked out on this tablet only.</p></div><input type="checkbox" class="sw" role="switch" id="noticeon" ${m.on ? 'checked' : ''}></label>`);
};

views.phones = () => {
  const list = S.devices.length ? card(S.devices.map((d) => row(tile('phones'), esc(d.name), d.online ? d.counting ? 'Counting now' : 'Connected' : 'Last seen ' + when(d.lastSeen), `<span class="st ${d.online ? 'ok' : 'sub'}">${dot(d.online ? 'on' : '')}${d.online ? 'On' : 'Away'}</span><button class="btn sm" data-unpair="${d.id}">Unpair</button>`)).join('')) : '<div class="card empty">No phones yet.</div>';
  const note = (t, title, sub) => `<div class="note">${t}<div><b style="font-weight:600;font-size:16px">${title}</b><p class="sub">${sub}</p></div></div>`;
  const pair = !pairing ? card(`${tile('phones', 'xl')}<div style="text-align:center"><div class="title" style="font-size:21px;line-height:28px">Pair a phone</div><p class="sub" style="margin-top:4px">Shows a code to scan with Attendance Time on the phone.</p></div>${btn('Show the code', 'pair', 'go', 'plus')}`, 'pad col ctr')
    : card(`<div class="title" style="font-size:21px;line-height:28px">Pair a phone</div><p class="sub">Open Attendance Time on the phone and scan this code.</p><img class="qr" src="${pairing.qr}" alt="Pairing code"><div class="code">${pairing.code}</div><p class="sub" id="left" style="text-align:center;margin-top:4px;min-height:19px"></p><p class="sub" style="text-align:center;margin:10px 0 16px">${pairing.ips.length ? 'Typing it in? Use address ' + pairing.ips.map(esc).join(' or ') : '<span class="bad">This tablet is not on a Wi-Fi network. Connect it, then make a new code.</span>'}</p><button class="btn" style="width:100%" data-do="unpairing">Close</button>`, 'pad');
  return `<div class="head"><h1>Phones</h1></div><div class="split phones"><div class="col">${list}${note(tile('net'), 'Phones find this tablet by themselves', 'They only need the same Wi-Fi. If the tablet gets a new address, they look for it again.')}${note(tile('again', 'hot'), 'Phones paired with the PC before?', 'Pair each one with this tablet once. On the phone, open Server and unpair the PC first. A phone sends its counts to one server at a time.')}</div>${pair}</div>`;
};
acts.pair = async () => {
  let p; try { p = await api('/a/pair', {}); } catch (e) { return toast(e.message); }
  pairing = { ...p, had: S.devices.map((d) => d.id) }; draw(true);
};
acts.unpairing = () => { if (pairing) { pairing = null; api('/a/pair/cancel', {}).catch(() => {}); } draw(true); };
function countdown() {
  if (!pairing) return;
  if (S.devices.some((d) => !pairing.had.includes(d.id))) { acts.unpairing(); return toast('Phone paired'); }
  const e = $('#left'), left = Math.max(0, Math.round((pairing.until - Date.now()) / 1000));
  if (e) e.textContent = left ? `Works once, for ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}` : 'This code has expired. Close and make a new one.';
}
setInterval(countdown, 500);

views.sheets = () => {
  if (!month) month = today().slice(0, 7);
  const [y, m] = month.split('-').map(Number), l = sheet && sheetKey.startsWith(month) ? sheet[sheetPage] : [], days = [...new Set(sheet && sheetKey.startsWith(month) ? [...sheet.regular, ...sheet.new].flatMap((r) => r.days) : [])].sort((a, b) => a - b);
  const now = (d) => today() === month + '-' + String(d).padStart(2, '0') ? ' class="now"' : '', tab = (k, t) => `<button data-sheet="${k}" aria-pressed="${sheetPage === k}">${t}</button>`;
  return `<div class="head"><div style="display:flex;align-items:center;gap:6px;margin-left:-8px"><button class="btn arrow" data-month="-1" aria-label="Previous month">${pic('prev')}</button><h1>${ML[m - 1]} ${y}</h1><button class="btn arrow" data-month="1" ${month >= today().slice(0, 7) ? 'disabled' : ''} aria-label="Next month">${pic('next')}</button></div><div class="act"><div class="seg">${tab('regular', 'Regular')}${tab('new', 'New')}</div>${btn('Save as Excel', 'export', 'go', 'save')}</div></div>
  ${days.length && l.length ? card(`<table><thead><tr><th>Name</th>${days.map((d) => `<th${now(d)}>${D[new Date(y, m - 1, d).getDay()]}<br>${d}</th>`).join('')}</tr></thead><tbody>${l.map((r) => `<tr><td>${esc(r.name)}</td>${days.map((d) => `<td${now(d)}>${r.days.includes(d) ? '●' : ''}</td>`).join('')}</tr>`).join('')}</tbody><tfoot><tr><td>Present</td>${days.map((d) => `<td${now(d)}>${l.filter((r) => r.days.includes(d)).length}</td>`).join('')}</tr></tfoot></table>`, 'sheet')
    : `<div class="card empty">${days.length ? 'Nobody is on this page.' : 'Nobody was counted in this month.'}</div>`}`;
};
acts.export = () => App.sheet(month);

const activity = () => part('Activity', card(S.log.length ? S.log.slice(0, 8).map((l) => `<div class="row" style="min-height:46px"><span>${esc(l.text)}</span><span class="sub" style="flex:none">${short(l.at)}, ${time(l.at)}</span></div>`).join('') : '<div class="empty">Nothing yet.</div>'));
views.care = () => {
  const c = counts || {}, o = os(), f = o.folder;
  const box = (k, t, sub, v) => `<label class="pick" style="min-height:62px"><input type="checkbox" data-plan="${k}" ${plan[k] ? 'checked' : ''}><span>${t}<br><span class="sub">${sub}</span></span><span class="c">${v ?? ''}</span></label>`;
  const kind = (b) => esc(b.name.replace(/^\S+ \S+ /, '').replace(/\.(db|attbak)$/, '').replace(/^./, (x) => x.toUpperCase()));
  return `<div class="head"><h1>Maintenance</h1></div><div class="two"><div class="col">
  ${part('Backups', card(row(tile('care'), S.backups.length ? 'Last backup ' + when(S.backups[0].at) : 'No backup yet', 'Made every day. The last 14 are kept.', btn('Back up now', 'backup')) + row(tile('folder'), 'Second folder', !f ? 'Not set. Use a USB drive or memory card, so a broken tablet does not take everything' : f.ok ? esc(f.name) : `<span class="bad">${esc(f.name)}. Not found, plug the drive in. Copies are caught up then</span>`, btn(f ? 'Change' : 'Set up', 'second')) + row(tile('shield', 'hot'), 'Recovery code', 'Opens your backups on another tablet or PC, so write it down', btn('Show', 'code'))))}
  ${part('Move here from the PC', card(row(tile('move'), 'Bring everything over', 'Pick a backup from the PC and type its recovery code. People, faces and attendance move to this tablet.', btn('Choose backup', 'choose', 'go'))))}
  ${part('Initial scan', card(row(tile('people'), S.initial ? 'Open now' : 'Finished', S.initial ? 'New people now go to Regular.' : 'New people now go to New.', S.initial ? btn('End it now', 'endinitial') : '') + row(tile('again', 'hot'), 'Start over', 'Goes back to the initial scan.', btn('Start over', 'startover', 'warn'))))}
  </div><div class="col">
  ${part('Database', card(row(tile('shrink'), 'Compact', `Now ${size(S.size)}. Checks the file, then frees unused space.`, btn('Compact', 'compact')) + row(tile('check'), 'Check for problems', 'Reads the whole file. Changes nothing.', btn('Check', 'check'))))}
  ${part('Cleanup', card(`<label class="pick" style="min-height:62px"><input type="checkbox" data-plan="old" ${plan.oldMonths ? 'checked' : ''}><span>Old attendance<br><span class="sub">Whole months, so save the sheets first${plan.oldMonths && counts ? '. ' + n(c.oldSessions, 'session') : ''}</span></span><select id="months" aria-label="Older than">${[3, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === (plan.oldMonths || 12) ? 'selected' : ''}>Over ${x} months</option>`).join('')}</select></label>
  ${box('empty', 'Empty sessions', 'Past sessions where nobody was counted', counts && n(c.empty, 'session'))}${box('leftovers', 'Removed people', 'Names left behind with no attendance', counts && n(c.leftovers, 'name'))}${box('phones', 'Unused phones', 'Not connected for 90 days', counts && n(c.phones, 'phone'))}${box('log', 'Old activity', 'Lines older than 90 days', counts && n(c.log, 'line'))}
  <div class="row"><p class="sub">A backup is made first.</p><button class="btn go" data-do="clean" ${counts && Object.values(counts).some(Boolean) ? '' : 'disabled'}>Clean up</button></div>`))}
  </div></div><div class="two">${part('Earlier backups', card(S.backups.length ? S.backups.slice(0, 6).map((b) => row('', `${short(b.at)}, ${time(b.at)}`, `${kind(b)}, ${size(b.size)}`, `<button class="btn sm" data-restore="${esc(b.name)}">Restore</button>`)).join('') : '<div class="empty">No backup yet.</div>'))}${activity()}</div>`;
};
acts.backup = () => run(async () => { await api('/a/backup', {}); App.copied(); }, 'Backup made');
acts.second = () => {
  if (!os().folder) return App.folder();
  const d = dialog(`<h3>Second backup folder</h3><p class="sub">Every backup is also copied there. Backups already in the folder stay when you turn this off.</p><div class="end"><button class="btn warn left" type="button" id="off">Turn off</button><button class="btn" value="">Cancel</button><button class="btn go" value="ok">Choose another</button></div>`, () => App.folder());
  $('#off').onclick = () => { d.close(); App.noFolder(); draw(true); };
};
acts.choose = () => App.choose();

views.settings = () => {
  const o = os(), ip = S.ips.length ? esc(S.ips[0]) : 'Not on a network';
  return `<div class="head"><h1>Settings</h1></div>
  ${card(`${tile('tablet', 'xl')}<div style="flex:1"><b style="font-size:22px;line-height:30px">The server is running</b><p class="sub">${esc(S.name)}, ${S.ips.length ? ip : 'not on a network'}. ${o.awake ? 'It keeps working with the screen off or another app open.' : 'Android may pause it while the screen is off.'}</p></div>${btn('Stop', 'stop', 'warn', 'power')}`, 'pad hero')}
  <div class="two"><div class="col">${part('Always on', card(flip(tile('moon', 'hot'), 'Run with the screen off', 'Keep the tablet plugged in. When off, phones may have to wait until the screen is on', 'awake', o.awake) + flip(tile('power', 'hot'), 'Start with the tablet', 'Runs again by itself after a restart, once the tablet is unlocked', 'boot', o.boot) + row(tile('shield'), 'Battery', o.battery ? 'Android lets it run without limits' : 'Android may stop the server to save power', o.battery ? `<span class="st ok">${dot('on')}Allowed</span>` : btn('Allow', 'battery', 'go'))))}
  ${part('This tablet', card(row(tile('tablet'), 'Name shown on the phones', esc(S.name), btn('Change', 'rename')) + row(tile('net'), 'Address', 'Phones find it by themselves', `<span class="sub">${ip}</span>`) + row(tile('tag'), 'Version', 'Attendance Server', `<span class="sub">${esc(S.version)}</span>`)))}</div>
  <div class="col">${part('Privacy', card(flip(tile('lock', 'hot'), 'Lock the server app', o.canLock ? 'Fingerprint or tablet PIN before anyone sees names and photos' : 'Set a PIN or fingerprint in the tablet settings first', 'lock', o.lock, o.canLock ? '' : 'disabled') + row(tile('today', 'hot'), 'Delete old attendance by itself', 'Checked once a day, after the backup', `<select id="tmonths" style="flex:none" aria-label="Delete old attendance">${[0, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === S.autoMonths ? 'selected' : ''}>${x ? 'After ' + x + ' months' : 'Never'}</option>`).join('')}</select>`)))}
  ${part('Problems', card(flip(tile('settings', 'hot'), 'Debug logging', 'Only needed when looking for a problem. Turning it off deletes the log', 'debug', S.debug)))}</div></div>`;
};
const settings = (more, ok) => run(() => api('/a/settings', { name: S.name, autoMonths: S.autoMonths, autostart: false, debug: S.debug, ...more }), ok);
acts.rename = () => dialog(`<h3>Name of this server</h3><p class="sub">Shown on the phones.</p><label class="f">Name<input class="in" name="n" maxlength="40" required autocomplete="off" value="${esc(S.name)}"></label><div class="end"><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => settings({ name: d.querySelector('form').n.value }, 'Saved'));
acts.battery = () => App.battery();
acts.stop = () => ask('Stop the server?', 'Phones keep what they count and send it once the server runs again.', 'Stop', () => App.stop(), true);
document.addEventListener('change', (e) => {
  const t = e.target;
  if (t.id === 'tmonths') { t.blur(); settings({ autoMonths: +t.value }, 'Saved'); }
  else if (t.dataset.app === 'debug') settings({ debug: t.checked }, t.checked ? 'Debug logging is on' : 'Debug logging is off');
  else if (t.dataset.app) { App.set(t.dataset.app, t.checked); draw(true); }
});

// What the Android app tells the page.
const events = {
  refresh() { draw(true); },
  saved(d) { dialog(`<h3>Saved in Downloads</h3><p class="sub">${esc(d.name)}</p><div class="end"><button class="btn" value="">Done</button><button class="btn go" value="ok">Share</button></div>`, () => App.share()); },
  problem(d) { toast(d.text); },
  chosen(d) {
    const no = () => App.forget(d.name);
    const e = dialog(`<h3>Bring everything over?</h3><p class="sub">People, faces and attendance on this tablet are replaced by what is in the backup. Today’s data is backed up first and paired phones stay paired.</p><label class="f">Recovery code of the server that made it<input class="in" name="c" autocomplete="off" autocapitalize="characters" spellcheck="false" placeholder="ABCD-2345-..."></label><p class="sub">On the PC it is under Maintenance, Recovery code. Leave it empty for a backup made on this tablet.</p><div class="end"><button class="btn" value="">Cancel</button><button class="btn go" value="ok">Bring over</button></div>`);
    e.onclose = () => {
      if (e.returnValue !== 'ok') return no();
      const code = e.querySelector('form').c.value.trim();
      run(async () => {
        try { await api('/a/restore', { name: d.name, code }); toast('Everything is here now'); } catch (x) {
          if (!x.code) { no(); throw x; }
          toast('That code does not fit this backup'); events.chosen(d);
        }
      });
    };
  }
};
window.appEvent = (name, data) => { if (events[name]) events[name](data || {}); };
/** The tablet's back button: closes what is open, then goes to Today. False leaves the app. */
window.appBack = () => {
  if ($('#dlg').open) { $('#dlg').close(); return true; }
  if (view === 'today' && !shown) return false;
  if (view === 'group') { acts.groupdone(); return true; }
  leave(() => go('today')); return true;
};

function go(v) { if (pairing && v !== 'phones') acts.unpairing(); view = v; shown = ''; counts = null; dirty = false; $('#main').scrollTop = 0; load(true); if (mine()) loadX(true); }
// Comes before the handler in app.js, which would leave the page at once.
document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset, stop = () => { e.stopImmediatePropagation(); };
  if (d.menu) { stop(); dialog(`<h3>More</h3><div class="menu">${tabs.filter(([k]) => !main4.includes(k)).map(([k, t]) => `<button data-go="${k}">${pic(k)}${t}</button>`).join('')}</div>`); }
  else if (d.go) { stop(); if (b.closest('dialog')) { e.preventDefault(); $('#dlg').close(); } leave(() => go(d.go)); }
  else if (d.sel) { stop(); leave(() => { sel = d.sel; draw(true); }); }
  else if (d.page && dirty) { stop(); leave(() => { page = d.page; picked.clear(); page === 'review' ? load(true) : draw(true); }); }
  else if (d.merge) { stop(); leave(() => same(d.merge)); }
  else if (d.do === 'group' && dirty) { stop(); leave(acts.group); }
  else if (d.sheet) { stop(); sheetPage = d.sheet; draw(true); }
  else if (d.month) setTimeout(getSheet);
}, true);

const main4 = ['today', 'people', 'roll', 'phones'];
const drawSide = drawNav, drawPage = draw, loadAll = load, loadExtra = loadX;
drawNav = () => {
  drawSide();
  const fresh = by('new').length + S.reviews, one = (k, t, on, more = '') => `<button ${k === 'more' ? 'data-menu="1"' : `data-go="${k}"`} ${on ? 'aria-current="page"' : ''}><svg viewBox="0 0 24 24" aria-hidden="true">${icon[k]}</svg>${t}${more}</button>`;
  $('#dock').innerHTML = main4.map((k) => one(k, tabs.find((t) => t[0] === k)[1], view === k || view === 'group' && k === 'people', k === 'people' && fresh ? `<span class="n">${fresh}</span>` : '')).join('') + one('more', 'More', view !== 'group' && !main4.includes(view));
};
draw = (force) => {
  if (!S) return;
  if (dirty && view === 'people') return drawNav(); // someone is typing details
  const keep = ['.plist', '.sheet'].map((q) => { const e = $(q); return e ? [e.scrollTop, e.scrollLeft] : [0, 0]; });
  const before = $('#main').firstChild;
  drawPage(force);
  if ($('#main').firstChild === before) return;
  ['.plist', '.sheet'].forEach((q, i) => { const e = $(q); if (e) { e.scrollTop = keep[i][0]; e.scrollLeft = keep[i][1]; } });
  if ($('#dphoto')) putPhoto($('#dphoto'), sel);
  countdown(); fold();
};
load = async (force) => { await loadAll(force); await getSheet(); };
loadX = async (force) => {
  await loadExtra(force);
  if (!S || view !== 'roll' || !X || !X.roll || seenAt.roll === X.roll.id) return;
  // When each person was first counted today, for the cards of those still missing.
  const at = { roll: X.roll.id, people: {} };
  try {
    for (const x of S.sessions.filter((x) => x.date === today())) (await api('/a/marks?session=' + x.id)).forEach((m) => { if (m.present) at.people[m.person] = Math.min(at.people[m.person] || m.at, m.at); });
  } catch (e) { return; }
  seenAt = at; if (view === 'roll') draw(force);
};
async function getSheet() {
  if (!S || view !== 'sheets') return;
  const key = month + '|' + S.rev; if (key === sheetKey) return;
  try { const s = await api('/a/month?month=' + month); sheet = s; sheetKey = key; draw(true); } catch (e) { toast(e.message); }
}
/** Held upright, the logo folds into the small title as the page scrolls. */
let dark = null;
function fold() {
  const up = matchMedia('(orientation:portrait)').matches, on = up && $('#main').scrollTop > 280;
  $('#bar').className = on ? 'on' : '';
  if (dark !== (up && !on)) { dark = up && !on; App.black(dark); }
}
$('#main').addEventListener('scroll', fold, { passive: true });
addEventListener('resize', fold); fold();
