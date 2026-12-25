'use strict';
// Two pages of their own, Roll call and Moments. They plug into the lists in app.js.
let X = null, xBusy = false;
const mine = () => view === 'roll' || view === 'moments';
const person = (id) => S.people.find((p) => p.id === id);
const spent = (ms) => { const s = Math.max(0, Math.round(ms / 1000)); return s < 60 ? n(s, 'second') : Math.floor(s / 60) + ' min' + (s % 60 ? ' ' + s % 60 + ' s' : ''); };
const tally = (r) => { const l = r.people.filter((p) => p.expected); return { all: l.length, found: l.filter((p) => p.found), missing: l.filter((p) => !p.found), extra: r.people.filter((p) => !p.expected && p.found) }; };
const lastFound = (r) => Math.max(r.started, ...r.people.filter((p) => p.expected && p.found).map((p) => p.at));

icon.roll = '<path d="M9 5H6.500A1.500 1.500 0 0 0 5 6.500v13A1.500 1.500 0 0 0 6.500 21h11a1.500 1.500 0 0 0 1.500-1.500v-13A1.500 1.500 0 0 0 17.500 5H15M9 3.500h6v3H9zM8.500 14l2.500 2.500 4.500-5"/>';
icon.moments = '<path d="M12 20.500S3.500 15.500 3.500 9.300A4.600 4.600 0 0 1 12 6.700a4.600 4.600 0 0 1 8.500 2.600C20.500 15.500 12 20.500 12 20.500z"/>';
tabs.splice(2, 0, ['roll', 'Roll call'], ['moments', 'Moments']);

const rollName = (x, live) => `<button ${live ? `data-roll="${x.person}" data-found="${x.found ? 0 : 1}" title="Click to correct"` : 'disabled'}><span class="who">${dot(x.found ? 'on' : 'wait')}<span>${esc((person(x.person) || {}).name)}</span></span><span class="sub${x.found ? '' : ' bad'}" title="${esc(x.device)}">${x.found ? x.manual ? 'By hand' : time(x.at) : 'Missing'}</span></button>`;
const rollList = (title, l, live) => l.length ? `<section><h2>${title}</h2><div class="card names">${l.map((x) => rollName(x, live)).join('')}</div></section>` : '';

views.roll = () => {
  if (!X) return '<div class="head"><h1>Roll call</h1></div>';
  const r = X.roll, past = X.rolls.filter((x) => !r || x.id !== r.id);
  let h = `<div class="head"><h1>Roll call</h1>${r ? '<button class="btn" data-do="rollend">End roll call</button>' : `<button class="btn go" data-do="rollstart" ${X.here.length ? '' : 'disabled'}>Start roll call</button>`}</div>`;
  if (r) {
    const t = tally(r), ok = !t.missing.length;
    h += `<div class="card pad hero" role="status">${tile('roll', 'xl' + (ok ? '' : ' hot'))}<div><div class="big"><span>${t.found.length}</span>of ${t.all} found</div><p class="sub">Started by ${esc(r.by)} at ${time(r.started)}</p></div><p class="${ok ? 'ok' : 'bad'}" style="text-align:right">${ok ? 'Everyone is accounted for, in ' + spent(lastFound(r) - r.started) : n(t.missing.length, 'person', 'people') + ' still missing'}</p></div>`;
    h += rollList('Still missing', t.missing, true) + rollList('Found', t.found, true) + rollList('Also there, not counted today', t.extra, true);
  } else h += `<div class="card empty">${X.here.length ? `Checks that ${X.here.length === 1 ? 'the 1 person' : 'all ' + X.here.length + ' people'} counted today ${X.here.length === 1 ? 'is' : 'are'} still with you, for a fire drill, a bus or the end of a trip.<br>Start it here or on any phone, then point the phones at the group. Attendance is not changed.` : 'A roll call checks everyone counted today. Nobody has been counted yet.'}</div>`;
  if (past.length) h += `<section><h2>Earlier</h2><div class="card">${past.map((x) => { const t = tally(x); return `<div class="row">${tile('roll', t.missing.length ? 'hot' : '')}<div><b>${short(x.started)}, ${time(x.started)}</b><p class="sub">${t.missing.length ? 'Not found: ' + t.missing.map((p) => esc((person(p.person) || {}).name)).join(', ') : 'Everyone found in ' + spent(lastFound(x) - x.started)}</p></div><span class="${t.missing.length ? 'bad' : 'ok'}" style="flex:none">${t.found.length} of ${t.all}</span></div>`; }).join('')}</div></section>`;
  return h;
};

