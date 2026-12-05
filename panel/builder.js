import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawn } from 'node:child_process';
import { config, githubReady } from './config.js';
import { jobDir, getJob, updateJob, addLog } from './jobs.js';
import { createEncryptedObb } from './obb.js';
import { chunkFile, CHUNK_SIZE } from './chunker.js';
import * as gh from './github.js';
import { pushGame } from './site-sync.js';
import { getSiteSettings } from './site-settings.js';

export function obbFileName(job) {
  // نام فایل OBB از شمارهٔ نسخهٔ برنامه جدا است؛ وگرنه با هر بیلد تازه
  // فایل دیتای حجیم «گم» می‌شد و کاربر مجبور به دانلود دوباره می‌شد.
  const saved = String(job.obbName || '').trim();
  if (saved) return saved;
  return `main.${job.versionCode}.${job.packageName}.obb`;
}

/** هر بیلد تازهٔ APK یک نسخهٔ بالاتر می‌گیرد تا نصب روی نسخهٔ قبلی ممکن باشد. */
function bumpAppVersion(job) {
  const previous = Number.parseInt(job.versionCode, 10) || 1;
  const next = previous + 1;
  return updateJob(job.slug, { versionCode: next }, {
    level: 'info',
    message: `نسخهٔ برنامه به ${next} افزایش یافت`,
  }) || job;
}

function releaseBody(job) {
  return [
    `# ${job.name}`,
    '',
    `- پکیج: \`${job.packageName}\``,
    `- نسخه: ${job.versionCode}`,
    '',
    '## نصب',
    '1. فایل APK را نصب کنید.',
    `2. فایل OBB را در مسیر \`Android/obb/${job.packageName}/\` با همان اسم قرار دهید.`,
    '3. بازی را اجرا کنید؛ دادهها خودکار استخراج میشوند.',
    '',
    '> فقط از تصاویری استفاده کنید که حقوق آن‌ها را دارید.',
  ].join('\n');
}

async function ensureRelease(job) {
  let release = await gh.getRelease(job.releaseTag);
  if (!release) {
    release = await gh.createRelease({
      tag: job.releaseTag,
      name: `${job.name} — PS1`,
      body: releaseBody(job),
    });
    addLog(job.slug, 'info', `ریلیز پیشنویس ${job.releaseTag} ساخته شد`);
  } else {
    addLog(job.slug, 'info', `ریلیز موجود ${job.releaseTag} مورد استفاده قرار گرفت`);
  }
  for (const other of await gh.listReleases()) {
    if (other.tag_name === job.releaseTag && other.draft && other.id !== release.id) {
      await gh.deleteRelease(other.id);
      addLog(job.slug, 'info', `پیشنویس تکراری ${other.id} حذف شد`);
    }
  }
  // پارت‌های قبلاً آپلودشده را پاک نکن؛ resume + فقط چیزهای کامل‌نشده را آپلود کن
  return release;
}

const COVER_ASSET_RE = /^cover\.(jpe?g|png|webp|gif|bmp)$/i;

async function resolveCoverSource(job, preferUrl) {
  const local = job.files && job.files.cover && job.files.cover.path;
  const localExists = Boolean(local && fs.existsSync(local));
  const url = String(job.coverUrl || '').trim();

  if (!(preferUrl && url) && localExists) {
    return {
      path: local,
      contentType: (job.files.cover && job.files.cover.contentType) || 'image/jpeg',
      temporary: false,
    };
  }
  if (!url) return null;

  const response = await fetch(url, { redirect: 'follow' });
  if (!response.ok) throw new Error(`دانلود کاور از لینک ناموفق بود (HTTP ${response.status})`);
  const buffer = Buffer.from(await response.arrayBuffer());
  if (!buffer.length) throw new Error('فایل کاور دریافتی خالی است');

  const tmpDir = path.join(config.dataDir, 'tmp');
  fs.mkdirSync(tmpDir, { recursive: true });
  const file = path.join(tmpDir, `cover-${Date.now()}-${Math.random().toString(16).slice(2)}.img`);
  fs.writeFileSync(file, buffer);
  const type = String(response.headers.get('content-type') || '').split(';')[0].trim();
  return {
    path: file,
    contentType: /^image\//i.test(type) ? type : 'image/jpeg',
    temporary: true,
  };
}

