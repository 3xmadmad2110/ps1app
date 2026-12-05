import fs from 'node:fs';
import path from 'node:path';
import { config } from './config.js';

const storePath = () => path.join(config.dataDir, 'jobs.json');
let cache = null;

function ensure() {
  fs.mkdirSync(config.dataDir, { recursive: true });
  if (!cache) {
    try {
      cache = JSON.parse(fs.readFileSync(storePath(), 'utf8'));
      if (!Array.isArray(cache)) cache = [];
    } catch {
      cache = [];
    }
    // App lock and OBB lock are mandatory and cannot be disabled for any game.
    let changed = false;
    for (const job of cache) {
      if (job.appLock !== true) { job.appLock = true; changed = true; }
      if (job.encrypt !== true) { job.encrypt = true; changed = true; }
      if (typeof job.nameFa !== 'string') { job.nameFa = ''; changed = true; }
    }
    if (changed) persist();
  }
}

function persist() {
  ensure();
  const tmp = storePath() + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(cache, null, 2), 'utf8');
  fs.renameSync(tmp, storePath());
}

export function allJobs() {
  ensure();
  cache.forEach(repairJobPaths);
  return cache.slice().sort((a, b) => b.createdAt.localeCompare(a.createdAt));
}

export function getJob(slug) {
  ensure();
  const job = cache.find((j) => j.slug === slug) || null;
  if (job) repairJobPaths(job);
  return job;
}

function repairJobPaths(job) {
  if (!job?.files) return;
  for (const key of Object.keys(job.files)) {
    const file = job.files[key];
    if (!file?.name || !file?.path) continue;
    if (fs.existsSync(file.path)) continue;
    const candidate = path.join(jobDir(job.slug), file.name);
    if (fs.existsSync(candidate)) file.path = candidate;
  }
  persist();
}

export function jobDir(slug) {
  return path.join(config.dataDir, 'jobs', slug);
}

export function createJob(data) {
  ensure();
  const now = new Date().toISOString();
  const job = {
    slug: data.slug,
    name: data.name,
    nameFa: data.nameFa || '',
    packageName: data.packageName,
    versionCode: data.versionCode,
    description: data.description || '',
    genre: data.genre || '',
    year: data.year || '',
    platform: data.platform || 'پلیاستیشن ۱',
    appLock: true,
    // OBB lock is mandatory for every job and can never be turned off.
    encrypt: true,
    trailerUrl: data.trailerUrl || '',
    bazaarUrl: data.bazaarUrl || '',
    dataUrl: data.dataUrl || '',
    coverUrl: data.coverUrl || '',
    status: 'uploaded',
    step: 'فایلها دریافت شد',
    error: null,
    files: data.files,
    obbName: data.obbName,
    releaseTag: data.releaseTag,
    releaseUrl: null,
    apkUrl: null,
    obbUrl: null,
    assets: [],
    createdAt: now,
    updatedAt: now,
    log: [{ ts: now, level: 'info', message: 'آپلود کامل شد' }],
  };
  const i = cache.findIndex((j) => j.slug === data.slug);
  if (i >= 0) cache[i] = job;
  else cache.push(job);
  persist();
  return job;
}

export function updateJob(slug, patch, logLine) {
  ensure();
  const job = getJob(slug);
  if (!job) return null;
  Object.assign(job, patch, { updatedAt: new Date().toISOString() });
  // Both locks are hard invariants for every job.
  job.appLock = true;
  job.encrypt = true;
  if (logLine) addLog(slug, logLine.level || 'info', logLine.message);
  persist();
  return job;
}

export function addLog(slug, level, message) {
  ensure();
  const job = getJob(slug);
  if (!job) return;
  job.log.push({ ts: new Date().toISOString(), level, message });
  if (job.log.length > 300) job.log = job.log.slice(-300);
  persist();
}

export function removeJob(slug) {
  ensure();
  const index = cache.findIndex((j) => j.slug === slug);
  if (index < 0) return false;
  cache.splice(index, 1);
  persist();
  fs.rmSync(jobDir(slug), { recursive: true, force: true });
  return true;
}
