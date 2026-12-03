/* farsipsx splash: official-render action-figure showcase */
(function () {
  'use strict';

  /*
   * هر شخصیت با رندر رسمی خودش نمایش داده می‌شود (نه بازسازی دستی).
   * برای افزودن شخصیت جدید فقط یک آبجکت به CAST اضافه کنید و تصویر شفافش را
   * داخل panel/public/cast/ بگذارید.
   */
  var CAST = [
    {
      id: 'crash',
      name: 'Crash Bandicoot',
      game: 'Crash Bandicoot',
      year: '1996',
      img: '/static/cast/crash.webp',
      theme: 'crash',
      move: 'چرخش',
      accent: '#ff8a1f',
      accent2: '#ffd166'
    },
    {
      id: 'paul',
      name: 'Paul Phoenix',
      game: 'Tekken 3',
      year: '1997',
      img: '/static/cast/paul.webp',
      theme: 'paul',
      move: 'مشت ققنوس',
      accent: '#ff5a2e',
      accent2: '#ffd24d'
    },
    {
      id: 'jin',
      name: 'Jin Kazama',
      game: 'Tekken 3',
      year: '1997',
      img: '/static/cast/jin.webp',
      theme: 'jin',
      scene: 'paul',
      tag: 'TEKKEN 3',
      sub: 'JIN KAZAMA · 1997 · PS1',
      move: 'مشت باد خدای برقی',
      accent: '#7fb6ff',
      accent2: '#e8f1ff'
    },
    {
      id: 'king',
      name: 'King',
      game: 'Tekken 3',
      year: '1997',
      img: '/static/cast/king.webp',
      theme: 'king',
      scene: 'paul',
      tag: 'TEKKEN 3',
      sub: 'KING · 1997 · PS1',
      move: 'چرخش پا',
      accent: '#f2c14e',
      accent2: '#fff0c4'
    },
    {
      id: 'coco',
      name: 'Coco Bandicoot',
      game: 'Crash Bandicoot 2',
      year: '1997',
      img: '/static/cast/coco.webp',
      theme: 'coco',
      scene: 'crash',
      tag: 'CRASH BANDICOOT 2',
      sub: 'COCO BANDICOOT · 1997 · PS1',
      move: 'چرخش توربو',
      accent: '#5fb0ff',
      accent2: '#ffd166'
    },
    {
      id: 'goku',
      name: 'Son Goku',
      game: 'Dragon Ball',
      year: '1986',
      img: '/static/cast/goku.webp',
      theme: 'goku',
      scene: 'goku',
      tag: 'DRAGON BALL',
      sub: 'SON GOKU · KAMEHAMEHA',
      move: 'کامهامها',
      accent: '#ff7a1f',
      accent2: '#ffe08a'
    },
    {
      id: 'pepsiman',
      name: 'Pepsiman',
      game: 'Pepsiman',
      year: '1996',
      img: '/static/cast/pepsiman.png',
      theme: 'pepsiman',
      scene: 'pepsiman',
      tag: 'PEPSIMAN',
      sub: 'PEPSIMAN · PS1',
      move: 'دشت پرسرعت',
      accent: '#2e7bff',
      accent2: '#ff2e3a'
    },
    {
      id: 'law',
      name: 'Marshall Law',
      game: 'Tekken 3',
      year: '1997',
      img: '/static/cast/law.webp',
      theme: 'law',
      scene: 'paul',
      tag: 'TEKKEN 3',
      sub: 'MARSHALL LAW · 1997 · PS1',
      move: 'مشت چکش',
      accent: '#ffd24d',
      accent2: '#fff0c4'
    },
    {
      id: 'xiaoyu',
      name: 'Ling Xiaoyu',
      game: 'Tekken 3',
      year: '1997',
      img: '/static/cast/xiaoyu.webp',
      theme: 'xiaoyu',
      scene: 'paul',
      tag: 'TEKKEN 3',
      sub: 'LING XIAOYU · 1997 · PS1',
      move: 'چرخش دوتایی',
      accent: '#ff9ad5',
      accent2: '#ffe6f4'
    },
    {
      id: 'aku-aku',
      name: 'Aku Aku',
      game: 'Crash Bandicoot',
      year: '1996',
      img: '/static/cast/aku.webp',
      theme: 'akuaku',
      scene: 'crash',
      tag: 'CRASH BANDICOOT',
      sub: 'AKU AKU · 1996 · PS1',
      move: 'حمایت جادویی',
      accent: '#8a5a2b',
      accent2: '#e8c24a'
    }
  ];

  var SCENES = {
    crash: {
      tag: 'CRASH BANDICOOT',
      sub: '1996 · PS1',
      props:
        '<div class="prop crate" aria-hidden="true"><img src="/static/cast/tnt.webp" alt=""></div>' +
        '<div class="prop wumpa w1" aria-hidden="true"><img src="/static/cast/wumpa.webp" alt=""></div>' +
        '<div class="prop wumpa w2" aria-hidden="true"><img src="/static/cast/wumpa.webp" alt=""></div>' +
        '<div class="prop wumpa w3" aria-hidden="true"><img src="/static/cast/wumpa.webp" alt=""></div>' +
        '<div class="prop aku" aria-hidden="true"><img src="/static/cast/aku.webp" alt=""></div>' +
        '<div class="prop impact" aria-hidden="true"></div>'
    },
    paul: {
      tag: 'TEKKEN 3',
      sub: 'PAUL PHOENIX · 1997 · PS1',
      props:
        '<div class="prop makiwara" aria-hidden="true"><span></span></div>' +
        '<div class="prop impact" aria-hidden="true"></div>'
    },
    goku: {
      tag: 'DRAGON BALL',
      sub: 'SON GOKU · KAMEHAMEHA',
      props: '<div class="prop impact" aria-hidden="true"></div>'
    },
    pepsiman: {
      tag: 'PEPSIMAN',
      sub: 'PEPSIMAN · PS1',
      props:
        '<div class="prop pepsi p1" aria-hidden="true"></div>' +
        '<div class="prop pepsi p2" aria-hidden="true"></div>' +
        '<div class="prop impact" aria-hidden="true"></div>'
    }
  };

  // مسیر asset: روی وب «/static/cast/» و داخل اندروید «cast/» (file:///android_asset/)
  var CAST_ROOT = window.PS1_CAST_ROOT || '/static/cast/';
  function asset(p) {
    if (typeof p !== 'string') return p;
    var k = '/static/cast/';
    return p.indexOf(k) === 0 ? (CAST_ROOT + p.slice(k.length)) : p;
  }
  function rewriteAssets(html) {
    return (html || '').split('/static/cast/').join(CAST_ROOT);
  }

  function sceneHTML(c) {
    var s = SCENES[c.scene || c.theme] || SCENES.crash;
    var tag = c.tag || s.tag;
    var sub = c.sub || s.sub;
    var img = asset(c.img);
    return '<div class="stage-bg"></div>' +
      '<div class="stage-grid"></div>' +
      '<div class="stage-spot"></div>' +
      rewriteAssets(s.props) +
      '<div class="speedlines"></div>' +
      '<div class="dust"></div>' +
      '<div class="platform"></div>' +
      '<div class="figure">' +
        '<div class="figure-anim">' +
          '<div class="figure-inner">' +
            '<img class="figure-img" src="' + img + '" alt="' + c.name + '" draggable="false">' +
            '<div class="figure-mirror"><img src="' + img + '" alt="" aria-hidden="true" draggable="false"></div>' +
          '</div>' +
        '</div>' +
      '</div>' +
      '<div class="stage-tag"><b>' + tag + '</b><small>' + sub + '</small></div>' +
      '<div class="splash-l10n" dir="rtl" lang="fa"><strong>farsipsx</strong><span>«لذت بازی با زبان فارسی»</span><small>«تقدیم به گیمرهای فارسیزبان دنیا»</small></div>';
  }

  var host = document.querySelector('[data-cast-stage]');
  if (!host) return;

  var item = document.querySelector('.item');
  var box = document.createElement('div');
  box.className = 'cast-box';
  box.innerHTML =
    '<span>شخصیت رسمی:</span><b id="cast-name">—</b>' +
    '<span class="cast-nav">' +
      '<button type="button" id="cast-prev" aria-label="شخصیت قبلی">◀</button>' +
      '<button type="button" id="cast-next" aria-label="شخصیت بعدی">▶</button>' +
    '</span>' +
    '<button type="button" id="cast-move">حرکت ویژه</button>' +
    '<small id="cast-count"></small>';
  if (item) item.appendChild(box);

  var nameEl = document.getElementById('cast-name');
  var countEl = document.getElementById('cast-count');
  var moveBtn = document.getElementById('cast-move');
  var prevBtn = document.getElementById('cast-prev');
  var nextBtn = document.getElementById('cast-next');
  var current = -1;
  var spinTimer = 0;

  function play() {
    host.classList.remove('is-spinning');
    void host.offsetWidth;
    host.classList.add('is-spinning');
    clearTimeout(spinTimer);
    spinTimer = setTimeout(function () {
      host.classList.remove('is-spinning');
    }, 1250);
  }

  function render(i) {
    current = i;
    var c = CAST[i];
    host.innerHTML = sceneHTML(c);
    if (nameEl) nameEl.textContent = c.name; // نام فارسی/انگلیسی در پنل راست
    if (countEl) countEl.textContent = CAST.length > 1 ? ((i + 1) + ' از ' + CAST.length) : 'رندر رسمی';
    host.style.setProperty('--accent', c.accent);
    host.style.setProperty('--accent2', c.accent2);
    host.dataset.theme = c.theme;
    host.classList.remove('is-spinning');
    if (moveBtn) moveBtn.textContent = 'حرکت ویژه · ' + (c.move || 'نمایش');
  }

  function advance(dir) {
    if (CAST.length < 2) return;
    render((current + dir + CAST.length) % CAST.length);
  }

  window.PS1_CAST = CAST;
  render(0);

  if (moveBtn) moveBtn.addEventListener('click', play);
  if (prevBtn) prevBtn.addEventListener('click', function () { advance(-1); });
  if (nextBtn) nextBtn.addEventListener('click', function () { advance(1); });

  // هر چند ثانیه شخصیت بعدی را نشان بده و حرکت ویژهٔ او را بزن
  setInterval(function () {
    if (document.visibilityState !== 'visible') return;
    advance(1);
    setTimeout(play, 1400);
  }, 3000);

  // تصویر را قبل از نمایش کامل، پیش‌بارگذاری می‌کنیم تا پرش نداشته باشیم.
  CAST.forEach(function (c) { var im = new Image(); im.src = asset(c.img); });
})();