/**
 * Guarantees the GitHub release holds exactly one cover asset matching the
 * panel's cover (uploaded file or coverUrl). The build workflow always reads
 * cover.* from the release, so this must run before every APK build.
 */
export async function syncCoverToRelease(slug, options = {}) {
  const job = getJob(slug);
  if (!job) throw new Error('چنین بازی‌ای وجود ندارد');
  if (!githubReady()) throw new Error('GitHub تنظیم نشده است');

  const source = await resolveCoverSource(job, Boolean(options.preferUrl));
  let release = options.release || await gh.getRelease(job.releaseTag);

  if (!source) {
    const existing = (release && release.assets ? release.assets : []).find((asset) => COVER_ASSET_RE.test(asset.name));
    if (existing) return existing;
    throw new Error('کاور بازی تنظیم نشده است؛ یک تصویر کاور آپلود کنید یا «لینک کاور» را پر کنید.');
  }

  try {
    if (!release) release = await ensureRelease(job);
    const previous = (release.assets || []).filter((asset) => COVER_ASSET_RE.test(asset.name));
    for (const asset of previous) await gh.deleteAsset(asset.id);

    const uploaded = await gh.uploadAsset(release, source.path, 'cover.jpg', source.contentType || 'image/jpeg');
    addLog(slug, 'info', previous.length
      ? 'کاور بازی روی ریلیز به‌روزرسانی شد'
      : 'کاور بازی روی ریلیز آپلود شد');
    return uploaded;
  } finally {
    if (source.temporary) {
      try { fs.rmSync(source.path, { force: true }); } catch {}
    }
  }
}

function sha256File(file) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    const stream = fs.createReadStream(file);
    stream.on('data', (data) => hash.update(data));
    stream.on('end', () => resolve(hash.digest('hex')));
    stream.on('error', reject);
  });
}

function manifestSignature(manifest) {
  return JSON.stringify({
    sha256: manifest.sha256 || '',
    size: Number(manifest.size) || 0,
    totalChunks: Number(manifest.totalChunks) || 0,
    chunks: [...(manifest.chunks || [])]
      .sort((a, b) => a.index - b.index)
      .map((c) => [c.index, c.name, c.size, c.sha256]),
  });
}

async function readRemoteManifest(asset) {
  try {
    const res = await fetch(`${asset.browser_download_url}?cb=${Date.now()}`, {
      cache: 'no-store',
      headers: { 'User-Agent': 'ps1app-panel' },
    });
    if (!res.ok) return null;
    return await res.json();
  } catch {
    return null;
  }
}

/**
 * The chunk files and `manifest.json` are only valid for the exact OBB that
 * produced them. If the OBB was rebuilt (same size, different zip timestamps),
 * a leftover manifest would publish hashes that no longer match the bytes and
 * every download would fail with "sha256 chunk غلط" right after the first part.
 */
async function ensureLocalChunks(job, obbPath) {
  const chunkDir = obbPath + '.chunks';
  const manifestPath = path.join(chunkDir, 'manifest.json');
  const obbSize = fs.statSync(obbPath).size;
  let existing = null;
  try { existing = JSON.parse(fs.readFileSync(manifestPath, 'utf8')); } catch {}
  let valid = Boolean(existing) && existing.size === obbSize
    && Array.isArray(existing.chunks) && existing.totalChunks === existing.chunks.length;
  if (valid && existing.sha256) {
    const actual = await sha256File(obbPath);
    if (actual !== existing.sha256) valid = false;
  }
  if (valid) {
    for (const c of existing.chunks) {
      const file = path.join(chunkDir, c.name);
      if (!fs.existsSync(file) || fs.statSync(file).size !== c.size) { valid = false; break; }
    }
  }
  if (!valid) {
    addLog(job.slug, 'info', 'فایل‌های تکه‌ای با OBB فعلی هم‌خوان نبودند؛ دوباره ساخته می‌شوند');
    return chunkFile(obbPath, chunkDir, { chunkSize: CHUNK_SIZE });
  }
  return existing;
}

