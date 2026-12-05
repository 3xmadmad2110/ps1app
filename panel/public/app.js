const basePackage = document.querySelector('.brand small')?.textContent?.trim() || 'com.farsipsx.ps1app';
const nameInput = document.getElementById('game-name');
const slugInput = document.getElementById('game-slug');
const preview = document.getElementById('package-preview');

const faMap = {
  'آ': 'a', 'ا': 'a', 'أ': 'a', 'ب': 'b', 'پ': 'p', 'ت': 't', 'ث': 's', 'ج': 'j', 'چ': 'ch', 'ح': 'h', 'خ': 'kh',
  'د': 'd', 'ذ': 'z', 'ر': 'r', 'ز': 'z', 'ژ': 'zh', 'س': 's', 'ش': 'sh', 'ص': 's', 'ض': 'z', 'ط': 't', 'ظ': 'z',
  'ع': 'a', 'غ': 'gh', 'ف': 'f', 'ق': 'g', 'ک': 'k', 'ك': 'k', 'گ': 'g', 'ل': 'l', 'م': 'm', 'ن': 'n', 'و': 'v',
  'ه': 'h', 'ی': 'y', 'ي': 'y', 'ئ': 'e', 'ة': 'e',
};

function slugify(text) {
  let latin = '';
  for (const ch of text || '') latin += faMap[ch] || ch;
  let slug = latin.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 40).replace(/_+$/g, '');
  if (!slug) slug = 'game';
  if (/^[0-9]/.test(slug)) slug = 'g_' + slug;
  return slug;
}

function refreshPreview() {
  const slug = slugInput?.value?.trim() || slugify(nameInput?.value || '');
  if (preview) preview.textContent = basePackage + '.' + (slug || '…');
}
nameInput?.addEventListener('input', () => { if (!slugInput?.value) refreshPreview(); });
slugInput?.addEventListener('input', refreshPreview);
refreshPreview();

const sizeText = (n) => n > 1073741824 ? `${(n / 1073741824).toFixed(2)} GB`
  : n > 1048576 ? `${(n / 1048576).toFixed(1)} MB`
  : n > 1024 ? `${Math.round(n / 1024)} KB` : `${n} B`;

// ---------- Selected-file chips ----------
const fileFields = [
  ['bin-file', 'دیسک'],
  ['cue-file', 'CUE'],
  ['cover-file', 'کاور'],
];
const summary = document.getElementById('file-summary');

function refreshFileSummary() {
  if (!summary) return;
  const items = fileFields.map(([id, label]) => {
    const input = document.getElementById(id) || document.querySelector(`input[name="${id.replace('-file', '')}"]`);
    const file = input?.files?.[0];
    if (!file) return '';
    return `<span class="file-chip"><b>${label}</b> ${file.name} <em>${sizeText(file.size)}</em></span>`;
  }).filter(Boolean);
  summary.innerHTML = items.length
    ? `<div class="file-chips">${items.join('')}</div>`
    : '<span class="summary-empty">هیچ فایلی انتخاب نشده است</span>';
}

// Highlight drop zones + refresh chips on change/drop
document.querySelectorAll('.file-field').forEach((label) => {
  const input = label.querySelector('input[type=file]');
  ['dragenter', 'dragover'].forEach((event) => label.addEventListener(event, (e) => {
    e.preventDefault(); label.classList.add('dragging');
  }));
  ['dragleave', 'drop'].forEach((event) => label.addEventListener(event, (e) => {
    e.preventDefault(); label.classList.remove('dragging');
  }));
  label.addEventListener('drop', (e) => {
    if (e.dataTransfer.files.length) {
      input.files = e.dataTransfer.files;
      refreshFileSummary();
    }
  });
  input?.addEventListener('change', refreshFileSummary);
});
refreshFileSummary();

// ---------- Upload engine (progress, speed, ETA, cancel, retry) ----------
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
let currentXhr = null;
let currentAborted = false;
let currentChunkedAbort = null;

// توقف پروسهٔ آپلود (XHR multipart + chunked) هم در صفحه اصلی و هم صفحه بازی
function stopUpload(ui) {
  currentAborted = true;
  try { if (currentXhr) currentXhr.abort(); } catch (e) {}
  try { if (currentChunkedAbort) currentChunkedAbort.abort(); } catch (e) {}
  currentChunkedAbort = null;
  if (ui) { ui.setCancelVisible(false); ui.setBusy(false); if (ui.clearError) ui.clearError(); ui.status('پروسهٔ آپلود متوقف شد.'); }
}
window.stopUpload = stopUpload;

