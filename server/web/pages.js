'use strict';
// The pages of the server window, laid out to fill a wide screen. The PC and the tablet share
// them; tablet.js adds what only the tablet has.
const tablet = machine === 'tablet';
let sel = '', dirty = false, pairing = null, helping = null, sheet = null, sheetKey = '', sheetPage = 'regular', seenAt = { roll: '', people: {} };
// Android's side of the tablet app. On the PC there is none.
const App = window.Tablet || { state: () => '{}', set() {}, battery() {}, stop() {}, folder() {}, noFolder() {}, choose() {}, forget() {}, sheet() {}, share() {}, copied() {}, black() {} };
const os = () => { try { return JSON.parse(App.state()); } catch (e) { return {}; } };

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

// A newer release, or '' when there is none. The program asks GitHub at most once a day.
let newer = { have: '', latest: '' };
const checkUpdate = () => api('/local/update').then((r) => { if (r.latest !== newer.latest) { newer = r; draw(); } }).catch(() => {});
addEventListener('DOMContentLoaded', checkUpdate);
setInterval(checkUpdate, 10 * 60 * 1000);
// Our own warning sign, drawn like TailPrint Time's: the system one is pale and gets lost on the red.
const warnSign = '<svg viewBox="30 40 576 522" aria-hidden="true"><path d="M286 66C302 42 334 42 350 66L592 500C604 528 590 550 562 550H72C44 550 32 528 44 500Z" fill="#ffd21f" stroke="#7a3d00" stroke-width="18" stroke-linejoin="round"/><path d="M280 245C280 200 356 200 356 245L336 385C334 405 302 405 300 385Z" fill="#24150d"/><circle cx="318" cy="456" r="37" fill="#24150d"/></svg>';
const updateNote = () => newer.latest ? `<div class="update">${warnSign}<div><b>Version ${esc(newer.latest)} is out</b><p>You have ${esc(newer.have)}. Update the server and every phone together.</p></div><a href="https://github.com/Crescendo-BLYAT/attendance-time/releases/latest" target="_blank" rel="noreferrer" data-link="releases">Get the update</a></div>` : '';

// The version on the Settings page, with the button that asks GitHub right away.
let checking = false;
const versionRow = () => row(tile('tag'), 'Version ' + esc(S.version), 'Attendance Server', `<button class="btn sm" data-do="checkupdate" ${checking ? 'disabled' : ''}>${checking ? 'Checking…' : 'Check for updates'}</button>`);
acts.checkupdate = async () => {
  checking = true; draw(true);
  try {
    const r = await api('/local/update?now=1');
    newer = r;
    if (r.state === 'current') toast('You have the latest version');
    else if (r.state === 'soon') toast('A new version is being uploaded. Try again in a few minutes');
    else if (r.state === 'unreachable') toast('GitHub cannot be reached. Check the internet connection');
    else toast('Version ' + r.latest + ' is out');
  } catch (e) { toast(e.message); }
  checking = false; draw(true);
};

views.today = () => {
  const s = shown && S.sessions.find((x) => x.id === shown) || current(), past = S.sessions.filter((x) => !s || x.id !== s.id).slice(0, 12);
  let h = updateNote() + `<div class="head"><h1>${s ? day(s.date) : 'Today'}</h1><div class="act">${shown ? btn('Back to today', 'now', '') : ''}${s ? (s.date === today() ? btn(over(s) ? 'Open again' : 'End session', 'close', '') : '') + btn('Delete', 'delsession', 'warn') : ''}</div></div>`;
  if (S.initial) h += `<div class="note">${tile('people', 'hot')}<div><b>The initial scan is open</b><p class="sub">Everyone added now goes to the Regular page. It ends by itself after the first session.</p></div>${btn('End it now', 'endinitial', 'go')}</div>`;
  if (os().battery === false && !S.helper) h += `<div class="note">${tile('shield', 'hot')}<div><b>Android may stop the server</b><p class="sub">Let it run without battery limits, so phones can reach it while the screen is off.</p></div>${btn('Allow', 'battery', 'go')}</div>`;
  const others = past.length ? part('Other sessions', card(past.map((x) => row(tile('today'), day(x.date), `${hm(x.start)} till ${hm(x.end)}${x.room ? ', ' + cut(x.room) : ''}`, `<span class="sub">${x.count} present</span><button class="btn sm" data-session="${x.id}">Open</button>`)).join(''))) : '';
  if (!s) return h + `<div class="card empty">No session yet today. ${S.devices.length ? 'Start counting on any paired phone.' : S.helper ? 'No phone is paired with the server yet.' : 'Pair a phone first, under Devices.'}</div>` + others;
  const at = {}; marks.forEach((m) => { if (m.present) at[m.person] = m; });
  const here = S.people.filter((p) => at[p.id]), ph = S.devices.filter((d) => d.counting === s.id);
  const name = (p) => { const m = at[p.id]; return `<div class="nm"><button data-mark="${p.id}" aria-pressed="${!!m}"><span class="who">${dot(m ? m.late ? 'wait' : 'on' : '')}<span>${named(p)}</span></span><span class="sub ${m ? '' : 'bad'}">${m ? m.manual ? 'By hand' : time(m.at) : 'Not seen'}</span></button>${tablet ? '' : photoBtn(p)}</div>`; };
  const last = here.filter((p) => !at[p.id].manual).sort((a, b) => at[b.id].at - at[a.id].at).slice(0, 4);
  h += `<div class="split today"><div class="col">${card(`${tile('people', 'xl')}<div><div class="big"><span>${here.length}</span>of ${S.people.length} present</div><p class="sub">${hm(s.start)} till ${hm(s.end)}${s.room ? ', ' + cut(s.room) : ''}</p>${meter(here.length, S.people.length)}</div>`, 'pad hero')}`;
  h += ['regular', 'new'].map((k) => { const l = by(k); return l.length ? part(k === 'regular' ? 'Regular' : 'New', card(l.map(name).join(''), 'names')) : ''; }).join('') + (here.length ? '<p class="sub" style="padding:0 6px;margin-top:-8px">Tap a name to correct it.</p>' : '') + '</div>';
  h += `<div class="col side">${part('Counting now', ph.length ? card(ph.map((d) => row(tile('phones'), cut(d.name), 'Counting', `<span class="st ok">${dot('on')}On</span>`)).join('')) : '<div class="card empty">No phone is counting.</div>')}`;
  h += `${last.length ? part('Just counted', card(last.map((p) => row(face(p), named(p), cut(at[p.id].device), `<span class="sub">${time(at[p.id].at)}</span>`)).join(''))) : ''}</div></div>`;
  return h + others;
};
acts.now = () => { shown = ''; load(true); };

