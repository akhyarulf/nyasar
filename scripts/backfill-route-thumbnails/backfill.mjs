#!/usr/bin/env node
/**
 * Isi gambar peta kecil (WebP 900x540, kualitas 75) untuk SEMUA rute publik
 * lama Nyasar, lalu unggah ke bucket publik `route-gpx` di Supabase Storage
 * dengan path `{user_id}/{route_id}.webp` — sama persis dengan yang ditulis
 * aplikasi saat rute baru dipublikasikan.
 *
 * Gambar digambar dengan cara yang sama seperti di HP:
 *   - gaya peta OpenFreeMap Liberty (style yang sama dengan aplikasi)
 *   - kamera fit bbox rute (port dari snapshotCameraFor di StaticMapPreview.kt)
 *   - garis rute oranye #FF6B2C dengan casing gelap + titik mulai/finis
 *   - WebP 900x540 kualitas 75
 *
 * Prasyarat (sekali saja, di komputer Anda):
 *   cd scripts/backfill-route-thumbnails
 *   npm install
 *   npx playwright install chromium
 *
 * Jalankan (kunci service_role JANGAN disimpan di file, cukup di environment):
 *   Linux/macOS:
 *     SUPABASE_SERVICE_ROLE_KEY="..." node backfill.mjs
 *   Windows PowerShell:
 *     $env:SUPABASE_SERVICE_ROLE_KEY="..."; node backfill.mjs
 *
 * Alamat Supabase dibaca dari env SUPABASE_URL, atau dari local.properties
 * di akar repo bila env tidak diisi.
 *
 * Opsi:
 *   --dry-run       gambar saja, jangan unggah (boleh tanpa service_role,
 *                   pakai SUPABASE_PUBLISHABLE_KEY untuk membaca daftar rute)
 *   --out DIR       simpan salinan WebP ke folder lokal DIR
 *   --limit N       proses hanya N rute pertama (untuk uji coba)
 *   --force         gambar ulang walau file .webp sudah ada di Storage
 *   --self-test     gambar satu rute contoh ke ./route-thumb-sample.webp
 *                   (tanpa Supabase, untuk memastikan Chromium/WebGL jalan)
 *   --help          tampilkan bantuan ini
 *
 * Rute yang sudah punya .webp dilewati (kecuali --force). Rute privat, draft,
 * atau tanpa polyline tidak disentuh. Skrip aman dijalankan ulang.
 */

