import { getSiteSettings } from './site-settings.js';
import { addLog } from './jobs.js';

function endpoint(base, route) {
  const text = String(base || '').trim();
  if (!text) return '';
  try {
    return new URL(text).origin + route;
  } catch {
    return text.replace(/\/$/, '') + route;
  }
}

function headers(settings) {
  return {
    'Content-Type': 'application/json; charset=utf-8',
    Authorization: `Bearer ${settings.token}`,
    'User-Agent': 'ps1app-panel',
  };
}

function siteFields(settings) {
  const fields = {
    siteUrl: settings.siteUrl || '',
    bootstrapUrl: settings.bootstrapUrl || '',
    defaultBazaarUrl: settings.defaultBazaarUrl || '',
    siteTitle: settings.siteTitle || '',
    telegramId: settings.telegramId || '',
    baleId: settings.baleId || '',
    instagramId: settings.instagramId || '',
    youtubeId: settings.youtubeId || '',
    aparatId: settings.aparatId || '',
    biosUrl: settings.biosUrl || '',
    platforms: Array.isArray(settings.platforms) ? settings.platforms : [],
    platformBadgeSize: Number(settings.platformBadgeSize) || 40,
  };
  // do not overwrite existing site values with blanks
  if (!fields.telegramId) delete fields.telegramId;
  if (!fields.baleId) delete fields.baleId;
  if (!fields.instagramId) delete fields.instagramId;
  if (!fields.youtubeId) delete fields.youtubeId;
  if (!fields.aparatId) delete fields.aparatId;
  if (!fields.biosUrl) delete fields.biosUrl;
  return fields;
}

export function gamePayload(job) {
  const asset = (name) => (job.assets || []).find((item) => item.name === name)?.url || null;
  const manifestAsset = (job.assets || []).find((item) => /obb\.manifest\.json$/i.test(item.name || ''));
  const obbAsset = (job.assets || []).find((item) => /\.obb$/i.test(item.name || ''));
  const absolute = (url) => (typeof url === 'string' && /^https?:\/\//i.test(url.trim())) ? url.trim() : '';
  // Released chunked games always publish obb.manifest.json next to the chunks.
  const releaseManifest = /\/releases\/tag\//.test(job.releaseUrl || '')
    ? String(job.releaseUrl).replace('/releases/tag/', '/releases/download/') + '/obb.manifest.json'
    : '';
  return {
    slug: job.slug,
    name: job.name,
    nameFa: job.nameFa || '',
    description: job.description || '',
    genre: job.genre || '',
    year: job.year || '',
    platform: job.platform || 'PS1',
    encrypted: Boolean(job.encrypt),
    appLock: true,
    coverUrl: job.coverUrl || asset('cover.jpg'),
    trailerUrl: job.trailerUrl || '',
    bazaarUrl: job.bazaarUrl || '',
    manualDataUrl: job.manualDataUrl || '',
    updateUrl: job.updateUrl || '',
    updateVersion: job.updateVersion || '',
    updateForce: Boolean(job.updateForce),
    apkUrl: job.apkUrl || '',
    // The site worker proxies this value on /data/<slug>. It must be an absolute
    // URL: a panel-local /api path cannot be fetched from Cloudflare.
    obbUrl: absolute(job.dataUrl)
      || absolute(manifestAsset && manifestAsset.url)
      || absolute(obbAsset && obbAsset.url)
      || absolute(releaseManifest)
      || absolute(job.obbUrl) || '',
    releaseUrl: job.releaseUrl || '',
    packageName: job.packageName,
    versionCode: job.versionCode,
    status: job.status,
    published: job.status === 'released',
  };
}

export async function pushGame(job) {
  const settings = getSiteSettings();
  if (!settings.syncUrl || !settings.token) {
    return { ok: false, skipped: true, reason: 'SITE_SYNC_URL یا SITE_SYNC_TOKEN تنظیم نشده است' };
  }
  try {
    const response = await fetch(endpoint(settings.syncUrl, '/api/ingest'), {
      method: 'POST',
      headers: headers(settings),
      body: JSON.stringify({ ...gamePayload(job), ...siteFields(settings) }),
    });
    const text = await response.text();
    if (!response.ok) throw new Error(`HTTP ${response.status}: ${text.slice(0, 200)}`);
    addLog(job.slug, 'info', 'متادیتای بازی به سایت ارسال شد');
    return { ok: true };
  } catch (error) {
    const message = String(error && error.message ? error.message : error);
    addLog(job.slug, 'warn', `همگامسازی با سایت ناموفق بود: ${message}`);
    return { ok: false, error: message };
  }
}

export async function deleteGameFromSite(slug) {
  const settings = getSiteSettings();
  if (!settings.syncUrl || !settings.token) {
    return { ok: false, skipped: true, reason: 'تنظیمات سایت کامل نیست' };
  }
  try {
    const response = await fetch(endpoint(settings.syncUrl, '/api/ingest/delete'), {
      method: 'POST',
      headers: headers(settings),
      body: JSON.stringify({ slug }),
    });
    const text = await response.text();
    if (!response.ok) throw new Error(`HTTP ${response.status}: ${text.slice(0, 200)}`);
    return { ok: true };
  } catch (error) {
    return { ok: false, error: String(error && error.message ? error.message : error) };
  }
}

export async function pushSettings() {  const settings = getSiteSettings();
  if (!settings.syncUrl || !settings.token) {
    return { ok: false, skipped: true, reason: 'SITE_SYNC_URL یا SITE_SYNC_TOKEN تنظیم نشده است' };
  }
  try {
    const response = await fetch(endpoint(settings.syncUrl, '/api/settings'), {
      method: 'POST',
      headers: headers(settings),
      body: JSON.stringify(siteFields(settings)),
    });
    const text = await response.text();
    if (!response.ok) throw new Error(`HTTP ${response.status}: ${text.slice(0, 200)}`);
    return { ok: true };
  } catch (error) {
    return { ok: false, error: String(error && error.message ? error.message : error) };
  }
}

export async function syncAll(jobs) {
  const results = [];
  for (const job of jobs) results.push({ slug: job.slug, ...await pushGame(job) });
  results.push({ slug: '__settings__', ...await pushSettings() });
  return results;
}

