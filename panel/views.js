const esc = (value) => String(value ?? '')
  .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
  .replace(/"/g, '&quot;').replace(/'/g, '&#39;');

const badges = {
  uploaded: ['آپلود', 'badge-blue'],
  preparing: ['ساخت OBB', 'badge-yellow'],
  prepared: ['آماده (محلی)', 'badge-purple'],
  building: ['در حال ساخت APK', 'badge-yellow'],
  released: ['منتشر شد', 'badge-green'],
  failed: ['خطا', 'badge-red'],
};

function badge(status) {
  const [label, cls] = badges[status] || [status, 'badge-blue'];
  return `<span class="badge ${cls}">${esc(label)}</span>`;
}

const size = (n) => n > 1073741824 ? `${(n / 1073741824).toFixed(2)} GB`
  : n > 1048576 ? `${(n / 1048576).toFixed(1)} MB`
  : `${Math.ceil((n || 0) / 1024)} KB`;

function shell(title, body, config) {
  return `<!doctype html>
<html lang="fa" dir="rtl">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${esc(title)}</title>
  <link rel="stylesheet" href="/static/styles.css">
</head>
<body>
  <header class="topbar">
    <a class="brand" href="/">
      <span class="logo">PS</span>
      <span><strong>پنل PS1App</strong><small>${esc(config.basePackage)}</small></span>
    </a>
    <nav>
      <span class="dot ${config.github.configured ? 'ok' : 'warn'}"></span>
      <span class="nav-text">${config.github.configured ? 'GitHub متصل' : 'حالت محلی'}</span>
      <a href="/health">وضعیت</a>
      <a class="admin-sso" href="/admin-sso" target="_blank" rel="noopener">ورود به پنل ادمین سایت</a>
    </nav>
  </header>
  <main>${body}</main>
  <footer>اپ مادر PS1 · بستهها با پسوند اسم بازی ساخته میشوند</footer>
  <script src="/static/chunked-upload.js" defer></script>
  <script src="/static/app.js"></script>
</body>
</html>`;
}

export function renderIndex(jobs, config) {
  const rows = jobs.length ? jobs.map((job) => `
    <tr>
      <td><a href="/jobs/${encodeURIComponent(job.slug)}"><strong>${esc(job.name)}</strong></a>${job.nameFa ? `<div class="fa-name">${esc(job.nameFa)}</div>` : ''}<div class="sub">${esc(job.packageName)}</div></td>
      <td>${esc(job.platform || 'PS1')}</td>
      <td>${badge(job.status)}</td>
      <td class="num">${size(job.files?.bin?.size)}</td>
      <td class="num">${job.versionCode}</td>
      <td class="date">${new Date(job.createdAt).toLocaleString('fa-IR')}</td>
      <td class="links">
        ${job.releaseUrl ? `<a href="${esc(job.releaseUrl)}" target="_blank">ریلیز</a>` : ''}
        ${job.obbUrl ? `<a href="${esc(job.obbUrl)}">OBB</a>` : ''}
        <button type="button" class="ghost" data-action="rebuild" data-slug="${esc(job.slug)}" style="padding:3px 8px;font-size:11px">بروزرسانی APK</button>
        <button type="button" class="ghost danger" data-delete-job="${esc(job.slug)}" data-name="${esc(job.name)}" style="padding:3px 8px;font-size:11px">حذف بازی</button>
      </td>
    </tr>`).join('') : `<tr><td colspan="7" class="empty">هنوز بازیای آپلود نشده است</td></tr>`;

  return shell('پنل مدیریت PS1App', `
    <section class="hero">
      <div>
        <h1>سازنده اپ مادر PS1</h1>
        <p>فایل <code>bin/cue</code> و کاور بازی را آپلود کنید. پنل یک APK با نام بازی، یک فایل OBB حاوی دیتا و یک ریلیز GitHub آماده میکند.</p>
      </div>
      <div class="flow">
        <span>آپلود</span><b>→</b><span>OBB</span><b>→</b><span>GitHub Actions</span><b>→</b><span>ریلیز</span>
      </div>
    </section>

    <section class="card upload-card">
      <h2>بازی جدید</h2>
      <form id="upload-form" action="/api/jobs" method="post" enctype="multipart/form-data">
        <div class="grid">
          <label>نام بازی
            <input name="name" id="game-name" required placeholder="مثال: God of War">
          </label>
          <label>نام فارسی بازی
            <input name="nameFa" id="game-name-fa" placeholder="مثال: خدای جنگ">
            <small>زیر نام انگلیسی در اپ و سایت، با رنگ زرد و فونت کوچک‌تر نمایش داده می‌شود.</small>
          </label>
          <label>پلتفرم
            <select name="platform" id="game-platform">
              ${(config.site?.platforms||[]).map((p,i)=>`<option value="${esc(p.name||p)}" ${i===0?'selected':''}>${esc(p.name||p)}</option>`).join('') || '<option value="PS1">PS1</option>'}
            </select>
            <small>پلتفرم‌ها و رنگشان را از بخش تنظیمات پایین صفحه مدیریت کنید.</small>
          </label>
          <label>پسوند پکیج (اختیاری)
            <input name="slug" id="game-slug" placeholder="god_of_war">
            <small>پکیج نهایی: <span id="package-preview">${esc(config.basePackage)}.</span></small>
          </label>
          <label>لینک کافه بازار (اختیاری)
            <input name="bazaar" dir="ltr" placeholder="https://cafebazaar.ir/app/com.farsipsx.ps1app.god_of_war">
            <small>همان لینکی که در دکمهٔ دانلود، صفحهٔ امتیاز و قفل برنامه استفاده می‌شود.</small>
          </label>
          <label class="file-field">کاور بازی (برای ساخت APK الزامی)
            <input type="file" name="cover" id="cover-file" accept="image/*">
            <small>کاور انتخابی خودکار روی ریلیز GitHub هم آپلود می‌شود.</small>
          </label>
          <label class="file-field">فایل BIN (اختیاری)
            <input type="file" name="bin" id="bin-file" accept=".bin,.img">
          </label>
          <label class="file-field">فایل CUE (اختیاری)
            <input type="file" name="cue" id="cue-file" accept=".cue">
          </label>
          <label class="checkbox-field">
            <input type="checkbox" name="lock" id="game-lock" checked disabled>
            🔒 قفل برنامه (همیشه فعال)
          </label>
          <label class="checkbox-field"><input type="checkbox" name="encrypt" id="game-encrypt" checked disabled> قفل فایل OBB (همیشه فعال)</label>
        </div>
        <label>دربارهٔ بازی (متن داخل اپ و سایت)
          <textarea name="description" rows="3" placeholder="توضیح کوتاه دربارهٔ داستان و ویژگی‌های این بازی…"></textarea>
          <small>این متن در صفحهٔ «درباره بازی» داخل APK و در صفحهٔ بازی در سایت نمایش داده می‌شود.</small>
        </label>
        <div class="upload-panel">
          <div id="file-summary" class="file-summary"></div>
          <div id="progress-wrap" class="progress-wrap" hidden>
            <div class="progress-head">
              <span id="progress-label">در حال آپلود فایلها…</span>
              <strong id="progress-percent" dir="ltr">0%</strong>
            </div>
            <div class="progress-track"><div id="progress-bar" class="progress-bar"></div></div>
            <div id="progress-detail" class="progress-detail"></div>
          </div>
          <div id="upload-status" class="status-line">فایلها را انتخاب کنید تا آپلود آغاز شود.</div>
          <div id="upload-error" class="error-box" hidden></div>
          <div class="form-actions">
            <button type="submit" id="submit-btn">ساخت و انتشار</button>
            <button type="button" id="retry-btn" class="ghost" hidden>تلاش مجدد آپلود</button>
            <button type="button" id="cancel-btn" class="ghost" hidden>لغو آپلود</button>
            <button type="button" id="stop-upload-btn" class="ghost danger" data-stop-upload="create">⏹ توقف آپلود</button>
          </div>
        </div>
      </form>
    </section>

    <section class="card">
      <div class="card-head"><h2>بازیها</h2><span class="count">${jobs.length}</span></div>
      <div class="table-wrap">
        <table>
          <thead><tr><th>بازی</th><th>پلتفرم</th><th>وضعیت</th><th>حجم BIN</th><th>نسخه</th><th>تاریخ</th><th>لینکها</th></tr></thead>
          <tbody>${rows}</tbody>
        </table>
      </div>
    </section>

    <section class="card">
      <h2>ویرایش گروهی بازیهای آپلودشده</h2>
      <p class="sub">چند بازی را انتخاب کنید و عملیات دسته‌جمعی را اعمال کنید.</p>
      ${jobs.length ? `
        <div class="bulk-list">
          ${jobs.map((job) => `
            <label class="bulk-item">
              <input type="checkbox" class="bulk-check" value="${esc(job.slug)}">
              <span>🔒 ${esc(job.name)}${job.nameFa ? ` <small class="fa-name">${esc(job.nameFa)}</small>` : ''} <small>(${esc(job.platform || 'PS1')})</small></span>
            </label>`).join('')}
        </div>
        <div class="actions">
          <select id="bulk-platform" style="max-width:220px">${(config.site?.platforms||[]).map(p=>`<option value="${esc(p.name||p)}">${esc(p.name||p)}</option>`).join('') || '<option value="PS1">PS1</option>'}</select>
          <button type="button" class="ghost" id="bulk-platform-btn">تغییر پلتفرم گروهی</button>
          <button type="button" class="btn" id="bulk-rebuild">بروزرسانی APK گروهی (بدون آپلود دیتا)</button>
        </div>
        <p class="sub" style="margin-top:10px">🔒 قفل برنامه و قفل OBB برای همهٔ بیلدهای گروهی همیشه فعال است و قابل خاموش‌کردن نیست.</p>
        <script>
          (function(){
            function selected(){ return Array.from(document.querySelectorAll('.bulk-check:checked')).map(x=>x.value); }
            async function send(action, value){
              const slugs = selected();
              if (!slugs.length) { alert('حداقل یک بازی را انتخاب کنید.'); return; }
              await fetch('/api/jobs/bulk', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({ action, slugs, value }) });
              location.reload();
            }
            document.getElementById('bulk-platform-btn')?.addEventListener('click', ()=>send('platform', document.getElementById('bulk-platform').value.trim()));
            document.getElementById('bulk-rebuild')?.addEventListener('click', ()=>send('rebuild'));
          })();
        </script>
      ` : '<p class="sub">هنوز بازیای آپلود نشده است.</p>'}
    </section>

    <section class="card site-card" id="site-sync-card">
      <h2>سایت کلودفلر و آدرس اپ</h2>
      <p class="sub">آدرس Bootstrap ثابت میماند و اپ از آن آخرین آدرس سایت را میخواند. آدرس سایت را میشود اینجا یا از پنل ادمین سایت تغییر داد.</p>
      <div class="grid">
        <label>آدرس Bootstrap (ثابت)
          <input id="site-bootstrap" dir="ltr" value="${esc(config.site?.bootstrapUrl || '')}" placeholder="https://xxx.workers.dev/api/bootstrap">
        </label>
        <label>آدرس سایت
          <input id="site-url" dir="ltr" value="${esc(config.site?.siteUrl || '')}" placeholder="https://YOUR_DOMAIN.com">
        </label>
        <label>آدرس Sync ورکر
          <input id="site-sync-url" dir="ltr" value="${esc(config.site?.syncUrl || '')}" placeholder="https://YOUR_WORKER.workers.dev">
        </label>
        <label>SYNC_TOKEN
          <input id="site-token" dir="ltr" value="${esc(config.site?.token || '')}" placeholder="همان Secret ورکر">
        </label>
        <label>لینک پیشفرض کافه بازار
          <input id="site-bazaar" dir="ltr" value="${esc(config.site?.defaultBazaarUrl || '')}">
        </label>
        <label>آیدی تلگرام
          <input id="site-telegram" dir="ltr" value="${esc(config.site?.telegramId || '')}" placeholder="@username یا لینک کامل">
        </label>
        <label>آیدی بله
          <input id="site-bale" dir="ltr" value="${esc(config.site?.baleId || '')}" placeholder="@username یا لینک کامل">
        </label>
        <label>آیدی اینستاگرام
          <input id="site-instagram" dir="ltr" value="${esc(config.site?.instagramId || '')}" placeholder="@username یا لینک کامل">
        </label>
        <label>آیدی یوتیوب
          <input id="site-youtube" dir="ltr" value="${esc(config.site?.youtubeId || '')}" placeholder="@channel یا لینک کانال">
        </label>
        <label>آیدی آپارات
          <input id="site-aparat" dir="ltr" value="${esc(config.site?.aparatId || '')}" placeholder="@username یا لینک کامل">
        </label>
        <label>لینک جایگزین بایوس
          <input id="site-bios" dir="ltr" value="${esc(config.site?.biosUrl || '')}" placeholder="https://.../bios-pack.zip">
        </label>
      </div>

      <hr style="border:0;border-top:1px solid #e5e7eb;margin:18px 0">
      <h3 style="margin:0 0 6px">پلتفرم‌ها (تنها دسته‌بندی)</h3>
      <p class="sub">برای هر پلتفرم نام و رنگ برچسب را مشخص کنید. این لیست در سایت و اپ استفاده می‌شود.</p>
      <div class="grid" style="align-items:end">
        <label>نام پلتفرم جدید
          <input id="new-platform-name" placeholder="مثلاً PS2">
        </label>
        <label>رنگ برچسب
          <input id="new-platform-color" type="color" value="#7c3aed" style="height:42px;padding:4px">
        </label>
        <div class="form-actions" style="margin:0">
          <button type="button" id="add-platform-btn" class="ghost">افزودن پلتفرم</button>
        </div>
        <label>سایز برچسب روی کاور (px)
          <input id="platform-badge-size" type="number" min="28" max="96" value="${esc(config.site?.platformBadgeSize || 40)}">
        </label>
      </div>
      <div id="platform-list" style="display:flex;gap:8px;flex-wrap:wrap;margin-top:12px"></div>
      <script id="platform-data" type="application/json">${JSON.stringify(config.site?.platforms || [{name:'PS1',color:'#2563eb'}]).replace(/</g,'\\u003c')}</script>

      <div class="form-actions">
        <button type="button" id="site-save">ذخیره و ارسال تنظیمات</button>
        <button type="button" id="site-sync-all" class="ghost">ارسال همه بازیها به سایت</button>
      </div>
      <div id="site-status" class="status-line"></div>
    </section>
  `, config);
}

