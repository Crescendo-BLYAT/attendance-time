// Finds and describes faces in a photo, away from the page so it stays usable meanwhile.
// This is Faces.kt from the phone app in JavaScript. Both must give the same numbers for a
// face, or people registered here are not recognised there.
import * as ort from './ort.mjs';
ort.env.wasm.numThreads = 1;
ort.env.wasm.wasmPaths = { wasm: new URL('ort.wasm', import.meta.url).href };

// How the gender model wants its colours, as on the phone.
const MEAN = [0.485, 0.456, 0.406], STD = [0.229, 0.224, 0.225];
const REF = [38.2946, 51.6963, 73.5318, 51.5014, 56.0252, 71.7366, 41.5493, 92.3655, 70.7299, 92.2041];
const TILE = 1280, LAP = 256, LIMIT = 0.7;
let nets;
const open = () => nets ||= Promise.all(['detect', 'recognize', 'gender'].map((n) => ort.InferenceSession.create(new URL(n + '.onnx', import.meta.url).href))).catch((e) => { nets = null; throw e; });

function overlap(a, b) {
  const x = Math.max(0, Math.min(a.x + a.w, b.x + b.w) - Math.max(a.x, b.x)), y = Math.max(0, Math.min(a.y + a.h, b.y + b.h) - Math.max(a.y, b.y));
  return x * y / (a.w * a.h + b.w * b.h - x * y);
}

/** Faces in one piece of the photo. k is how much the photo was shrunk, ox and oy where the piece begins. */
async function piece(net, { data, width: w, height: h }, k, ox, oy) {
  const pw = Math.ceil(w / 32) * 32, ph = Math.ceil(h / 32) * 32, n = pw * ph, input = new Float32Array(n * 3);
  for (let y = 0; y < h; y++) for (let x = 0, o = y * pw, p = y * w * 4; x < w; x++, o++, p += 4) { input[o] = data[p + 2]; input[o + n] = data[p + 1]; input[o + 2 * n] = data[p]; }
  const r = await net.run({ input: new ort.Tensor('float32', input, [1, 3, ph, pw]) }), out = [], unit = (v) => Math.min(1, Math.max(0, v));
  for (const s of [8, 16, 32]) {
    const cols = pw / s, cls = r['cls_' + s].data, obj = r['obj_' + s].data, box = r['bbox_' + s].data, kps = r['kps_' + s].data;
    for (let i = 0; i < cls.length; i++) {
      const score = Math.sqrt(unit(cls[i]) * unit(obj[i]));
      if (score < LIMIT) continue;
      const c = i % cols, row = Math.floor(i / cols), bw = Math.exp(box[i * 4 + 2]) * s, bh = Math.exp(box[i * 4 + 3]) * s;
      out.push({ score, x: ((c + box[i * 4]) * s - bw / 2 + ox) / k, y: ((row + box[i * 4 + 1]) * s - bh / 2 + oy) / k, w: bw / k, h: bh / k,
        pts: Array.from({ length: 10 }, (_, j) => ((kps[i * 10 + j] + (j % 2 ? row : c)) * s + (j % 2 ? oy : ox)) / k) });
    }
  }
  return out;
}

const cut = (img, k, x, y, w, h) => {
  const g = new OffscreenCanvas(w, h).getContext('2d', { willReadFrequently: true });
  g.imageSmoothingQuality = 'high'; g.drawImage(img, x / k, y / k, w / k, h / k, 0, 0, w, h);
  return g.getImageData(0, 0, w, h);
};
const starts = (len) => { const l = [0]; while (l.at(-1) + TILE < len) l.push(Math.min(l.at(-1) + TILE - LAP, len - TILE)); return l; };

/** The whole photo first, for faces close by, then larger in pieces for the people at the back. */
async function find(net, img) {
  const long = Math.max(img.width, img.height), all = [];
  for (const size of [TILE, 2 * TILE, 3 * TILE]) {
    if (size > TILE && size / 1.6 > long) break; // no more detail to gain
    const k = Math.min(1, size / long), w = Math.round(img.width * k), h = Math.round(img.height * k);
    const pw = Math.min(TILE, w), ph = Math.min(TILE, h);
    for (const y of starts(h)) for (const x of starts(w)) for (const f of await piece(net, cut(img, k, x, y, pw, ph), k, x, y)) {
      // A face cut by the edge of a piece is whole in the next one.
      const l = f.x * k - x, t = f.y * k - y;
      if (l < 2 && x > 0 || t < 2 && y > 0 || l + f.w * k > pw - 2 && x + pw < w || t + f.h * k > ph - 2 && y + ph < h) continue;
      all.push(f);
    }
  }
  all.sort((a, b) => b.score - a.score);
  const keep = [];
  for (const f of all) if (!keep.some((o) => overlap(o, f) > 0.3)) keep.push(f);
  return keep;
}