function assetDigest(asset) {
  return String((asset && asset.digest) || '').replace(/^sha256:/i, '').toLowerCase();
}

async function uploadAssets(job, release, obbPath) {
  const dir = jobDir(job.slug);
  // --- OBB chunked release: ۱۰۰ مگی + obb.manifest.json، نه یک OBB کامل ---
  const chunkDir = obbPath + '.chunks';
  const manifestPath = path.join(chunkDir, 'obb.manifest.json');
  const manifest = await ensureLocalChunks(job, obbPath);
  const sortedChunks = [...(manifest.chunks || [])].sort((a, b) => a.index - b.index);
  const owner = config.github.owner; const repo = config.github.repo; const tag = release.tag_name || job.releaseTag;
  const chunkBaseUrl = `https://github.com/${owner}/${repo}/releases/download/${tag}`;
  manifest.chunkBaseUrl = chunkBaseUrl;
  manifest.obbName = obbFileName(job);
  fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2), 'utf8');

  const existing = new Map((release.assets || []).map((asset) => [asset.name, asset]));
  const assets = new Map((release.assets || []).map((asset) => [asset.name, asset.browser_download_url || asset.url || '']));
  const manifestAsset = existing.get('obb.manifest.json');
  const localManifestHash = await sha256File(manifestPath);
  let manifestNeedsUpload = !manifestAsset || assetDigest(manifestAsset) !== localManifestHash;
  if (manifestAsset && !assetDigest(manifestAsset)) {
    const remote = await readRemoteManifest(manifestAsset);
    manifestNeedsUpload = !remote || manifestSignature(remote) !== manifestSignature(manifest);
  }

  const currentChunkNames = new Set(sortedChunks.map((c) => c.name));
  for (const asset of [...existing.values()]) {
    // پارت‌های یتیم از نسخهٔ قبلی OBB پاک شوند تا دانلودکننده گمراه نشود.
    if (/\.part\d+$/.test(asset.name) && !currentChunkNames.has(asset.name)) {
      await gh.deleteAsset(asset.id);
      existing.delete(asset.name);
      assets.delete(asset.name);
      addLog(job.slug, 'info', `تکهٔ قدیمی ${asset.name} حذف شد`);
    }
  }

  const uploads = [
    { file: manifestPath, name: 'obb.manifest.json', type: 'application/json', force: manifestNeedsUpload },
    { file: path.join(dir, 'meta.json'), name: 'meta.json', type: 'application/json', force: true },
  ];
  // همهٔ chunks مرتب ۱۰۰ مگی آپلود شوند (نه یک OBB کامل)
  for (const c of sortedChunks) {
    const asset = existing.get(c.name);
    const remoteHash = assetDigest(asset);
    const sizeMatches = asset && Number(asset.size) === Number(c.size);
    // اگر GitHub هش دارایی را بدهد، محتوا بایت‌به‌بایت مقایسه می‌شود؛ وگرنه
    // دست‌کم اندازه و هم‌خوانی manifest ملاک است.
    const same = remoteHash ? remoteHash === String(c.sha256 || '').toLowerCase() && sizeMatches
      : sizeMatches && !manifestNeedsUpload;
    uploads.push({ file: path.join(chunkDir, c.name), name: c.name, type: 'application/octet-stream', force: !same });
  }
  // کاور جداگانه و همیشه از طریق syncCoverToRelease آپلود/جایگزین می‌شود.

  for (const item of uploads) {
    const asset = existing.get(item.name);
    if (asset && !item.force) {
      updateJob(job.slug, { publishProgress: { percent: 100, sent: 1, total: 1, file: item.name, skipped: true } });
      addLog(job.slug, 'info', item.name + ' قبلاً آپلود شده؛ رد شو');
      continue;
    }
    if (asset) {
      await gh.deleteAsset(asset.id);
      existing.delete(item.name);
      assets.delete(item.name);
    }
    updateJob(job.slug, { publishProgress: { percent: 0, sent: 0, total: 0, file: item.name } });
    const result = await gh.uploadAsset(release, item.file, item.name, item.type, (percent, sent, total) => {
      updateJob(job.slug, { publishProgress: { percent, sent, total, file: item.name } });
    });
    existing.set(item.name, result);
    assets.set(item.name, result.browser_download_url);
    addLog(job.slug, 'info', `آپلود ${item.name} به GitHub انجام شد`);
  }
  updateJob(job.slug, {
    publishProgress: null,
    obbChunked: {
      manifestUrl: chunkBaseUrl + '/obb.manifest.json',
      chunkBaseUrl,
      totalChunks: sortedChunks.length,
      chunkSize: manifest.chunkSize,
      size: manifest.size,
      sha256: manifest.sha256,
      chunks: sortedChunks.map((c) => ({ ...c, progress: 100, uploaded: c.size, status: 'complete' })),
    },
  });
  return [...assets.entries()].map(([name, url]) => ({ name, url }));
}
/**
 * The per-game Café Bazaar page may be saved in the local panel or only in the
 * site admin. When the local job has no usable link, read it from the live
 * catalog before building so the APK bakes the same link the app receives at
 * runtime. This keeps the download button, rating screen and app lock equal.
 */
