'use strict';
// Our own room icons, in the sticker style of the Windows icon: dark outline, white edge, flat
// colours on a 48 grid. A room is still saved as an emoji; one with a drawing here is shown as
// the drawing, any other as itself. After a change run: node tools/room-icons.js
const RoomArt = (() => {
const K='#0B2A3C',C='#1BCBF2',R='#FF2F48',O='#FF9A1F',Y='#FFD21F',G='#3DDC97',T='#12A58C',B='#2E78FF',P='#FF5478',W='#fff',S='#FFC89A',H='#7A4A2B',V='#8B6CF0';
const p=(d,f='none',w=2.4,s=K)=>`<path d="${d}" fill="${f}" stroke="${s}" stroke-width="${w}"/>`;
const c=(x,y,r,f,w=2.4,s=K)=>`<circle cx="${x}" cy="${y}" r="${r}" fill="${f}" stroke="${s}" stroke-width="${w}"/>`;
const dot=(x,y,r=1.6,f=K)=>`<circle cx="${x}" cy="${y}" r="${r}" fill="${f}"/>`;
const line=(d,col,w)=>p(d,'none',w+3.2,K)+p(d,'none',w,col);
const ICONS=[
['cup','Coffee','☕',
 p('M16 6c-3 3 3 5 0 9M24 4c-3 4 3 6 0 11M32 6c-3 3 3 5 0 9','none',2.8,O)+
 p('M35 22h3a6 6 0 0 1 0 12h-4','none',7)+p('M35 22h3a6 6 0 0 1 0 12h-4','none',2.6,R)+
 p('M9 19h28v13a11 11 0 0 1-11 11h-6a11 11 0 0 1-11-11z',R)+p('M14 24v8a7 7 0 0 0 3 5.500','none',2.2,'#FF9AA6')],
['leaf','Garden','🌿',
 p('M24 29C12 30 6 22 7 12c11-1 18 6 17 17z',G)+p('M24 26C23 15 30 6 42 7c1 11-6 20-18 19z',T)+
 p('M13 17l11 12M36 13L24 27v7','none',2.2)+p('M13 33h22l-3 11H16z',O)+p('M11 32h26v4H11z',O)],
['music','Music','🎵',
 p('M19 34V11l20-5v23','none',2.6)+p('M19 11l20-5v8l-20 5z',P)+
 `<ellipse cx="13.5" cy="35.500" rx="7" ry="5.500" transform="rotate(-18 13.500 35.500)" fill="${C}" stroke="${K}" stroke-width="2.400"/>`+
 `<ellipse cx="33.500" cy="30.500" rx="7" ry="5.500" transform="rotate(-18 33.500 30.500)" fill="${C}" stroke="${K}" stroke-width="2.400"/>`],
['books','Study','📚',
 p('M8 34h31v8H8z',B)+p('M11 26h31v8H11z',O)+p('M7 18h30v8H7z',G)+p('M13 34v8M16 26v8M12 18v8','none',2)+
 p('M16 11l19-6 2.500 7-19 6z',R)+p('M20 10l2.500 6.700','none',2)],
['palette','Art','🎨',
 p('M24 6C13 6 5 14 5 24s9 18 19 18c4 0 5-3 4-5.500-1.500-3.500 1-6.500 5-6.500h3c4 0 7-3 7-7C43 13 35 6 24 6z','#FFE0B0')+
 c(15,19,3.400,R,2)+c(24,14,3.400,Y,2)+c(33,18,3.400,C,2)+c(14,30,3.400,G,2)],
['ball','Sport','🏀',
 c(24,24,18,O)+p('M24 6v36M6 24h36M11.500 11c8 6 8 20 0 26M36.500 11c-8 6-8 20 0 26','none',2.2)],
['laptop','Computers','💻',
 p('M10 9h28a2 2 0 0 1 2 2v23H8V11a2 2 0 0 1 2-2z','#5F6B85')+p('M12 13h24v17H12z',C,2)+
 p('M19 18l-4 3.500 4 3.500M29 18l4 3.500-4 3.500M26 17l-4 9','none',2.2,W)+p('M3 34h42v3a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4z','#C9D2E6')],
['pan','Cooking','🍳',
 line('M33 31l10 10','#8A5A36',4)+c(21,20,16,'#5F6B85')+c(21,20,11.500,'#3A4258',0)+
 p('M13 17c2-6 10-7 13-3 5 1 5 8 1 10-3 5-12 4-13-1-2-1-2-5-1-6z',W,2)+c(21.500,19.500,4.500,Y,1.8)],
['kids','Children','🧒',
 c(8.500,26,3.500,S)+c(39.500,26,3.500,S)+c(24,26,16,S)+
 p('M8.500 23C8 11 16 7 24 8c10-2 17 6 15.500 16-6-1-10-4-12-8-4 6-12 8-19 7z',H)+p('M24 8c-1-3 2-6 5-5','none',2.6,H)+
 dot(18,29,2.2)+dot(30,29,2.2)+p('M19.500 34.500c3 3 6 3 9 0','none',2.4)+dot(13.500,33.500,2.6,'#FF8E8E')+dot(34.500,33.500,2.6,'#FF8E8E')],
['drama','Drama','🎭',
 p('M22 14h21v13c0 9-6 14-10.500 14S22 36 22 27z',C)+p('M27 23q2.500-2.500 5 0M35 23q2.500-2.500 5 0M28 34q4.500-4 9 0','none',2.2)+
 p('M5 7h21v13c0 9-6 14-10.500 14S5 29 5 20z',Y)+p('M10 16q2.500-2.500 5 0M18 16q2.500-2.500 5 0M10 24q5.500 7 11 0','none',2.2)],
['door','Other room','🚪',
 p('M11 43V8a2 2 0 0 1 2-2h22a2 2 0 0 1 2 2v35z','#C9D2E6')+p('M15 43V10h18v33z',C)+p('M19 15h10v9H19z','#A8ECFB',2)+dot(29,30,2.2)+p('M6 43h36','none',2.6)],
['people','Group','👥',
 c(33,16,6.500,S)+p('M24 39c0-9 4-13 9-13s10 4 10 13z',G)+c(17,17,8,S)+p('M4 42c0-11 5-15 13-15s13 4 13 15z',B)],
['mic','Singing','🎤',
 p('M13 23c0 8 4 13 11 13s11-5 11-13M24 36v7M16 43h16','none',2.8)+p('M24 5a7 7 0 0 1 7 7v10a7 7 0 0 1-14 0V12a7 7 0 0 1 7-7z',P)+p('M18 14h5M18 20h5','none',2)],
['football','Football','⚽',
 c(24,24,18,W)+p('M24 15.500l8 6-3 9.500H19l-3-9.500z',K,2)+p('M24 15.500V6M32 21.500l9-3M29 31l6 8M19 31l-6 8M16 21.500l-9-3','none',2.2)],
['gym','Fitness','🏋️',
 line('M9 24h30','#C9D2E6',4)+p('M9 13h7v22H9zM32 13h7v22h-7z',V)+p('M4 18h5v12H4zM39 18h5v12h-5z',P)],
['flask','Science','🧪',
 p('M19 6h10v12l11 19a4 4 0 0 1-3.500 6h-25A4 4 0 0 1 8 37l11-19z',W)+p('M13.500 29c5-3 11 3 21 0l5.500 9a3 3 0 0 1-2.500 5h-27a3 3 0 0 1-2.500-5z',G)+p('M16 6h16','none',3)+dot(20,35,2,W)+dot(28,37,1.5,W)+dot(25,23,1.8,G)],
['globe','Languages','🌍',
 c(24,24,18,C)+p('M13 11c5-1 10 1 9 6s-7 3-7 8c-2 4-7 0-9-3 0-5 3-9 7-11zM29 25c5-3 11-1 11 2-2 6-5 10-10 12-3-3 1-6-1-8s-2-5 0-6z',G,2)],
['heart','Care','❤️',
 p('M24 42C10 33 5 26 5 18a10 10 0 0 1 19-5 10 10 0 0 1 19 5c0 8-5 15-19 24z',R)+p('M11 18a6 6 0 0 1 5-6','none',2.6,'#FF9AA6')],
['star','Special','⭐',
 p('M24 5l5.500 12 13 1.500-9.800 9 2.800 13L24 34l-11.500 6.500 2.800-13-9.800-9 13-1.500z',Y)+dot(20,24)+dot(28,24)+p('M21 28.500q3 2.500 6 0','none',2)],
['puzzle','Games','🧩',
 p('M8 14h11c-2-9 12-9 10 0h11v11c9-2 9 12 0 10v8H29c2-8-12-8-10 0H8V32c8 2 8-12 0-10z',V)],
['campfire','Youth','🏕️',
 line('M10 40l28-7','#8A5A36',4)+line('M10 33l28 7','#8A5A36',4)+p('M24 4c2 8 12 11 11 21-1 7-6 10-11 10s-10-3-11-10c-.500-6 3-8 4-12 2 2 3 3 3 5 3-4 4-8 4-14z',O)+p('M24 20c5 5 5 13 0 13s-6-6 0-13z',Y,2)],
];
const white=a=>a.replace(/fill="(?!none)[^"]*"/g,'fill="#fff"').replace(/stroke="[^"]*"/g,'stroke="#fff"').replace(/stroke-width="([\d.]+)"/g,(m,w)=>`stroke-width="${+w+5}"`);
// The variation selector only says "draw as emoji", so it does not count.
const bare=e=>String(e).replace(/\uFE0F/g,'');
const find=e=>ICONS.find(x=>bare(x[2])===bare(e));
/** The drawing for a room's emoji, or '' when there is none. */
const svg=(e,size)=>{const i=find(e);return i?`<svg class="ri" width="${size}" height="${size}" viewBox="-2 -2 52 52" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${white(i[3])}${i[3]}</svg>`:''};
return {ICONS,white,find,svg};
})();
if (typeof module !== 'undefined') module.exports = RoomArt;