/** 128 numbers that describe the face, scaled to length 1. */
async function describe(net, img, f) {
  // Turn, scale and shift the face so its five points land where the model expects them.
  let mx = 0, my = 0, rx = 0, ry = 0, n = 0, a = 0, b = 0;
  for (let i = 0; i < 5; i++) { mx += f.pts[2 * i] / 5; my += f.pts[2 * i + 1] / 5; rx += REF[2 * i] / 5; ry += REF[2 * i + 1] / 5; }
  for (let i = 0; i < 5; i++) {
    const px = f.pts[2 * i] - mx, py = f.pts[2 * i + 1] - my, qx = REF[2 * i] - rx, qy = REF[2 * i + 1] - ry;
    n += px * px + py * py; a += px * qx + py * qy; b += px * qy - py * qx;
  }
  a /= n; b /= n;
  const N = 112, tx = rx - a * mx + b * my, ty = ry - b * mx - a * my, d = a * a + b * b;
  // Only the square around the face is read back from the photo.
  const reach = Math.ceil(N * 0.75 / Math.sqrt(d)) + 2, side = 2 * reach;
  const x0 = Math.floor((a * (N / 2 - tx) + b * (N / 2 - ty)) / d) - reach, y0 = Math.floor((a * (N / 2 - ty) - b * (N / 2 - tx)) / d) - reach;
  const { data } = cut(img, 1, x0, y0, side, side), at = (x, y, c) => x < 0 || y < 0 || x >= side || y >= side ? 0 : data[(y * side + x) * 4 + c];
  const input = new Float32Array(3 * N * N);
  for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
    const ux = x - tx, uy = y - ty, sx = (a * ux + b * uy) / d - x0, sy = (a * uy - b * ux) / d - y0, ix = Math.floor(sx), iy = Math.floor(sy), fx = sx - ix, fy = sy - iy;
    for (let c = 0; c < 3; c++) input[(c * N + y) * N + x] = at(ix, iy, c) * (1 - fx) * (1 - fy) + at(ix + 1, iy, c) * fx * (1 - fy) + at(ix, iy + 1, c) * (1 - fx) * fy + at(ix + 1, iy + 1, c) * fx * fy;
  }
  const v = Object.values(await net.run({ data: new ort.Tensor('float32', input, [1, 3, N, N]) }))[0].data, len = Math.hypot(...v);
  return Array.from(v, (x) => x / len);
}

/** Chance that the face is male, 0 to 1. Only a suggestion for the form. */
async function male(net, img, f) {
  const N = 224, side = Math.max(f.w, f.h) * 1.2, { data } = cut(img, N / side, (f.x + f.w / 2 - side / 2) * N / side, (f.y + f.h / 2 - side / 2) * N / side, N, N);
  const input = new Float32Array(3 * N * N);
  for (let i = 0; i < N * N; i++) for (let c = 0; c < 3; c++) input[c * N * N + i] = (data[i * 4 + c] / 255 - MEAN[c]) / STD[c];
  return Object.values(await net.run({ input: new ort.Tensor('float32', input, [1, 3, N, N]) }))[0].data[0];
}

/** A small square picture of the head and shoulders, as on the phone. */
async function photo(img, f) {
  const side = Math.min(img.width, img.height, Math.max(f.w, f.h) * 1.9), n = Math.max(96, Math.min(480, Math.floor(side)));
  const x = Math.min(img.width - side, Math.max(0, f.x + f.w / 2 - side / 2)), y = Math.min(img.height - side, Math.max(0, f.y + f.h * 0.52 - side / 2));
  const c = new OffscreenCanvas(n, n), g = c.getContext('2d');
  g.imageSmoothingQuality = 'high'; g.drawImage(img, x, y, side, side, 0, 0, n, n);
  return c.convertToBlob({ type: 'image/jpeg', quality: 0.86 });
}

onmessage = async ({ data: { id, img } }) => {
  try {
    const [detect, recognize, gender] = await open(), found = await find(detect, img), faces = [];
    for (const f of found) {
      postMessage({ id, done: faces.length, of: found.length });
      faces.push({ x: f.x / img.width, y: f.y / img.height, w: f.w / img.width, h: f.h / img.height, px: f.w, vec: await describe(recognize, img, f), male: await male(gender, img, f), photo: await photo(img, f) });
    }
    postMessage({ id, faces });
  } catch (e) { postMessage({ id, error: String(e && e.message || e) }); } finally { img.close(); }
};
