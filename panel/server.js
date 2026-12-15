import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { pipeline } from 'node:stream/promises';
import { config, publicConfig, githubReady } from './config.js';
import { MultipartParser } from './multipart.js';
import { allJobs, getJob, createJob, updateJob, jobDir, removeJob, addLog } from './jobs.js';
import { prepareJob, publishExisting, rebuildJob, refreshJob, obbFileName, syncCoverToRelease, scheduleReleaseRefresh } from './builder.js';
import { renderIndex, renderJob } from './views.js';
import { getSiteSettings, updateSiteSettings } from './site-settings.js';
import { pushGame, pushSettings, syncAll, deleteGameFromSite } from './site-sync.js';
import { getRelease, deleteRelease, deleteTag } from './github.js';
import { startUpload, writePart, readManifest, completeUpload, sessionDir, partsDir, uploadStatus } from './chunked-uploads.js';

const MAX_FILE_BYTES = 2 * 1024 * 1024 * 1024; // GitHub release asset limit

function siteEndpoint(base, route) {
  const text = String(base || '').trim();
  if (!text) return '';
  try {
    return new URL(text).origin + route;
  } catch {
    return text.replace(/\/$/, '') + route;
  }
}

function sendJson(res, status, data) {
  const body = JSON.stringify(data, null, 2);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

async function readRawBody(req, max) {
  const chunks = []; let total = 0;
  for await (const chunk of req) { total += chunk.length; if (max && total > max) throw new Error('chunk too large'); chunks.push(chunk); }
  return Buffer.concat(chunks);
}

async function readJsonBody(req) {
  const chunks = [];
  for await (const chunk of req) chunks.push(chunk);
  const text = Buffer.concat(chunks).toString('utf8').trim();
  if (!text) return {};
  const parsed = JSON.parse(text);
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('بدنهٔ JSON معتبر نیست');
  return parsed;
}

function sendHtml(res, status, html) {
  res.writeHead(status, {
    'Content-Type': 'text/html; charset=utf-8',
    'Content-Length': Buffer.byteLength(html),
    'Cache-Control': 'no-store',
  });
  res.end(html);
}

function sendStatic(res, filePath) {
  const ext = path.extname(filePath).toLowerCase();
  const types = {
    '.css': 'text/css; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.svg': 'image/svg+xml',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.webp': 'image/webp',
    '.html': 'text/html; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.txt': 'text/plain; charset=utf-8',
  };
  try {
    const body = fs.readFileSync(filePath);
    res.writeHead(200, { 'Content-Type': types[ext] || 'application/octet-stream' });
    res.end(body);
  } catch {
    res.writeHead(404);
    res.end('Not found');
  }
}

function safeName(name) {
  return path.basename(String(name || ''))
    .replace(/[^\w.\-\u0600-\u06FF ]+/g, '_')
    .replace(/\s+/g, '_')
    .slice(0, 180) || 'file';
}

const persianMap = {
  'ا': 'a', 'آ': 'a', 'أ': 'a', 'ب': 'b', 'پ': 'p', 'ت': 't', 'ث': 's',
  'ج': 'j', 'چ': 'ch', 'ح': 'h', 'خ': 'kh', 'د': 'd', 'ذ': 'z', 'ر': 'r',
  'ز': 'z', 'ژ': 'zh', 'س': 's', 'ش': 'sh', 'ص': 's', 'ض': 'z', 'ط': 't',
  'ظ': 'z', 'ع': 'a', 'غ': 'gh', 'ف': 'f', 'ق': 'g', 'ک': 'k', 'ك': 'k',
  'گ': 'g', 'ل': 'l', 'م': 'm', 'ن': 'n', 'و': 'v', 'ه': 'h', 'ی': 'y',
  'ي': 'y', 'ۀ': 'e', 'ة': 'e',
};

export function makeSlug(text) {
  let latin = '';
  for (const ch of String(text || '')) {
    if (persianMap[ch]) latin += persianMap[ch];
    else latin += ch;
  }
  let slug = latin
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 40)
    .replace(/_+$/g, '');
  if (!slug) slug = 'game';
  if (/^[0-9]/.test(slug)) slug = 'g_' + slug;
  return slug;
}

