import fs from 'node:fs';
import path from 'node:path';
import { config } from './config.js';

const storePath = () => path.join(config.dataDir, 'site.json');

function envDefaults() {
  return {
    syncUrl: process.env.SITE_SYNC_URL || '',
    bootstrapUrl: process.env.SITE_BOOTSTRAP_URL || '',
    siteUrl: process.env.SITE_URL || '',
    defaultBazaarUrl: process.env.SITE_BAZAAR_URL || 'https://cafebazaar.ir/',
    siteTitle: process.env.SITE_TITLE || 'farsipsx | بازیهای پلیاستیشن به زبان فارسی',
    telegramId: process.env.SITE_TELEGRAM_ID || '',
    baleId: process.env.SITE_BALE_ID || '',
    instagramId: process.env.SITE_INSTAGRAM_ID || '',
    youtubeId: process.env.SITE_YOUTUBE_ID || '',
    aparatId: process.env.SITE_APARAT_ID || '',
    biosUrl: process.env.SITE_BIOS_URL || '',
    token: process.env.SITE_SYNC_TOKEN || '',
  };
}

function readStored() {
  try {
    const text = fs.readFileSync(storePath(), 'utf8').replace(/^\uFEFF/, '');
    const parsed = JSON.parse(text);
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

export function getSiteSettings() {
  return { ...envDefaults(), ...readStored() };
}

export function updateSiteSettings(patch) {
  const allowed = ['syncUrl', 'bootstrapUrl', 'siteUrl', 'defaultBazaarUrl', 'siteTitle', 'telegramId', 'baleId', 'instagramId', 'youtubeId', 'aparatId', 'biosUrl', 'token'];
  const stored = readStored();
  for (const key of allowed) {
    if (key in patch) stored[key] = String(patch[key] ?? '').trim();
  }
  fs.mkdirSync(config.dataDir, { recursive: true });
  const tmp = storePath() + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(stored, null, 2), 'utf8');
  fs.renameSync(tmp, storePath());
  return getSiteSettings();
}