import { chromium } from "playwright";
import { mkdirSync, readFileSync, writeFileSync, existsSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(__dirname, "..", "..");

// ── Konstanta yang harus sama dengan aplikasi Android ──────────────────────
const STYLE_URL = "https://tiles.openfreemap.org/styles/liberty";
const WIDTH = 900;
const HEIGHT = 540;
const WEBP_QUALITY = 0.75;
const MAX_POINTS = 300;
const MAX_ZOOM = 14;
const FIT_MAX_ZOOM = 19;
const WORLD_PX = 512;
const TRACE_COLOR = "#FF6B2C";
const CASING_COLOR = "#1A1F1A";
const CASING_OPACITY = 0xd9 / 255;
const STROKE_PX = 5; // strokeViewPx dari RouteThumbnailRenderer (dibatasi 3..5)
const CASING_WIDTH = STROKE_PX + STROKE_PX * 0.9;

const BUCKET = "route-gpx";
const PAGE_SIZE = 500;
const IDLE_TIMEOUT_MS = 45_000;
const STYLE_TIMEOUT_MS = 60_000;

// ── Argumen ────────────────────────────────────────────────────────────────
const argv = process.argv.slice(2);
const hasFlag = (name) => argv.includes(name);
const optValue = (name) => {
  const i = argv.indexOf(name);
  return i >= 0 && i + 1 < argv.length ? argv[i + 1] : null;
};

if (hasFlag("--help") || hasFlag("-h")) {
  const src = readFileSync(fileURLToPath(import.meta.url), "utf8");
  const header = src.slice(src.indexOf("/**"), src.indexOf("*/") + 2);
  console.log(header.replace(/^\/\*\*|\*\/$/gm, "").replace(/^ \* ?/gm, ""));
  process.exit(0);
}

const DRY_RUN = hasFlag("--dry-run");
const FORCE = hasFlag("--force");
const SELF_TEST = hasFlag("--self-test");
const OUT_DIR = optValue("--out");
const LIMIT_RAW = optValue("--limit");
const LIMIT = LIMIT_RAW == null ? Infinity : Number(LIMIT_RAW);
if (LIMIT_RAW != null && (!Number.isInteger(LIMIT) || LIMIT <= 0)) {
  fail(`--limit harus bilangan bulat positif, dapat: ${LIMIT_RAW}`);
}

// ── Konfigurasi Supabase ───────────────────────────────────────────────────
function readLocalProperties() {
  const file = path.join(REPO_ROOT, "local.properties");
  if (!existsSync(file)) return {};
  const out = {};
  for (const line of readFileSync(file, "utf8").split(/\r?\n/)) {
    const t = line.trim();
    if (!t || t.startsWith("#") || t.startsWith("!")) continue;
    const eq = t.indexOf("=");
    if (eq < 0) continue;
    out[t.slice(0, eq).trim()] = t.slice(eq + 1).trim();
  }
  return out;
}

const localProps = readLocalProperties();
const SUPABASE_URL = (
  process.env.SUPABASE_URL ||
  localProps.SUPABASE_URL ||
  ""
)
  .trim()
  .replace(/\/+$/, "");
const SERVICE_KEY = (process.env.SUPABASE_SERVICE_ROLE_KEY || "").trim();
const READ_KEY = (
  SERVICE_KEY ||
  process.env.SUPABASE_PUBLISHABLE_KEY ||
  localProps.SUPABASE_PUBLISHABLE_KEY ||
  ""
).trim();

if (!SELF_TEST) {
  if (!SUPABASE_URL) {
    fail(
      "SUPABASE_URL belum diisi. Set env SUPABASE_URL atau isi di local.properties."
    );
  }
  if (!SERVICE_KEY && !(DRY_RUN && READ_KEY)) {
    fail(
      "SUPABASE_SERVICE_ROLE_KEY belum diisi. Jalankan dengan env SUPABASE_SERVICE_ROLE_KEY. " +
        "Untuk uji tanpa unggah, pakai --dry-run."
    );
  }
  if (!DRY_RUN && !SERVICE_KEY) {
    fail("Unggah butuh SUPABASE_SERVICE_ROLE_KEY.");
  }
}

// ── Polyline (format Google/Strava, sama dengan PolylineEncoder.kt) ────────
function decodePolyline(polyline) {
  const pts = [];
  let index = 0;
  let lat = 0;
  let lng = 0;
  const readDelta = () => {
    let value = 0;
    let shift = 0;
    for (;;) {
      if (index >= polyline.length) throw new Error("polyline terpotong");
      const c = polyline.charCodeAt(index++) - 63;
      value += (c & 0x1f) * 2 ** shift;
      shift += 5;
      if (c < 0x20) break;
    }
    return value % 2 === 1 ? -(value + 1) / 2 : value / 2;
  };
  while (index < polyline.length) {
    lat += readDelta();
    lng += readDelta();
    pts.push({ lat: lat / 1e5, lon: lng / 1e5 });
  }
  return pts;
}

/** Pangkas titik seperti RouteThumbnailRenderer.decimate (maks 300 titik). */
function decimate(points) {
  if (points.length <= MAX_POINTS) return points;
  const step = (points.length - 1) / (MAX_POINTS - 1);
  const out = [];
  for (let i = 0; i < MAX_POINTS; i++) {
    out.push(points[Math.min(points.length - 1, Math.floor(i * step))]);
  }
  return out;
}

// ── Kamera (port snapshotCameraFor di StaticMapPreview.kt) ─────────────────
function mercY(latDeg) {
  const s = Math.sin((latDeg * Math.PI) / 180);
  return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
}

function snapshotCameraFor(points, viewW, viewH, maxZoom) {
  const clampLat = (v) => Math.min(85.05, Math.max(-85.05, v));
  let minLat = Infinity;
  let maxLat = -Infinity;
  let minLon = Infinity;
  let maxLon = -Infinity;
  for (const p of points) {
    const la = clampLat(p.lat);
    if (la < minLat) minLat = la;
    if (la > maxLat) maxLat = la;
    if (p.lon < minLon) minLon = p.lon;
    if (p.lon > maxLon) maxLon = p.lon;
  }
  const lonSpan = maxLon - minLon > 1e-9 ? maxLon - minLon : 1e-4;
  const latSpanMercRaw = Math.abs(mercY(maxLat) - mercY(minLat));
  const latSpanMerc = latSpanMercRaw > 1e-12 ? latSpanMercRaw : 1e-5;
  let zoom = 3;
  for (let z = 3; z <= Math.max(maxZoom + 2, FIT_MAX_ZOOM); z++) {
    const wPx = (lonSpan / 360) * 2 ** z * WORLD_PX;
    const hPx = latSpanMerc * 2 ** z * WORLD_PX;
    if (wPx > viewW || hPx > viewH) break;
    zoom = z;
  }
  const smallBbox = zoom >= 15;
  const fitted = zoom - (smallBbox ? 0.15 : 0.45);
  const finalZoom = Math.min(
    fitted,
    smallBbox ? FIT_MAX_ZOOM : 16 // SNAPSHOT_FIT_MAX_ZOOM = 19
  );
  return {
    center: [(minLon + maxLon) / 2, (minLat + maxLat) / 2],
    zoom: finalZoom,
  };
}

// ── Supabase REST ──────────────────────────────────────────────────────────
function authHeaders(key) {
  return { apikey: key, Authorization: `Bearer ${key}` };
}

async function fetchPublicRoutes() {
  const rows = [];
  for (let offset = 0; ; offset += PAGE_SIZE) {
    const url =
      `${SUPABASE_URL}/rest/v1/routes?select=id,user_id,track_polyline` +
      `&is_public=eq.true&is_draft=eq.false&track_polyline=not.is.null` +
      `&order=id.asc&limit=${PAGE_SIZE}&offset=${offset}`;
    const res = await fetch(url, { headers: authHeaders(READ_KEY) });
    if (!res.ok) {
      throw new Error(
        `Gagal membaca tabel routes: HTTP ${res.status} ${await res.text()}`
      );
    }
    const page = await res.json();
    rows.push(...page);
    if (page.length < PAGE_SIZE) break;
  }
  return rows;
}

function publicObjectUrl(userId, routeId) {
  return (
    `${SUPABASE_URL}/storage/v1/object/public/${BUCKET}/` +
    `${encodeURIComponent(userId)}/${encodeURIComponent(routeId)}.webp`
  );
}

async function thumbnailExists(userId, routeId) {
  try {
    const res = await fetch(publicObjectUrl(userId, routeId), { method: "HEAD" });
    return res.ok;
  } catch {
    return false;
  }
}

async function uploadThumbnail(userId, routeId, webp) {
  const url =
    `${SUPABASE_URL}/storage/v1/object/${BUCKET}/` +
    `${encodeURIComponent(userId)}/${encodeURIComponent(routeId)}.webp`;
  const res = await fetch(url, {
    method: "POST",
    headers: {
      ...authHeaders(SERVICE_KEY),
      "Content-Type": "image/webp",
      "cache-control": "max-age=86400",
      "x-upsert": "true",
    },
    body: webp,
  });
  if (!res.ok) {
    throw new Error(`unggah gagal: HTTP ${res.status} ${await res.text()}`);
  }
}

// ── Peramban: MapLibre GL JS di Chromium headless ──────────────────────────
async function openRenderer() {
  const maplibreScript = require.resolve("maplibre-gl/dist/maplibre-gl.js");
  const browser = await chromium.launch({
    headless: true,
    args: [
      "--use-gl=angle",
      "--use-angle=swiftshader",
      "--enable-unsafe-swiftshader",
      "--ignore-gpu-blocklist",
    ],
  });
  const page = await browser.newPage({
    viewport: { width: WIDTH, height: HEIGHT },
    deviceScaleFactor: 1,
  });
  page.on("pageerror", (e) => console.error("[halaman]", e.message));
  await page.setContent(
    `<!doctype html><html><head><style>
      html,body{margin:0;padding:0;width:${WIDTH}px;height:${HEIGHT}px;overflow:hidden;background:#e8e6e1}
      #map{width:${WIDTH}px;height:${HEIGHT}px}
    </style></head><body><div id="map"></div></body></html>`
  );
  await page.addScriptTag({ path: maplibreScript });

  await page.evaluate(
    async ({ styleUrl, styleTimeoutMs }) => {
      const map = new maplibregl.Map({
        container: "map",
        style: styleUrl,
        center: [0, 0],
        zoom: 3,
        interactive: false,
        attributionControl: false,
        preserveDrawingBuffer: true,
        fadeDuration: 0,
        pixelRatio: 1,
      });
      window.__nyasarMap = map;
      await new Promise((resolve, reject) => {
        const t = setTimeout(
          () => reject(new Error("gaya peta tidak selesai dimuat")),
          styleTimeoutMs
        );
        map.once("load", () => {
          clearTimeout(t);
          resolve();
        });
      });
      const empty = { type: "FeatureCollection", features: [] };
      map.addSource("nyasar-line", { type: "geojson", data: empty });
      map.addSource("nyasar-dots", { type: "geojson", data: empty });
      map.addLayer({
        id: "nyasar-casing",
        type: "line",
        source: "nyasar-line",
        layout: { "line-cap": "round", "line-join": "round" },
        paint: {
          "line-color": "#1A1F1A",
          "line-opacity": 0.8509803921568627,
          "line-width": 9.5,
        },
      });
      map.addLayer({
        id: "nyasar-trace",
        type: "line",
        source: "nyasar-line",
        layout: { "line-cap": "round", "line-join": "round" },
        paint: { "line-color": "#FF6B2C", "line-width": 5 },
      });
      map.addLayer({
        id: "nyasar-dot-outer",
        type: "circle",
        source: "nyasar-dots",
        paint: { "circle-color": "#FFFFFF", "circle-radius": 7.5 },
      });
      map.addLayer({
        id: "nyasar-dot-inner",
        type: "circle",
        source: "nyasar-dots",
        paint: { "circle-color": "#FF6B2C", "circle-radius": 4 },
      });
    },
    { styleUrl: STYLE_URL, styleTimeoutMs: STYLE_TIMEOUT_MS }
  );

  return {
    browser,
    page,
    async render(coords, camera, quality) {
      return page.evaluate(
        async ({ coords, camera, quality, idleTimeoutMs }) => {
          const map = window.__nyasarMap;
          const line = {
            type: "FeatureCollection",
            features: [
              {
                type: "Feature",
                properties: {},
                geometry: {
                  type: "LineString",
                  coordinates: coords.map(([lat, lon]) => [lon, lat]),
                },
              },
            ],
          };
          const dot = ([lat, lon]) => ({
            type: "Feature",
            properties: {},
            geometry: { type: "Point", coordinates: [lon, lat] },
          });
          const dots = {
            type: "FeatureCollection",
            features: [dot(coords[0]), dot(coords[coords.length - 1])],
          };
          const idle = new Promise((resolve, reject) => {
            const t = setTimeout(() => {
              map.off("idle", onIdle);
              reject(new Error("peta tidak selesai dimuat (timeout)"));
            }, idleTimeoutMs);
            const onIdle = () => {
              clearTimeout(t);
              resolve();
            };
            map.once("idle", onIdle);
          });
          map.getSource("nyasar-line").setData(line);
          map.getSource("nyasar-dots").setData(dots);
          map.jumpTo({ center: camera.center, zoom: camera.zoom });
          await idle;
          return map.getCanvas().toDataURL("image/webp", quality);
        },
        {
          coords: coords.map((p) => [p.lat, p.lon]),
          camera,
          quality,
          idleTimeoutMs: IDLE_TIMEOUT_MS,
        }
      );
    },
  };
}

function dataUrlToBuffer(dataUrl) {
  const prefix = "data:image/webp;base64,";
  if (!dataUrl.startsWith(prefix)) {
    throw new Error("peramban tidak menghasilkan WebP");
  }
  return Buffer.from(dataUrl.slice(prefix.length), "base64");
}

// ── Alur utama ─────────────────────────────────────────────────────────────
async function main() {
  if (OUT_DIR) mkdirSync(OUT_DIR, { recursive: true });

  if (SELF_TEST) {
    const renderer = await openRenderer();
    try {
      // Lingkaran kecil di Bandung — cukup untuk memeriksa kamera + garis.
      const pts = [];
      for (let i = 0; i < 60; i++) {
        const a = (i / 60) * Math.PI * 2;
        pts.push({ lat: -6.9 + Math.sin(a) * 0.011, lon: 107.61 + Math.cos(a) * 0.012 });
      }
      const camera = snapshotCameraFor(pts, WIDTH, HEIGHT, MAX_ZOOM);
      const webp = dataUrlToBuffer(await renderer.render(pts, camera, WEBP_QUALITY));
      const out = path.join(OUT_DIR || ".", "route-thumb-sample.webp");
      writeFileSync(out, webp);
      console.log(`OK: ${out} (${Math.round(webp.length / 1024)} KB, zoom ${camera.zoom})`);
    } finally {
      await renderer.browser.close().catch(() => {});
    }
    return;
  }

  console.log(`Membaca daftar rute publik dari ${SUPABASE_URL} ...`);
  let routes;
  try {
    routes = await fetchPublicRoutes();
  } catch (e) {
    fail(e.message);
  }
  if (LIMIT !== Infinity) routes = routes.slice(0, LIMIT);
  console.log(
    `Ditemukan ${routes.length} rute publik` +
      (DRY_RUN ? " (mode uji: tidak mengunggah)" : "") +
      (OUT_DIR ? `, salinan WebP ke ${OUT_DIR}` : "") +
      "."
  );
  if (routes.length === 0) return;

  let renderer;
  try {
    renderer = await openRenderer();
  } catch (e) {
    fail(
      `Gagal membuka Chromium/MapLibre: ${e.message}\n` +
        "Pastikan sudah menjalankan `npm install` dan `npx playwright install chromium`."
    );
  }

  const stats = { uploaded: 0, skipped: 0, failed: 0 };
  const failures = [];
  try {
    for (let i = 0; i < routes.length; i++) {
      const r = routes[i];
      const tag = `[${i + 1}/${routes.length}] ${r.id}`;
      try {
        if (!FORCE && (await thumbnailExists(r.user_id, r.id))) {
          stats.skipped++;
          console.log(`${tag} lewati (gambar sudah ada)`);
          continue;
        }
        let raw;
        try {
          raw = decodePolyline(r.track_polyline || "");
        } catch {
          raw = [];
        }
        if (raw.length < 2) {
          stats.skipped++;
          console.log(`${tag} lewati (polyline kosong/terlalu pendek)`);
          continue;
        }
        const pts = decimate(raw);
        const camera = snapshotCameraFor(pts, WIDTH, HEIGHT, MAX_ZOOM);
        const dataUrl = await renderer.render(pts, camera, WEBP_QUALITY);
        const webp = dataUrlToBuffer(dataUrl);

        if (OUT_DIR) {
          const name = `${r.user_id}__${r.id}.webp`.replace(/[^a-zA-Z0-9._-]/g, "_");
          writeFileSync(path.join(OUT_DIR, name), webp);
        }
        if (!DRY_RUN) {
          await uploadThumbnail(r.user_id, r.id, webp);
          stats.uploaded++;
          console.log(`${tag} terunggah (${Math.round(webp.length / 1024)} KB)`);
        } else {
          stats.skipped++;
          console.log(`${tag} siap (${Math.round(webp.length / 1024)} KB, tidak diunggah)`);
        }
      } catch (e) {
        stats.failed++;
        failures.push({ id: r.id, error: e.message });
        console.error(`${tag} GAGAL: ${e.message}`);
      }
      // Jeda kecil agar layanan tile tidak dibanjiri.
      await new Promise((resolve) => setTimeout(resolve, 150));
    }
  } finally {
    await renderer.browser.close().catch(() => {});
  }

  console.log(
    `\nSelesai: ${stats.uploaded} terunggah, ${stats.skipped} dilewati, ${stats.failed} gagal.`
  );
  if (failures.length > 0) {
    console.log("Rute gagal (jalankan ulang skrip untuk mencoba lagi):");
    for (const f of failures) console.log(`  - ${f.id}: ${f.error}`);
    process.exitCode = 1;
  }
}

function fail(message) {
  console.error(`Gagal: ${message}`);
  process.exit(1);
}

main().catch((e) => fail(e?.stack || String(e)));
