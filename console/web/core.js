/* 공통: API, 라우터, 화면 틀, 작은 도구 */
(function () {
  'use strict';
  const App = (window.App = { views: {}, cache: {} });

  // ---------- 도구 ----------
  App.esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  App.n = (v) => (v == null ? '—' : Number(v).toLocaleString('ko-KR'));
  // 서비스명과 로고(등호: 원본과 변환본이 같다). 파비콘 파일은 console/design/brand/make_icons.py 로 만든다
  App.BRAND = 'Paritas';
  App.brandMark = () => '<svg viewBox="0 0 32 32" aria-hidden="true"><rect width="32" height="32" rx="7"/><path d="M8.5 12H14.7M17.3 12H23.5M8.5 20H23.5"/></svg>';
  App.icon = (id, cls) => `<svg class="i${cls ? ' ' + cls : ''}" aria-hidden="true"><use href="#i-${id}"/></svg>`;
  App.bytes = (b) => (b < 1024 ? `${App.n(b)} B` : b < 1048576 ? `${(b / 1024).toFixed(1)} KB` : `${(b / 1048576).toFixed(2)} MB`);
  App.time = (iso) => {
    if (!iso) return '—';
    const d = new Date(iso);
    const p = (x) => String(x).padStart(2, '0');
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
  };
  App.dataset = (id) => ({
    carddemo: 'CardDemo 원본', edge: '경계값', 'trn-empty': '거래 0건', 'trn-one': '거래 1건',
    'trn-bytes': '바이트 보존', 'missing-custfile': '고객 파일 없음', boundary: '분기 경계 입력', zos: '운영 데이터',
  }[id] || id);
  App.datasetNote = (id) => ({
    carddemo: 'AWS CardDemo 배포 데이터를 그대로 사용',
    edge: '조회 실패·음수·0·없는 키 등 예외 경로를 지나가도록 구성한 데이터',
    zos: '운영 Job 실행 직전에 뜬 데이터로 원본·변환본을 돌리고 실행 직후 운영 결과와 맞춘 3자 비교',
    boundary: '원본 조건의 비교 상수·88 값·없는 키에서 자동으로 만든 레코드를 원본 입력 뒤에 붙인 데이터',
    'trn-empty': '일일 거래 파일이 비어 있을 때 파일 끝 직후 처리',
    'trn-one': '일일 거래 1건, 마지막 레코드를 파일 끝 뒤 한 번 더 조회하는 경로',
    'trn-bytes': '한글(UTF-8·EUC-KR), 음수 금액, 제어 바이트, 숫자가 아닌 계좌번호',
    'missing-custfile': '고객 파일이 없을 때 상태 35와 비정상 종료(반환 코드 16)',
  }[id] || '');

  const STATUS = {
    verified: ['ok', 'check', '동등성 확인'],
    unverified: ['mute', 'shield', '검증 전'],
    mismatch: ['err', 'x', '불일치'],
    blocked: ['warn', 'alert', '보완 필요'],
    'parse-failed': ['err', 'alert', '분석 실패'],
  };
  App.statusInfo = (s) => STATUS[s] || ['mute', 'shield', s];
  App.statusBadge = (s, extra) => {
    const [cls, ic, label] = App.statusInfo(s);
    return `<span class="badge ${cls}">${App.icon(ic)}${label}${extra ? ` <span class="num">${extra}</span>` : ''}</span>`;
  };

  App.toast = (msg) => {
    const el = document.createElement('div');
    el.className = 'toast';
    el.textContent = msg;
    document.getElementById('toasts').appendChild(el);
    setTimeout(() => el.remove(), 2600);
  };
  App.copy = async (text, what) => {
    try {
      await navigator.clipboard.writeText(text);
      App.toast(`${what || '내용'}을 복사했습니다`);
    } catch (e) {
      App.toast('복사하지 못했습니다. 직접 선택해 복사해 주세요');
    }
  };
  App.cmd = (text) => `<span class="cmd"><code>${App.esc(text)}</code><button class="icon-btn" type="button" data-copy="${App.esc(text)}" aria-label="명령 복사">${App.icon('copy')}</button></span>`;

  // ---------- API ----------
  // 세션 쿠키는 HttpOnly 라 화면에서 읽지 않는다. GET 이 아닌 요청에는 로그인 때 받은 CSRF 토큰을 붙인다.
  App.session = null;
  App.lastApi = Date.now();
  App.api = async (path, opts) => {
    const o = Object.assign({ credentials: 'same-origin' }, opts || {});
    const method = (o.method || 'GET').toUpperCase();
    o.headers = Object.assign({}, o.headers || {});
    if (o.json !== undefined) {
      o.body = JSON.stringify(o.json);
      o.headers['Content-Type'] = 'application/json';
      delete o.json;
    }
    if (method !== 'GET' && App.session) o.headers['X-C2J-CSRF'] = App.session.csrf;
    let res;
    try {
      res = await fetch(path, o);
    } catch (e) {
      if (e.name === 'AbortError') throw e;
      const err = new Error('콘솔 서버에 연결할 수 없습니다. 서버가 실행 중인지 확인해 주세요.');
      err.status = 0;
      throw err;
    }
    if (o.raw && res.ok) { App.lastApi = Date.now(); return res; }
    let body = null;
    try { body = await res.json(); } catch (e) { /* 본문 없음 */ }
    if (!res.ok) {
      const err = new Error((body && body.error) || `요청을 처리하지 못했습니다 (${res.status})`);
      err.status = res.status;
      err.body = body || {};
      if (res.status === 401 && !path.startsWith('/api/auth/login') && App.onLoggedOut) App.onLoggedOut(err.body.expired);
      if (res.status === 403 && err.body.mustChange && App.onMustChange) App.onMustChange();
      if (res.status === 423 && !path.startsWith('/api/auth/login') && App.onLocked) App.onLocked(err.message);
      throw err;
    }
    App.lastApi = Date.now();
    return body;
  };
  /** GET 으로 파일을 받아 저장한다(서버가 감사 기록을 남긴다). 받은 파일 이름과 크기를 돌려준다. */
  App.download = async (path, fallbackName) => {
    const res = await App.api(path, { raw: true });
    const cd = res.headers.get('Content-Disposition') || '';
    const m = cd.match(/filename="([^"]+)"/);
    const name = m ? m[1] : fallbackName;
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = Object.assign(document.createElement('a'), { href: url, download: name });
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    return { name, size: blob.size, blob };
  };
  App.overview = async (force) => {
    if (!App.cache.overview || force) App.cache.overview = await App.api('/api/overview');
    return App.cache.overview;
  };

  // ---------- 상태 화면 ----------
  App.errorView = (err, retry) => `
    <div class="alert err" role="alert">${App.icon('alert')}
      <div><b>${err.status === 404 ? '찾을 수 없습니다' : '화면을 불러오지 못했습니다'}</b><p>${App.esc(err.message)}</p>
      <div class="actions" style="margin-top:10px">${retry ? '<button class="btn sm" type="button" data-retry>다시 시도</button>' : ''}<a class="btn sm" href="#/">인벤토리로</a></div></div>
    </div>`;
  App.skeleton = (rows) => `<div class="card"><div class="card-body stack">${Array.from({ length: rows || 6 }, (_, i) => `<div class="sk" style="width:${92 - (i % 3) * 14}%"></div>`).join('')}</div></div>`;

  // ---------- 라우터 ----------
  // [변환만] COBOL→Java 변환 화면(인벤토리·코드 비교)만 연다. 다른 화면은 주석을 풀면 돌아온다.
  const routes = [
    [/^#?\/?$/, 'inventory', [], 'inventory'],
    // [/^#\/graph\/?$/, 'graph', [], 'graph'],  // [변환만] 변환 외 화면 숨김
    [/^#\/programs\/?$/, 'code', [], 'programs'],
    [/^#\/programs\/([A-Za-z0-9_-]+)$/, 'code', ['id'], 'programs'],
    // [/^#\/runs\/?$/, 'runs', [], 'runs'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/javamap\/?$/, 'javamap', [], 'javamap'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/runs\/([A-Za-z0-9_-]+)\/([A-Za-z0-9_-]+)$/, 'run', ['program', 'dataset'], 'runs'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/approvals\/?$/, 'approvals', [], 'approvals'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/approvals\/([A-Za-z0-9_-]+)$/, 'approval', ['id'], 'approvals'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/reports\/([A-Za-z0-9_-]+)$/, 'report', ['id'], 'approvals'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/rules\/?$/, 'rules', [], 'rules'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/nist\/?$/, 'nist', [], 'nist'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/audit\/?$/, 'audit', [], 'audit'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/admin\/users\/?$/, 'users', [], 'users'],  // [변환만] 변환 외 화면 숨김
    // [/^#\/admin\/ai\/?$/, 'aiPolicy', [], 'ai'],  // [변환만] 변환 외 화면 숨김
  ];
  let renderSeq = 0;
  App.route = async () => {
    const raw = location.hash || '#/';
    const [hash, qs] = raw.split('?');
    const query = Object.fromEntries(new URLSearchParams(qs || ''));
    if (!App.session) { App.after = raw; App.showLogin(); return; }
    let found = null;
    for (const [re, view, keys, nav] of routes) {
      const m = hash.match(re);
      if (m) {
        const params = {};
        keys.forEach((k, i) => (params[k] = decodeURIComponent(m[i + 1])));
        found = { view, params, nav };
        break;
      }
    }
    App.closeModal();
    App.renderShell(found ? found.nav : '');
    const main = document.getElementById('main');
    window.scrollTo(0, 0);
    const seq = ++renderSeq;
    if (!found) {
      main.innerHTML = App.errorView({ status: 404, message: '없는 화면입니다.' });
      return;
    }
    const run = async () => {
      try {
        await App.views[found.view](main, found.params, query, () => seq === renderSeq);
      } catch (err) {
        if (seq !== renderSeq || err.status === 401 || (err.body && err.body.mustChange)) return;
        if (err.status === 403) { main.innerHTML = App.forbidden(err.message); return; }
        main.innerHTML = App.errorView(err, err.status !== 404);
        const r = main.querySelector('[data-retry]');
        if (r) r.addEventListener('click', run);
      }
    };
    await run();
  };
  App.go = (hash) => { if (location.hash === hash) App.route(); else location.hash = hash; };

  // ---------- 시작 ----------
  App.start = async () => {
    document.addEventListener('click', (e) => {
      const c = e.target.closest('[data-copy]');
      if (c) App.copy(c.dataset.copy, '명령');
    });
    window.addEventListener('hashchange', App.route);
    try {
      App.hint = (await App.api('/api/auth/hint')).accounts || [];
    } catch (e) {
      App.hint = [];
    }
    try {
      App.session = await App.api('/api/auth/me');
    } catch (e) {
      App.session = null;
    }
    if (App.session && App.session.mustChange) { App.onMustChange(); return; }
    App.route();
  };
})();