views.people = () => {
  if (page === 'review') {
    const tab = (k, t, c) => `<button data-page="${k}" aria-pressed="${page === k}">${t} ${c}</button>`;
    const seg = `<div class="seg">${tab('regular', 'Regular', by('regular').length)}${tab('new', 'New', by('new').length)}${tab('review', 'Review', S.reviews)}</div>`;
    if (page === 'review') return `<div class="head"><h1>People</h1></div><div class="head">${seg}</div>
  <p class="sub" style="padding:0 4px;margin-top:-8px">Faces a phone was not sure about. They are not counted until you decide, and stay here until then.</p>
  ${reviews.length ? `<div class="faces">${reviews.map((x) => { const m = S.people.find((p) => p.id === x.maybe); return `<div class="card look"><img data-face="${x.id}" alt="Face to review"><div><b>${m ? 'Looks like ' + cut(called(m)) : 'Nobody similar'}</b><p class="sub">${m && x.counted ? 'Already counted that day. ' : ''}${short(x.at)}, ${time(x.at)}${x.device ? ', ' + cut(x.device) : ''}</p></div><div class="act">${m ? `<button class="btn sm go" data-is="${m.id}" data-review="${x.id}">Yes, count</button>` : ''}<button class="btn sm" data-who="${x.id}">${m ? 'Someone else' : 'Who is it?'}</button><button class="btn sm warn" data-drop-review="${x.id}">Remove</button></div></div>`; }).join('')}</div>` : '<div class="card empty">No faces to review.</div>'}`;
  }
  const all = by(page), l = all.filter((p) => finds(p, find)), to = page === 'new' ? 'Regular' : 'New';
  picked = new Set([...picked].filter((id) => all.some((p) => p.id === id)));
  if (!l.some((p) => p.id === sel)) sel = l.length ? l[0].id : '';
  const p = person(sel), tab = (k, t, c) => `<button data-page="${k}" aria-pressed="${page === k}">${t} ${c}</button>`;
  let h = `<div class="head"><h1>People</h1><div class="act"><input class="in search" id="find" type="search" placeholder="Search" aria-label="Search people" value="${esc(find)}">${btn('Find duplicates', 'dups', '', 'find')}${btn('Add from a photo', 'group', 'go', 'people')}</div></div>`;
  h += `<div class="split people"><div class="col"><div class="seg full">${tab('regular', 'Regular', by('regular').length)}${tab('new', 'New', by('new').length)}${tab('review', 'Review', S.reviews)}</div>`;
  if (picked.size) h += btn(`Move ${picked.size} to ${to}`, 'move', 'go', 'move');
  if (l.length) h += `<label class="all sub">Choose all<input type="checkbox" id="all" ${l.every((x) => picked.has(x.id)) ? 'checked' : ''}></label>`;
  h += l.length ? card(l.map((x) => `<div class="${x.id === sel ? 'on' : ''}"><button data-sel="${x.id}" aria-pressed="${x.id === sel}">${face(x)}<span><b>${cut(x.name)}</b><span class="sub">${x.num ? `<span class="num">${pid(x.num)}</span> · ` : ''}${editor(x.id) ? cut(editor(x.id)) + ' is editing' : 'Added ' + when(x.createdAt)}</span></span></button><input type="checkbox" data-pick="${x.id}" aria-label="Choose ${esc(called(x))}" ${picked.has(x.id) ? 'checked' : ''}></div>`).join(''), 'plist')
    : `<div class="card empty">${find ? 'Nobody matches that search.' : page === 'new' ? 'No new people. Anyone new after the initial scan shows up here.' : 'Nobody yet. Choose Add from a photo to name everyone in a photo of the room, or start counting on a paired phone.'}</div>`;
  h += `<p class="sub" style="padding:0 6px">${page === 'new' ? 'Seen after the initial scan. They stay on page 2 of the sheet until you move them to Regular.' : 'On page 1 of the sheet.'}</p></div>`;
  const by_ = p && editor(p.id), lock = by_ ? 'disabled' : '';
  if (p) h += card(`<div style="display:flex;gap:22px;align-items:center"><div class="pic ${unknown(p) && !p.hasPhoto ? 'hot' : ''}" id="dpic">${p.hasPhoto ? `<img id="dphoto" alt="Photo of ${esc(p.name)}">` : unknown(p) ? '?' : esc(face(p).replace(/<[^>]*>/g, ''))}</div><div class="col" style="gap:12px;align-items:flex-start"><div><div class="title">${cut(p.name)}</div>${p.num ? `<span class="idtag">${pid(p.num)}</span>` : ''}${p.was ? `<p class="sub">Also had ${p.was.map(pid).join(', ')}</p>` : ''}<p class="sub">First seen ${when(p.createdAt)}${p.createdBy ? '<br>by ' + esc(p.createdBy) : ''}</p></div><button class="btn sm" data-one="${p.id}" ${lock}>${pic('move')}Move to ${to}</button></div></div>${unknown(p) ? `<button class="btn" style="width:100%;margin-top:20px" data-merge="${p.id}" ${lock}>Already registered? Pick from photos</button>` : ''}
${by_ ? `<div class="held"><span>${dot('on')} <b>${cut(by_)}</b> is editing this person.</span>${S.helper ? '' : `<button class="btn sm" data-take="${p.id}">Take over</button>`}</div>` : ''}
  <form id="details" data-was="${esc(JSON.stringify(seen(p)))}"><fieldset ${lock}><div class="who2"><div class="namebox"><label class="f">Name<input class="in" name="n" maxlength="80" required autocomplete="off" value="${unknown(p) ? '' : esc(p.name)}" placeholder="${unknown(p) ? 'Who is this?' : ''}" ${unknown(p) ? `data-suggest="${p.id}"` : ''}></label></div><label class="f">Birthday<input class="in" type="date" name="b" value="${esc(p.birthday)}"></label><label class="f">Gender, a guess from the photo<select name="g"><option value="">Not set</option><option value="male" ${p.gender === 'male' ? 'selected' : ''}>Male</option><option value="female" ${p.gender === 'female' ? 'selected' : ''}>Female</option></select></label></div>
  <p class="sub" style="margin-top:16px">Type a name that already exists to join the two.</p><div style="display:flex;justify-content:space-between;margin-top:22px"><button type="button" class="btn warn" data-do="drop">Remove</button><button class="btn go">${pic('check')}Save</button></div></fieldset></form>`, 'pad');
  return h + '</div>';
};
acts.drop = () => { const p = person(sel); if (p) { dirty = false; removePerson(p); } };
document.addEventListener('input', (e) => { if (e.target.closest('#details')) dirty = true; });
document.addEventListener('submit', (e) => {
  if (e.target.id !== 'details') return;
  e.preventDefault(); const f = e.target; dirty = false; if (document.activeElement) document.activeElement.blur();
  saveDetails(sel, f.n.value, f.b.value, f.g.value, JSON.parse(f.dataset.was));
});
/** Runs fn, after asking when typed details would be lost. */
function leave(fn) {
  if (!dirty) return fn();
  ask('Leave without saving?', 'The details you typed for ' + cut(called(person(sel) || { name: '' })) + ' are not saved yet.', 'Leave', () => { dirty = false; fn(); }, true);
}

