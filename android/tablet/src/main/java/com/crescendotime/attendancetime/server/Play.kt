package com.crescendotime.attendancetime.server

import android.content.Context
import android.util.Base64

const val PRIVACY = "https://github.com/Crescendo-BLYAT/attendance-time/blob/main/docs/play/privacy-policy.md"

/**
 * What the Google Play builds change on the pages: no update button or warning, no PayPal,
 * "Tip the dev" on Ko-fi and a link to the privacy policy. It is done here, in the app, because a
 * client shows the pages of the server it helps, which may be a PC with the GitHub version.
 */
fun playScript(context: Context): String {
    val cup = Base64.encodeToString(context.resources.openRawResource(R.drawable.tip_cup).use { it.readBytes() }, Base64.NO_WRAP)
    return """
(() => {
  if (window.playBuild) return;
  window.playBuild = true;
  const make = (tag, props, style) => { const e = Object.assign(document.createElement(tag), props); Object.assign(e.style, style); return e; };
  const privacy = () => make('a', { href: '$PRIVACY', target: '_blank', className: 'privacy', textContent: 'Privacy policy' },
    { display: 'block', textAlign: 'center', padding: '12px', color: '#2f74ff', textDecoration: 'none' });
  const fix = () => {
    document.querySelectorAll('.update, [data-do=checkupdate], [data-link=releases], [data-link=paypal]').forEach((e) => { if (e.style.display !== 'none') e.style.display = 'none'; });
    const card = document.querySelector('.support-card');
    if (card && !card.dataset.play) {
      card.dataset.play = '1';
      const grid = card.querySelector('.support'), kofi = card.querySelector('[data-link=kofi]'), words = card.querySelector('p');
      if (grid) grid.style.gridTemplateColumns = 'repeat(2, 1fr)';
      if (kofi) {
        kofi.setAttribute('aria-label', 'Ko-fi');
        Object.assign(kofi.style, { gap: '8px', color: '#1c1b1f', fontWeight: '700', textDecoration: 'none', whiteSpace: 'nowrap' });
        kofi.replaceChildren(make('img', { src: 'data:image/png;base64,$cup', alt: '' }, { height: '100%' }), 'Tip the dev');
      }
      if (words) words.textContent = 'If it saves you a roll call by hand, buy me a coffee. Tips are 100% voluntary and unlock nothing in the app.';
      card.append(privacy());
    }
    // The page a client connects from has no support card.
    const form = document.querySelector('#form');
    if (form && !document.querySelector('.privacy')) form.parentElement.append(privacy());
  };
  new MutationObserver(fix).observe(document.body, { childList: true, subtree: true });
  fix();
})()
"""
}