views.moments = () => {
  if (!X) return '<div class="head"><h1>Moments</h1></div>';
  const m = X.notice, line = (id, sub, end) => person(id) ? `<div class="row">${face(person(id))}<div><b>${esc(person(id).name)}</b><p class="sub">${sub}</p></div><span class="sub" style="flex:none">${end}</span></div>` : '';
  const when = (d) => d === today() ? 'Today' : day(d).replace(/ \d+$/, ''), date = (d) => day(d);
  const cards = (title, sub, l, none) => `<section><h2>${title}</h2><div class="card">${l.length ? l.join('') : `<div class="empty">${none}</div>`}</div>${l.length ? `<p class="sub" style="padding:8px 18px 0">${sub}</p>` : ''}</section>`;
  let h = '<div class="head"><h1>Moments</h1></div>';
  if (m.on) {
    const top = m.streak.filter((x) => x.days >= 5).sort((a, b) => b.days - a.days).slice(0, 5);
    h += cards('Missing lately', 'They usually come, but missed at least three of their usual days in a row.', m.away.map((x) => line(x.id, 'Last here ' + date(x.last), n(x.missed, 'day') + ' missed')), 'Nobody who usually comes has been missing. It takes about two weeks of counting to learn who usually comes.');
    h += `<div class="two">${cards('Birthdays this week', 'From the birthdays saved in People.', m.birthdays.map((x) => line(x.id, 'Turns ' + x.age, when(x.date))), 'No birthdays in the next seven days.')}${cards('Longest runs', 'Their own usual days without missing one.', top.map((x) => line(x.id, 'Without missing one', x.days + ' in a row')), 'Runs of five days or more show up here.')}</div>`;
  }
  return h + `<div class="card"><label class="row">${tile('moments', 'hot')}<div><b>Notice moments</b><p class="sub">Birthdays, welcome back, runs and who is missing, here and on the paired phones. Worked out on this PC only.</p></div><input type="checkbox" class="sw" role="switch" id="noticeon" ${m.on ? 'checked' : ''}></label></div>`;
};

async function loadX(force) {
  if (xBusy || !S) return; xBusy = true;
  try { X = await api('/a/extra'); } catch (e) { X = X || null; } finally { xBusy = false; }
  if (mine()) draw(force);
}
const roll = (data, ok) => run(async () => { await api('/a/roll', data); await loadX(true); }, ok);
acts.rollstart = () => roll({}, 'Roll call started. It shows on the phones now.');
acts.rollend = () => {
  const t = tally(X.roll), id = X.roll.id;
  ask('End the roll call?', t.missing.length ? n(t.missing.length, 'person is', 'people are') + ' still missing.' : 'Everyone is accounted for.', 'End it', () => roll({ id, ended: 1 }, 'Roll call ended'), t.missing.length > 0);
};
document.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return;
  if (b.dataset.roll) roll({ id: X.roll.id, seen: [{ person: b.dataset.roll, found: b.dataset.found === '1' }] });
  else if (b.dataset.go && mine()) loadX(true);
});
document.addEventListener('change', (e) => { if (e.target.id === 'noticeon') { const on = e.target.checked; run(async () => { await api('/a/notice', { on }); await loadX(true); }, on ? 'Moments are on' : 'Moments are off'); } });
setInterval(() => { if (!document.hidden && mine()) loadX(false); }, 1500);
if (S) draw(true);