async function handleJobFromChunked(req, res) {
  const body = await readJsonBody(req);
  const id = body.id;
  if (!id) return sendJson(res, 400, { error: 'id ناموجود' });
  const name = (body.name || '').trim();
  if (!name) return sendJson(res, 400, { error: 'نام بازی الزامی است' });

  // مطمئن شو chunked upload کامل + تأیید شده
  let done;
  try { done = await completeUpload(id); } catch (e) { return sendJson(res, 400, { error: 'chunked upload کامل/تأیید نشده: ' + e.message }); }

  const m = done.manifest;
  const binSrc = done.merged;
  const binName = safeName(m.name || 'game.bin');
  const binExt = path.extname(binName).toLowerCase();
  if (binExt !== '.bin' && binExt !== '.img') return sendJson(res, 400, { error: 'فایل بازی باید .bin یا .img باشد' });

  const slug = makeSlug(body.slug || name);
  const packageName = `${config.basePackage}.${slug}`;
  const versionCode = config.versionCode;
  const releaseTag = `ps1-${slug}-v${versionCode}`;

  const target = jobDir(slug);
  fs.mkdirSync(target, { recursive: true });
  const stored = {};

  // BIN
  const binDest = path.join(target, binName);
  fs.copyFileSync(binSrc, binDest);
  stored.bin = { path: binDest, name: binName, size: fs.statSync(binDest).size, contentType: 'application/octet-stream' };

  // CUE: body.cueText یا body.cuePath یا body.cueName
  let cueName = safeName(body.cueName || (binName.replace(/\.(bin|img)$/i, '') + '.cue'));
  if (path.extname(cueName).toLowerCase() !== '.cue') cueName = cueName + '.cue';
  const cueDest = path.join(target, cueName);
  if (body.cuePath) {
    if (!fs.existsSync(body.cuePath)) return sendJson(res, 400, { error: 'cuePath ناموجود' });
    fs.copyFileSync(body.cuePath, cueDest);
  } else if (typeof body.cueText === 'string') {
    fs.writeFileSync(cueDest, body.cueText, 'utf8');
  } else {
    // CUE پیش‌فرض
    const track = `FILE "${binName}" BINARY\r\n  TRACK 01 MODE2/2352\r\n    INDEX 01 00:00:00\r\n`;
    fs.writeFileSync(cueDest, track, 'utf8');
  }
  stored.cue = { path: cueDest, name: cueName, size: fs.statSync(cueDest).size, contentType: 'application/x-cue' };

  // cover اختیاری
  if (body.coverPath && fs.existsSync(body.coverPath)) {
    const covName = safeName(path.basename(body.coverPath));
    const covDest = path.join(target, covName);
    fs.copyFileSync(body.coverPath, covDest);
    stored.cover = { path: covDest, name: covName, size: fs.statSync(covDest).size, contentType: 'image/*' };
  }

  const job = createJob({
    slug, name, nameFa: body.nameFa || '', packageName, versionCode, releaseTag,
    description: body.description || '',
    genre: body.genre || '',
    year: body.year || '',
    platform: body.platform || 'PS1',
    appLock: true,
    // OBB lock is mandatory; ignore any false value from the client.
    encrypt: true,
    trailerUrl: body.trailerUrl || '',
    bazaarUrl: body.bazaarUrl || '',
    manualDataUrl: body.manualDataUrl || '',
    updateUrl: body.updateUrl || '',
    updateVersion: body.updateVersion || '',
    updateForce: Boolean(body.updateForce),
    dataUrl: body.dataUrl || '',
    coverUrl: body.coverUrl || '',
    files: stored,
    obbName: obbFileName({ versionCode, packageName }),
  });

  // chunked upload session را در job ثبت کن
  updateJob(slug, {
    uploadChunked: {
      id,
      totalChunks: m.totalChunks,
      chunkSize: m.chunkSize,
      size: m.size,
      sha256: m.sha256,
      sourceName: m.name,
      merged: binSrc,
    },
  });

  if (stored.bin && stored.cue) void prepareJob(slug);
  return sendJson(res, 201, getJob(slug));
}