function createUiController(prefix, options = {}) {
  const ids = {
    wrap: 'progress-wrap',
    bar: 'progress-bar',
    percent: 'progress-percent',
    label: 'progress-label',
    detail: 'progress-detail',
    status: 'status',
    error: 'error',
    cancel: 'cancel-btn',
    retry: 'retry-btn',
    submit: 'submit-btn',
    ...options.ids,
  };
  const pick = (name) => document.getElementById(prefix + ids[name]);
  const wrap = pick('wrap');
  const bar = pick('bar');
  const percentEl = pick('percent');
  const labelEl = pick('label');
  const detailEl = pick('detail');
  const statusEl = pick('status');
  const errorEl = pick('error');
  const cancelEl = pick('cancel');
  const retryEl = pick('retry');
  const submitEl = pick('submit');

  return {
    statusEl,
    errorEl,
    setBusy(value) {
      if (submitEl) submitEl.disabled = value;
      if (options.onBusy) options.onBusy(value);
    },
    setCancelVisible(value) { if (cancelEl) cancelEl.hidden = !value; },
    setRetryVisible(value) { if (retryEl) retryEl.hidden = !value; },
    setProgress(percent, label, detail) {
      if (!wrap) return;
      wrap.hidden = false;
      const value = Math.max(0, Math.min(100, Math.round(percent)));
      if (bar) {
        bar.style.width = value + '%';
        bar.classList.toggle('done', value === 100);
      }
      if (percentEl) percentEl.textContent = value + '%';
      if (label && labelEl) labelEl.textContent = label;
      if (detail !== undefined && detailEl) detailEl.textContent = detail;
    },
    status(message) { if (statusEl) statusEl.textContent = message; },
    clearError() {
      if (errorEl) { errorEl.hidden = true; errorEl.textContent = ''; }
      this.setRetryVisible(false);
    },
    showError(message, canRetry) {
      if (errorEl) {
        errorEl.hidden = false;
        errorEl.textContent = message;
      }
      if (statusEl) statusEl.textContent = 'آپلود با خطا مواجه شد.';
      this.setRetryVisible(Boolean(canRetry));
      this.setCancelVisible(false);
      this.setBusy(false);
    },
  };
}

function xhrUpload(url, formData, ui) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    currentXhr = xhr;
    currentAborted = false;
    xhr.open('POST', url, true);
    xhr.timeout = 30 * 60 * 1000; // disc images may take a while
    const startedAt = Date.now();

    xhr.upload.addEventListener('progress', (event) => {
      if (!event.lengthComputable) {
        ui.setProgress(0, 'در حال آپلود فایلها…', 'در حال محاسبه حجم…');
        return;
      }
      const elapsed = (Date.now() - startedAt) / 1000;
      const speed = elapsed > 0 ? (event.loaded / elapsed) : 0; // bytes/s
      const speedText = speed > 0 ? (speed / 1048576).toFixed(2) + ' MB/s' : '—';
      const remaining = event.total - event.loaded;
      const eta = speed > 0 ? Math.ceil(remaining / speed) : 0;
      const etaText = eta > 0 ? ' | ETA ' + eta + 's' : '';
      const percent = (event.loaded / event.total) * 100;
      ui.setProgress(percent, 'در حال آپلود فایلها…',
        sizeText(event.loaded) + ' از ' + sizeText(event.total) + ' | ' + speedText + etaText);
    });

    xhr.addEventListener('load', () => {
      currentXhr = null;
      let data = {};
      try { data = JSON.parse(xhr.responseText); } catch { /* ignore */ }
      if (xhr.status >= 200 && xhr.status < 300) return resolve(data);
      const err = new Error(data.error || `خطای سرور (${xhr.status})`);
      err.http = xhr.status;
      reject(err);
    });
    xhr.addEventListener('error', () => { currentXhr = null; reject(new Error('اتصال به سرور پنل قطع شد.')); });
    xhr.addEventListener('timeout', () => { currentXhr = null; reject(new Error('زمان آپلود به پایان رسید.')); });
    xhr.addEventListener('abort', () => {
      currentXhr = null;
      currentAborted = true;
      reject(new Error('آپلود لغو شد.'));
    });
    xhr.send(formData);
  });
}

