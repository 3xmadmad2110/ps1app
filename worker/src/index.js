import { createSession, verifySession, sessionCookie, clearedSessionCookie } from './auth.js';
import { renderSite, renderLogin, renderAdmin } from './ui.js';

const jsonHeaders = { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' };

function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data, null, 2), {
    status,
    headers: { ...jsonHeaders, ...extraHeaders },
  });
}

function html(body, status = 200) {
  return new Response(body, {
    status,
    headers: { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' },
  });
}

function redirect(location, headers = {}) {
  return new Response(null, { status: 303, headers: { Location: location, ...headers } });
}

function origin(request) {
  return new URL(request.url).origin;
}

function normalizeUrl(value) {
  const text = String(value || '').trim();
  if (!text) return '';
  try {
    const parsed = new URL(text);
    return parsed.origin + (parsed.pathname === '/' ? '' : parsed.pathname.replace(/\/$/, ''));
  } catch {
    return '';
  }
}

async function rows(env, sql, ...params) {
  const result = await env.DB.prepare(sql).bind(...params).all();
  return result.results || [];
}

async function one(env, sql, ...params) {
  return env.DB.prepare(sql).bind(...params).first();
}

async function run(env, sql, ...params) {
  return env.DB.prepare(sql).bind(...params).run();
}

// D1 migrations are also applied from the CLI, but this guard keeps an older
// database working after a worker deploy until the migration is executed.
let schemaReady = false;
async function ensureSchema(env) {
  if (schemaReady) return;
  const columns = await rows(env, 'PRAGMA table_info(games)');
  if (Array.isArray(columns) && columns.length) {
    if (!columns.some((column) => column.name === 'name_fa')) {
      await run(env, "ALTER TABLE games ADD COLUMN name_fa TEXT NOT NULL DEFAULT ''");
    }
    if (!columns.some((column) => column.name === 'manual_data_url')) {
      await run(env, "ALTER TABLE games ADD COLUMN manual_data_url TEXT NOT NULL DEFAULT ''");
    }
  }
  schemaReady = true;
}

async function getSettings(env) {
  const list = await rows(env, 'SELECT key, value FROM settings');
  const out = {};
  for (const item of list) out[item.key] = item.value;
  return out;
}

const DEFAULT_PLATFORMS = [{ name: 'PS1', color: '#2563eb' }];

const SETTING_KEYS = {
  siteUrl: 'site_url',
  bootstrapUrl: 'bootstrap_url',
  defaultBazaarUrl: 'default_bazaar_url',
  siteTitle: 'site_title',
  telegramId: 'telegram_id',
  baleId: 'bale_id',
  instagramId: 'instagram_id',
  youtubeId: 'youtube_id',
  aparatId: 'aparat_id',
  biosUrl: 'bios_url',
  platforms: 'platforms',
  platformBadgeSize: 'platform_badge_size',
};

function normalizePlatforms(value) {
  let list = value;
  if (typeof value === 'string') {
    const text = value.trim();
    if (!text) return DEFAULT_PLATFORMS.map((p) => ({ ...p }));
    if (text.startsWith('[')) {
      try { list = JSON.parse(text); } catch { list = text.split(/[\n,،]+/); }
    } else {
      list = text.split(/[\n,،]+/);
    }
  }
  if (!Array.isArray(list)) list = [];
  const out = [];
  for (const item of list) {
    let name = '';
    let color = '#0ea5a4';
    if (typeof item === 'string') name = item.trim();
    else if (item && typeof item === 'object') {
      name = String(item.name ?? item.label ?? '').trim();
      const c = String(item.color ?? item.badgeColor ?? item.badge_color ?? '').trim();
      if (/^#([0-9a-fA-F]{6}|[0-9a-fA-F]{3})$/.test(c)) color = c;
    }
    if (!name || name.length > 40) continue;
    if (out.some((p) => p.name.toLowerCase() === name.toLowerCase())) continue;
    out.push({ name, color });
    if (out.length >= 50) break;
  }
  return out.length ? out : DEFAULT_PLATFORMS.map((p) => ({ ...p }));
}
function normalizeBadgeSize(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 40;
  return Math.max(28, Math.min(96, Math.round(n)));
}
const getPlatforms = (settings) => normalizePlatforms(settings.platforms);
const getBadgeSize = (settings) => normalizeBadgeSize(settings.platform_badge_size);

function adminSettings(settings) {
  const out = {};
  for (const [key, column] of Object.entries(SETTING_KEYS)) out[key] = settings[column] ?? '';
  out.platforms = getPlatforms(settings);
  out.platformBadgeSize = getBadgeSize(settings);
  return out;
}

async function saveSettings(env, patch) {
  const now = new Date().toISOString();
  for (const [key, column] of Object.entries(SETTING_KEYS)) {
    if (!(key in patch)) continue;
    let value;
    if (key === 'platforms') {
      value = JSON.stringify(normalizePlatforms(patch[key]));
    } else if (key === 'platformBadgeSize') {
      value = String(normalizeBadgeSize(patch[key]));
    } else value = String(patch[key] ?? '').trim();
    if (key === 'siteUrl' || key === 'bootstrapUrl' || key === 'defaultBazaarUrl' || key === 'biosUrl') value = normalizeUrl(value);
    await run(env,
      'INSERT INTO settings(key,value,updated_at) VALUES(?,?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at',
      column, value, now);
  }
  return getSettings(env);
}

async function addLog(env, table, fields) {
  const now = new Date().toISOString();
  if (table === 'sync_logs') {
    await run(env,
      'INSERT INTO sync_logs(slug,action,detail,created_at) VALUES(?,?,?,?)',
      fields.slug || '', fields.action || '', fields.detail || '', now);
  } else {
    await run(env,
      'INSERT INTO admin_logs(action,detail,created_at) VALUES(?,?,?)',
      fields.action || '', fields.detail || '', now);
  }
}

function aparatEmbed(raw) {
  const url = String(raw || '').trim();
  if (!url) return null;
  if (/aparat\.com\/video\/video\/embed\//i.test(url)) return url;
  const match = url.match(/aparat\.com\/v\/([^/?#]+)/i)
    || url.match(/videohash\/([^/?#]+)/i)
    || url.match(/[?&]v=([^&#]+)/i)
    || url.match(/\/vt\/([^/?#]+)/i);
  if (!match) return null;
  let id = match[1];
  try { id = decodeURIComponent(id); } catch { /* keep as-is */ }
  return `https://www.aparat.com/video/video/embed/videohash/${encodeURIComponent(id)}/vt/frame`;
}

function publicGame(row, settings) {
  const trailer = row.trailer_url
    ? { provider: 'aparat', watchUrl: row.trailer_url, embedUrl: aparatEmbed(row.trailer_url) }
    : null;
  return {
    slug: row.slug,
    name: row.name,
    nameFa: row.name_fa || '',
    description: row.description || '',
    genre: row.genre || '',
    year: row.year || '',
    platform: row.platform || 'PS1',
    encrypted: Boolean(row.encrypted),
    appLock: Boolean(row.app_lock),
    cover: `/cover/${encodeURIComponent(row.slug)}`,
    trailer,
    bazaarUrl: row.bazaar_url || settings.default_bazaar_url || 'https://cafebazaar.ir/',
    manualDataUrl: row.manual_data_url || '',
    // درون‌برنامه‌ای حذف شده است؛ این دو مقدار خالی می‌مانند تا نسخه‌های قدیمی
    // اپ هم دیگر آیکون بروزرسانی نشان ندهند.
    apkUrl: '',
    versionCode: 0,
  };
}

function xmlEscape(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&apos;');
}

function placeholderCover(slug) {
  const letter = xmlEscape((slug || '?').charAt(0).toUpperCase());
  return new Response(`<svg xmlns="http://www.w3.org/2000/svg" width="600" height="800"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#2a3550"/><stop offset="1" stop-color="#0b0f19"/></linearGradient></defs><rect width="600" height="800" fill="url(#g)"/><text x="300" y="430" fill="#fb923c" font-size="220" font-family="sans-serif" text-anchor="middle">${letter}</text></svg>`, {
    headers: { 'Content-Type': 'image/svg+xml; charset=utf-8', 'Cache-Control': 'public, max-age=3600' },
  });
}

function manifestFromRelease(releaseUrl) {
  const text = String(releaseUrl || '').trim();
  if (!/\/releases\/tag\//.test(text)) return '';
  return text.replace('/releases/tag/', '/releases/download/') + '/obb.manifest.json';
}

/**
 * D1 may hold a panel-local path such as /api/jobs/<slug>/obb (the panel is not
 * publicly reachable). Fall back to the manifest published on the GitHub release.
 */
function upstreamDataUrl(row) {
  const obb = String((row && row.obb_url) || '').trim();
  if (/^https?:\/\//i.test(obb)) return obb;
  return manifestFromRelease(row && row.release_url);
}

const GAME_COLUMNS = {
  name: 'name',
  nameFa: 'name_fa',
  description: 'description',
  genre: 'genre',
  year: 'year',
  platform: 'platform',
  coverUrl: 'cover_url',
  trailerUrl: 'trailer_url',
  bazaarUrl: 'bazaar_url',
  apkUrl: 'apk_url',
  obbUrl: 'obb_url',
  altDataUrl: 'alt_data_url',
  altManifestUrl: 'alt_manifest_url',
  manualDataUrl: 'manual_data_url',
  updateUrl: 'update_url',
  updateVersion: 'update_version',
  updateForce: 'update_force',
  releaseUrl: 'release_url',
  packageName: 'package_name',
  versionCode: 'version_code',
  published: 'published',
  featured: 'featured',
  sortOrder: 'sort_order',
  encrypted: 'encrypted',
  appLock: 'app_lock',
};

function sanitizeGamePatch(input) {
  const patch = {};
  for (const [key, column] of Object.entries(GAME_COLUMNS)) {
    if (!(key in input)) continue;
    let value = input[key];
    if (['published', 'featured', 'encrypted', 'appLock', 'updateForce'].includes(key)) value = value ? 1 : 0;
    if (key === 'versionCode' || key === 'sortOrder') value = Number.parseInt(value, 10) || 0;
    if (['name', 'nameFa', 'description', 'genre', 'year', 'platform', 'coverUrl', 'trailerUrl', 'bazaarUrl', 'apkUrl', 'obbUrl', 'altDataUrl', 'altManifestUrl', 'manualDataUrl', 'updateUrl', 'updateVersion', 'releaseUrl', 'packageName'].includes(key)) {
      value = String(value ?? '').trim();
    }
    patch[column] = value;
  }
  return patch;
}

async function upsertGame(env, input) {
  const slug = String(input.slug || '').trim();
  if (!/^[a-z0-9_-]+$/.test(slug)) throw new Error('slug نامعتبر است');
  const patch = sanitizeGamePatch(input);
  const now = new Date().toISOString();
  const existing = await one(env, 'SELECT slug FROM games WHERE slug=?', slug);
  if (!existing) {
    const columns = ['slug', ...Object.keys(patch), 'created_at', 'updated_at'];
    const values = [slug, ...Object.values(patch), now, now];
    const placeholders = columns.map(() => '?').join(',');
    await run(env, `INSERT INTO games(${columns.join(',')}) VALUES(${placeholders})`, ...values);
  } else if (Object.keys(patch).length) {
    const assignments = Object.keys(patch).map((column) => `${column}=?`);
    assignments.push('updated_at=?');
    await run(env, `UPDATE games SET ${assignments.join(',')} WHERE slug=?`, ...Object.values(patch), now, slug);
  }
  return one(env, 'SELECT * FROM games WHERE slug=?', slug);
}

async function hasToken(request, env) {
  const expected = env.SYNC_TOKEN || '';
  if (!expected) return false;
  const header = String(request.headers.get('Authorization') || '');
  if (!header.startsWith('Bearer ')) return false;
  const provided = header.slice(7).trim();
  if (provided.length !== expected.length) return false;
  let diff = 0;
  for (let i = 0; i < provided.length; i += 1) diff |= provided.charCodeAt(i) ^ expected.charCodeAt(i);
  return diff === 0;
}

async function isAdmin(request, env) {
  const cookie = String(request.headers.get('Cookie') || '');
  const match = cookie.match(/(?:^|;\s*)ps1_session=([^;]+)/);
  return Boolean(await verifySession(match ? match[1] : '', env.SESSION_SECRET || ''));
}

async function parseJson(request) {
  const text = await request.text();
  if (!text.trim()) return {};
  try { return JSON.parse(text); } catch { throw new Error('JSON نامعتبر است'); }
}

async function handleCover(request, env, slug) {
  const row = await one(env, 'SELECT cover_url FROM games WHERE slug=?', slug);
  if (!row || !row.cover_url) return placeholderCover(slug);
  let upstream;
  try {
    upstream = await fetch(row.cover_url, { cf: { cacheTtl: 86400, cacheEverything: true } });
  } catch {
    return placeholderCover(slug);
  }
  if (!upstream.ok) return placeholderCover(slug);
  const type = upstream.headers.get('Content-Type') || 'image/jpeg';
  return new Response(upstream.body, {
    status: 200,
    headers: { 'Content-Type': type, 'Cache-Control': 'public, max-age=86400' },
  });
}

async function handleAdminApi(request, env, path) {
  if (path === '/admin/api/settings' && request.method === 'GET') {
    return json(adminSettings(await getSettings(env)));
  }
  if (path === '/admin/api/settings' && request.method === 'POST') {
    const patch = await parseJson(request);
    const settings = await saveSettings(env, patch);
    await addLog(env, 'admin_logs', { action: 'settings.update', detail: JSON.stringify(patch) });
    return json({ ok: true, settings: adminSettings(settings) });
  }
  if (path === '/admin/api/games' && request.method === 'GET') {
    const list = await rows(env, 'SELECT * FROM games ORDER BY sort_order ASC, created_at DESC');
    return json(list.map((row) => ({
      slug: row.slug,
      name: row.name,
      nameFa: row.name_fa || '',
      description: row.description,
      genre: row.genre,
      year: row.year,
      platform: row.platform || 'PS1',
      encrypted: Boolean(row.encrypted),
      appLock: Boolean(row.app_lock),
      coverUrl: row.cover_url,
      trailerUrl: row.trailer_url,
      bazaarUrl: row.bazaar_url,
      apkUrl: row.apk_url,
      obbUrl: row.obb_url,
      altDataUrl: row.alt_data_url,
      altManifestUrl: row.alt_manifest_url,
      manualDataUrl: row.manual_data_url || '',
      releaseUrl: row.release_url,
      packageName: row.package_name,
      versionCode: row.version_code,
      published: Boolean(row.published),
      featured: Boolean(row.featured),
      sortOrder: row.sort_order,
      createdAt: row.created_at,
      updatedAt: row.updated_at,
    })));
  }
  const gameMatch = path.match(/^\/admin\/api\/games\/([^/]+)$/);
  if (gameMatch && ['PATCH', 'PUT', 'DELETE'].includes(request.method)) {
    const slug = decodeURIComponent(gameMatch[1]);
    const existing = await one(env, 'SELECT slug FROM games WHERE slug=?', slug);
    if (!existing) return json({ error: 'not found' }, 404);
    if (request.method === 'DELETE') {
      await run(env, 'DELETE FROM games WHERE slug=?', slug);
      await addLog(env, 'admin_logs', { action: 'game.delete', detail: slug });
      return json({ ok: true });
    }
    const patch = sanitizeGamePatch(await parseJson(request));
    if (Object.keys(patch).length) {
      const assignments = Object.keys(patch).map((column) => `${column}=?`);
      await run(env, `UPDATE games SET ${assignments.join(',')}, updated_at=? WHERE slug=?`,
        ...Object.values(patch), new Date().toISOString(), slug);
    }
    await addLog(env, 'admin_logs', { action: 'game.update', detail: slug });
    return json({ ok: true });
  }
  if (path === '/admin/api/logs' && request.method === 'GET') {
    const list = await rows(env, 'SELECT action, detail, created_at FROM admin_logs UNION ALL SELECT action, detail, created_at FROM sync_logs ORDER BY created_at DESC LIMIT 200');
    return json(list);
  }
  if (path === '/admin/api/resync' && request.method === 'POST') {
    return json({ ok: true, message: 'لیست تازه شد' });
  }
  return json({ error: 'not found' }, 404);
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = decodeURIComponent(url.pathname);
    const method = request.method;
    await ensureSchema(env).catch(() => {});
    const settings = await getSettings(env).catch(() => ({}));

    try {
      if (path === '/api/bootstrap' && method === 'GET') {
        return json({
          siteUrl: settings.site_url || origin(request),
          apiBase: origin(request),
          bootstrapUrl: settings.bootstrap_url || `${origin(request)}/api/bootstrap`,
          bazaarUrl: settings.default_bazaar_url || 'https://cafebazaar.ir/',
          telegramId: settings.telegram_id || '',
          baleId: settings.bale_id || '',
          instagramId: settings.instagram_id || '',
          youtubeId: settings.youtube_id || '',
          aparatId: settings.aparat_id || '',
          biosUrl: settings.bios_url || '',
          siteTitle: settings.site_title || env.SITE_TITLE || 'farsipsx',
          platforms: getPlatforms(settings),
          platformBadgeSize: getBadgeSize(settings),
          version: 1,
        });
      }

      if (path === '/api/games' && method === 'GET') {
        const list = await rows(env, 'SELECT * FROM games WHERE published=1 ORDER BY sort_order ASC, created_at DESC');
        return json(list.map((row) => publicGame(row, settings)));
      }

      const publicGameMatch = path.match(/^\/api\/games\/([^/]+)$/);
      if (publicGameMatch && method === 'GET') {
        const row = await one(env, 'SELECT * FROM games WHERE slug=? AND published=1', decodeURIComponent(publicGameMatch[1]));
        if (!row) return json({ error: 'not found' }, 404);
        return json(publicGame(row, settings));
      }

      const appConfigMatch = path.match(/^\/api\/app-config\/([^/]+)$/);
      if (appConfigMatch && method === 'GET') {
        const slug = decodeURIComponent(appConfigMatch[1]);
        const row = await one(env, 'SELECT * FROM games WHERE slug=?', slug);
        if (!row) return json({ error: 'not found' }, 404);
        const base = settings.site_url || origin(request);
        const altDataUrl = row.alt_data_url || '';
        const altManifestUrl = row.alt_manifest_url || '';
        return json({
          slug: row.slug,
          siteUrl: settings.site_url || origin(request),
          bazaarUrl: row.bazaar_url || settings.default_bazaar_url || 'https://cafebazaar.ir/',
          // مقدار خالی باید صریح برگردد تا اپ‌های نصب‌شده مقدار قدیمی را پاک کنند.
          apkUrl: '',
          telegramId: settings.telegram_id || '',
          baleId: settings.bale_id || '',
          instagramId: settings.instagram_id || '',
          youtubeId: settings.youtube_id || '',
          aparatId: settings.aparat_id || '',
          biosUrl: settings.bios_url || '',
          coverUrl: `${base}/cover/${encodeURIComponent(row.slug)}`,
          dataUrl: altManifestUrl || altDataUrl || upstreamDataUrl(row) || `${base}/data/${encodeURIComponent(row.slug)}`,
          altDataUrl,
          altManifestUrl,
          manualDataUrl: row.manual_data_url || '',
          gameUpdateUrl: row.update_url || '',
          gameUpdateVersion: row.update_version || '',
          gameUpdateForce: Boolean(row.update_force),
          description: row.description || '',
          encrypted: Boolean(row.encrypted),
          appLock: Boolean(row.app_lock),
          versionCode: 0,
        });
      }

      const dataMatch = path.match(/^\/data\/([^/]+)$/);
      if (dataMatch && method === 'GET') {
        const slug = decodeURIComponent(dataMatch[1]);
        const row = await one(env, 'SELECT obb_url, release_url FROM games WHERE slug=?', slug);
        const upstreamUrl = upstreamDataUrl(row);
        if (!upstreamUrl) return json({ error: 'not found' }, 404);
        let upstream;
        try {
          upstream = await fetch(upstreamUrl, { cf: { cacheTtl: 86400, cacheEverything: true } });
        } catch {
          return json({ error: 'upstream error' }, 502);
        }
        if (!upstream.ok) return json({ error: 'not found' }, 404);
        const type = upstream.headers.get('Content-Type') || 'application/octet-stream';
        return new Response(upstream.body, {
          status: 200,
          headers: { 'Content-Type': type, 'Cache-Control': 'public, max-age=86400' },
        });
      }

      const coverMatch = path.match(/^\/cover\/([^/]+)$/);
      if (coverMatch && method === 'GET') {
        return handleCover(request, env, decodeURIComponent(coverMatch[1]));
      }

      if (path === '/api/settings' && method === 'POST') {
        if (!await hasToken(request, env)) return json({ error: 'unauthorized' }, 401);
        const patch = await parseJson(request);
        const updated = await saveSettings(env, patch);
        await addLog(env, 'sync_logs', { action: 'settings.sync', detail: JSON.stringify(patch) });
        return json({ ok: true, settings: updated });
      }

      if (path === '/api/ingest/delete' && method === 'POST') {
        if (!await hasToken(request, env)) return json({ error: 'unauthorized' }, 401);
        const body = await parseJson(request);
        const slug = String(body.slug || '').trim();
        if (!slug) return json({ error: 'slug لازم است' }, 400);
        await run(env, 'DELETE FROM games WHERE slug=?', slug);
        await addLog(env, 'sync_logs', { slug, action: 'game.delete' });
        return json({ ok: true, slug });
      }

      if (path === '/api/ingest' && method === 'POST') {
        if (!await hasToken(request, env)) return json({ error: 'unauthorized' }, 401);
        const body = await parseJson(request);
        const sitePatch = {};
        for (const key of Object.keys(SETTING_KEYS)) {
          if (key in body) sitePatch[key] = body[key];
        }
        if (Object.keys(sitePatch).length) await saveSettings(env, sitePatch);
        const slug = String(body.slug || '').trim();
        if (!slug || slug.startsWith('__')) {
          await addLog(env, 'sync_logs', { action: 'settings.sync', detail: JSON.stringify(sitePatch) });
          return json({ ok: true, settings: true });
        }
        const row = await upsertGame(env, body);
        await addLog(env, 'sync_logs', { slug, action: 'game.ingest', detail: body.status || 'upsert' });
        return json({ ok: true, slug: row.slug });
      }

      if (path === '/api/admin-sso' && method === 'POST') {
        if (!await hasToken(request, env)) return json({ error: 'unauthorized' }, 401);
        const token = await createSession(env.SESSION_SECRET || 'change-me', {
          user: 'admin',
          purpose: 'sso',
          exp: Date.now() + 120000,
        });
        return json({
          ok: true,
          url: `${origin(request)}/admin/sso?t=${encodeURIComponent(token)}`,
        });
      }

      if (path === '/admin/sso' && method === 'GET') {
        const token = String(url.searchParams.get('t') || '');
        const secret = env.SESSION_SECRET || 'change-me';
        const payload = await verifySession(token, secret);
        if (!payload || payload.purpose !== 'sso') return redirect('/admin/login');
        // توکن ورود فقط چند ثانیه معتبر است؛ نشست واقعی هفت‌روزه ساخته می‌شود.
        const session = await createSession(secret, { user: 'admin', exp: Date.now() + 7 * 86400000 });
        return redirect('/admin', { 'Set-Cookie': sessionCookie(request, session) });
      }
      if (path === '/admin/login' && method === 'GET') return html(renderLogin());
      if (path === '/admin/login' && method === 'POST') {
        const form = await request.formData();
        const password = String(form.get('password') || '');
        const expected = env.ADMIN_PASSWORD || '';
        if (!expected || password !== expected) return html(renderLogin('رمز عبور اشتباه است.'), 401);
        const token = await createSession(env.SESSION_SECRET || 'change-me', { user: 'admin', exp: Date.now() + 7 * 86400000 });
        return redirect('/admin', { 'Set-Cookie': sessionCookie(request, token) });
      }
      if (path === '/admin/logout') {
        return redirect('/admin', { 'Set-Cookie': clearedSessionCookie() });
      }
      if (path === '/admin') {
        if (!await isAdmin(request, env)) return redirect('/admin/login');
        return html(renderAdmin());
      }
      if (path.startsWith('/admin/api/')) {
        if (!await isAdmin(request, env)) return json({ error: 'unauthorized' }, 401);
        return handleAdminApi(request, env, path);
      }

      if (path === '/' && method === 'GET') {
        return html(renderSite({
          telegramId: settings.telegram_id || '',
          baleId: settings.bale_id || '',
          instagramId: settings.instagram_id || '',
          youtubeId: settings.youtube_id || '',
          aparatId: settings.aparat_id || '',
          siteTitle: settings.site_title || env.SITE_TITLE || 'farsipsx | بازیهای پلیاستیشن به زبان فارسی',
        }));
      }

      return json({ error: 'not found' }, 404);
    } catch (error) {
      return json({ error: String(error && error.message ? error.message : error) }, 500);
    }
  },
};