async function handleUpload(req, res) {
  const contentType = req.headers['content-type'] || '';
  const match = contentType.match(/boundary=(?:"([^"]+)"|([^;]+))/i);
  if (!match) return sendJson(res, 400, { error: 'درخواست multipart معتبر نیست' });
  const boundary = (match[1] || match[2]).trim();

  const tmpDir = path.join(config.dataDir, 'tmp', crypto.randomUUID());
  fs.mkdirSync(tmpDir, { recursive: true });

  const fields = {};
  const files = {};
  let current = null;

  const parser = new MultipartParser(boundary, {
    onPart(part) {
      current = { ...part, chunks: [], size: 0, fd: null };
      if (part.filename) {
        const outPath = path.join(tmpDir, crypto.randomUUID() + '-' + safeName(part.filename));
        current.fd = fs.openSync(outPath, 'w');
        current.outPath = outPath;
      }
    },
    onData(buffer) {
      if (!current) return;
      current.size += buffer.length;
      if (current.size > MAX_FILE_BYTES) throw new Error('حجم فایل بیش از 2GB است');
      if (current.fd !== null) fs.writeSync(current.fd, buffer);
      else current.chunks.push(buffer);
    },
    onEnd() {
      if (!current) return;
      if (current.fd !== null) {
        fs.closeSync(current.fd);
        files[current.name] = {
          path: current.outPath,
          name: current.filename,
          size: current.size,
          contentType: current.contentType,
        };
      } else {
        fields[current.name] = Buffer.concat(current.chunks).toString('utf8').trim();
      }
      current = null;
    },
  });

  try {
    await pipeline(req, parser);
  } catch (error) {
    if (current && current.fd !== null) {
      try { fs.closeSync(current.fd); } catch { /* already closed */ }
    }
    fs.rmSync(tmpDir, { recursive: true, force: true });
    return sendJson(res, 400, { error: `خطا در دریافت فایل: ${error.message}` });
  }

  const name = (fields.name || '').trim();
  const bin = files.bin;
  const cue = files.cue;
  const cover = files.cover || files.image || files.cover_image;

  if (!name) {
    fs.rmSync(tmpDir, { recursive: true, force: true });
    return sendJson(res, 400, { error: 'نام بازی الزامی است' });
  }
  // فایل‌های دیسک اختیاری هستند؛ اگر نباشند، بازی فقط به‌عنوان اپ ساخته می‌شود
  // و بعداً از صفحهٔ جزئیات بازی می‌توان فایل‌ها را آپلود کرد.
  if (bin) {
    const binExt = path.extname(bin.name).toLowerCase();
    if (binExt !== '.bin' && binExt !== '.img') {
      fs.rmSync(tmpDir, { recursive: true, force: true });
      return sendJson(res, 400, { error: 'فایل دیسک باید postfix .bin یا .img داشته باشد' });
    }
  }
  if (cue) {
    const cueExt = path.extname(cue.name).toLowerCase();
    if (cueExt !== '.cue') {
      fs.rmSync(tmpDir, { recursive: true, force: true });
      return sendJson(res, 400, { error: 'فایل مشخصات دیسک باید .cue باشد' });
    }
  }
  if ((bin && !cue) || (!bin && cue)) {
    fs.rmSync(tmpDir, { recursive: true, force: true });
    return sendJson(res, 400, { error: 'فایل bin و cue باید هر دو یا هیچ‌کدام آپلود شوند' });
  }

  const slug = makeSlug(fields.slug || name);
  const packageName = `${config.basePackage}.${slug}`;
  const versionCode = config.versionCode;
  const releaseTag = `ps1-${slug}-v${versionCode}`;

  const target = jobDir(slug);
  fs.mkdirSync(target, { recursive: true });
  const stored = {};
  for (const [key, file] of Object.entries({ ...(bin ? { bin } : {}), ...(cue ? { cue } : {}), ...(cover ? { cover } : {}) })) {
    const dest = path.join(target, safeName(file.name));
    fs.renameSync(file.path, dest);
    stored[key] = { path: dest, name: safeName(file.name), size: file.size, contentType: file.contentType };
  }
  fs.rmSync(tmpDir, { recursive: true, force: true });

  const job = createJob({
    slug, name, nameFa: fields.nameFa || '', packageName, versionCode, releaseTag,
    description: fields.description || '',
    genre: fields.genre || '',
    year: fields.year || '',
    platform: fields.platform || 'PS1',
    appLock: true,
    // OBB lock is mandatory; the checkbox is informational only.
    encrypt: true,
    trailerUrl: fields.trailer || fields.trailerUrl || '',
    bazaarUrl: fields.bazaar || fields.bazaarUrl || '',
    manualDataUrl: fields.manualDataUrl || fields.manualData || '',
    updateUrl: fields.updateUrl || '',
    updateVersion: fields.updateVersion || '',
    updateForce: Boolean(fields.updateForce),
    dataUrl: fields.dataUrl || fields.data || '',
    coverUrl: fields.coverUrl || fields.cover || '',
    files: stored,
    obbName: obbFileName({ versionCode, packageName }),
  });

  if (stored.bin && stored.cue) void prepareJob(slug);
  return sendJson(res, 201, job);
}