async function runUpload({ url, formData, ui, onSuccess }) {
  if (ui.submitEl?.disabled) return;
  ui.clearError();
  ui.setBusy(true);
  ui.setCancelVisible(true);
  ui.status('');
  ui.setProgress(0, 'در حال آپلود فایلها…', 'آماده‌سازی…');

  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      if (attempt > 1) {
        ui.setProgress(0, `تلاش مجدد (${attempt} از 3)…`, 'اتصال دوباره برقرار می‌شود…');
        ui.status(`تلاش مجدد ${attempt} از 3…`);
        await sleep(800 * (attempt - 1));
      }
      const data = await xhrUpload(url, formData, ui);
      ui.setCancelVisible(false);
      ui.setProgress(100, 'آپلود کامل شد', 'در حال پردازش…');
      await sleep(500);
      await onSuccess(data);
      return;
    } catch (error) {
      if (currentAborted) {
        ui.setCancelVisible(false);
        ui.setBusy(false);
        ui.status('آپلود لغو شد.');
        return;
      }
      const retryable = !error.http;
      if (retryable && attempt < 3) continue; // auto-retry network errors
      ui.showError(error.message || 'آپلود ناموفق بود.', retryable);
      return;
    }
  }
}

// ---------- Create form ----------
const createForm = document.getElementById('upload-form');
const createUi = createUiController('', { ids: { status: 'upload-status', error: 'upload-error' } });
let lastCreateFormData = null;

async function startCreateUpload(formData) {
  lastCreateFormData = formData;
  await runUpload({
    url: '/api/jobs',
    formData,
    ui: createUi,
    onSuccess: (data) => {
      createUi.status('آپلود به پنل کامل شد · در حال ساخت OBB و ریلیز GitHub…');
      location.href = '/jobs/' + encodeURIComponent(data.slug);
    },
  });
}

async function ensureChunkedUpload() {
  if (typeof window.uploadChunked === 'function') return;
  const code = await (await fetch('/static/chunked-upload.js')).text();
  (0, eval)(code);
}

async function startCreateChunked(formData) {
  await ensureChunkedUpload();
  lastCreateFormData = formData;
  currentChunkedAbort = new AbortController();
  const bin = formData.get('bin');
  const cue = formData.get('cue');
  const cover = formData.get('cover');
  if (!(bin instanceof File) || bin.size === 0) return startCreateUpload(formData);
  await ensureChunkedUpload();

  createUi.setBusy(true); createUi.setCancelVisible(true); createUi.setRetryVisible(false);
  createUi.setProgress(0, 'آپلود تکه‌ای', 'آماده‌سازی...');
  try {
    const totalChunks = Math.max(1, Math.ceil(bin.size / (window.PS1_CHUNK_SIZE || 100 * 1024 * 1024)));
    const result = await window.uploadChunked(bin, {
      signal: currentChunkedAbort ? currentChunkedAbort.signal : null,
      onFile: (i, total, name) => {
        createUi.setProgress((i / total) * 100, 'دریافت فایل ' + i + ' از ' + total, name + ' · ۱۰۰ مگی');
        createUi.status('دریافت فایل ' + i + ' از ' + total + '...');
      },
    });

    const cueText = (cue instanceof File) ? await cue.text() : '';
    const body = {
      id: result.id,
      name: (formData.get('name') || '').trim(),
      nameFa: (formData.get('nameFa') || '').trim(),
      slug: (formData.get('slug') || '').trim(),
      cueText,
      cueName: (cue instanceof File) ? cue.name : (bin.name.replace(/\.(bin|img)$/i, '') + '.cue'),
      appLock: true,
      // OBB lock is always enabled by the server; this value is informational only.
      encrypt: true,
      trailerUrl: formData.get('trailer') || formData.get('trailerUrl') || '',
      bazaarUrl: formData.get('bazaar') || formData.get('bazaarUrl') || '',
      platform: formData.get('platform') || 'PlayStation',
      genre: formData.get('genre') || '',
      year: formData.get('year') || '',
      description: formData.get('description') || '',
    };
    createUi.setProgress(100, 'اسمبل OBB', 'دریافت فایل ' + totalChunks + ' از ' + totalChunks + ' کامل شد؛ در حال ساخت OBB...');

    const res = await fetch('/api/jobs-from-chunked', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), signal: currentChunkedAbort ? currentChunkedAbort.signal : null });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.error || ('خطا ' + res.status));
    createUi.status('بازی ساخته شد؛ در حال ساخت OBB و انتشار...');
    location.href = '/jobs/' + encodeURIComponent(data.slug);
  } catch (err) {
    if (err && err.name === 'AbortError') { createUi.status('پروسهٔ آپلود متوقف شد.'); }
    else { createUi.setRetryVisible(true); if (createUi.errorEl) { createUi.errorEl.hidden = false; createUi.errorEl.textContent = err.message || String(err); } createUi.status('خطا: ' + (err.message || err)); }
  } finally { createUi.setBusy(false); createUi.setCancelVisible(false); currentChunkedAbort = null; }
}