export function renderJob(job, config) {
  const slug = esc(job.slug);
  const delBtn = (type, name, extra = '') => `<button type="button" class="ghost danger file-del" data-delete-file data-slug="${slug}" data-type="${esc(type)}" ${name ? `data-name="${esc(name)}"` : ''} ${extra}>حذف</button>`;
  const fileRows = [];
  const pushFile = (label, name, type, url, extra = '') => {
    fileRows.push(`<div class="file-row"><div><strong>${esc(label)}</strong><small dir="ltr">${esc(name || '—')}</small>${url ? ` <a class="ghost" href="${esc(url)}" download>دانلود</a>` : ''}</div>${delBtn(type, name, extra)}</div>`);
  };
  if (job.files?.bin) pushFile('BIN', job.files.bin.name, 'bin', `/api/jobs/${slug}/file/bin`, '');
  if (job.files?.cue) pushFile('CUE', job.files.cue.name, 'cue', '', '');
  if (job.files?.cover) pushFile('Cover', job.files.cover.name, 'cover', '', '');
  if (job.obbName && job.obbUrl) pushFile('OBB', job.obbName, 'obb', job.obbUrl, '');
  if (job.obbChunked) {
    const oc = job.obbChunked;
    fileRows.push(`<div class="file-row"><div><strong>OBB تکه‌ای</strong><small>${oc.totalChunks || 0} × ${(oc.chunkSize || 0) / 1048576} MiB · sha256 ${esc((oc.sha256 || '').slice(0, 12))}</small> <a class="ghost" href="/api/jobs/${slug}/obb.manifest.json" download>manifest</a></div>${delBtn('obb-chunks', '', '')}</div>`);
    fileRows.push(`<div class="file-row"><div><strong>همهٔ chunks</strong><small>${oc.totalChunks || 0} فایل قابل‌دریافت</small></div>${delBtn('obb-chunks', '', '')}</div>`);
    const ocChunks = Array.isArray(oc.chunks) ? [...oc.chunks].sort((a, b) => a.index - b.index) : [];
    const chunkRows = ocChunks.map((c) => { const pct = Math.max(0, Math.min(100, Math.round(c.progress ?? 100))); return `<div class="chunk-row"><div class="chunk-head"><b>#${c.index}</b><span dir="ltr">${esc(c.name)}</span><small>${(c.size / 1048576).toFixed(1)} MiB · ${c.status || 'complete'}</small><em>${pct}%</em></div><div class="progress-track"><div class="progress-bar done" style="width:${pct}%"></div></div></div>`; }).join('');
    fileRows.push(`<div class="chunk-list" data-total-chunks="${oc.totalChunks || 0}"><h3>تکه‌های ۱۰۰ مگی (مرتب، زیر هم)</h3>${chunkRows || '<p class="sub">مانیفست بدون chunks</p>'}<p class="chunk-final">اپ کامل شد</p></div>`);
  }
  if (job.uploadChunked) {
    const uc = job.uploadChunked;
    fileRows.push(`<div class="file-row"><div><strong>آپلود تکه‌ای ورودی</strong><small>${uc.totalChunks || 0} × 100 MiB · ${esc(uc.sourceName || '')}</small></div>${delBtn('upload', uc.id || '', '')}</div>`);
  }
  (job.assets || []).forEach((asset) => {
    fileRows.push(`<div class="file-row"><div><strong>${esc(asset.name)}</strong><small>${asset.url.startsWith('http') ? 'GitHub Release' : 'فایل محلی'}</small> <a class="ghost" href="${esc(asset.url)}" target="_blank" download>دانلود</a></div>${delBtn('asset', asset.name, '')}</div>`);
  });
  const jobFilesHtml = `<section class="card"><h2>فایل‌های قابل‌دریافت و ذخیره‌شده</h2><div class="job-files">${fileRows.join('') || '<p class="sub">فایلی نیست</p>'}</div></section>`;

  const links = (job.assets || []).map((asset) => `
    <a class="asset" href="${esc(asset.url)}" target="_blank" download>
      <span class="asset-icon">↓</span>
      <span><strong>${esc(asset.name)}</strong><small>${asset.url.startsWith('http') ? 'GitHub Release' : 'روی سرور پنل'}</small></span>
    </a>`).join('');

  const logs = (job.log || []).slice().reverse().map((entry) => `
    <li class="log-${esc(entry.level)}">
      <time>${new Date(entry.ts).toLocaleTimeString('fa-IR')}</time>
      <span>${esc(entry.message)}</span>
    </li>`).join('');

  const stages = [
    ['آپلود', ['uploaded', 'preparing', 'prepared', 'building', 'released']],
    ['ساخت OBB', ['preparing', 'prepared', 'building', 'released']],
    ['ریلیز GitHub', ['prepared', 'building', 'released']],
    ['APK (Actions)', ['building', 'released']],
  ];
  const stagePercent = { uploaded: 25, preparing: 50, prepared: 65, building: 85, released: 100, failed: 50 };
  const progress = job.publishProgress;
  const percent = progress ? progress.percent : (stagePercent[job.status] ?? 25);
  const progressLabel = progress
    ? `آپلود ${progress.file} به ریلیز GitHub…`
    : (job.status === 'building' ? 'در انتظار GitHub Actions…' : 'مراحل انتشار');
  const progressNote = progress && progress.total
    ? `${size(progress.sent)} از ${size(progress.total)}`
    : '';
  const stepsHtml = stages.map(([label, doneStatuses], index) => {
    const done = job.status === 'released'
      ? true
      : job.status === 'failed'
        ? index === 0 || (index === 1 && Boolean(job.obbName || job.obbUrl))
        : doneStatuses.includes(job.status);
    const cls = done ? 'done' : (job.status === 'failed' && index === 2 ? 'error' : 'todo');
    return `<span class="step-chip ${cls}">${esc(label)}</span>`;
  }).join('<b class="step-arrow">→</b>');

  return shell(`${job.name} — PS1App`, `
    <div class="breadcrumb"><a href="/">پنل</a><span>/</span><span>${esc(job.name)}</span></div>

    <section class="card pipeline">
      <div class="pipeline-head">
        <h2>${esc(progressLabel)}</h2>
        <strong id="pipeline-percent" dir="ltr">${percent}%</strong>
      </div>
      <div class="steps">${stepsHtml}</div>
      <div class="progress-track"><div class="progress-bar ${job.status === 'released' ? 'done' : ''}" style="width:${percent}%"></div></div>
      ${progressNote ? `<p class="progress-detail" dir="ltr">${esc(progressNote)}</p>` : ''}
      <p class="progress-detail" id="publish-speed" dir="rtl" hidden></p>
      <p class="pipeline-note">${job.status === 'released'
        ? 'همهچیز در ریلیز GitHub آماده است.'
        : job.status === 'failed'
          ? 'انتشار با خطا مواجه شد. جزئیات را در گزارش ساخت ببینید.'
          : 'پس از اتمام، APK بهطور خودکار به همان ریلیز اضافه میشود.'}</p>
    </section>

    <section class="card detail-head">
      <div>
        <h1>${esc(job.name)} ${badge(job.status)}</h1>
        ${job.nameFa ? `<div class="fa-name fa-name-lg">${esc(job.nameFa)}</div>` : ''}
        <p class="step">${esc(job.step || '')}</p>
        ${job.error ? `<div class="error-box">${esc(job.error)}</div>` : ''}
      </div>
      <div class="actions">
        <a class="ghost" href="/">آپلود بازیnew</a>
        ${job.obbUrl ? `<button class="ghost" data-action="publish" data-slug="${esc(job.slug)}">آپلود OBB به ریلیز</button>` : ''}
        <button class="ghost" data-action="refresh" data-slug="${esc(job.slug)}">بهروزرسانی وضعیت</button>
        <button class="ghost" data-action="site" data-slug="${esc(job.slug)}">ارسال به سایت</button>
        <button class="ghost" data-action="retry" data-slug="${esc(job.slug)}">ساخت مجدد OBB و ریلیز</button>
        <button class="ghost danger" data-delete-job="${esc(job.slug)}" data-name="${esc(job.name)}">حذف کامل بازی</button>
      </div>
    </section>

    <section class="card">
      <h2>اطلاعات بسته</h2>
      <div class="info-grid">
        <div><label>نام فارسی</label><strong>${esc(job.nameFa || '—')}</strong></div>
        <div><label>پکیج نهایی</label><strong dir="ltr">${esc(job.packageName)}</strong></div>
        <div><label>پسوند اضافه شده</label><strong dir="ltr">.${esc(job.slug)}</strong></div>
        <div><label>نسخه</label><strong>${job.versionCode}</strong></div>
        <div><label>پلتفرم</label><strong>${esc(job.platform || 'PS1')}</strong></div>
        <div><label>تگ ریلیز</label><strong dir="ltr">${esc(job.releaseTag)}</strong></div>
        <div><label>فایل دیسک</label><strong dir="ltr">${esc(job.files?.bin?.name)}</strong></div>
        <div><label>فایل CUE</label><strong dir="ltr">${esc(job.files?.cue?.name)}</strong></div>
        <div><label>کاور</label><strong dir="ltr">${esc(job.files?.cover?.name || (job.coverUrl ? 'لینک کاور' : 'تنظیم نشده'))}</strong></div>
        <div><label>OBB</label><strong dir="ltr">${esc(job.obbName || '')}</strong></div>
        <div><label>ویدیوی آپارات</label><strong dir="ltr">${esc(job.trailerUrl || '—')}</strong></div>
        <div><label>کافه بازار</label><strong dir="ltr">${esc(job.bazaarUrl || 'پیشفرض سایت')}</strong></div>
      </div>
    </section>

    <section class="card">
      <h2>ویرایش اطلاعات بازی (تکی)</h2>
      <form id="edit-form" method="post" action="/api/jobs/${encodeURIComponent(job.slug)}/edit" enctype="multipart/form-data">
        <div class="grid">
          <label>نام بازی <input name="name" value="${esc(job.name)}"></label>
          <label>نام فارسی بازی <input name="nameFa" value="${esc(job.nameFa || '')}"></label>
          <label>سال <input name="year" value="${esc(job.year || '')}"></label>
          <label>پلتفرم
            <select name="platform">
              ${((config.site?.platforms||[]).map(p=>p.name||p)).concat((config.site?.platforms||[]).some(p=>(p.name||p)===job.platform)?[]:(job.platform?[job.platform]:[])).map(name=>`<option value="${esc(name)}" ${name===(job.platform||'PS1')?'selected':''}>${esc(name)}</option>`).join('') || '<option value="PS1">PS1</option>'}
            </select>
          </label>
          <label>ویدیوی آپارات <input name="trailer" dir="ltr" value="${esc(job.trailerUrl || '')}"></label>
          <label>کافه بازار <input name="bazaar" dir="ltr" value="${esc(job.bazaarUrl || '')}">
            <small>دکمهٔ دانلود، صفحهٔ امتیاز و قفل برنامه همگی از همین لینک استفاده می‌کنند.</small>
          </label>
                    <label>???? ?????? ???? ????/????? (???? ?? ??? ??????)
            <input name="manualDataUrl" dir="ltr" value="${esc(job.manualDataUrl || '')}" placeholder="https://t.me/...">
            <small>??? ???? ???? ?? ????? ???? ?????? ?? ????? ???? OBB ? ????? ?? ???? ?????? ? ????? ???.</small>
          </label>
<label>لینک دانلود دیتا <input name="dataUrl" dir="ltr" value="${esc(job.dataUrl || '')}"></label>
          <label>لینک آپدیت هر بازی (APK نسخه جدید) <input name="updateUrl" dir="ltr" value="${esc(job.updateUrl || '')}" placeholder="https://github.com/.../apk">
            <small>اپ نسخه خودش را با این نسخه مقایسه می‌کند؛ دیتا و OBB دست‌نخورده می‌مانند.</small>
          </label>
          <label>نسخه جدید (versionName) <input name="updateVersion" dir="ltr" value="${esc(job.updateVersion || '')}" placeholder="مثلاً 4"></label>
          <label class="checkbox-field"><input type="checkbox" name="updateForce" ${job.updateForce ? 'checked' : ''}> ⬇ دانلود اجباری — کاربر اول باید آپدیت نصب کند</label>
          <label>لینک کاور <input name="coverUrl" dir="ltr" value="${esc(job.coverUrl || '')}"></label>
          <label class="checkbox-field"><input type="checkbox" name="lock" checked disabled> 🔒 قفل برنامه (همیشه فعال)</label>
          <label class="checkbox-field"><input type="checkbox" name="encrypt" checked disabled> 🔒 رمزگذاری OBB (همیشه فعال)</label>
          <label class="file-field">کاور جدید (اختیاری — جایگزین کاور قبلی می‌شود) <input type="file" name="cover" accept="image/*"></label>
          <label class="file-field">فایل BIN جدید (اختیاری) <input type="file" name="bin" accept=".bin,.img"></label>
          <label class="file-field">فایل CUE جدید (اختیاری) <input type="file" name="cue" accept=".cue"></label>
        </div>
        <label>دربارهٔ بازی (متن داخل اپ و سایت)
          <textarea name="description" rows="4" placeholder="توضیح کوتاه دربارهٔ داستان و ویژگی‌های این بازی…">${esc(job.description || '')}</textarea>
          <small>بعد از ذخیره، برای اعمال این متن در APK دکمهٔ «🔄 بروزرسانی APK (فقط اپ)» را بزنید. سایت هنگام انتشار خودکار به‌روز می‌شود.</small>
        </label>
        <div class="upload-panel">
          <div id="edit-progress-wrap" class="progress-wrap" hidden>
            <div class="progress-head">
              <span id="edit-progress-label">در حال آپلود فایل‌ها…</span>
              <strong id="edit-progress-percent" dir="ltr">0%</strong>
            </div>
            <div class="progress-track"><div id="edit-progress-bar" class="progress-bar"></div></div>
            <div id="edit-progress-detail" class="progress-detail"></div>
          </div>
          <div id="edit-status" class="status-line">فایل‌های جدید را انتخاب کنید تا آپلود آغاز شود.</div>
          <div id="edit-error" class="error-box" hidden></div>
          <div class="form-actions">
            <button type="submit" id="edit-submit-btn">ذخیرهٔ ویرایش</button>
            <button type="button" id="edit-rebuild-btn" class="ghost" title="ابتدا تغییرات را ذخیره می‌کند، سپس فقط APK را بازسازی می‌کند">🔄 بروزرسانی APK (فقط اپ)</button>
            <button type="button" id="edit-retry-btn" class="ghost" hidden>تلاش مجدد آپلود</button>
            <button type="button" id="edit-cancel-btn" class="ghost" hidden>لغو آپلود</button>
            <button type="button" id="edit-stop-upload-btn" class="ghost danger" data-stop-upload="edit">⏹ توقف آپلود</button>
          </div>
        </div>
      </form>
    </section>

    ${!job.files?.bin || !job.files?.cue ? '<section class="card"><h2>وضعیت دیتا</h2><p class="sub">فایل‌های دیسک (BIN/CUE) هنوز آپلود نشده‌اند. از فرم ویرایش پایین، فایل‌ها را آپلود کنید و سپس «ساخت مجدد OBB و ریلیز» را بزنید.</p></section>' : ''}

    ${job.description ? `<section class="card"><h2>توضیح سایت</h2><p>${esc(job.description)}</p></section>` : ''}

        ${jobFilesHtml}

<section class="card">
      <h2>فایلهای قابل دریافت</h2>
      <div class="assets">${links || '<p class="sub">هنوز فایلی آماده نشده است</p>'}</div>
      ${job.releaseUrl ? `<p><a href="${esc(job.releaseUrl)}" target="_blank">مشاهده ریلیز در GitHub ↗</a></p>` : ''}
    </section>

    <section class="card">
      <h2>گزارش ساخت</h2>
      <ul class="logs">${logs || '<li class="sub">گزارشیت وجود ندارد</li>'}</ul>
    </section>

    <script id="job-data" type="application/json">${JSON.stringify(job).replace(/</g, '\\u003c')}</script>
  `, config);
}