views.roll = () => {
  if (!X) return '<div class="head"><h1>Roll call</h1></div>';
  const r = X.roll, past = X.rolls.filter((x) => !r || x.id !== r.id);
  let h = `<div class="head"><h1>Roll call</h1>${r ? btn('End roll call', 'rollend', '') : `<button class="btn go" data-do="rollstart" ${X.here.length ? '' : 'disabled'}>Start roll call</button>`}</div>`;
  if (r) {
    const t = tally(r), ok = !t.missing.length;
    h += card(`${tile('roll', 'xl' + (ok ? '' : ' hot'))}<div><div class="big"><span>${t.found.length}</span>of ${t.all} found</div>${meter(t.found.length, t.all)}</div><div style="text-align:right;max-width:40%"><b class="${ok ? 'ok' : 'bad'}" style="font-size:20px;line-height:28px">${ok ? 'Everyone is accounted for' : n(t.missing.length, 'person', 'people') + ' still missing'}</b><p class="sub">${ok ? 'In ' + spent(lastFound(r) - r.started) : 'Started by ' + cut(r.by) + ' at ' + time(r.started)}</p></div>`, 'pad hero');
    if (!ok) h += part('Still missing', `<div class="miss">${t.missing.map((x) => { const p = person(x.person) || { name: 'Removed' }, m = seenAt.people[x.person]; return card(`<div style="display:flex;gap:16px;align-items:center">${face(p)}<div style="min-width:0"><b>${named(p)}</b><p class="sub">${m ? 'Counted today at ' + time(m) : 'Counted today'}</p></div></div><button class="btn" data-roll="${x.person}" data-found="1">${pic('check')}Here</button>`); }).join('')}</div>`);
    h += rollList('Found', t.found, true) + rollList('Also there, not counted today', t.extra, true);
  } else h += `<div class="card empty">${X.here.length ? `Checks that ${X.here.length === 1 ? 'the 1 person' : 'all ' + X.here.length + ' people'} counted today ${X.here.length === 1 ? 'is' : 'are'} still with you, for a fire drill, a bus or the end of a trip.<br>Start it here or on any phone, then point the phones at the group. Attendance is not changed.` : 'A roll call checks everyone counted today. Nobody has been counted yet.'}</div>`;
  if (past.length) h += part('Earlier', card(past.map((x) => { const t = tally(x); return row(tile('roll', t.missing.length ? 'hot' : ''), `${short(x.started)}, ${time(x.started)}`, t.missing.length ? 'Not found: ' + t.missing.map((p) => cut(called(person(p.person) || { name: 'Removed' }))).join(', ') : 'Everyone found in ' + spent(lastFound(x) - x.started), `<span class="${t.missing.length ? 'bad' : 'ok'}" style="flex:none">${t.found.length} of ${t.all}</span>`); }).join('')));
  return h;
};

views.moments = () => {
  if (!X) return '<div class="head"><h1>Moments</h1></div>';
  const m = X.notice, line = (id, sub, end) => person(id) ? row(face(person(id)), named(person(id)), sub, `<span class="sub" style="flex:none">${end}</span>`) : '';
  const list = (t, l, none) => part(t, l.length ? card(l.join('')) : `<div class="card empty">${none}</div>`);
  let h = '<div class="head"><h1>Moments</h1></div>';
  if (m.on) {
    const top = m.streak.filter((x) => x.days >= 5 && person(x.id)).sort((a, b) => b.days - a.days).slice(0, 5);
    h += `<div class="two">${list('Missing lately', m.away.map((x) => line(x.id, 'Last here ' + day(x.last), n(x.missed, 'day') + ' missed')), 'Nobody who usually comes has been missing. It takes about two weeks of counting to learn who usually comes.')}${list('Birthdays this week', m.birthdays.map((x) => line(x.id, 'Turns ' + x.age, x.date === today() ? 'Today' : day(x.date).replace(/ \d+$/, ''))), 'No birthdays in the next seven days.')}</div>`;
    h += part('Longest runs', top.length ? card(top.map((x) => `<div>${face(person(x.id))}<div><div class="d">${x.days}</div><p class="sub">in a row</p></div><b style="font-weight:600;overflow-wrap:anywhere">${named(person(x.id))}</b></div>`).join(''), 'runs') : '<div class="card empty">Runs of five days or more show up here.</div>');
  }
  // A helper has no Settings page, so the support card sits here.
  return S.helper ? h + (m.on ? '' : '<div class="card empty">Moments are switched off on the server.</div>') + support() : h + card(`<label class="row">${tile('moments', 'hot')}<div><b>Notice moments</b><p class="sub">Birthdays, welcome back, runs and who is missing, here and on the paired phones. Worked out on this ${machine} only.</p></div><input type="checkbox" class="sw" role="switch" id="noticeon" ${m.on ? 'checked' : ''}></label>`);
};