function isBazaarHome(raw) {
  const value = String(raw || '').trim().toLowerCase()
    .replace(/^https?:\/\//, '').replace(/\/+$/, '');
  return !value || value === 'cafebazaar.ir' || value === 'www.cafebazaar.ir';
}

async function resolveGameBazaarUrl(job) {
  const local = String(job.bazaarUrl || '').trim();
  if (!isBazaarHome(local)) return local;
  const site = getSiteSettings();
  const base = String(site.syncUrl || site.siteUrl || '').trim().replace(/\/+$/, '');
  if (!base) return local;
  try {
    const response = await fetch(`${base}/api/games`, { headers: { 'User-Agent': 'ps1app-panel' } });
    if (!response.ok) return local;
    const list = await response.json();
    const match = Array.isArray(list) ? list.find((item) => item && item.slug === job.slug) : null;
    const remote = match ? String(match.bazaarUrl || '').trim() : '';
    if (!isBazaarHome(remote)) {
      updateJob(job.slug, { bazaarUrl: remote }, {
        level: 'info',
        message: 'لینک کافه بازار از سایت خوانده و در پنل ذخیره شد',
      });
      return remote;
    }
  } catch (error) {
    addLog(job.slug, 'warn', `دریافت لینک کافه بازار از سایت ناموفق بود: ${error.message}`);
  }
  return local;
}

/**
 * شمارهٔ اجرای تازه‌ساخته‌شده را پیدا می‌کند تا شکست/موفقیت دقیقاً به همان
 * بیلد نسبت داده شود. بدون این، یک اجرای ناموفق در repo همهٔ کارها را
 * به اشتباه «شکست‌خورده» علامت می‌زد.
 */
async function waitForBuildRun(since) {
  for (let i = 0; i < 8; i += 1) {
    try {
      const runs = await gh.listWorkflowRuns();
      const match = runs.find((run) => run.created_at && Date.parse(run.created_at) >= since - 5000);
      if (match) return match.id;
    } catch {
      // شبکهٔ GitHub ممکن است لحظه‌ای در دسترس نباشد؛ دوباره تلاش می‌کنیم.
    }
    await new Promise((resolve) => setTimeout(resolve, 2500));
  }
  return null;
}

async function dispatch(job) {
  const site = getSiteSettings();
  const bazaarUrl = await resolveGameBazaarUrl(job);
  // زمان شروع بیلد ذخیره می‌شود تا فقط APK تازه‌آپلودشده پذیرفته شود،
  // نه فایل قدیمی همان ریلیز که از قبل منتشر شده است.
  const startedAt = Date.now();
  updateJob(job.slug, { buildStartedAt: new Date(startedAt).toISOString(), buildRunId: null });
  await gh.dispatchWorkflow({
    slug: job.slug,
    game_name: job.name,
    game_name_fa: job.nameFa || '',
    game_description: job.description || '',
    package_suffix: job.slug,
    version_code: String(job.versionCode),
    release_tag: job.releaseTag,
    bootstrap_url: site.bootstrapUrl || '',
    site_url: site.siteUrl || '',
    default_bazaar_url: site.defaultBazaarUrl || '',
    game_bazaar_url: bazaarUrl,
    app_lock: 'true',
    data_download_url: 'https://github.com/' + config.github.owner + '/' + config.github.repo + '/releases/download/' + job.releaseTag + '/obb.manifest.json',
  });
  const runId = await waitForBuildRun(startedAt);
  if (runId) updateJob(job.slug, { buildRunId: runId });
  addLog(job.slug, 'info', 'GitHub Actions برای ساخت APK ارسال شد');
  scheduleReleaseRefresh(job.slug);
}

/**
 * GitHub Actions معمولاً چند دقیقه طول می‌کشد. پنل خودش وضعیت را دنبال
 * می‌کند تا نسخهٔ تازه و لینک APK بدون کلیک دستی روی سایت منتشر شود و
 * اپ بتواند بروزرسانی را ببیند.
 */
export function scheduleReleaseRefresh(slug, attempt = 0) {
  setTimeout(async () => {
    const job = getJob(slug);
    if (!job || !['building', 'preparing'].includes(job.status)) return;
    let updated = job;
    try {
      updated = (await refreshJob(slug)) || job;
    } catch (error) {
      addLog(slug, 'warn', `بررسی وضعیت بیلد ناموفق بود: ${error.message}`);
    }
    if (updated && ['building', 'preparing'].includes(updated.status) && attempt < 240) {
      scheduleReleaseRefresh(slug, attempt + 1);
    }
  }, 15000);
}

function runCommand(command, args, cwd, onLine) {
  return new Promise((resolve, reject) => {
    const child = spawn(command, args, { cwd, shell: process.platform === 'win32' });
    let output = '';
    const consume = (chunk) => {
      const text = chunk.toString();
      output += text;
      for (const line of text.split(/\r?\n/)) {
        if (line.trim()) onLine(line.trim());
      }
    };
    child.stdout.on('data', consume);
    child.stderr.on('data', consume);
    child.on('error', reject);
    child.on('close', (code) => {
      if (code === 0) resolve(output);
      else reject(new Error(`دستور ساخت با کد ${code} متوقف شد: ${output.slice(-1500)}`));
    });
  });
}

async function localBuild(job, release, dir) {
  const bazaarUrl = await resolveGameBazaarUrl(job);
  const gradlew = process.platform === 'win32' ? 'gradlew.bat' : './gradlew';
  const gradlewPath = path.join(config.androidDir, gradlew);
  const command = fs.existsSync(gradlewPath) ? gradlewPath : 'gradle';
  await runCommand(command, [
    ':app:assembleRelease',
    `-PgameSlug=${job.slug}`,
    `-PgameName=${job.name}`,
    `-PgameNameFa=${job.nameFa || ''}`,
    `-PgameDescription=${job.description || ''}`,
    `-PpackageSuffix=${job.slug}`,
    `-PversionCode=${job.versionCode}`,
    `-PgameBazaarUrl=${bazaarUrl || ''}`,
  ], config.androidDir, (line) => addLog(job.slug, 'build', line));

  const apkDir = path.join(config.androidDir, 'app', 'build', 'outputs', 'apk', 'release');
  const files = fs.readdirSync(apkDir).filter((f) => f.endsWith('.apk'));
  if (!files.length) throw new Error('فایل APK ساخته نشد');
  const source = path.join(apkDir, files[0]);
  const apkName = `${job.name.replace(/[^\w\u0600-\u06FF-]+/g, '_')}.apk`;
  const target = path.join(dir, apkName);
  fs.copyFileSync(source, target);

  const result = await gh.uploadAsset(release, target, apkName, 'application/vnd.android.package-archive');
  await gh.publishRelease(release.id);
  return {
    apkUrl: result.browser_download_url,
    releaseUrl: release.html_url,
    assets: [{ name: apkName, url: result.browser_download_url }],
  };
}

export async function prepareJob(slug) {
  let job = getJob(slug);
  if (!job) throw new Error('چنین کاری وجود ندارد');
  const dir = jobDir(slug);
  fs.mkdirSync(dir, { recursive: true });
  const obbPath = path.join(dir, obbFileName(job));

  try {
    updateJob(slug, { status: 'preparing', step: 'ساخت فایل OBB', error: null });
    addLog(slug, 'info', 'شروع ساخت OBB');

    const meta = {
      gameName: job.name,
      gameNameFa: job.nameFa || '',
      slug: job.slug,
      packageName: job.packageName,
      versionCode: job.versionCode,
      bin: job.files.bin.name,
      cue: job.files.cue.name,
      cover: job.files.cover ? job.files.cover.name : null,
      obb: obbFileName(job),
      trailerUrl: job.trailerUrl || '',
      bazaarUrl: job.bazaarUrl || '',
      description: job.description || '',
      platform: job.platform || 'پلیاستیشن ۱',
      appLock: true,
      // قفل OBB همیشه فعال است، حتی اگر گزینه‌ای در پنل خاموش شود.
      encrypted: true,
    };
    const metaPath = path.join(dir, 'meta.json');
    fs.writeFileSync(metaPath, JSON.stringify(meta, null, 2), 'utf8');

    // PS1OBB2 container: every payload entry is encrypted and authenticated,
    // and the metadata block itself is encrypted. This is intentionally not a
    // ZIP, so ZArchiver/7-Zip cannot open, list or extract anything.
    const entries = [
      { path: job.files.bin.path, name: job.files.bin.name },
      { path: job.files.cue.path, name: job.files.cue.name },
    ];
    if (job.files.cover) entries.push({ path: job.files.cover.path, name: job.files.cover.name });
    await createEncryptedObb(obbPath, entries, meta);
    addLog(slug, 'info', `OBB ساخته شد (${(fs.statSync(obbPath).size / 1048576).toFixed(1)} MB)`);

    updateJob(slug, {
      obbUrl: `/api/jobs/${slug}/obb`,
      assets: [{ name: obbFileName(job), url: `/api/jobs/${slug}/obb` }],
    });

    // تکه‌تکه ۱۰۰ مگی + manifest برای دانلود تکه‌ای اپ
    const chunkDir = obbPath + '.chunks';
    let obbChunks = null;
    try { obbChunks = await chunkFile(obbPath, chunkDir, { chunkSize: CHUNK_SIZE }); } catch (e) { addLog(slug, 'warn', 'chunk OBB شکست: ' + e.message); }
    if (obbChunks) updateJob(slug, {
      obbChunked: {
        manifestUrl: `/api/jobs/${slug}/obb.manifest.json`,
        chunkBaseUrl: `/api/jobs/${slug}/obb.chunks`,
        totalChunks: obbChunks.totalChunks,
        chunkSize: obbChunks.chunkSize,
        size: obbChunks.size,
        sha256: obbChunks.sha256,
        chunks: [...obbChunks.chunks].sort((a, b) => a.index - b.index).map((c) => ({ ...c, progress: 100, uploaded: c.size, status: 'complete' })),
      },
    });

    if (!githubReady()) {
      updateJob(slug, {
        status: 'prepared',
        step: 'OBB آماده است — GitHub تنظیم نشده',
      }, { level: 'warn', message: 'GITHUB_TOKEN/OWNER/REPO تنظیم نشده؛ فقط فایل OBB محلی ساخته شد' });
      return getJob(slug);
    }

    const release = await ensureRelease(job);
    // کاور باید قبل از ارسال به Actions روی ریلیز باشد؛ وگرنه بیلد با
    // «No cover asset found» شکست می‌خورد.
    const coverAsset = await syncCoverToRelease(slug, { release });
    const uploadedAssets = await uploadAssets(job, release, obbPath);
    const assets = uploadedAssets.filter((asset) => asset.name !== 'cover.jpg');
    if (coverAsset) {
      assets.push({ name: coverAsset.name || 'cover.jpg', url: coverAsset.browser_download_url || coverAsset.url || '' });
    }

    if (config.buildMode === 'local') {
      const built = await localBuild(job, release, dir);
      const released = updateJob(slug, {
        status: 'released',
        step: 'APK و OBB در ریلیز قرار گرفتند',
        releaseUrl: built.releaseUrl,
        apkUrl: built.apkUrl,
        assets: [...assets, ...built.assets],
      }, { level: 'info', message: 'ساخت محلی و انتشار ریلیز کامل شد' });
      void pushGame(released);
    } else {
      await dispatch(job);
      updateJob(slug, {
        status: 'building',
        step: 'در انتظار ساخت توسط GitHub Actions',
        releaseUrl: release.html_url,
        assets,
      });
    }
  } catch (error) {
    updateJob(slug, {
      status: 'failed',
      step: 'خطا در آمادهسازی',
      error: String(error && error.message ? error.message : error),
      publishProgress: null,
    }, { level: 'error', message: String(error && error.message ? error.message : error) });
  }
  return getJob(slug);
}

/**
 * بازسازی APK بدون آپلود مجدد دیتا: meta.json (با تنظیمات جدید مثل قفل بازار)
 * دوباره نوشته میشود و اگر OBB موجود باشد، همان ریلیز به‌روز میشود.
 */
export async function rebuildJob(slug) {
  const job = getJob(slug);
  if (!job) throw new Error('چنین کاری وجود ندارد');
  if (!job.files?.bin || !job.files?.cue) throw new Error('فایل‌های دیسک موجود نیستند');
  if (!githubReady()) throw new Error('GitHub تنظیم نشده است');
  const dir = jobDir(slug);
  fs.mkdirSync(dir, { recursive: true });

  try {
    const versioned = bumpAppVersion(job);
    const release = await ensureRelease(versioned);
    // هر کاوری که در پنل تنظیم شده، قبل از بیلد روی ریلیز می‌نشیند.
    await syncCoverToRelease(slug, { release });
    updateJob(slug, {
      status: 'building',
      step: 'در انتظار ساخت APK توسط GitHub Actions',
      error: null,
      releaseUrl: release.html_url,
    });
    addLog(slug, 'info', 'ارسال بیلد APK بدون آپلود مجدد دیتا');

    if (config.buildMode === 'local') {
      const built = await localBuild(versioned, release, dir);
      const released = updateJob(slug, {
        status: 'released',
        step: 'APK در ریلیز جایگزین شد (دیتا دست‌نخورده)',
        apkUrl: built.apkUrl,
        assets: built.assets,
      }, { level: 'info', message: 'ساخت محلی APK و انتشار انجام شد؛ دیتا دوباره آپلود نشد' });
      void pushGame(released);
    } else {
      await dispatch(versioned);
    }
  } catch (error) {
    const message = String(error && error.message ? error.message : error);
    updateJob(slug, {
      status: 'failed',
      step: 'خطا در ساخت APK',
      error: message,
    }, { level: 'error', message });
  }
  return getJob(slug);
}

/**
 * Publish the already-built OBB to GitHub without rebuilding it.
 * Useful when the OBB exists locally but the release upload failed.
 */
export async function publishExisting(slug) {
  const job = getJob(slug);
  if (!job) throw new Error('چنین کاری وجود ندارد');
  const obbPath = path.join(jobDir(slug), obbFileName(job));
  if (!fs.existsSync(obbPath)) throw new Error('OBB روی دیسک وجود ندارد');
  if (!githubReady()) throw new Error('GitHub تنظیم نشده است');

  try {
    updateJob(slug, {
      status: 'preparing',
      step: 'آپلود OBB موجود به ریلیز',
      error: null,
      publishProgress: { percent: 0, sent: 0, total: 0, file: obbFileName(job) },
    });
    addLog(slug, 'info', 'آپلود مجدد OBB موجود به ریلیز (بدون ساخت مجدد)');
    const release = await ensureRelease(job);
    const coverAsset = await syncCoverToRelease(slug, { release });
    const uploadedAssets = await uploadAssets(job, release, obbPath);
    const assets = uploadedAssets.filter((asset) => asset.name !== 'cover.jpg');
    if (coverAsset) {
      assets.push({ name: coverAsset.name || 'cover.jpg', url: coverAsset.browser_download_url || coverAsset.url || '' });
    }
    await dispatch(job);
    updateJob(slug, {
      status: 'building',
      step: 'در انتظار ساخت توسط GitHub Actions',
      releaseUrl: release.html_url,
      assets,
    }, { level: 'info', message: 'OBB موجود به ریلیز آپلود شد' });
  } catch (error) {
    const message = String(error && error.message ? error.message : error);
    updateJob(slug, {
      status: 'failed',
      step: 'خطا در آپلود مجدد OBB',
      error: message,
      publishProgress: null,
    }, { level: 'error', message });
  }
  return getJob(slug);
}

export async function refreshJob(slug) {
  const job = getJob(slug);
  if (!job || !githubReady() || job.status === 'released') return job;

  try {
    const release = await gh.getRelease(job.releaseTag);
    if (!release) return job;
    if (!release.draft) {
      const startedAt = job.buildStartedAt ? Date.parse(job.buildStartedAt) - 60000 : 0;
      const apk = (release.assets || []).find((a) => {
        if (!a.name.toLowerCase().endsWith('.apk')) return false;
        if (!startedAt) return true;
        const stamp = Date.parse(a.updated_at || a.created_at || 0);
        return Number.isFinite(stamp) && stamp >= startedAt;
      });
      const obb = (release.assets || []).find((a) => a.name.toLowerCase().endsWith('.obb'));
      if (apk) {
        const released = updateJob(slug, {
          status: 'released',
          step: 'ریلیز منتشر شد',
          apkUrl: apk.browser_download_url,
          obbUrl: obb ? obb.browser_download_url : job.obbUrl,
          releaseUrl: release.html_url,
          assets: (release.assets || []).map((a) => ({ name: a.name, url: a.browser_download_url })),
        }, { level: 'info', message: 'ریلیز منتشر شد و APK در دسترس است' });
        void pushGame(released);
        return released;
      }
    }
    const runs = await gh.listWorkflowRuns();
    const ownRun = job.buildRunId ? runs.find((run) => run.id === job.buildRunId) : null;
    if (ownRun && ownRun.status === 'completed' && ownRun.conclusion === 'failure') {
      return updateJob(slug, {
        status: 'failed',
        step: 'ساخت در GitHub Actions شکست خورد',
        error: ` workflow run: ${ownRun.html_url}`,
      }, { level: 'error', message: `ساخت شکست خورد: ${ownRun.html_url}` });
    }
  } catch (error) {
    addLog(slug, 'warn', `بهروزرسانی وضعیت ناموفق: ${error.message}`);
  }
  return getJob(slug);
}
