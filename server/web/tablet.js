'use strict';
// What only the tablet has: its settings, the dock when held upright, and the calls to the
// Android app around it (window.Tablet). The pages themselves are in pages.js.

saveSheet = (days) => App.sheet(month, days.join(','));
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
  ${card(`${tile('tablet', 'xl')}<div style="flex:1"><b style="font-size:22px;line-height:30px">The server is running</b><p class="sub">${cut(S.name)}, ${S.ips.length ? ip : 'not on a network'}. ${o.awake ? 'It keeps working with the screen off or another app open.' : 'Android may pause it while the screen is off.'}</p></div>${btn('Stop', 'stop', 'warn', 'power')}`, 'pad hero')}
  <div class="two"><div class="col">${part('Always on', card(flip(tile('moon', 'hot'), 'Run with the screen off', 'Keep the tablet plugged in. When off, phones may have to wait until the screen is on', 'awake', o.awake) + flip(tile('power', 'hot'), 'Start with the tablet', 'Runs again by itself after a restart, once the tablet is unlocked', 'boot', o.boot) + row(tile('shield'), 'Battery', o.battery ? 'Android lets it run without limits' : 'Android may stop the server to save power', o.battery ? `<span class="st ok">${dot('on')}Allowed</span>` : btn('Allow', 'battery', 'go'))))}
  ${part('This tablet', card(row(tile('tablet'), 'Name shown on the phones', cut(S.name), btn('Change', 'rename')) + row(tile('net'), 'Address', 'Phones find it by themselves', `<span class="sub">${ip}</span>`) + versionRow()))}</div>
  <div class="col">${part('Privacy', card(flip(tile('lock', 'hot'), 'Lock the server app', o.canLock ? 'Fingerprint or tablet PIN before anyone sees names and photos' : 'Set a PIN or fingerprint in the tablet settings first', 'lock', o.lock, o.canLock ? '' : 'disabled') + oldRow()))}
  ${part('Problems', card(flip(tile('settings', 'hot'), 'Debug logging', 'Only needed when looking for a problem. Turning it off deletes the log', 'debug', S.debug)))}${support()}</div></div>`;
};
acts.battery = () => App.battery();
acts.stop = () => ask('Stop the server?', 'Phones keep what they count and send it once the server runs again.', 'Stop', () => App.stop(), true);
document.addEventListener('change', (e) => {
  const t = e.target;
  if (t.dataset.app && t.dataset.app !== 'debug') { App.set(t.dataset.app, t.checked); draw(true); }
});

// The update page, in the app itself. An older app has no App.update, and there the warning
// keeps its link to the download page. Android downloads and installs (Updater.kt).
const canUpdate = !!(window.Tablet && window.Tablet.update);
const bold = (t) => esc(t.replace(/\[([^\]]+)]\([^)]*\)/g, '$1').replace(/`/g, '')).replace(/\*\*(.+?)\*\*/g, '<b>$1</b>');
views.update = () => {
  const u = JSON.parse(App.update());
  const press = (t) => `<button class="btn go up" data-do="updatego">${t}</button>`;
  const busy = (t, p) => `<div class="upbar" role="progressbar" aria-valuenow="${p}">${t}<i style="clip-path:inset(0 ${100 - p}% 0 0)">${t}</i></div>`;
  const foot = { IDLE: press('Download'), READY: press('Install'), DOWNLOADING: busy(`Downloading… ${u.percent}%`, u.percent), INSTALLING: busy('Installing…', 100), UNREACHABLE: press('Try again') }[u.phase] || '';
  let h = `<div class="update-page"><div class="head"><button class="btn sm" data-do="updateback">‹ Back</button><h1>Update</h1></div>`;
  if (!u.version) return h + `<div class="card empty">${u.phase === 'UNREACHABLE' ? 'GitHub cannot be reached. Check the internet connection.' : u.phase === 'CURRENT' ? 'You have the latest version.' : 'Looking for the update'}</div><div class="upfoot">${foot}</div></div>`;
  h += card(`<img src="wall.jpg" alt=""><div><b>Version ${esc(u.version)}</b><p class="sub">You have ${esc(u.have)} · ${Math.floor(u.size / 1e6)} MB</p></div>`, 'upver');
  h += '<p class="sub" style="text-align:center">Update the server and every phone together.</p>';
  h += u.notes.map((n) => part(`${esc(n.version)}<em>New</em><span class="sub">${/^\d{4}-\d\d-\d\d$/.test(n.date) ? day(n.date) : ''}</span>`, card(n.lines.map(([k, t]) => `<p class="${k === '-' ? 'li' : k === '#' ? 'sh' : ''}">${bold(t)}</p>`).join(''), 'notes'))).join('');
  return h + `<div class="upfoot">${u.error ? `<p class="bad">${esc(u.error)}</p>` : ''}${foot}</div></div>`;
};
// The update page goes back to where it was opened from. On the tablet, Check for updates opens it,
// which asks GitHub again.
let updateFrom = 'today';
const openUpdate = () => leave(() => { updateFrom = view === 'settings' ? view : 'today'; App.updateOpen(); go('update'); });
if (canUpdate) acts.checkupdate = openUpdate;
acts.updateback = () => go(updateFrom);
acts.updatego = () => {
  if (!App.updatePress()) ask('Allow app installs', `Your tablet needs your permission to install updates from this app. Turn on Allow from this source, then come back.`, 'Settings', () => App.updateAllow());
};
if (canUpdate) document.addEventListener('click', (e) => {
  if (!e.target.closest('a[data-link=releases]')) return;
  e.preventDefault(); openUpdate();
});

// What the Android app tells the page.
const events = {
  refresh() { draw(true); },
  update() { if (view === 'update') draw(); },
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

const main4 = () => ['today', 'people', 'roll', S && S.helper ? 'sheets' : 'phones'];
drawNav = () => {
  // The update page belongs to Today in the menus.
  if (view === 'update') { view = 'today'; try { drawNav(); } finally { view = 'update'; } if (canUpdate) App.updateWatch(true); return; }
  if (canUpdate) App.updateWatch(false);
  drawSide();
  const fresh = by('new').length + S.reviews, one = (k, t, on, more = '') => `<button ${k === 'more' ? 'data-menu="1"' : `data-go="${k}"`} ${on ? 'aria-current="page"' : ''}><svg viewBox="0 0 24 24" aria-hidden="true">${icon[k]}</svg>${t}${more}</button>`;
  $('#dock').innerHTML = main4().map((k) => one(k, tabs.find((t) => t[0] === k)[1], view === k || view === 'group' && k === 'people', k === 'people' && fresh ? `<span class="n">${fresh}</span>` : '')).join('') + one('more', 'More', view !== 'group' && !main4().includes(view));
};
/** Held upright, the logo folds into the small title as the page scrolls. */
let dark = null;
function fold() {
  const up = matchMedia('(orientation:portrait)').matches, on = up && $('#main').scrollTop > 280;
  $('#bar').className = on ? 'on' : '';
  if (dark !== (up && !on)) { dark = up && !on; App.black(dark); }
}
$('#main').addEventListener('scroll', fold, { passive: true });
addEventListener('resize', fold); fold();
const drawFull = draw;
draw = (force) => { drawFull(force); if (S) fold(); };