async function handleEdit(req, res, slug) {
  const job = getJob(slug);
  if (!job) return sendJson(res, 404, { error: 'چنین کاری وجود ندارد' });

  const contentType = req.headers['content-type'] || '';
  const match = contentType.match(/boundary=(?:"([^"]+)"|([^;]+))/i);
  if (!match) return sendJson(res, 400, { error: 'درخواست multipart معتبر نیست' });
  const boundary = (match[1] || match[2]).trim();

  const tmpDir = path.join(config.dataDir, 'tmp', crypto.randomUUID());
  fs.mkdirSync(tmpDir, { recursive: true });
  const fields = {};
  const files = {};
  let current = null;
  const parser = new MultipartParser(boundary, {
    onPart(part) { current = { ...part, chunks: [], size: 0, fd: null }; if (part.filename) { const outPath = path.join(tmpDir, crypto.randomUUID() + '-' + safeName(part.filename)); current.fd = fs.openSync(outPath, 'w'); current.outPath = outPath; } },
    onData(buffer) {
      if (!current) return;
      current.size += buffer.length;
      if (current.size > MAX_FILE_BYTES) throw new Error('حجم فایل بیش از 2GB است');
      if (current.fd !== null) fs.writeSync(current.fd, buffer);
      else current.chunks.push(buffer);
    },
    onEnd() {
      if (!current) return;
      if (current.fd !== null) {
        fs.closeSync(current.fd);
        files[current.name] = { path: current.outPath, name: current.filename, size: current.size, contentType: current.contentType };
      } else {
        fields[current.name] = Buffer.concat(current.chunks).toString('utf8').trim();
      }
      current = null;
    },
  });

  try {
    await pipeline(req, parser);
  } catch (error) {
    if (current && current.fd !== null) try { fs.closeSync(current.fd); } catch {}
    fs.rmSync(tmpDir, { recursive: true, force: true });
    return sendJson(res, 400, { error: `خطا در دریافت فایل: ${error.message}` });
  }

  const target = jobDir(slug);
  fs.mkdirSync(target, { recursive: true });
  const stored = { ...job.files };

  for (const key of ['bin', 'cue', 'cover']) {
    const file = files[key] || files.image || (key === 'cover' ? files.cover_image : null);
    if (!file) continue;
    const dest = path.join(target, safeName(file.name));
    fs.renameSync(file.path, dest);
    stored[key] = { path: dest, name: safeName(file.name), size: file.size, contentType: file.contentType };
  }
  fs.rmSync(tmpDir, { recursive: true, force: true });

  const patch = {};
  if (fields.name) patch.name = fields.name.trim();
  if (fields.nameFa !== undefined) patch.nameFa = fields.nameFa.trim();
  if (fields.description !== undefined) patch.description = fields.description;
  if (fields.genre !== undefined) patch.genre = fields.genre;
  if (fields.year !== undefined) patch.year = fields.year;
  if (fields.platform !== undefined) patch.platform = fields.platform || 'PS1';
  if (fields.trailer !== undefined || fields.trailerUrl !== undefined) patch.trailerUrl = fields.trailer || fields.trailerUrl || '';
  if (fields.bazaar !== undefined || fields.bazaarUrl !== undefined) patch.bazaarUrl = fields.bazaar || fields.bazaarUrl || '';
  if (fields.manualDataUrl !== undefined || fields.manualData !== undefined) patch.manualDataUrl = fields.manualDataUrl || fields.manualData || '';
  if (fields.updateUrl !== undefined) patch.updateUrl = fields.updateUrl || '';
  if (fields.updateVersion !== undefined) patch.updateVersion = fields.updateVersion || '';
  if (fields.updateForce !== undefined) patch.updateForce = Boolean(fields.updateForce);
  if (fields.dataUrl !== undefined || fields.data !== undefined) patch.dataUrl = fields.dataUrl || fields.data || '';
  if (fields.coverUrl !== undefined || fields.cover !== undefined) patch.coverUrl = fields.coverUrl || fields.cover || '';
  if (fields.lock !== undefined || fields.appLock !== undefined) {
    // App lock is always enforced, regardless of what the form sends.
    patch.appLock = true;
  }
  if (fields.encrypt !== undefined) {
    // The OBB lock is always enforced, regardless of what the form sends.
    patch.encrypt = true;
  }
  patch.files = stored;

  const updated = updateJob(slug, patch, { level: 'info', message: 'اطلاعات بازی ویرایش شد' });
  const coverUrl = String(fields.coverUrl || fields.cover || '').trim();
  const coverChanged = Boolean(files.cover) || Boolean(coverUrl);
  if (coverChanged && githubReady()) {
    try {
      // هر کاوری که در پنل ثبت شود، بلافاصله روی ریلیز GitHub هم می‌نشیند.
      await syncCoverToRelease(slug, { preferUrl: !files.cover && Boolean(coverUrl) });
    } catch (error) {
      addLog(slug, 'error', `آپلود کاور روی ریلیز انجام نشد: ${error.message}`);
    }
  }
  // تغییر نام/توضیح باید بدون نیاز به بیلد هم روی سایت دیده شود.
  void pushGame(getJob(slug) || updated);
  return sendJson(res, 200, getJob(slug) || updated);
}

