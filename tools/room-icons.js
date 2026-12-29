// Writes the phone's copy of the room icons from server/web/roomart.js, which the server's
// pages use directly: the drawables and RoomArt.kt, plus the shared SVG files in docs/design/icons. Run from anywhere: node tools/room-icons.js
'use strict';
const fs = require('fs'), path = require('path');
const app = path.join(__dirname, '../android/app/src/main');
const { ICONS, white } = require('../server/web/roomart.js');

const colour = (c) => c === 'none' ? null : '#' + (c.length === 4 ? [...c.slice(1)].map((x) => x + x).join('') : c.slice(1)).toUpperCase();
const attrs = (tag) => Object.fromEntries([...tag.matchAll(/([\w-]+)="([^"]*)"/g)].map((m) => [m[1], m[2]]));
const oval = (x, y, rx, ry) => `M${x - rx} ${y}a${rx} ${ry} 0 1 0 ${2 * rx} 0a${rx} ${ry} 0 1 0 ${-2 * rx} 0z`;

function shape(tag) {
  const a = attrs(tag), x = +a.cx, y = +a.cy;
  const d = a.d || oval(x, y, +(a.r || a.rx), +(a.r || a.ry));
  const fill = colour(a.fill || 'none'), stroke = +a['stroke-width'] ? colour(a.stroke || 'none') : null;
  const out = `<path android:pathData="${d}"${fill ? ` android:fillColor="${fill}"` : ''}${stroke ? ` android:strokeColor="${stroke}" android:strokeWidth="${a['stroke-width']}" android:strokeLineCap="round" android:strokeLineJoin="round"` : ''} />`;
  const turn = /rotate\((\S+) (\S+) (\S+)\)/.exec(a.transform || '');
  return turn ? `<group android:rotation="${turn[1]}" android:pivotX="${+turn[2]}" android:pivotY="${+turn[3]}">${out}</group>` : out;
}

for (const [id, label, , art] of ICONS) {
  const shapes = (white(art) + art).match(/<(path|circle|ellipse)\b[^>]*\/>/g).map((t) => '        ' + shape(t));
  fs.writeFileSync(path.join(app, `res/drawable/room_${id}.xml`), `<?xml version="1.0" encoding="utf-8"?>
<!-- ${label}. Written by tools/room-icons.js, do not edit. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp" android:height="48dp" android:viewportWidth="52" android:viewportHeight="52">
    <group android:translateX="2" android:translateY="2">
${shapes.join('\n')}
    </group>
</vector>
`);
}
const shared = path.join(__dirname, '../docs/design/icons');
fs.mkdirSync(shared, { recursive: true });
for (const [id, , , art] of ICONS) {
  fs.writeFileSync(path.join(shared, id + '.svg'), `<svg xmlns="http://www.w3.org/2000/svg" viewBox="-2 -2 52 52" width="48" height="48" stroke-linecap="round" stroke-linejoin="round">${white(art)}${art}</svg>\n`);
}
const key = (e) => [...e.replace(/\uFE0F/g, '')].flatMap((c) => c.split('')).map((u) => '\\u' + u.charCodeAt(0).toString(16).toUpperCase().padStart(4, '0')).join('');
fs.writeFileSync(path.join(app, 'java/com/crescendotime/attendancetime/RoomArt.kt'), `package com.crescendotime.attendancetime

/** Our drawing for each room emoji that has one. Written by tools/room-icons.js, do not edit. */
val RoomArt = mapOf(
${ICONS.map(([id, label, e]) => `    "${key(e)}" to R.drawable.room_${id}, // ${label}`).join('\n')}
)
`);