views.phones = () => {
  const list = S.devices.length ? card(S.devices.map((d) => row(tile('phones'), cut(d.name), 'Code ' + esc(d.code) + ' · ' + (d.online ? d.counting ? 'Counting now' : 'Connected' : 'Last seen ' + when(d.lastSeen)), `<span class="st ${d.online ? 'ok' : 'sub'}">${dot(d.online ? 'on' : '')}${d.online ? 'On' : 'Away'}</span><button class="btn sm" data-unpair="${d.id}">Unpair</button>`)).join('')) : '<div class="card empty">No phones yet.</div>';
  const note = (t, title, sub) => `<div class="note">${t}<div><b style="font-weight:600;font-size:16px">${title}</b><p class="sub">${sub}</p></div></div>`;
  const pair = !pairing ? card(`${tile('phones', 'xl')}<div style="text-align:center"><div class="title" style="font-size:21px;line-height:28px">Pair a phone</div><p class="sub" style="margin-top:4px">Shows a code to scan with Attendance Time on the phone.</p></div>${btn('Show the code', 'pair', 'go', 'plus')}`, 'pad col ctr')
    : card(`<div class="title" style="font-size:21px;line-height:28px">Pair a phone</div><p class="sub">Open Attendance Time on the phone and scan this code.</p><img class="qr" src="${pairing.qr}" alt="Pairing code"><div class="code">${pairing.code}</div><p class="sub" id="left" style="text-align:center;margin-top:4px;min-height:19px"></p><p class="sub" style="text-align:center;margin:10px 0 16px">${pairing.ips.length ? 'Typing it in? Use address ' + pairing.ips.map(esc).join(' or ') : `<span class="bad">This ${machine} is not on a network. Connect it, then make a new code.</span>`}</p><button class="btn" style="width:100%" data-do="unpairing">Close</button>`, 'pad');
  const seenNow = (h) => h.online ? 'Editing from a ' + h.kind : h.kind + ', last seen ' + when(h.lastSeen);
  const helpers = S.helpers.length ? card(S.helpers.map((h) => row(tile(h.kind === 'tablet' ? 'tablet' : 'pc'), cut(h.name), seenNow(h), `<span class="st ${h.online ? 'ok' : 'sub'}">${dot(h.online ? 'on' : '')}${h.online ? 'On' : 'Away'}</span><button class="btn sm" data-unhelp="${h.id}">Remove</button>`)).join('')) : '<div class="card empty">No helpers yet.</div>';
  const add = !helping ? card(`${tile('people', 'xl')}<div style="text-align:center"><div class="title" style="font-size:21px;line-height:28px">Add a helper</div><p class="sub" style="margin-top:4px">Another PC or tablet that manages the list with you.</p></div>${btn('Show the code', 'help', 'go', 'plus')}`, 'pad col ctr')
    : card(`<div class="title" style="font-size:21px;line-height:28px">Add a helper</div><p class="sub">On the other PC or tablet, open Attendance Client and type this code.</p><div class="code">${helping.code}</div><p class="sub" id="hleft" style="text-align:center;margin-top:4px;min-height:19px"></p><p class="sub" style="text-align:center;margin:10px 0 16px">${helping.ips.length ? 'If it does not find this ' + machine + ', type ' + helping.ips.map(esc).join(' or ') : `<span class="bad">This ${machine} is not on a network.</span>`}</p><button class="btn" style="width:100%" data-do="unhelping">Close</button>`, 'pad');
  return `<div class="head"><h1>Devices</h1></div><div class="split phones"><div class="col">${part('Phones that count', list)}${part('Helpers on a PC or tablet', helpers)}${note(tile('shield', 'hot'), 'Helpers see names and face photos', `Nothing of that is saved on their device. Backups, settings and pairing stay on this ${machine}.`)}${note(tile('net'), `Phones find this ${machine} by themselves`, `They only need the same ${tablet ? 'Wi-Fi' : 'network'}. If the ${machine} gets a new address, they look for it again.`)}${tablet ? note(tile('again', 'hot'), 'Phones paired with the PC before?', 'Pair each one with this tablet once. On the phone, open Server and unpair the PC first. A phone sends its counts to one server at a time.') : `<div class="note">${tile('shield', 'hot')}<div><b style="font-weight:600;font-size:16px">Phones cannot connect?</b><p class="sub">Let this program through Windows Firewall on private networks. Windows will ask you to confirm.</p></div>${btn('Allow', 'firewall', '')}</div>`}</div><div class="col">${pair}${add}</div></div>`;
};
acts.help = async () => {
  if (pairing) acts.unpairing();
  let p; try { p = await api('/a/helper/pair', {}); } catch (e) { return toast(e.message); }
  helping = { ...p, had: S.helpers.map((h) => h.id) }; draw(true);
};
acts.unhelping = () => { if (helping) { helping = null; api('/a/helper/cancel', {}).catch(() => {}); } draw(true); };
document.addEventListener('click', (e) => {
  const b = e.target.closest('button'), x = b && b.dataset.unhelp && S.helpers.find((h) => h.id === b.dataset.unhelp); if (!x) return;
  ask('Remove ' + cut(x.name) + '?', 'That device can no longer see or change the list.', 'Remove', () => run(() => api('/a/helper/remove', { id: x.id }), 'Removed'), true);
});
acts.pair = async () => {
  if (helping) acts.unhelping();
  let p; try { p = await api('/a/pair', {}); } catch (e) { return toast(e.message); }
  pairing = { ...p, had: S.devices.map((d) => d.id) }; draw(true);
};
acts.unpairing = () => { if (pairing) { pairing = null; api('/a/pair/cancel', {}).catch(() => {}); } draw(true); };
function countdown() {
  if (helping) {
    if (S.helpers.some((h) => !helping.had.includes(h.id))) { acts.unhelping(); return toast('Helper added'); }
    const e = $('#hleft'), left = Math.max(0, Math.round((helping.until - Date.now()) / 1000));
    if (e) e.textContent = left ? `Works once, for ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}` : 'This code has expired. Close and make a new one.';
  }
  if (!pairing) return;
  if (S.devices.some((d) => !pairing.had.includes(d.id))) { acts.unpairing(); return toast('Phone paired'); }
  const e = $('#left'), left = Math.max(0, Math.round((pairing.until - Date.now()) / 1000));
  if (e) e.textContent = left ? `Works once, for ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}` : 'This code has expired. Close and make a new one.';
}
setInterval(countdown, 500);

