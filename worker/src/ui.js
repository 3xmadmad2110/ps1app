const escapeHtml = (value) => String(value ?? '')
  .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
  .replace(/"/g, '&quot;').replace(/'/g, '&#39;');

const profileValue = (raw, hosts) => {
  let value = String(raw ?? '').trim();
  if (!value) return '';
  const lower = value.toLowerCase();
  if (lower.startsWith('http://') || lower.startsWith('https://')) return value;
  value = value.replace(/^@+/, '').trim();
  const normalized = value.toLowerCase();
  for (const host of hosts || []) {
    if (normalized.startsWith(host)) { value = value.slice(host.length); break; }
  }
  return value.replace(/^[/@]+/, '').trim();
};

const messengerUrl = (base, raw) => {
  const value = profileValue(raw, ['t.me/', 'telegram.me/', 'ble.ir/']);
  if (!value) return '';
  const lower = value.toLowerCase();
  if (lower.startsWith('http://') || lower.startsWith('https://')) return value;
  return base + value;
};

const profileUrl = (base, raw, hosts) => {
  const value = profileValue(raw, hosts);
  if (!value) return '';
  const lower = value.toLowerCase();
  if (lower.startsWith('http://') || lower.startsWith('https://')) return value;
  return base + value;
};

const youtubeUrl = (raw) => {
  const value = profileValue(raw, ['youtube.com/', 'www.youtube.com/', 'm.youtube.com/']);
  if (!value) return '';
  const lower = value.toLowerCase();
  if (lower.startsWith('http://') || lower.startsWith('https://')) return value;
  if (/^(channel|c|user|playlist)\//i.test(value)) return 'https://www.youtube.com/' + value;
  return 'https://www.youtube.com/@' + value;
};

const socialIcons = {
  instagram: '<svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true"><path fill="#E1306C" d="M6.5 2h11A4.5 4.5 0 0 1 22 6.5v11a4.5 4.5 0 0 1-4.5 4.5h-11A4.5 4.5 0 0 1 2 17.5v-11A4.5 4.5 0 0 1 6.5 2Z"/><path fill="#fff" d="M12 7.1a4.9 4.9 0 1 0 0 9.8 4.9 4.9 0 0 0 0-9.8Zm0 2.1a2.8 2.8 0 1 1 0 5.6 2.8 2.8 0 0 1 0-5.6Z"/><circle cx="17.4" cy="6.65" r="1.15" fill="#fff"/></svg>',
  youtube: '<svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true"><path fill="#FF0000" d="M21.6 7.2a2.7 2.7 0 0 0-1.9-1.9C18 4.9 12 4.9 12 4.9s-6 0-7.7.4A2.7 2.7 0 0 0 2.4 7.2 28.2 28.2 0 0 0 2 12a28.2 28.2 0 0 0 .4 4.8 2.7 2.7 0 0 0 1.9 1.9c1.7.4 7.7.4 7.7.4s6 0 7.7-.4a2.7 2.7 0 0 0 1.9-1.9A28.2 28.2 0 0 0 22 12a28.2 28.2 0 0 0-.4-4.8Z"/><path fill="#fff" d="M10 8.5l6 3.5-6 3.5Z"/></svg>',
  aparat: '<svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true"><path fill="#F43F5E" d="M12 12C8.1 12 5 8.9 5 5c3.9 0 7 3.1 7 7Z"/><path fill="#FBBF24" d="M12 12c0-3.9 3.1-7 7-7 0 3.9-3.1 7-7 7Z"/><path fill="#22D3EE" d="M12 12c3.9 0 7 3.1 7 7-3.9 0-7-3.1-7-7Z"/><path fill="#A78BFA" d="M12 12c0 3.9-3.1 7-7 7 0-3.9 3.1-7 7-7Z"/><circle cx="12" cy="12" r="2.4" fill="#fff"/></svg>',
};

const sharedCss = `
  :root{
    --bg:#0b0f19;--panel:#141b2b;--panel2:#1b2437;--line:#2a3550;
    --purple:#6d5efc;--cyan:#22d3ee;--green:#34d399;--gold:#fbbf24;
    --ember:#fb923c;--rose:#fb7185;--ink:#fff5ec;--muted:#94a3bd;
  }
  *{box-sizing:border-box}
  html{scroll-behavior:smooth}
  body{margin:0;background:var(--bg);color:var(--ink);
    font-family:"Segoe UI",Tahoma,"Noto Sans Arabic",sans-serif;line-height:1.8;overflow-x:hidden}
  a{text-decoration:none;color:inherit}
  button,input,textarea{font-family:inherit}
  .wrap{width:min(1160px,92vw);margin:auto}
  .topbar{position:sticky;top:0;z-index:50;backdrop-filter:blur(18px);
    background:rgba(11,15,25,.86);border-bottom:1px solid rgba(251,191,36,.18)}
  .topbar .wrap{display:flex;align-items:center;justify-content:space-between;gap:18px;padding:11px 0}
  .brand{display:flex;align-items:center;gap:11px;font-weight:800;font-size:20px}
  .brand .logo{display:grid;place-items:center;width:40px;height:40px;border-radius:13px;
    background:linear-gradient(135deg,var(--ember),var(--rose));box-shadow:0 8px 26px rgba(251,146,60,.3)}
  .brand small{display:block;font-size:11px;color:var(--muted);font-weight:500}
  .burger,.ghost,.btn{border:1px solid var(--line);background:var(--panel2);color:var(--ink);
    border-radius:12px;padding:9px 15px;cursor:pointer;transition:.2s}
  .burger:hover,.ghost:hover,.btn:hover{border-color:var(--ember);transform:translateY(-1px)}
  .hero{padding:64px 0 34px;position:relative;overflow:hidden}
  .hero:before{content:"";position:absolute;inset:-40% 20% auto -10%;height:520px;
    background:radial-gradient(circle,rgba(251,146,60,.22),transparent 65%);filter:blur(20px)}
  .hero h1{position:relative;font-size:clamp(30px,5vw,54px);margin:0 0 12px;line-height:1.35}
  .hero p{position:relative;color:var(--muted);max-width:760px;margin:0}
  .word{background:linear-gradient(90deg,var(--ember),var(--gold),var(--cyan));
    -webkit-background-clip:text;background-clip:text;color:transparent;font-weight:900}
  .toolbar{display:flex;gap:12px;align-items:center;margin:28px 0 18px;flex-wrap:wrap}
  .search{flex:1;min-width:220px;background:var(--panel);border:1px solid var(--line);
    border-radius:14px;padding:12px 16px;color:var(--ink);outline:none}
  .search:focus{border-color:var(--ember)}
  .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(210px,1fr));gap:18px;padding-bottom:70px}
  .card{background:linear-gradient(160deg,var(--panel),var(--panel2));border:1px solid var(--line);
    border-radius:20px;overflow:hidden;cursor:pointer;transition:.25s;position:relative}
  .card:hover{transform:translateY(-6px);border-color:rgba(251,146,60,.55);
    box-shadow:0 18px 40px rgba(0,0,0,.35)}
  .card img{width:100%;aspect-ratio:3/4;object-fit:cover;display:block;background:#0e1422}
  .card .body{padding:13px 15px 17px}
  .card h3{margin:0;font-size:17px}
  .name-fa{color:var(--gold);font-size:12px;font-weight:700;line-height:1.6;margin-top:2px}
  .detail .name-fa{font-size:14px;margin:0 0 10px}
  .card .meta{color:var(--muted);font-size:12px;margin-top:4px}
  .tag{display:inline-block;font-size:11px;border-radius:999px;padding:2px 9px;
    background:rgba(109,94,252,.18);color:#c4bcff;margin-left:5px}
  .plats{display:flex;gap:8px;flex-wrap:wrap;margin:0 0 16px}
  .plat{cursor:pointer;border:1px solid var(--line);background:var(--panel);color:var(--muted);
    border-radius:999px;padding:6px 14px;font-size:12px;transition:.2s}
  .plat:hover{border-color:var(--ember)}
  .plat.active{border-color:var(--ember);color:var(--ink);background:rgba(251,146,60,.14)}
  .genres{margin:-8px 0 16px}
  .genres .plat.active{border-color:var(--purple);color:var(--ink);background:rgba(109,94,252,.2)}
  .empty{padding:50px;text-align:center;color:var(--muted);border:1px dashed var(--line);border-radius:18px}
  .scrim{position:fixed;inset:0;background:rgba(4,7,13,.78);backdrop-filter:blur(8px);
    z-index:80;opacity:0;pointer-events:none;transition:.25s}
  .scrim.show{opacity:1;pointer-events:auto}
  .sheet{position:fixed;top:0;right:0;bottom:0;width:min(370px,88vw);z-index:90;
    background:var(--panel);border-left:1px solid var(--line);padding:22px;
    transform:translateX(105%);transition:.3s;overflow:auto}
  .sheet.show{transform:translateX(0)}
  .sheet h2{margin-top:0}
  .menu-item{display:block;padding:13px 0;border-bottom:1px solid rgba(148,163,189,.12)}
  .menu-item small{display:block;color:var(--muted);font-size:12px}
  .modal{position:fixed;inset:0;z-index:100;display:grid;place-items:center;padding:18px;
    opacity:0;pointer-events:none;transition:.25s}
  .modal.show{opacity:1;pointer-events:auto}
  .modal-box{width:min(780px,96vw);max-height:92vh;overflow:auto;background:var(--panel);
    border:1px solid var(--line);border-radius:24px;padding:22px;box-shadow:0 30px 90px rgba(0,0,0,.6)}
  .detail{display:grid;grid-template-columns:220px 1fr;gap:22px}
  .detail img{width:100%;border-radius:16px;border:1px solid var(--line)}
  .detail h2{margin:0 0 6px}
  .detail p{color:var(--muted);font-size:14px;white-space:pre-line}
  .video{margin-top:18px;border-radius:16px;overflow:hidden;border:1px solid var(--line);background:#05070d}
  .video iframe{width:100%;aspect-ratio:16/9;border:0;display:block}
  .bazaar{display:inline-flex;align-items:center;justify-content:center;gap:8px;margin-top:18px;
    background:linear-gradient(135deg,#22c55e,#16a34a);color:#fff;padding:12px 22px;
    border-radius:14px;font-weight:800;box-shadow:0 12px 28px rgba(34,197,94,.25)}
  .close{float:left;border:0;background:transparent;color:var(--muted);font-size:26px;cursor:pointer}
  .toast{position:fixed;bottom:24px;left:50%;transform:translateX(-50%) translateY(20px);
    background:var(--panel2);border:1px solid var(--line);padding:10px 18px;border-radius:999px;
    z-index:120;opacity:0;transition:.25s;pointer-events:none}
  .toast.show{opacity:1;transform:translateX(-50%) translateY(0)}
  footer{padding:26px 0 50px;color:var(--muted);font-size:13px;text-align:center;border-top:1px solid rgba(148,163,189,.1)}
  @media(max-width:640px){.detail{grid-template-columns:1fr}.detail img{max-width:240px;margin:auto}}
`;

export function renderSite(settings) {
  const title = escapeHtml(settings.siteTitle || 'farsipsx');
  const telegramUrl = messengerUrl('https://t.me/', settings.telegramId);
  const baleUrl = messengerUrl('https://ble.ir/', settings.baleId);
  const instagramUrl = profileUrl('https://instagram.com/', settings.instagramId,
    ['instagram.com/', 'www.instagram.com/']);
  const youtubeUrlValue = youtubeUrl(settings.youtubeId);
  const aparatUrl = profileUrl('https://www.aparat.com/', settings.aparatId,
    ['aparat.com/', 'www.aparat.com/']);
  return `<!doctype html>
<html lang="fa" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title>
<style>${sharedCss}</style>
</head>
<body>
<header class="topbar"><div class="wrap">
  <a class="brand" href="/"><span class="logo">PS</span><span>farsipsx<small>لذت بازی با زبان فارسی</small></span></a>
  <button class="burger" id="menu-btn">☰ منو</button>
</div></header>

<main class="wrap">
  <section class="hero">
    <h1>${title}</h1>
    <p>همهٔ بازیهای پلی‌استیشن فارسی‌سازی‌شده در یک‌جا. روی هر بازی بزنید تا توضیحات و ویدیوی معرفی آن را ببینید.</p>
  </section>
  <div class="toolbar">
    <input class="search" id="search" placeholder="جستجوی بازی…">
    <span class="tag" id="count">در حال بارگذاری…</span>
  </div>
  <div class="plats" id="platforms"></div>
  <div class="plats genres" id="genres"></div>
  <div class="grid" id="games"></div>
</main>

<div class="scrim" id="scrim"></div>
<aside class="sheet" id="sheet">
  <h2>منو</h2>
  <a class="menu-item" href="/">سایت farsipsx<small>همه بازیها در یکجا</small></a>
  <a class="menu-item" href="#games">فروشگاه<small>بازیهای آمادهٔ پلیاستیشن</small></a>
  <button class="menu-item ghost" id="req-open" style="width:100%;text-align:right">درخواست فارسی‌سازی<small>بازی دلخواهتان را معرفی کنید</small></button>
  <button class="menu-item ghost" id="contact-open" style="width:100%;text-align:right">ارتباط با ما<small>پشتیبانی و پیشنهادها</small></button>
  <a class="menu-item" id="menu-bazaar" href="#" target="_blank" rel="noopener">کافه بازار<small>دانلود اپلیکیشن</small></a>
</aside>

<div class="modal" id="detail-modal"><div class="modal-box">
  <button class="close" id="detail-close">×</button>
  <div class="detail">
    <img id="d-cover" alt="کاور بازی">
    <div>
      <h2 id="d-title"></h2>
      <div class="name-fa" id="d-title-fa"></div>
      <div id="d-tags"></div>
      <p id="d-desc"></p>
    </div>
  </div>
  <div class="video" id="d-video" hidden><iframe id="d-iframe" allowfullscreen allow="autoplay; encrypted-media"></iframe></div>
  <a class="bazaar" id="d-bazaar" href="#" target="_blank" rel="noopener">▶ دانلود از کافه بازار</a>
</div></div>

<div class="modal" id="req-modal"><div class="modal-box">
  <button class="close" data-close="req-modal">×</button>
  <h2>درخواست فارسی‌سازی</h2>
  <p style="color:var(--muted)">بازی مورد نظرتان را معرفی کنید.</p>
  <input class="search" id="req-name" placeholder="نام بازی">
  <textarea class="search" id="req-desc" rows="3" placeholder="توضیح (اختیاری)"></textarea>
  <button class="btn" id="req-submit" style="margin-top:12px">ارسال درخواست</button>
</div></div>

<div class="modal" id="contact-modal"><div class="modal-box">
  <button class="close" data-close="contact-modal">×</button>
  <h2>ارتباط با ما</h2>
  <p style="color:var(--muted)">از طریق پیام‌رسان‌های زیر با پشتیبانی در ارتباط باشید.</p>
  ${telegramUrl
    ? `<a class="btn" href="${escapeHtml(telegramUrl)}" target="_blank" rel="noopener" style="margin-top:10px">تلگرام</a>`
    : '<p style="color:var(--muted)">آیدی تلگرام در پنل ادمین تنظیم نشده است.</p>'}
  ${baleUrl
    ? `<a class="btn" href="${escapeHtml(baleUrl)}" target="_blank" rel="noopener" style="margin-top:10px">بله</a>`
    : '<p style="color:var(--muted)">آیدی بله در پنل ادمین تنظیم نشده است.</p>'}
  ${instagramUrl
    ? `<a class="btn" href="${escapeHtml(instagramUrl)}" target="_blank" rel="noopener" style="margin-top:10px;display:flex;align-items:center;justify-content:center;gap:8px">${socialIcons.instagram}<span>اینستاگرام</span></a>`
    : '<p style="color:var(--muted)">آیدی اینستاگرام در پنل ادمین تنظیم نشده است.</p>'}
  ${youtubeUrlValue
    ? `<a class="btn" href="${escapeHtml(youtubeUrlValue)}" target="_blank" rel="noopener" style="margin-top:10px;display:flex;align-items:center;justify-content:center;gap:8px">${socialIcons.youtube}<span>یوتیوب</span></a>`
    : '<p style="color:var(--muted)">آیدی یوتیوب در پنل ادمین تنظیم نشده است.</p>'}
  ${aparatUrl
    ? `<a class="btn" href="${escapeHtml(aparatUrl)}" target="_blank" rel="noopener" style="margin-top:10px;display:flex;align-items:center;justify-content:center;gap:8px">${socialIcons.aparat}<span>آپارات</span></a>`
    : '<p style="color:var(--muted)">آیدی آپارات در پنل ادمین تنظیم نشده است.</p>'}
</div></div>

<div class="toast" id="toast"></div>
<footer>farsipsx</footer>

<script>
(function(){
  var state = { games: [], bazaar: 'https://cafebazaar.ir/', platform: '', platforms: [], genre: '', genres: [] };
  var $ = function(id){ return document.getElementById(id); };
  function esc(s){ var d=document.createElement('div'); d.textContent=String(s==null?'':s); return d.innerHTML; }
  function toast(msg){ var t=$('toast'); t.textContent=msg; t.classList.add('show'); setTimeout(function(){t.classList.remove('show')},2600); }
  function withParam(url, key, value){
    if(!url) return url;
    return url + (url.indexOf('?')>=0 ? '&' : '?') + key + '=' + encodeURIComponent(value);
  }
  function renderFilterChips(containerId, names, selected, key, allLabel){
    var all=[{name:'',label:allLabel}].concat(names.map(function(name){return {name:name,label:name}}));
    $(containerId).innerHTML=all.map(function(item){
      var active=(selected===item.name)?' active':'';
      return '<button type="button" class="plat'+active+'" data-'+key+'="'+esc(item.name)+'">'+esc(item.label)+'</button>';
    }).join('');
    Array.prototype.forEach.call($(containerId).querySelectorAll('.plat'),function(btn){
      btn.addEventListener('click',function(){
        state[key]=btn.getAttribute('data-'+key);
        renderFilters(); render();
      });
    });
  }
  function renderFilters(){
    var platforms=state.platforms.slice();
    var genres=state.genres.slice();
    state.games.forEach(function(g){
      var p=g.platform||'پلیاستیشن ۱';
      if(platforms.indexOf(p)<0) platforms.push(p);
      if(g.genre && genres.indexOf(g.genre)<0) genres.push(g.genre);
    });
    renderFilterChips('platforms', platforms, state.platform, 'platform', 'همه پلتفرمها');
    renderFilterChips('genres', genres, state.genre, 'genre', 'همه ژانرها');
  }
  function render(){
    var q = ($('search').value||'').trim().toLowerCase();
    var list = state.games.filter(function(g){
      var matchesQuery = !q || (g.name||'').toLowerCase().indexOf(q)>=0 || (g.nameFa||'').toLowerCase().indexOf(q)>=0 || (g.genre||'').toLowerCase().indexOf(q)>=0 || (g.platform||'').toLowerCase().indexOf(q)>=0;
      var matchesPlatform = !state.platform || (g.platform||'پلیاستیشن ۱')===state.platform;
      var matchesGenre = !state.genre || g.genre===state.genre;
      return matchesQuery && matchesPlatform && matchesGenre;
    });
    $('count').textContent = list.length + ' بازی';
    $('games').innerHTML = list.length ? list.map(function(g){
      return '<article class="card" data-slug="'+esc(g.slug)+'">'+
        '<img src="'+esc(g.cover)+'" alt="" loading="lazy">'+
        '<div class="body"><h3>'+esc(g.name)+'</h3>'+
        (g.nameFa?'<div class="name-fa">'+esc(g.nameFa)+'</div>':'')+
        '<div class="meta">'+esc(g.platform||'پلیاستیشن ۱')+(g.year?' · '+esc(g.year):'')+
        (g.genre?' · '+esc(g.genre):'')+'</div></div></article>';
    }).join('') : '<div class="empty">بازیای یافت نشد.</div>';
    Array.prototype.forEach.call(document.querySelectorAll('.card'), function(el){
      el.addEventListener('click', function(){ openGame(el.getAttribute('data-slug')); });
    });
  }
  function openGame(slug){
    var g = state.games.find(function(x){ return x.slug===slug; });
    if(!g) return;
    $('d-cover').src = g.cover;
    $('d-title').textContent = g.name;
    $('d-title-fa').textContent = g.nameFa || '';
    $('d-title-fa').style.display = g.nameFa ? '' : 'none';
    $('d-tags').innerHTML = '<span class="tag">'+esc(g.platform||'پلیاستیشن ۱')+'</span>'+
      (g.genre?'<span class="tag">'+esc(g.genre)+'</span>':'')+
      (g.year?'<span class="tag">'+esc(g.year)+'</span>':'')+
      (g.trailer?'<span class="tag">ویدیو</span>':'');
    $('d-desc').textContent = g.description||'';
    var box = $('d-video');
    if(g.trailer && g.trailer.embedUrl){
      $('d-iframe').src = withParam(g.trailer.embedUrl,'autoplay','0');
      box.hidden = false;
    } else {
      $('d-iframe').removeAttribute('src');
      box.hidden = true;
    }
    $('d-bazaar').href = g.bazaarUrl || state.bazaar;
    $('detail-modal').classList.add('show');
    $('scrim').classList.add('show');
  }
  function closeAll(){
    ['detail-modal','req-modal','contact-modal'].forEach(function(id){ $(id).classList.remove('show'); });
    $('scrim').classList.remove('show');
    $('sheet').classList.remove('show');
  }
  $('menu-btn').addEventListener('click', function(){ $('sheet').classList.add('show'); $('scrim').classList.add('show'); });
  $('scrim').addEventListener('click', closeAll);
  $('detail-close').addEventListener('click', closeAll);
  Array.prototype.forEach.call(document.querySelectorAll('[data-close]'), function(btn){
    btn.addEventListener('click', closeAll);
  });
  $('req-open').addEventListener('click', function(){ closeAll(); $('req-modal').classList.add('show'); $('scrim').classList.add('show'); });
  $('contact-open').addEventListener('click', function(){ closeAll(); $('contact-modal').classList.add('show'); $('scrim').classList.add('show'); });
  $('req-submit').addEventListener('click', function(){
    if(!($('req-name').value||'').trim()){ toast('لطفاً نام بازی را وارد کنید.'); return; }
    closeAll(); toast('درخواست شما ثبت شد. به‌زودی نتیجه را اطلاع می‌دهیم.');
  });
  $('search').addEventListener('input', render);

  fetch('/api/bootstrap').then(function(r){return r.json();}).then(function(cfg){
    state.bazaar = cfg.bazaarUrl || state.bazaar;
    state.platforms = Array.isArray(cfg.platforms) ? cfg.platforms : [];
    state.genres = Array.isArray(cfg.genres) ? cfg.genres : [];
    $('menu-bazaar').href = state.bazaar;
    renderFilters(); render();
  }).catch(function(){});
  fetch('/api/games').then(function(r){return r.json();}).then(function(data){
    state.games = Array.isArray(data)?data:[];
    renderFilters();
    render();
  }).catch(function(){ $('games').innerHTML='<div class="empty">بارگذاری بازیها با خطا مواجه شد.</div>'; });
})();
</script>
</body>
</html>`;
}

export function renderLogin(error) {
  return `<!doctype html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>ورود پنل ادمین — farsipsx</title><style>${sharedCss}
body{display:grid;place-items:center;min-height:100vh}.login{width:min(400px,92vw);background:var(--panel);border:1px solid var(--line);border-radius:22px;padding:28px}
.login input{width:100%;margin:12px 0}.login button{width:100%}.err{color:var(--rose);font-size:13px}
</style></head><body>
<form class="login" method="post" action="/admin/login">
  <div class="brand" style="margin-bottom:18px"><span class="logo">PS</span><span>پنل ادمین<small>farsipsx</small></span></div>
  ${error ? `<p class="err">${escapeHtml(error)}</p>` : ''}
  <input class="search" type="password" name="password" placeholder="رمز عبور ادمین" required autofocus>
  <button class="btn" type="submit">ورود</button>
</form></body></html>`;
}

export function renderAdmin() {
  return `<!doctype html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>پنل ادمین — farsipsx</title><style>${sharedCss}
.admin{max-width:1180px;margin:0 auto;padding:30px 0 70px}
.panel{background:var(--panel);border:1px solid var(--line);border-radius:20px;padding:20px;margin-bottom:22px}
.panel h2{margin-top:0}.fields{display:grid;grid-template-columns:repeat(auto-fit,minmax(230px,1fr));gap:14px}
label{display:block;font-size:13px;color:var(--muted)}label input,label textarea{width:100%;margin-top:5px;padding:10px 12px;min-height:42px}
.table-wrap{overflow-x:auto}
table{width:100%;min-width:1152px;border-collapse:collapse;font-size:14px}th,td{padding:10px 8px;border-bottom:1px solid rgba(148,163,189,.12);text-align:right;vertical-align:top}
th{color:var(--muted);font-size:12px}
td:nth-child(1){min-width:240px}td:nth-child(2){min-width:110px}td:nth-child(3){min-width:120px}
td:nth-child(4){min-width:70px}td:nth-child(5){min-width:190px}td:nth-child(6){min-width:170px}
td:nth-child(7){min-width:100px}td:nth-child(8),td:nth-child(9){min-width:76px}
td input,td textarea,td select{width:100%;min-height:38px;background:var(--bg);color:var(--ink);border:1px solid var(--line);border-radius:8px;padding:8px 10px;font-size:14px}
td textarea{min-height:64px}
.actions{display:flex;gap:8px;flex-wrap:wrap;margin-top:12px}.danger{border-color:rgba(251,113,133,.6);color:#ffd5dc}
.pf-chip{display:inline-flex;align-items:center;gap:8px;background:rgba(34,211,238,.12);border:1px solid rgba(34,211,238,.4);border-radius:999px;padding:6px 12px;font-size:12px;margin:0 6px 6px 0}
.pf-chip.genre{background:rgba(109,94,252,.14);border-color:rgba(167,139,250,.5)}
.pf-chip button{border:0;background:transparent;color:var(--rose);cursor:pointer;font-size:16px;line-height:1;padding:0 2px}
#new-platform,#new-genre{max-width:360px}
pre{white-space:pre-wrap;word-break:break-all;color:var(--muted);font-size:12px;max-height:260px;overflow:auto}
</style></head><body>
<header class="topbar"><div class="wrap">
  <a class="brand" href="/"><span class="logo">PS</span><span>پنل ادمین<small>farsipsx</small></span></a>
  <div style="display:flex;gap:8px"><a class="ghost" href="/" target="_blank">مشاهده سایت</a><a class="ghost" href="/admin/logout">خروج</a></div>
</div></header>
<main class="admin">
  <section class="panel">
    <h2>تنظیمات سایت و آدرسی که اپ میخواند</h2>
    <p style="color:var(--muted);font-size:13px;margin-top:-8px">آدرس <code>bootstrap</code> باید ثابت بماند؛ اپ هر بار از آنجا آخرین آدرس سایت را میخواند.</p>
    <div class="fields">
      <label>آدرس Bootstrap (ثابت)<input id="set-bootstrap" dir="ltr" placeholder="https://xxx.workers.dev/api/bootstrap"></label>
      <label>آدرس سایت (قابل تغییر)<input id="set-site" dir="ltr" placeholder="https://games.example.com"></label>
      <label>لینک پیشفرض کافه بازار<input id="set-bazaar" dir="ltr" placeholder="https://cafebazaar.ir/"></label>
      <label>آیدی تلگرام<input id="set-telegram" dir="ltr" placeholder="@username یا لینک کامل"></label>
      <label>آیدی بله<input id="set-bale" dir="ltr" placeholder="@username یا لینک کامل"></label>
      <label>آیدی اینستاگرام<input id="set-instagram" dir="ltr" placeholder="@username یا لینک کامل"></label>
      <label>آیدی یوتیوب<input id="set-youtube" dir="ltr" placeholder="@channel یا لینک کانال"></label>
      <label>آیدی آپارات<input id="set-aparat" dir="ltr" placeholder="@username یا لینک کامل"></label>
      <label>عنوان سایت<input id="set-title" placeholder="farsipsx | بازیهای پلیاستیشن"></label>
    </div>
    <div class="actions"><button class="btn" id="save-settings">ذخیره تنظیمات</button><button class="ghost" id="sync-all">تازهسازی لیست</button></div>
    <p id="settings-msg" class="err"></p>
  </section>

  <section class="panel">
    <h2>بایوس</h2>
    <p style="color:var(--muted);font-size:13px;margin-top:-8px">لینک جایگزین بایوس برای همهٔ بازی‌ها. اگر خالی بماند، آدرس پیش‌فرض داخل اپ استفاده می‌شود.</p>
    <div class="fields">
      <label>لینک جایگزین بایوس<input id="set-bios" dir="ltr" placeholder="https://.../bios-pack.zip"></label>
    </div>
    <div class="actions"><button class="btn" id="save-bios">ذخیره لینک بایوس</button></div>
    <p id="bios-msg" class="err"></p>
  </section>

  <section class="panel">
    <h2>دستهبندی پلتفرمها</h2>
    <p style="color:var(--muted);font-size:13px;margin-top:-8px">هر پلتفرم جدیدی که اضافه کنید، بلافاصله در فیلتر سایت و در انتخاب پلتفرم بازیها ظاهر میشود.</p>
    <div class="actions">
      <input class="search" id="new-platform" placeholder="نام پلتفرم، مثلاً پلیاستیشن ۳">
      <button class="btn" id="add-platform">افزودن پلتفرم</button>
    </div>
    <div id="platform-list" style="margin-top:14px"></div>
    <p id="platform-msg" class="err"></p>
  </section>

  <section class="panel">
    <h2>دستهبندی ژانرها</h2>
    <p style="color:var(--muted);font-size:13px;margin-top:-8px">ژانرهای دلخواه خود را اضافه کنید تا در سایت و در ویرایش بازیها قابل انتخاب باشند.</p>
    <div class="actions">
      <input class="search" id="new-genre" placeholder="نام ژانر، مثلاً ترسناک">
      <button class="btn" id="add-genre">افزودن ژانر</button>
    </div>
    <div id="genre-list" style="margin-top:14px"></div>
    <p id="genre-msg" class="err"></p>
  </section>

  <section class="panel">
    <h2>بازیها <span class="tag" id="game-count">۰</span></h2>
    <p style="color:var(--muted);font-size:13px;margin-top:-8px">پیش‌فرض، دیتای همان ریلیز بازی استفاده می‌شود. اگر در دسترس نبود، «جایگزین تکی OBB» یا «مانیفست ریلیز جدید چندفایله» را اینجا وارد کنید؛ مقدار جایگزین بر دیتای پیش‌فرض اولویت دارد.</p>
    <div class="table-wrap"><table><thead><tr>
      <th>بازی</th><th>slug</th><th>پلتفرم</th><th>ترتیب</th><th>ویدیو آپارات</th><th>کافه بازار</th><th>نمایش</th><th>ذخیره</th><th>حذف</th>
    </tr></thead><tbody id="admin-games"></tbody></table></div>
  </section>

  <section class="panel">
    <h2>گزارشها</h2>
    <pre id="logs">در حال بارگذاری…</pre>
  </section>
</main>
<script>
(function(){
  var $ = function(id){ return document.getElementById(id); };
  var lists = { platform: ['پلیاستیشن ۱'], genre: [] };
  var listLabels = { platform: 'پلتفرم', genre: 'ژانر' };
  function esc(s){ var d=document.createElement('div'); d.textContent=String(s==null?'':s); return d.innerHTML; }
  function api(url, options){ return fetch(url, Object.assign({headers:{'Content-Type':'application/json'}},options||{})).then(function(r){
    if(r.status===401){ location.href='/admin'; throw new Error('unauthorized'); }
    if(!r.ok) throw new Error('HTTP '+r.status); return r.json();
  }); }
  function loadSettings(){
    api('/admin/api/settings').then(function(s){
      $('set-bootstrap').value=s.bootstrapUrl||''; $('set-site').value=s.siteUrl||'';
      $('set-bazaar').value=s.defaultBazaarUrl||''; $('set-title').value=s.siteTitle||'';
      $('set-telegram').value=s.telegramId||''; $('set-bale').value=s.baleId||'';
      $('set-instagram').value=s.instagramId||''; $('set-youtube').value=s.youtubeId||'';
      $('set-aparat').value=s.aparatId||'';
      $('set-bios').value=s.biosUrl||'';
      lists.platform = Array.isArray(s.platforms) ? s.platforms : ['پلیاستیشن ۱'];
      lists.genre = Array.isArray(s.genres) ? s.genres : [];
      renderChips('platform'); renderChips('genre');
    }).catch(function(){});
  }
  function listMsg(key, text, ok){
    $(''+key+'-msg').textContent = text;
    $(''+key+'-msg').style.color = ok ? 'var(--green)' : 'var(--rose)';
    if (ok) setTimeout(function(){ $(''+key+'-msg').textContent=''; }, 2400);
  }
  function saveList(key, next){
    lists[key] = next;
    renderChips(key);
    var patch = {}; patch[key+'s'] = next;
    return api('/admin/api/settings',{method:'POST',body:JSON.stringify(patch)})
      .then(function(){ listMsg(key,'ذخیره شد.',true); loadGames(); })
      .catch(function(e){ listMsg(key,e.message,false); });
  }
  function renderChips(key){
    $(key+'-list').innerHTML = lists[key].map(function(name, index){
      return '<span class="pf-chip '+key+'">'+esc(name)+'<button type="button" data-index="'+index+'" title="حذف">×</button></span>';
    }).join('') || '<span style="color:var(--muted);font-size:12px">هنوز '+listLabels[key]+'ی اضافه نشده است.</span>';
    Array.prototype.forEach.call($(key+'-list').querySelectorAll('button'), function(btn){
      btn.addEventListener('click', function(){
        var index = Number(btn.getAttribute('data-index'));
        var next = lists[key].filter(function(_, i){ return i !== index; });
        if (!next.length) { listMsg(key,'حداقل یک '+listLabels[key]+' باید بماند.',false); return; }
        saveList(key,next);
      });
    });
  }
  ['platform','genre'].forEach(function(key){
    $('add-'+key).addEventListener('click', function(){
      var name = ($('new-'+key).value||'').trim();
      if (!name) { listMsg(key,'لطفاً نام '+listLabels[key]+' را وارد کنید.',false); return; }
      if (lists[key].indexOf(name) >= 0) { listMsg(key,'این '+listLabels[key]+' قبلاً اضافه شده است.',false); return; }
      $('new-'+key).value = '';
      saveList(key,lists[key].concat([name]));
    });
  });
  function optionsFor(key, current){
    var names = lists[key].slice();
    if (current && names.indexOf(current) < 0) names.push(current);
    var none = current ? '' : '<option value="">— بدون ژانر —</option>';
    return none + names.map(function(name){ return '<option value="'+esc(name)+'"'+(name===current?' selected':'')+'>'+esc(name)+'</option>'; }).join('');
  }
  function loadGames(){
    api('/admin/api/games').then(function(games){
      $('game-count').textContent=games.length;
      $('admin-games').innerHTML=games.map(function(g){
        return '<tr data-slug="'+esc(g.slug)+'">'+
          '<td><input data-f="name" value="'+esc(g.name)+'"><input data-f="nameFa" value="'+esc(g.nameFa||'')+'" placeholder="نام فارسی" style="margin-top:6px"><textarea data-f="description" rows="2">'+esc(g.description)+'</textarea>'+
          '<select data-f="genre">'+optionsFor('genre',g.genre||'')+'</select><input data-f="year" value="'+esc(g.year)+'" placeholder="سال">'+
          '<input data-f="coverUrl" value="'+esc(g.coverUrl||'')+'" placeholder="لینک کاور (اختیاری)" dir="ltr">'+
          '<input data-f="obbUrl" value="'+esc(g.obbUrl||'')+'" placeholder="لینک دانلود دیتا (اختیاری)" dir="ltr">'+
          '<input data-f="altDataUrl" value="'+esc(g.altDataUrl||'')+'" placeholder="جایگزین تکی OBB (اختیاری)" dir="ltr">'+
          '<input data-f="altManifestUrl" value="'+esc(g.altManifestUrl||'')+'" placeholder="مانیفست ریلز جدید چندفایله (اختیاری)" dir="ltr"></td>'+
          '<td dir="ltr">'+esc(g.slug)+'</td>'+
          '<td><select data-f="platform">'+optionsFor('platform',g.platform||'پلیاستیشن ۱')+'</select></td>'+
          '<td><input data-f="sortOrder" type="number" value="'+(g.sortOrder||0)+'"></td>'+
          '<td><input data-f="trailerUrl" dir="ltr" value="'+esc(g.trailerUrl||'')+'" placeholder="https://www.aparat.com/v/..."></td>'+
          '<td><input data-f="bazaarUrl" dir="ltr" value="'+esc(g.bazaarUrl||'')+'" placeholder="خالی = پیشفرض"></td>'+
          '<td><select data-f="published"><option value="1"'+(g.published?' selected':'')+'>منتشر</option><option value="0"'+(!g.published?' selected':'')+'>مخفی</option></select></td>'+
          '<td><button class="btn save">ذخیره</button></td><td><button class="btn danger del">حذف</button></td></tr>';
      }).join('');
      Array.prototype.forEach.call(document.querySelectorAll('.save'), function(btn){
        btn.addEventListener('click', function(){
          var row=btn.closest('tr'); var payload={};
          Array.prototype.forEach.call(row.querySelectorAll('[data-f]'), function(el){
            payload[el.getAttribute('data-f')]=el.value;
          });
          api('/admin/api/games/'+encodeURIComponent(row.getAttribute('data-slug')),{method:'PATCH',body:JSON.stringify(payload)})
            .then(function(){btn.textContent='ذخیره شد';setTimeout(function(){btn.textContent='ذخیره'},1500);}).catch(function(e){alert(e.message)});
        });
      });
      Array.prototype.forEach.call(document.querySelectorAll('.del'), function(btn){
        btn.addEventListener('click', function(){
          var row=btn.closest('tr');
          if(!confirm('از حذف این بازی از کاتالوگ سایت مطمئن هستید؟')) return;
          api('/admin/api/games/'+encodeURIComponent(row.getAttribute('data-slug')),{method:'DELETE'}).then(loadGames);
        });
      });
    }).catch(function(){});
  }
  function loadLogs(){
    api('/admin/api/logs').then(function(d){
      $('logs').textContent=(d||[]).map(function(x){return '['+x.created_at+'] '+x.action+' '+(x.detail||'')}).join('\\n')||'گزارشی وجود ندارد.';
    }).catch(function(){});
  }
  $('save-settings').addEventListener('click', function(){
    var payload={bootstrapUrl:$('set-bootstrap').value,siteUrl:$('set-site').value,
      defaultBazaarUrl:$('set-bazaar').value,siteTitle:$('set-title').value,
      telegramId:$('set-telegram').value,baleId:$('set-bale').value,
      instagramId:$('set-instagram').value,youtubeId:$('set-youtube').value,aparatId:$('set-aparat').value};
    api('/admin/api/settings',{method:'POST',body:JSON.stringify(payload)}).then(function(){
      $('settings-msg').style.color='var(--green)';$('settings-msg').textContent='ذخیره شد.';
      setTimeout(function(){$('settings-msg').textContent=''},2200);
    }).catch(function(e){$('settings-msg').textContent=e.message});
  });
  $('save-bios').addEventListener('click', function(){
    api('/admin/api/settings',{method:'POST',body:JSON.stringify({biosUrl:$('set-bios').value})}).then(function(){
      $('bios-msg').style.color='var(--green)';$('bios-msg').textContent='ذخیره شد.';
      setTimeout(function(){$('bios-msg').textContent=''},2200);
    }).catch(function(e){$('bios-msg').textContent=e.message});
  });
  $('sync-all').addEventListener('click', function(){ api('/admin/api/resync').then(loadGames).catch(function(e){alert(e.message)}); });
  loadSettings(); loadGames(); loadLogs();
})();
</script>
</body></html>`;
}
