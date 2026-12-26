'use strict';
const token = location.hash.slice(1) || sessionStorage.t; sessionStorage.t = token;
const $ = (q) => document.querySelector(q);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => '&#' + c.charCodeAt(0) + ';');
const machine = document.documentElement.dataset.machine === 'tablet' ? 'tablet' : 'PC';
let chosen = null, busy = false, last = '';

async function api(path, data) {
  const r = await fetch(path, { method: data === undefined ? 'GET' : 'POST', headers: { 'X-Token': token }, body: data === undefined ? undefined : JSON.stringify(data) });
  const j = await r.json();
  if (!r.ok) throw new Error(j.error || 'Something went wrong');
  return j;
}
function toast(t) { const e = $('#toast'); e.textContent = t; e.className = 'on'; setTimeout(() => e.className = '', 3600); }
// The same address leads to the pages of the server once connected.
const enter = () => location.reload();

async function look() {
  if (busy) return; busy = true;
  try {
    const s = await api('/local/state');
    if (s.connected) return;
    $('#said').textContent = s.said; $('#said').hidden = !s.said;
    $('#serve').hidden = !s.canServe;
    if (!s.found.some((f) => f.host === chosen)) chosen = s.found.length ? s.found[0].host : null;
    const html = s.found.length ? s.found.map((f) => `<button type="button" class="row" data-host="${esc(f.host)}" data-port="${f.port}" aria-pressed="${f.host === chosen}"><div><b class="cut" title="${esc(f.name)}">${esc(f.name)}</b><p class="sub">Found on this network, ${esc(f.host)}</p></div><span class="${f.host === chosen ? 'ok' : 'sub'}">${f.host === chosen ? 'Chosen' : 'Choose'}</span></button>`).join('')
      : '<div class="empty">Looking for a server that is showing a code…</div>';
    if (html !== last) { last = html; $('#found').innerHTML = html; }
  } catch (e) { toast(e.message); } finally { busy = false; }
}
$('#found').onclick = (e) => { const b = e.target.closest('button'); if (b) { chosen = b.dataset.host; last = ''; look(); } };
$('#form').onsubmit = async (e) => {
  e.preventDefault(); const f = e.target, b = f.querySelector('.btn');
  const typed = f.h.value.trim(), pick = $(`#found [data-host="${CSS.escape(chosen || '')}"]`);
  b.disabled = true; b.textContent = 'Connecting…';
  try {
    await api('/local/connect', { host: typed || chosen || '', port: typed || !pick ? 0 : +pick.dataset.port, code: f.c.value, name: f.n.value });
    enter();
  } catch (x) { toast(x.message); b.disabled = false; b.textContent = 'Connect'; }
};
$('#serve .link').onclick = async () => {
  try { await api('/local/server', {}); setTimeout(enter, 900); } catch (e) { toast(e.message); }
};
document.querySelectorAll('.m').forEach((x) => x.textContent = machine);
look(); setInterval(() => { if (!document.hidden) look(); }, 2500);