createForm?.addEventListener('submit', (event) => {
  event.preventDefault();
  // حالت تکه‌ای ۱۰۰ مگی وقتی فایل bin انتخاب شده؛ در غیر اینصورت مسیر قبلی multipart
  const fd = new FormData(createForm);
  if (fd.get('bin') instanceof File && fd.get('bin').size > 0) startCreateChunked(fd);
  else startCreateUpload(fd);
});

document.getElementById('retry-btn')?.addEventListener('click', () => {
  if (lastCreateFormData) startCreateUpload(lastCreateFormData);
});

document.getElementById('cancel-btn')?.addEventListener('click', () => stopUpload(createUi));

// ---------- Job edit form (detail page) ----------
const editForm = document.getElementById('edit-form');
const editUi = createUiController('edit-');
let lastEditFormData = null;
let editRebuildPending = false;

async function startEditUpload(formData) {
  lastEditFormData = formData;
  try {
    await runUpload({
      url: editForm.getAttribute('action'),
      formData,
      ui: editUi,
      onSuccess: async (data) => {
        const slug = data.slug || '';
        if (editRebuildPending) {
          editRebuildPending = false;
          editUi.status('تغییرات ذخیره شد · در حال ارسال بیلد APK…');
          try {
            const res = await fetch('/api/jobs/' + encodeURIComponent(slug) + '/rebuild', { method: 'POST' });
            if (!res.ok) {
              const payload = await res.json().catch(() => ({}));
              throw new Error(payload.error || ('خطا ' + res.status));
            }
          } catch (error) {
            editUi.setBusy(false);
            editUi.setCancelVisible(false);
            editUi.status('ذخیره شد، اما ارسال بیلد انجام نشد.');
            editUi.showError(error.message || String(error), false);
            return;
          }
        } else {
          editUi.status('تغییرات ذخیره شد · در حال بازگشت…');
        }
        location.href = '/jobs/' + encodeURIComponent(slug);
      },
    });
  } finally {
    editRebuildPending = false;
  }
}

document.getElementById('edit-rebuild-btn')?.addEventListener('click', () => {
  if (!editForm || editRebuildPending) return;
  editRebuildPending = true;
  editForm.requestSubmit();
});

editForm?.addEventListener('submit', (event) => {
  event.preventDefault();
  startEditUpload(new FormData(editForm));
});

document.getElementById('edit-retry-btn')?.addEventListener('click', () => {
  if (lastEditFormData) startEditUpload(lastEditFormData);
});

document.getElementById('edit-cancel-btn')?.addEventListener('click', () => stopUpload(editUi));

document.addEventListener('click', async (event) => {
  const btn = event.target.closest('[data-delete-file]');
  if (!btn) return;
  event.preventDefault();
  const slug = btn.dataset.slug;
  const type = btn.dataset.type;
  const name = btn.dataset.name || '';
  const id = btn.dataset.id || name;
  if (!confirm('این فایل از حافظهٔ داخل و سرور حذف شود؟')) return;
  try {
    const extra = (type === 'obb-chunk' || type === 'asset') ? { name } : (type === 'upload' ? { id } : {});
    const res = await fetch('/api/jobs/' + encodeURIComponent(slug) + '/delete-file', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ type, name, id, ...extra }) });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.error || ('خطا ' + res.status));
    // حذف از حافظهٔ داخلی مرورگر (کش‌های محلی پنل)
    try { if (name) localStorage.removeItem('ps1-file:' + slug + ':' + name); } catch (e) {}
    location.reload();
  } catch (err) { alert(err.message || String(err)); }
});
document.addEventListener('click', (event) => {
  const btn = event.target.closest('[data-stop-upload]');
  if (!btn) return;
  event.preventDefault();
  const which = btn.dataset.stopUpload;
  stopUpload(which === 'edit' ? editUi : createUi);
});
// ---------- Job page actions ----------
document.querySelectorAll('[data-action]').forEach((buttonEl) => {
  buttonEl.addEventListener('click', async () => {
    const { action, slug } = buttonEl.dataset;
    buttonEl.disabled = true;
    try {
      await fetch(`/api/jobs/${encodeURIComponent(slug)}/${action}`, { method: 'POST' });
      location.reload();
    } catch {
      buttonEl.disabled = false;
    }
  });
});

