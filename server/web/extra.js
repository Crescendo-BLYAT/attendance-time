'use strict';
// Two pages of their own, Roll call and Moments. They plug into the lists in app.js.
let X = null, xBusy = false, xMissed = false;
const mine = () => view === 'roll' || view === 'moments';
const person = (id) => S.people.find((p) => p.id === id);
const spent = (ms) => { const s = Math.max(0, Math.round(ms / 1000)); return s < 60 ? n(s, 'second') : Math.floor(s / 60) + ' min' + (s % 60 ? ' ' + s % 60 + ' s' : ''); };
const tally = (r) => { const l = r.people.filter((p) => p.expected); return { all: l.length, found: l.filter((p) => p.found), missing: l.filter((p) => !p.found), extra: r.people.filter((p) => !p.expected && p.found) }; };
const lastFound = (r) => Math.max(r.started, ...r.people.filter((p) => p.expected && p.found).map((p) => p.at));

icon.roll = '<path d="M9 5H6.500A1.500 1.500 0 0 0 5 6.500v13A1.500 1.500 0 0 0 6.500 21h11a1.500 1.500 0 0 0 1.500-1.500v-13A1.500 1.500 0 0 0 17.500 5H15M9 3.500h6v3H9zM8.500 14l2.500 2.500 4.500-5"/>';
icon.moments = '<path d="M12 20.500S3.500 15.500 3.500 9.300A4.600 4.600 0 0 1 12 6.700a4.600 4.600 0 0 1 8.500 2.600C20.500 15.500 12 20.500 12 20.500z"/>';
tabs.splice(3, 0, ['roll', 'Roll call'], ['moments', 'Moments']);

const rollName = (x, live) => `<button ${live ? `data-roll="${x.person}" data-found="${x.found ? 0 : 1}" title="Click to correct"` : 'disabled'}><span class="who">${dot(x.found ? 'on' : 'wait')}<span>${named(person(x.person) || { name: 'Removed' })}</span></span><span class="sub${x.found ? '' : ' bad'}" title="${esc(x.device)}">${x.found ? x.manual ? 'By hand' : time(x.at) : 'Missing'}</span></button>`;
const rollList = (title, l, live) => l.length ? `<section><h2>${title}</h2><div class="card names">${l.map((x) => rollName(x, live)).join('')}</div></section>` : '';

async function loadX(force) {
  if (xBusy) { xMissed = true; return; }
  if (!S) return;
  xBusy = true;
  try { X = await api('/a/extra'); } catch (e) { X = X || null; } finally { xBusy = false; }
  if (mine()) draw(force);
  if (xMissed) { xMissed = false; loadX(false); }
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