// The same pages as the Excel file: Global, New and one per room.
const sheetPages = (s) => [['regular', 'Global', s.regular], ['new', 'New', s.new], ...s.rooms.map((r) => ['room:' + r.name, r.name, r.rows])];
views.sheets = () => {
  if (!month) month = today().slice(0, 7);
  const [y, m] = month.split('-').map(Number), all = sheet && sheetKey.startsWith(month) ? sheetPages(sheet) : [];
  if (all.length && !all.some(([k]) => k === sheetPage)) sheetPage = 'regular';
  const l = (all.find(([k]) => k === sheetPage) || [0, 0, []])[2], days = [...new Set(all.slice(0, 2).flatMap(([, , rows]) => rows).flatMap((r) => r.days))].sort((a, b) => a - b);
  const now = (d) => today() === month + '-' + String(d).padStart(2, '0') ? ' class="now"' : '', tab = ([k, t]) => `<button data-sheet="${esc(k)}" aria-pressed="${sheetPage === k}">${cut(t)}</button>`;
  return `<div class="head"><div style="display:flex;align-items:center;gap:6px;margin-left:-8px"><button class="btn arrow" data-month="-1" aria-label="Previous month">${pic('prev')}</button><h1>${ML[m - 1]} ${y}</h1><button class="btn arrow" data-month="1" ${month >= today().slice(0, 7) ? 'disabled' : ''} aria-label="Next month">${pic('next')}</button></div>${S.helper ? '' : `<div class="act">${btn('Save as Excel', 'export', 'go', 'save')}</div>`}</div>
  ${all.length ? `<div><div class="seg pages">${all.map(tab).join('')}</div></div>` : ''}
  ${days.length && l.length ? card(`<table><thead><tr><th>ID</th><th>Name</th>${days.map((d) => `<th${now(d)}>${D[new Date(y, m - 1, d).getDay()]}<br>${d}</th>`).join('')}</tr></thead><tbody>${l.map((r) => `<tr><td>${esc(r.id)}</td><td>${esc(r.name)}</td>${days.map((d) => `<td${now(d)}>${r.days.includes(d) ? r.late?.includes(d) ? '<span class="late">●</span>' : '●' : ''}</td>`).join('')}</tr>`).join('')}</tbody><tfoot><tr><td></td><td>Present</td>${days.map((d) => `<td${now(d)}>${l.filter((r) => r.days.includes(d)).length}</td>`).join('')}</tr></tfoot></table>`, 'sheet')
    : `<div class="card empty">${days.length ? 'Nobody is on this page.' : 'Nobody was counted in this month.'}</div>`}`;
};