// ---------- Delete game (local job + GitHub release + site) ----------
document.querySelectorAll('[data-delete-job]').forEach((btn) => {
  btn.addEventListener('click', async () => {
    const slug = btn.dataset.deleteJob;
    const name = btn.dataset.name || slug;
    const ok = window.confirm(`حذف کامل «${name}»؟\n\nاین کار بازی، فایل‌های محلی، ریلیز و تگ GitHub و نسخهٔ سایت را پاک می‌کند و قابل بازگشت نیست.`);
    if (!ok) return;
    const original = btn.textContent;
    btn.disabled = true;
    btn.textContent = 'در حال حذف…';
    try {
      const res = await fetch(`/api/jobs/${encodeURIComponent(slug)}/delete`, { method: 'POST' });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || `خطای سرور (${res.status})`);
      if (data.site && String(data.site).startsWith('failed')) {
        window.alert('بازی حذف شد، اما حذف از سایت ناموفق بود:\n' + data.site);
      }
      if (location.pathname.startsWith('/jobs/')) location.href = '/';
      else location.reload();
    } catch (error) {
      window.alert('حذف بازی ناموفق بود: ' + (error && error.message ? error.message : error));
      btn.disabled = false;
      btn.textContent = original;
    }
  });
});

// ---------- Cloudflare site settings ----------
const siteStatus = document.getElementById('site-status');
const siteSave = document.getElementById('site-save');
const siteSyncAll = document.getElementById('site-sync-all');

function setSiteStatus(message, ok = true) {
  if (!siteStatus) return;
  siteStatus.textContent = message;
  siteStatus.style.color = ok ? 'var(--green, #34d399)' : 'var(--rose, #fb7185)';
}

siteSave?.addEventListener('click', async () => {
  const value = (id) => document.getElementById(id)?.value || '';
  siteSave.disabled = true;
  setSiteStatus('در حال ذخیره و ارسال…');
  try {
    const response = await fetch('/api/site/settings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        bootstrapUrl: value('site-bootstrap'),
        siteUrl: value('site-url'),
        syncUrl: value('site-sync-url'),
        token: value('site-token'),
        defaultBazaarUrl: value('site-bazaar'),
        telegramId: value('site-telegram'),
        baleId: value('site-bale'),
        instagramId: value('site-instagram'),
        youtubeId: value('site-youtube'),
        aparatId: value('site-aparat'),
        biosUrl: value('site-bios'),
      }),
    });
    const result = await response.json();
    if (!response.ok) throw new Error(result.error || `HTTP ${response.status}`);
    setSiteStatus(result.site?.ok ? 'آدرس‌ها ذخیره و به ورکر ارسال شد.' : `ذخیره شد؛ ارسال به ورکر: ${result.site?.reason || result.site?.error || 'ناموفق'}`);
  } catch (error) {
    setSiteStatus(error.message, false);
  } finally {
    siteSave.disabled = false;
  }
});

siteSyncAll?.addEventListener('click', async () => {
  siteSyncAll.disabled = true;
  setSiteStatus('در حال ارسال همه بازی‌ها…');
  try {
    const response = await fetch('/api/site/sync', { method: 'POST' });
    const result = await response.json();
    const ok = (result.results || []).filter((item) => item.ok).length;
    setSiteStatus(`${ok} مورد با موفقیت ارسال شد.`);
  } catch (error) {
    setSiteStatus(error.message, false);
  } finally {
    siteSyncAll.disabled = false;
  }
});

// ---------- Auto-refresh while building ----------
const jobData = document.getElementById('job-data');
if (jobData) {
  const job = JSON.parse(jobData.textContent);

  // Live speed / ETA for the OBB → GitHub upload (sampled across auto-refresh)
  const publishSpeed = document.getElementById('publish-speed');
  if (publishSpeed) {
    const key = 'ps1app:publishSpeed:' + job.slug;
    const progress = job.publishProgress;
    if (progress && progress.sent > 0) {
      try {
        const prev = JSON.parse(localStorage.getItem(key) || 'null');
        const now = Date.now();
        if (prev && now > prev.t && progress.sent >= prev.sent) {
          const speed = (progress.sent - prev.sent) / ((now - prev.t) / 1000);
          if (speed > 0) {
            let text = 'سرعت: ' + (speed / 1048576).toFixed(2) + ' MB/s';
            if (progress.total && progress.sent < progress.total) {
              text += ' | ETA ' + Math.ceil((progress.total - progress.sent) / speed) + 's';
            }
            publishSpeed.textContent = text;
            publishSpeed.hidden = false;
          }
        }
        localStorage.setItem(key, JSON.stringify({ sent: progress.sent, t: now }));
      } catch { /* storage unavailable */ }
    } else {
      try { localStorage.removeItem(key); } catch { /* ignore */ }
    }
  }

  if (['uploaded', 'preparing', 'prepared', 'building'].includes(job.status)) {
    const delay = job.publishProgress ? 1500 : 8000;
    setTimeout(() => location.reload(), delay);
  }
}