function releaseTagFromUrl(url) {
  const match = String(url || '').match(/\/releases\/tag\/([^/?#]+)/);
  return match ? decodeURIComponent(match[1]) : '';
}

function safeInside(root, name) {
  const r = path.resolve(root);
  const p = path.resolve(root, name);
  return (p === r || p.startsWith(r + path.sep)) ? p : null;
}

function deleteJobFile(slug, body) {
  const job = getJob(slug);
  if (!job) { const e = new Error('not found'); e.http = 404; throw e; }
  const type = body.type;
  const dir = jobDir(slug);
  const removed = [];

  const rmFile = (p) => { try { if (p && fs.existsSync(p) && safeInside(dir, path.basename(p)) || safeInside(dir, p) || safeInside(config.dataDir, p)) { fs.rmSync(p, { recursive: true, force: true }); removed.push(p); } } catch {} };

  if (type === 'bin' || type === 'cue' || type === 'cover') {
    const f = job.files && job.files[type];
    if (f && f.path) { try { fs.rmSync(f.path, { force: true }); removed.push(f.path); } catch {} }
    const files = { ...(job.files || {}) }; files[type] = null;
    updateJob(slug, { files });
  } else if (type === 'obb') {
    const obb = path.join(dir, job.obbName || '');
    try { fs.rmSync(obb, { force: true }); removed.push(obb); } catch {}
    try { fs.rmSync(obb + '.chunks', { recursive: true, force: true }); removed.push(obb + '.chunks'); } catch {}
    updateJob(slug, { obbUrl: null, assets: [], obbChunked: null, obbName: job.obbName });
  } else if (type === 'obb-chunks') {
    const obb = path.join(dir, job.obbName || '');
    try { fs.rmSync(obb + '.chunks', { recursive: true, force: true }); removed.push(obb + '.chunks'); } catch {}
    updateJob(slug, { obbChunked: null });
  } else if (type === 'obb-chunk') {
    const obb = path.join(dir, job.obbName || '');
    const name = String(body.name || '');
    if (!name || name.includes('..') || name.includes('/') || name.includes('\\')) throw new Error('نام chunk نامعتبر');
    const p = safeInside(obb + '.chunks', name);
    if (p) { try { fs.rmSync(p, { force: true }); removed.push(p); } catch {} }
    const oc = job.obbChunked || null;
    if (oc && Array.isArray(oc)) {} // noop
    updateJob(slug, { obbChunked: null }); // تأیید ناقص؛ مانیفست دیگر قابل‌اعتماد نیست
  } else if (type === 'asset') {
    const name = body.name || '';
    const assets = (job.assets || []).filter((a) => a && a.name !== name);
    updateJob(slug, { assets });
  } else if (type === 'upload') {
    const id = body.id || (job.uploadChunked && job.uploadChunked.id);
    if (id && !String(id).includes('..')) { const p = safeInside(config.dataDir, path.join('uploads', String(id))); if (p) { try { fs.rmSync(p, { recursive: true, force: true }); removed.push(p); } catch {} } }
    updateJob(slug, { uploadChunked: null });
  } else if (type === 'log') {
    updateJob(slug, { log: [] });
  } else {
    throw new Error('نوع فایل نامعتبر');
  }

  return { ok: true, slug, type, removed, job: getJob(slug) };
}

async function handleDelete(res, slug) {
  const job = getJob(slug);
  if (!job) return sendJson(res, 404, { error: 'چنین بازی‌ای وجود ندارد' });

  const result = { ok: true, slug, release: 'skipped', tag: 'skipped', site: 'skipped' };
  const tag = job.releaseTag || releaseTagFromUrl(job.releaseUrl);

  if (githubReady()) {
    try {
      const release = tag ? await getRelease(tag) : null;
      if (release && release.id) {
        await deleteRelease(release.id);
        result.release = 'deleted';
      } else {
        result.release = 'not_found';
      }
    } catch (error) {
      const status = error && error.status;
      if (status === 404) result.release = 'not_found';
      else return sendJson(res, 502, { error: `حذف ریلیز GitHub ناموفق بود: ${error.message}` });
    }
    try {
      result.tag = (await deleteTag(tag)) ? 'deleted' : 'not_found';
    } catch (error) {
      return sendJson(res, 502, { error: `حذف تگ GitHub ناموفق بود: ${error.message}` });
    }
  }

  const siteResult = await deleteGameFromSite(slug);
  result.site = siteResult.ok ? 'deleted' : (siteResult.skipped ? 'skipped' : `failed: ${siteResult.error}`);

  removeJob(slug);
  return sendJson(res, 200, result);
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host || 'localhost'}`);
  const pathname = decodeURIComponent(url.pathname);

  try {
    if (req.method === 'GET' && pathname === '/') {
      return sendHtml(res, 200, renderIndex(allJobs(), { ...publicConfig(), site: getSiteSettings() }));
    }
    if (req.method === 'GET' && pathname.startsWith('/jobs/')) {
      const slug = pathname.slice('/jobs/'.length);
      const job = getJob(slug);
      if (!job) {
        res.writeHead(404);
        return res.end('Not found');
      }
      return sendHtml(res, 200, renderJob(job, { ...publicConfig(), site: getSiteSettings() }));
    }
    if (req.method === 'GET' && pathname.startsWith('/static/')) {
      const rel = pathname.slice('/static/'.length).replace(/[^a-zA-Z0-9_/.-]/g, '');
      return sendStatic(res, path.join(import.meta.dirname, 'public', rel));
    }
    if (req.method === 'GET' && pathname === '/health') {
      return sendJson(res, 200, { ok: true, github: githubReady(), jobs: allJobs().length });
    }
    if (req.method === 'GET' && pathname === '/admin-sso') {
      const settings = getSiteSettings();
      if (!settings.syncUrl || !settings.token) {
        return sendJson(res, 400, { error: 'آدرس و توکن همگام‌سازی سایت تنظیم نشده است' });
      }
      try {
        const response = await fetch(siteEndpoint(settings.syncUrl, '/api/admin-sso'), {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json; charset=utf-8',
            Authorization: `Bearer ${settings.token}`,
            'User-Agent': 'ps1app-panel',
          },
          body: '{}',
        });
        const data = await response.json().catch(() => ({}));
        if (!response.ok || !data.url) throw new Error(data.error || `HTTP ${response.status}`);
        res.writeHead(303, { Location: data.url });
        return res.end();
      } catch (error) {
        return sendJson(res, 502, { error: `ورود خودکار به پنل ادمین ناموفق بود: ${error.message}` });
      }
    }
    if (req.method === 'GET' && pathname === '/api/site/settings') {
      return sendJson(res, 200, getSiteSettings());
    }
    if (req.method === 'POST' && pathname === '/api/site/settings') {
      const patch = await readJsonBody(req);
      const settings = updateSiteSettings(patch);
      const result = await pushSettings();
      return sendJson(res, 200, { settings, site: result });
    }
    if (req.method === 'POST' && pathname === '/api/site/sync') {
      return sendJson(res, 200, { results: await syncAll(allJobs()) });
    }
    if (req.method === 'GET' && pathname === '/api/config') {
      return sendJson(res, 200, publicConfig());
    }
    if (req.method === 'GET' && pathname === '/api/jobs') {
      return sendJson(res, 200, allJobs());
    }
    if (req.method === 'POST' && pathname === '/api/jobs/bulk') {
      const body = await readJsonBody(req);
      const slugs = Array.isArray(body.slugs) ? body.slugs : [];
      const action = String(body.action || '');
      for (const slug of slugs) {
        if (!getJob(slug)) continue;
        // Both locks are hard invariants in every bulk operation, including rebuilds.
        updateJob(slug, { appLock: true, encrypt: true });
        if (action === 'lock') updateJob(slug, { appLock: true }, { level: 'info', message: 'قفل بازار به صورت گروهی فعال شد' });
        else if (action === 'unlock') updateJob(slug, { appLock: true }, { level: 'info', message: 'قفل بازار همیشه فعال است و خاموش نمی‌شود' });
        else if (action === 'platform' && body.value) updateJob(slug, { platform: body.value }, { level: 'info', message: `پلتفرم گروهی به ${body.value} تغییر یافت` });
        else if (action === 'rebuild') {
          updateJob(slug, { appLock: true }, { level: 'info', message: 'شروع بروزرسانی گروهی APK با قفل برنامهٔ فعال' });
          void rebuildJob(slug);
        }
      }
      return sendJson(res, 200, { ok: true, count: slugs.length });
    }
    if (req.method === 'POST' && pathname === '/api/upload-chunked/start') {
      const body = await readJsonBody(req);
      return sendJson(res, 200, startUpload(body || {}));
    }
    if (req.method === 'POST' && /^\/api\/upload-chunked\/[^/]+\/chunk\/\d+$/.test(pathname)) {
      const parts = pathname.split('/').filter(Boolean); // api,upload-chunked,:id,chunk,:n
      const id = parts[2]; const index = parseInt(parts[4], 10);
      if (!id || id.includes('..')) return sendJson(res, 400, { error: 'id نامعتبر' });
      const buf = await readRawBody(req, MAX_FILE_BYTES);
      const rec = writePart(id, index, buf);
      return sendJson(res, 200, { ok: true, ...rec });
    }
    if (req.method === 'GET' && /^\/api\/upload-chunked\/[^/]+\/status$/.test(pathname)) {
      const id = pathname.split('/').filter(Boolean)[2];
      try { return sendJson(res, 200, uploadStatus(id)); }
      catch (e) { return sendJson(res, 404, { error: e.message }); }
    }
    if (req.method === 'POST' && /^\/api\/upload-chunked\/[^/]+\/complete$/.test(pathname)) {
      const id = pathname.split('/').filter(Boolean)[2];
      try { return sendJson(res, 200, await completeUpload(id)); }
      catch (e) { return sendJson(res, 400, { error: e.message }); }
    }
    if (req.method === 'GET' && /^\/api\/upload-chunked\/[^/]+\/manifest$/.test(pathname)) {
      const id = pathname.split('/').filter(Boolean)[2];
      try {
        const m = readManifest(id);
        const dlFile = path.join(sessionDir(id), 'merged.' + (m.name || 'upload.bin') + '.chunks', 'manifest.json');
        return sendJson(res, 200, fs.existsSync(dlFile) ? JSON.parse(fs.readFileSync(dlFile, 'utf8')) : m);
      } catch (e) { return sendJson(res, 404, { error: e.message }); }
    }
    if (req.method === 'GET' && /^\/api\/upload-chunked\/[^/]+\/download\/[^/]+$/.test(pathname)) {
      const parts = pathname.split('/').filter(Boolean); const id = parts[2]; const name = parts[4];
      if (!name || name.includes('..')) return sendJson(res, 400, { error: 'نام نامعتبر' });
      const m = readManifest(id);
      const file = path.join(sessionDir(id), 'merged.' + (m.name || 'upload.bin') + '.chunks', name);
      if (!fs.existsSync(file)) return sendJson(res, 404, { error: 'chunk موجود نیست' });
      res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': fs.statSync(file).size });
      return fs.createReadStream(file).pipe(res);
    }
    if (req.method === 'POST' && pathname === '/api/jobs-from-chunked') {
      return await handleJobFromChunked(req, res);
    }
    if (req.method === 'POST' && pathname === '/api/jobs') {
      return await handleUpload(req, res);
    }
    if (req.method === 'GET' && pathname.startsWith('/api/jobs/')) {
      const parts = pathname.split('/').filter(Boolean);
      const slug = parts[2];
      const job = getJob(slug);
      if (!job) return sendJson(res, 404, { error: 'not found' });
      if (parts[3] === 'file' && parts[4]) {
        const key = parts[4];
        if (!['bin', 'cue', 'cover'].includes(key)) return sendJson(res, 400, { error: 'نوع فایل نامعتبر' });
        const f = job.files && job.files[key];
        if (!f || !f.path || !fs.existsSync(f.path)) return sendJson(res, 404, { error: 'فایل موجود نیست' });
        res.writeHead(200, { 'Content-Type': f.contentType || 'application/octet-stream', 'Content-Length': fs.statSync(f.path).size, 'Content-Disposition': `attachment; filename="${safeName(f.name || key)}"` });
        return fs.createReadStream(f.path).pipe(res);
      }
      if (parts[3] === 'obb.manifest.json') {
        const file = path.join(jobDir(slug), obbFileName(job) + '.chunks', 'manifest.json');
        if (!fs.existsSync(file)) return sendJson(res, 404, { error: 'manifest هنوز ساخته نشده' });
        const m = JSON.parse(fs.readFileSync(file, 'utf8'));
        m.chunkBaseUrl = `/api/jobs/${slug}/obb.chunks`; // مسیر تکه‌ها برای اپ
        return sendJson(res, 200, m);
      }
      if (parts[3] === 'obb.chunks') {
        const name = parts[4];
        if (!name || name.includes('..') || name.includes('/') || name.includes('\\')) return sendJson(res, 400, { error: 'نام chunk نامعتبر' });
        const file = path.join(jobDir(slug), obbFileName(job) + '.chunks', name);
        if (!fs.existsSync(file)) return sendJson(res, 404, { error: 'chunk موجود نیست' });
        res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': fs.statSync(file).size });
        return fs.createReadStream(file).pipe(res);
      }
      if (parts[3] === 'obb') {
        const file = path.join(jobDir(slug), obbFileName(job));
        if (!fs.existsSync(file)) return sendJson(res, 404, { error: 'OBB هنوز ساخته نشده' });
        res.writeHead(200, {
          'Content-Type': 'application/octet-stream',
          'Content-Length': fs.statSync(file).size,
          'Content-Disposition': `attachment; filename="${obbFileName(job)}"`,
        });
        return fs.createReadStream(file).pipe(res);
      }
      return sendJson(res, 200, job);
    }
    if (req.method === 'POST' && pathname.startsWith('/api/jobs/')) {
      const parts = pathname.split('/').filter(Boolean);
      const slug = parts[2];
      const action = parts[3];
      if (!getJob(slug)) return sendJson(res, 404, { error: 'not found' });
      if (action === 'refresh') return sendJson(res, 200, await refreshJob(slug));
      if (action === 'retry') {
        void prepareJob(slug);
        return sendJson(res, 202, getJob(slug));
      }
      if (action === 'rebuild') {
        void rebuildJob(slug);
        return sendJson(res, 202, getJob(slug));
      }
      if (action === 'edit') {
        return await handleEdit(req, res, slug);
      }
      if (action === 'publish') {
        void publishExisting(slug);
        return sendJson(res, 202, getJob(slug));
      }
      if (action === 'delete-file') {
        const body = await readJsonBody(req);
        return sendJson(res, 200, deleteJobFile(slug, body || {}));
      }
      if (action === 'site') {
        return sendJson(res, 200, await pushGame(getJob(slug)));
      }
      if (action === 'delete') {
        return await handleDelete(res, slug);
      }
    }
    if (req.method === 'GET' && pathname === '/api/download/obb') {
      const slug = url.searchParams.get('slug');
      const job = slug && getJob(slug);
      if (!job) return sendJson(res, 404, { error: 'not found' });
      const file = path.join(jobDir(slug), obbFileName(job));
      if (!fs.existsSync(file)) return sendJson(res, 404, { error: 'OBB موجود نیست' });
      res.writeHead(200, {
        'Content-Type': 'application/octet-stream',
        'Content-Length': fs.statSync(file).size,
        'Content-Disposition': `attachment; filename="${obbFileName(job)}"`,
      });
      return fs.createReadStream(file).pipe(res);
    }

    return sendJson(res, 404, { error: 'not found' });
  } catch (error) {
    console.error(error);
    if (!res.headersSent) return sendJson(res, 500, { error: error.message });
    res.end();
  }
});

server.listen(config.port, config.host, () => {
  console.log(`PS1 panel → http://localhost:${config.port}`);
  console.log(`GitHub: ${githubReady() ? 'configured' : 'not configured (OBB-only mode)'}`);
  // اگر پنل وسط یک بیلد restart شد، پیگیری ریلیز از سر گرفته می‌شود تا
  // نسخه و لینک APK تازه روی سایت منتشر شود.
  for (const job of allJobs()) {
    if (job && ['building', 'preparing'].includes(job.status)) scheduleReleaseRefresh(job.slug);
  }
});