// Save as Excel asks first: the whole month, or only chosen days of it.
acts.export = () => {
  const [y, m] = month.split('-').map(Number), length = new Date(y, m, 0).getDate(), lead = (new Date(y, m - 1, 1).getDay() + 6) % 7;
  const week = [1, 2, 3, 4, 5, 6, 0], dates = Array.from({ length }, (_, i) => i + 1), weekday = (d) => new Date(y, m - 1, d).getDay();
  const had = new Set(sheet && sheetKey.startsWith(month) ? [...sheet.regular, ...sheet.new].flatMap((r) => r.days) : []);
  const chosen = new Set();
  let some = false;
  const d = dialog(`<h3>Save as Excel</h3><p class="sub">${ML[m - 1]} ${y}</p><div class="seg two-ways"><button type="button" data-some="">All days</button><button type="button" data-some="1">Chosen days</button></div>
  <div class="choose"><p class="sub">Every</p><div class="weekdays">${week.map((w) => `<button type="button" data-wd="${w}">${D[w]}</button>`).join('')}</div>
  <div class="month">${week.map((w) => `<span aria-hidden="true">${D[w].slice(0, 2)}</span>`).join('')}${'<i></i>'.repeat(lead)}${dates.map((x) => `<button type="button" data-d="${x}" class="${had.has(x) ? 'had' : ''}" aria-label="${D[weekday(x)]} ${x}${had.has(x) ? ', has attendance' : ''}">${x}</button>`).join('')}</div>
  </div>
  <div class="bottom"><p class="sum" aria-live="polite"></p><div class="end"><button class="btn" value="">Cancel</button><button class="btn go" value="ok">Save</button></div></div>`, () => saveSheet(some ? [...chosen].sort((a, b) => a - b) : []));
  const all = (s) => d.querySelectorAll(s), of = (w) => dates.filter((x) => weekday(x) === w), whole = (w) => of(w).every((x) => chosen.has(x));
  const show = () => {
    all('[data-some]').forEach((b) => b.setAttribute('aria-pressed', !!b.dataset.some === some));
    d.querySelector('.choose').hidden = d.querySelector('.sum').hidden = !some;
    all('[data-wd]').forEach((b) => b.setAttribute('aria-pressed', whole(+b.dataset.wd)));
    all('[data-d]').forEach((b) => b.setAttribute('aria-pressed', chosen.has(+b.dataset.d)));
    const every = week.filter(whole), rest = [...chosen].filter((x) => !every.includes(weekday(x))).sort((a, b) => a - b);
    const words = [...every.map((w) => 'every ' + ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'][w]), ...rest.map((x) => D[weekday(x)] + ' ' + x)];
    d.querySelector('.sum').textContent = chosen.size === length ? 'Every day' : chosen.size ? n(chosen.size, 'day') + ': ' + words.join(', ') : 'Tap a weekday or a date.';
    const ok = d.querySelector('[value=ok]');
    ok.disabled = some && !chosen.size;
    ok.textContent = some && chosen.size ? 'Save ' + n(chosen.size, 'day') : 'Save';
  };
  d.firstChild.addEventListener('click', (e) => {
    const b = e.target.closest('button[type=button]'); if (!b) return;
    const k = b.dataset;
    if (k.some !== undefined) some = !!k.some;
    else if (k.d) chosen.has(+k.d) ? chosen.delete(+k.d) : chosen.add(+k.d);
    else { const on = !whole(+k.wd); of(+k.wd).forEach((x) => on ? chosen.add(x) : chosen.delete(x)); }
    show();
  });
  show();
};

// ---- rooms, and when phones count. Only the server has this page. ----
const emo = (e) => `<span class="tile emo" aria-hidden="true">${RoomArt.svg(e, 34) || esc(e)}</span>`;
views.rooms = () => {
  const w = S.when, used = (r) => r.used ? 'Counted in ' + n(r.used, 'session') : 'Not used yet';
  const one = (r, i) => row(emo(r.icon), cut(r.name), used(r), `<span class="act"><button class="ph" data-room="${i}" aria-label="Edit ${esc(r.name)}" title="Edit"><svg viewBox="0 0 24 24" aria-hidden="true">${icon.pen}</svg></button>${S.rooms.length > 1 ? `<button class="ph del" data-unroom="${i}" aria-label="Delete ${esc(r.name)}" title="Delete"><svg viewBox="0 0 24 24" aria-hidden="true">${icon.bin}</svg></button>` : ''}</span>`);
  return `<div class="head"><h1>Rooms</h1><div class="act">${btn('Add room', 'addroom', 'go', 'plus')}</div></div>
  ${part('Date and time', card(row(tile('today'), w.day ? day(w.day) : 'Today', w.day ? 'For this one day. It returns to Today afterwards.' : 'Or one set date for a special event. It returns to Today afterwards.', btn('Change', 'setday')) + row(tile('clock'), `${hm(w.from)} till ${hm(w.till)}`, 'The same for every room, every day, until you change it.', btn('Change', 'settime'))))}
  ${part('Rooms phones can choose', card(S.rooms.map(one).join('')))}
  ${S.otherRooms.length ? part('Used before, not on the list', card(S.otherRooms.map((r, i) => row(emo('🚪'), cut(r.name), used(r) + '. Its attendance is kept.', `<button class="btn sm" data-other="${i}">Add to list</button>`)).join(''))) : ''}`;
};
function roomBox(was, name, mark) {
  const d = dialog(`<h3>${was ? 'Edit room' : 'Add room'}</h3><label class="f">Name<input class="in" name="n" maxlength="31" required autocomplete="off" value="${esc(name)}"></label><div class="f">Icon<div class="emos">${RoomArt.ICONS.map(([, label, e]) => `<button type="button" data-emo="${e}" title="${label}" aria-label="${label}" aria-pressed="${RoomArt.find(e) === RoomArt.find(mark)}">${RoomArt.svg(e, 36)}</button>`).join('')}</div></div><label class="f">Or type any emoji<input class="in" name="i" maxlength="16" required autocomplete="off" value="${esc(mark)}"></label>${was ? '<p class="sub">A new name also shows on past sheets.</p>' : ''}<div class="end"><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => {
    const f = d.querySelector('form'); run(() => api('/a/room', { was, name: f.n.value, icon: f.i.value }), 'Saved');
  });
  const pick = () => d.querySelectorAll('[data-emo]').forEach((b) => b.setAttribute('aria-pressed', RoomArt.find(b.dataset.emo) === RoomArt.find(d.querySelector('[name=i]').value)));
  d.querySelectorAll('[data-emo]').forEach((b) => b.onclick = () => { d.querySelector('[name=i]').value = b.dataset.emo; pick(); });
  d.querySelector('[name=i]').oninput = pick;
}
acts.addroom = () => roomBox('', '', '☕');
const when_ = (more) => run(() => api('/a/when', { ...S.when, ...more }), 'Saved');
acts.setday = () => dialog(`<h3>Date</h3><p class="sub">Phones can start counting on this day only.</p><label class="f">Date<input class="in" type="date" name="d" min="${today()}" value="${S.when.day || today()}" required></label><div class="end">${S.when.day ? '<button class="btn left" value="today" formnovalidate id="always">Back to Today</button>' : ''}<button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => when_({ day: d.querySelector('form').d.value }));
document.addEventListener('click', (e) => { if (e.target.id === 'always') { e.preventDefault(); $('#dlg').close(); when_({ day: '' }); } });
const clockValue = (m) => String(Math.floor(m / 60) % 24).padStart(2, '0') + ':' + String(m % 60).padStart(2, '0');
const minutes = (t) => { const [h, m] = t.split(':').map(Number); return h * 60 + m; };
acts.settime = () => dialog(`<h3>Time</h3><p class="sub">Every room counts in this time frame. An end of 00:00 means midnight.</p><label class="f">From<input class="in" type="time" name="a" value="${clockValue(S.when.from)}" required></label><label class="f">Till<input class="in" type="time" name="b" value="${clockValue(S.when.till)}" required></label><div class="end"><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => {
  const f = d.querySelector('form'); when_({ from: minutes(f.a.value), till: minutes(f.b.value) || 1440 });
});
document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset;
  if (d.room) { const r = S.rooms[+d.room]; roomBox(r.name, r.name, r.icon); }
  else if (d.other) roomBox('', S.otherRooms[+d.other].name, '🚪');
  else if (d.unroom) { const r = S.rooms[+d.unroom]; ask('Delete ' + cut(r.name) + '?', 'Phones can no longer choose it. Its past attendance stays, and the Excel file still has a page for it in the months it was used.', 'Delete room', () => run(() => api('/a/room/delete', { name: r.name }), 'Room deleted'), true); }
});
const activity = () => part('Activity', card(S.log.length ? S.log.slice(0, 8).map((l) => `<div class="row" style="min-height:46px"><span class="line" title="${esc(l.text)}">${esc(l.text)}</span><span class="sub" style="flex:none">${short(l.at)}, ${time(l.at)}</span></div>`).join('') : '<div class="empty">Nothing yet.</div>'));
views.care = () => {
  const c = counts || {};
  // The tablet's second folder is chosen through Android, the PC's is typed in.
  const f = tablet ? os().folder : S.backupFolder ? { name: S.backupFolder, ok: S.backupFolderOk } : null;
  const box = (k, t, sub, v) => `<label class="pick" style="min-height:62px"><input type="checkbox" data-plan="${k}" ${plan[k] ? 'checked' : ''}><span>${t}<br><span class="sub">${sub}</span></span><span class="c">${v ?? ''}</span></label>`;
  const kind = (b) => esc(b.name.replace(/^\S+ \S+ /, '').replace(/\.(db|attbak)$/, '').replace(/^./, (x) => x.toUpperCase()));
  return `<div class="head"><h1>Maintenance</h1></div><div class="two"><div class="col">
  ${part('Backups', card(row(tile('care'), S.backups.length ? 'Last backup ' + when(S.backups[0].at) : 'No backup yet', 'Made every day. The last 14 are kept.', `<div class="act">${tablet ? '' : btn('Open folder', 'folder')}${btn('Back up now', 'backup')}</div>`) + row(tile('folder'), 'Second folder', !f ? `Not set. Use a USB drive or ${tablet ? 'memory card' : 'another PC'}, so a broken ${tablet ? 'tablet' : 'disk'} does not take everything` : f.ok ? esc(f.name) : `<span class="bad">${esc(f.name)}. Not found, plug the drive in. Copies are caught up then</span>`, btn(f ? 'Change' : 'Set up', 'second')) + row(tile('shield', 'hot'), 'Recovery code', `Opens your backups on another ${tablet ? 'tablet or PC' : 'PC or tablet'}, so write it down`, btn('Show', 'code'))))}
  ${tablet ? part('Move here from the PC', card(row(tile('move'), 'Bring everything over', 'Pick a backup from the PC and type its recovery code. People, faces and attendance move to this tablet.', btn('Choose backup', 'choose', 'go')))) : ''}
  ${part('Initial scan', card(row(tile('people'), S.initial ? 'Open now' : 'Finished', S.initial ? 'New people now go to Regular.' : 'New people now go to New.', S.initial ? btn('End it now', 'endinitial') : '') + row(tile('again', 'hot'), 'Start over', 'Goes back to the initial scan.', btn('Start over', 'startover', 'warn'))))}
  </div><div class="col">
  ${part('Database', card(row(tile('shrink'), 'Compact', `Now ${size(S.size)}. Checks the file, then frees unused space.`, btn('Compact', 'compact')) + row(tile('check'), 'Check for problems', 'Reads the whole file. Changes nothing.', btn('Check', 'check'))))}
  ${part('Cleanup', card(`<label class="pick" style="min-height:62px"><input type="checkbox" data-plan="old" ${plan.oldMonths ? 'checked' : ''}><span>Old attendance<br><span class="sub">Whole months, so save the sheets first${plan.oldMonths && counts ? '. ' + n(c.oldSessions, 'session') : ''}</span></span><select id="months" aria-label="Older than">${[3, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === (plan.oldMonths || 12) ? 'selected' : ''}>Over ${x} months</option>`).join('')}</select></label>
  ${box('empty', 'Empty sessions', 'Past sessions where nobody was counted', counts && n(c.empty, 'session'))}${box('leftovers', 'Removed people', 'Names left behind with no attendance', counts && n(c.leftovers, 'name'))}${box('phones', 'Unused phones', 'Not connected for 90 days', counts && n(c.phones, 'phone'))}${box('log', 'Old activity', 'Lines older than 90 days', counts && n(c.log, 'line'))}
  <div class="row"><p class="sub">A backup is made first.</p><button class="btn go" data-do="clean" ${counts && Object.values(counts).some(Boolean) ? '' : 'disabled'}>Clean up</button></div>`))}
  </div></div><div class="two">${part('Earlier backups', card(S.backups.length ? S.backups.slice(0, 6).map((b) => row('', `${short(b.at)}, ${time(b.at)}`, `${kind(b)}, ${size(b.size)}${b.away ? ', in the second folder' : ''}`, `<button class="btn sm" data-restore="${esc(b.name)}">Restore</button>`)).join('') : '<div class="empty">No backup yet.</div>'))}${activity()}</div>`;
};
const oldRow = () => row(tile('today', 'hot'), 'Delete old attendance by itself', 'Checked once a day, after the backup', `<select id="oldmonths" style="flex:none" aria-label="Delete old attendance">${[0, 6, 12, 24, 36].map((x) => `<option value="${x}" ${x === S.autoMonths ? 'selected' : ''}>${x ? 'After ' + x + ' months' : 'Never'}</option>`).join('')}</select>`);
views.settings = () => {
  const ip = S.ips.length ? esc(S.ips[0]) : 'Not on a network';
  return updateNote() + `<div class="head"><h1>Settings</h1></div>
  ${card(`${tile('pc', 'xl')}<div style="flex:1"><b style="font-size:22px;line-height:30px">The server is running</b><p class="sub">${cut(S.name)}, ${S.ips.length ? ip : 'not on a network'}. Closing the window leaves it running in the tray.</p></div>`, 'pad hero')}
  <div class="two"><div class="col">${part('This PC', card(row(tile('pc'), 'Name shown on the phones', cut(S.name), btn('Change', 'rename')) + row(tile('net'), 'Address', 'Phones find it by themselves', `<span class="sub">${ip}${S.ips.length ? ', port ' + S.port : ''}</span>`) + versionRow()))}
  ${part('Always on', card(flip(tile('clock', 'hot'), 'Start with Windows', 'Opens quietly in the tray', 'autostart', S.autostart)))}</div>
  <div class="col">${part('Privacy', card(oldRow()))}
  ${part('Problems', card(flip(tile('settings', 'hot'), 'Debug logging', 'Writes server.log in the data folder. Only needed when looking for a problem. Turning it off deletes the file', 'debug', S.debug)))}${support()}</div></div>`;
};
// The maker's donation links. The tablet and the Windows window open them in the browser.
const support = () => card(`<div class="row">${'<img src="sticker.png" alt="" width="52" height="52">'}<div><b>Free to use</b><p class="sub">If it saves you a roll call by hand, buy me a coffee. Thank you!</p></div></div><div class="support">${[['kofi', 'Ko-fi', 'https://ko-fi.com/coffeetime_with_crescendo'], ['paypal', 'PayPal', 'https://paypal.me/CrescendoCoffeeTime'], ['reddit', 'Reddit', 'https://www.reddit.com/r/CrescendoTime/']].map(([k, t, url]) => `<a href="${url}" target="_blank" rel="noreferrer" data-link="${k}"><img src="logo_${k}.png" alt="${t}"></a>`).join('')}</div>`, 'support-card');
// In the Windows window a link would open a bare window of its own, so it asks for the browser.
document.addEventListener('click', (e) => {
  const a = e.target.closest('a[data-link]');
  if (a && window.openLink) { e.preventDefault(); window.openLink(a.dataset.link); }
});
const settings = (more, ok) => run(() => api('/a/settings', { name: S.name, autoMonths: S.autoMonths, autostart: S.autostart, debug: S.debug, ...more }), ok);
acts.rename = () => dialog(`<h3>Name of this server</h3><p class="sub">Shown on the phones.</p><label class="f">Name<input class="in" name="n" maxlength="40" required autocomplete="off" value="${esc(S.name)}"></label><div class="end"><button class="btn" value="" formnovalidate>Cancel</button><button class="btn go" value="ok">Save</button></div>`, (d) => settings({ name: d.querySelector('form').n.value }, 'Saved'));
document.addEventListener('change', (e) => {
  const t = e.target;
  if (t.id === 'oldmonths') { t.blur(); settings({ autoMonths: +t.value }, 'Saved'); }
  else if (t.dataset.app === 'debug') settings({ debug: t.checked }, t.checked ? 'Debug logging is on' : 'Debug logging is off');
  else if (t.dataset.app === 'autostart') settings({ autostart: t.checked }, t.checked ? 'Starts with Windows' : 'Does not start with Windows');
});
// Tapping the tab that is already open goes back to its top.
function go(v) { if (v === view && !shown) $('#main').scrollTop = 0; if (pairing && v !== 'phones') acts.unpairing(); if (helping && v !== 'phones') acts.unhelping(); view = v; shown = ''; counts = null; dirty = false; load(true); if (mine()) loadX(true); }
// Comes before the handler in app.js, which would leave the page at once.
document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset, stop = () => { e.stopImmediatePropagation(); };
  if (d.menu) { stop(); dialog(`<h3>More</h3><div class="menu">${open().filter(([k]) => !main4().includes(k)).map(([k, t]) => `<button data-go="${k}">${pic(k)}${t}</button>`).join('')}</div>${S.helper ? `<p class="sub">Connected to ${cut(S.name)}. You are ${cut(S.helper)}.</p><div class="end"><button type="button" class="btn" data-do="disconnect">Disconnect</button></div>` : ''}`); }
  else if (d.go) { stop(); if (b.closest('dialog')) { e.preventDefault(); $('#dlg').close(); } leave(() => go(d.go)); }
  else if (d.sel) { stop(); leave(() => { sel = d.sel; draw(true); }); }
  else if (d.page && dirty) { stop(); leave(() => { page = d.page; picked.clear(); page === 'review' ? load(true) : draw(true); }); }
  else if (d.merge) { stop(); leave(() => same(d.merge)); }
  else if (d.do === 'group' && dirty) { stop(); leave(acts.group); }
  else if (d.take) { stop(); api('/a/lock', { ids: [d.take], take: true }).then(async () => { holding = [d.take]; heldAt = Date.now(); await load(true); const f = $('#details'); if (f) f.elements.n.focus(); }).catch((x) => toast(x.message)); }
  else if (d.sheet) { stop(); sheetPage = d.sheet; draw(true); }
  else if (d.month) setTimeout(getSheet);
}, true);

const drawSide = drawNav, drawPage = draw, loadAll = load, loadExtra = loadX;
// Each page keeps the place it was left at. One opened from it (an older session, adding from a
// photo) starts at the top, and going back from that finds the page as it was.
const boxes = ['#main', '.plist', '.sheet'], kept = {};
let drawn = '';
draw = (force) => {
  if (!S) return;
  if (dirty && view === 'people') return drawNav(); // someone is typing details
  const key = shown ? view + ':' + shown : view;
  const now = boxes.map((q) => { const e = $(q); return e ? [e.scrollTop, e.scrollLeft] : [0, 0]; });
  if (drawn) kept[drawn] = now;
  const before = $('#main').firstChild;
  drawPage(force);
  if ($('#main').firstChild === before) return;
  const to = key === drawn ? now : (!shown && view !== 'group' && kept[key]) || [];
  drawn = key;
  boxes.forEach((q, i) => { const e = $(q); if (e) [e.scrollTop, e.scrollLeft] = to[i] || [0, 0]; });
  if ($('#dphoto')) putPhoto($('#dphoto'), sel);
  countdown();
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
