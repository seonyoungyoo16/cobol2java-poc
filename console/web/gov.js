/* 통제 공용: 로그인·비밀번호 변경, 셸(메뉴·내 정보·세션 시계), 대화상자, 역할·상태 표기 */
(function () {
  'use strict';
  const { esc, icon } = App;

  App.ROLES = {
    dev: { label: '전환 개발자', short: '개발' },
    qa: { label: '검토자', short: '검토' },
    approver: { label: '승인자', short: '승인' },
    sec: { label: '보안관리자', short: '보안' },
  };
  App.ACTIONS = {
    LOGIN_OK: '로그인', LOGIN_FAIL: '로그인 실패', ACCOUNT_LOCKED: '계정 잠김', ACCOUNT_UNLOCKED: '잠금 해제', LOGOUT: '로그아웃',
    SESSION_EXPIRED: '세션 만료', DENIED: '권한 없음', REAUTH_FAIL: '본인 확인 실패', PASSWORD_CHANGED: '비밀번호 변경',
    SOURCE_VIEWED: '소스 조회', JAVA_DOWNLOADED: '변환본 내려받기', RUN_VIEWED: '검증 결과 조회', GRAPH_EXPORTED: '의존성 지도 내보내기', JAVAMAP_VIEWED: 'Java 지도 조회', JAVAMAP_REBUILD_REQUESTED: 'Java 지도 다시 만들기 요청', JAVAMAP_REBUILT: 'Java 지도 다시 만들기',
    APPROVAL_REQUESTED: '승인 요청', APPROVAL_REVIEWED: '검토 완료', APPROVAL_APPROVED: '이관 승인', APPROVAL_REJECTED: '반려', APPROVAL_INVALIDATED: '승인 무효',
    EVIDENCE_EXPORTED: '증적 패키지 내려받기', REPORT_VIEWED: '증적 보고서 조회',
    AI_SENT: 'AI 외부 전송', AI_FAILED: 'AI 전송 실패', AI_BLOCKED: 'AI 전송 차단', AI_POLICY_CHANGED: 'AI 정책 변경', AI_TESTED: 'AI 연결 시험',
    USER_CREATED: '사용자 추가', ROLE_CHANGED: '역할 변경', AUDIT_VERIFIED: '무결성 점검', AUDIT_EXPORTED: '감사 기록 내보내기',
  };
  App.ACTION_GROUPS = [
    ['접속', ['LOGIN_OK', 'LOGIN_FAIL', 'ACCOUNT_LOCKED', 'ACCOUNT_UNLOCKED', 'LOGOUT', 'SESSION_EXPIRED', 'DENIED', 'REAUTH_FAIL', 'PASSWORD_CHANGED']],
    ['조회·내려받기', ['SOURCE_VIEWED', 'JAVA_DOWNLOADED', 'RUN_VIEWED', 'REPORT_VIEWED', 'EVIDENCE_EXPORTED', 'GRAPH_EXPORTED', 'JAVAMAP_VIEWED']],
    ['Java 지도', ['JAVAMAP_REBUILD_REQUESTED', 'JAVAMAP_REBUILT']],
    ['승인', ['APPROVAL_REQUESTED', 'APPROVAL_REVIEWED', 'APPROVAL_APPROVED', 'APPROVAL_REJECTED', 'APPROVAL_INVALIDATED']],
    ['AI 외부 전송', ['AI_SENT', 'AI_FAILED', 'AI_BLOCKED', 'AI_POLICY_CHANGED', 'AI_TESTED']],
    ['관리', ['USER_CREATED', 'ROLE_CHANGED', 'AUDIT_VERIFIED', 'AUDIT_EXPORTED']],
  ];
  App.STATES = {
    none: { label: '요청 전', cls: 'mute' },
    requested: { label: '검토 대기', cls: 'info' },
    reviewed: { label: '승인 대기', cls: 'warn' },
    approved: { label: '확정', cls: 'ok' },
    rejected: { label: '반려', cls: 'err' },
    invalid: { label: '무효', cls: 'err' },
    blocked: { label: '대상 아님', cls: 'mute' },
  };
  App.VERB = { request: '승인 요청', review: '검토 완료', approve: '이관 승인', reject: '반려', invalidate: '승인 무효' };

  // ---------- 표기 ----------
  const dtf = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false });
  App.fmt = (iso, sec) => { if (!iso) return '—'; const s = dtf.format(new Date(iso)); return sec ? s : s.slice(0, 16); };
  App.short = (h, k) => (h ? `${String(h).slice(0, k || 10)}…` : '—');
  App.badge = (state) => { const s = App.STATES[state] || App.STATES.none; return `<span class="badge ${s.cls}">${s.label}</span>`; };
  App.avatar = (name, role, sm) => `<span class="avatar ${sm ? 'sm' : ''} r-${esc(role || 'system')}" aria-hidden="true">${esc(name ? (name.length > 1 ? name.slice(1) : name) : '시')}</span>`;
  App.head = (crumbs, title, sub, actions) => `
    <div class="crumbs">${crumbs.map(([t, h]) => (h ? `<a href="${h}">${esc(t)}</a>` : `<span>${esc(t)}</span>`)).join('<span>/</span>')}</div>
    <div class="page-head"><div><h1>${title}</h1>${sub ? `<p class="page-sub">${sub}</p>` : ''}</div><div class="actions">${actions || ''}</div></div>`;
  App.forbidden = (msg) => `<div class="card"><div class="empty">${icon('lock')}<h3>이 화면을 볼 권한이 없습니다</h3><p>${esc(msg && msg !== '역할 권한 없음' ? msg : '필요하면 보안관리자에게 역할 변경을 요청하세요.')}</p><a class="btn" href="#/">인벤토리로</a></div></div>`;
  App.me = () => App.session;
  App.role = () => (App.session ? App.session.role : '');

  // ---------- 대화상자 ----------
  let lastFocus = null;
  function escClose(e) { if (e.key === 'Escape') App.closeModal(); }
  App.closeModal = () => {
    const m = document.getElementById('modal');
    if (!m || !m.innerHTML) return;
    m.innerHTML = '';
    document.removeEventListener('keydown', escClose);
    if (lastFocus && lastFocus.focus && document.contains(lastFocus)) lastFocus.focus();
  };
  /** onSubmit(form) 이 문자열을 돌려주면 오류로 보여 주고 닫지 않는다. false 를 돌려주면 그대로 둔다. */
  App.modal = ({ title, body, submit, danger, onSubmit, wide, cancel }) => {
    lastFocus = document.activeElement;
    const m = document.getElementById('modal');
    m.innerHTML = `<div class="modal-scrim"></div>
      <form class="modal ${wide ? 'wide' : ''}" role="dialog" aria-modal="true" aria-labelledby="mTitle" novalidate>
        <div class="modal-head"><h2 id="mTitle">${title}</h2><button class="icon-btn" type="button" data-close aria-label="닫기">${icon('x')}</button></div>
        <div class="modal-body">${body}<div class="form-err" id="mErr" role="alert" hidden></div></div>
        <div class="modal-foot"><button class="btn" type="button" data-close>${cancel || (submit ? '취소' : '닫기')}</button>${submit ? `<button class="btn ${danger ? 'danger' : 'primary'}" type="submit">${submit}</button>` : ''}</div>
      </form>`;
    const f = m.querySelector('form');
    m.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', App.closeModal));
    m.querySelector('.modal-scrim').addEventListener('click', App.closeModal);
    document.addEventListener('keydown', escClose);
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!onSubmit) { App.closeModal(); return; }
      const btn = f.querySelector('[type=submit]');
      if (btn) btn.disabled = true;
      let err;
      try {
        err = await onSubmit(f);
      } catch (x) {
        err = x.status === 401 ? undefined : x.message;
      }
      if (btn) btn.disabled = false;
      if (typeof err === 'string') {
        const el = f.querySelector('#mErr');
        el.textContent = err;
        el.hidden = false;
      } else if (err !== false) App.closeModal();
    });
    const first = f.querySelector('textarea, input:not([type=hidden]):not([type=checkbox]):not([type=radio]):not([readonly]), select, .modal-foot .btn');
    if (first) first.focus();
    return f;
  };
  /** 비밀번호 재확인 칸. 교육용 계정 모드면 본인 계정 값을 미리 채운다. */
  App.hintPw = (id) => { const h = (App.hint || []).find((x) => x.id === id); return h ? h.password : ''; };
  App.reauthField = () => `<label class="field"><span>비밀번호 확인 <small>본인 확인을 위해 다시 입력합니다</small></span>
      <span class="input">${icon('lock')}<input type="password" name="pw" autocomplete="current-password" value="${esc(App.hintPw(App.session.id))}" required></span></label>`;

  // ---------- 로그인 ----------
  /** 처음 부여된 비밀번호를 그대로 쓰는 계정 목록 (서버가 초기 계정 모드일 때만 내려온다). 누르면 로그인 칸을 채운다. */
  App.loginAccounts = (hint, current) => {
    const order = ['dev', 'qa', 'approver', 'sec'];
    const sorted = [...hint].sort((a, b) => order.indexOf(a.role) - order.indexOf(b.role));
    return `<section class="login-accts" aria-labelledby="acctTitle">
      <div class="acct-head"><h3 id="acctTitle">접속 계정</h3>
        <p>역할마다 할 수 있는 일이 다릅니다. 계정을 누르면 아이디와 비밀번호가 채워집니다.</p></div>
      <ul class="acct-list">${sorted.map((a) => `<li><button class="acct" type="button" data-id="${esc(a.id)}" aria-pressed="${a.id === current}">
        <span class="avatar r-${esc(a.role)}" aria-hidden="true">${esc(a.name.slice(1))}</span>
        <span class="acct-who"><b>${esc(a.name)}</b><span>${esc(a.dept)}</span></span>
        <span class="role-tag role-${esc(a.role)}">${esc(a.roleLabel)}</span>
        <span class="acct-id mono">${esc(a.id)}</span></button></li>`).join('')}</ul>
      <div class="acct-foot"><span>비밀번호 <b class="mono acct-pw" data-pw="${esc(sorted[0].password)}">••••••••</b> <small>모든 계정 같음</small></span>
        <button class="btn sm" type="button" data-showpw aria-pressed="false">보기</button></div>
      <p class="acct-note">처음 로그인할 때 받은 비밀번호입니다. 비밀번호를 바꾼 계정은 이 목록에서 빠집니다.</p>
    </section>`;
  };
  App.loginNotice = '';
  App.showLogin = () => {
    stopClock();
    App.closeModal();
    const root = document.getElementById('root');
    const hint = App.hint || [];
    const lastId = localStorage.getItem('c2j.lastId');
    const seedId = hint.some((h) => h.id === lastId) ? lastId : hint.length ? hint[0].id : (lastId || '');
    root.innerHTML = `<div class="login">
      <section class="login-side" aria-hidden="true">
        <div class="login-brand"><span class="brand-mark">${App.brandMark()}</span><b>${App.BRAND}</b></div>
        <h1>원본과 같다는 것을<br>증명하고, 승인하고, 남깁니다</h1>
        <ul class="login-points">
          <li>${icon('shield')}<span><b>동등성 검증</b>원본 COBOL과 변환 Java의 실행 결과를 바이트 단위로 대조</span></li>
          <li>${icon('stamp')}<span><b>직무 분리 승인</b>요청·검토·이관 승인을 서로 다른 담당자가 처리</span></li>
          <li>${icon('hash')}<span><b>변경 불가 감사 기록</b>모든 접속과 처리를 해시 체인으로 연결해 보관</span></li>
        </ul>
      </section>
      <section class="login-main">
        <form class="login-card" id="loginForm" novalidate>
          <h2>로그인</h2>
          <p class="login-sub">사내 계정으로 로그인하세요.</p>
          ${App.loginNotice ? `<div class="alert warn">${icon('clock')}<div><p>${esc(App.loginNotice)}</p></div></div>` : ''}
          <div class="form-err alert err" id="loginErr" role="alert" hidden></div>
          <label class="field"><span>아이디</span>
            <span class="input">${icon('users')}<input name="id" ${hint.length ? 'list="ids"' : ''} autocomplete="username" value="${esc(seedId)}" required></span></label>
          ${hint.length ? `<datalist id="ids">${hint.map((x) => `<option value="${esc(x.id)}">${esc(x.name)} · ${esc(x.roleLabel)}</option>`).join('')}</datalist>` : ''}
          <label class="field"><span>비밀번호</span>
            <span class="input">${icon('lock')}<input name="pw" type="password" autocomplete="current-password" value="${esc(App.hintPw(seedId))}" required></span></label>
          <button class="btn primary block" type="submit">로그인</button>
          <p class="login-help">비밀번호를 잊었거나 계정이 잠기면 정보보호부 보안관리자에게 잠금 해제를 요청하세요.</p>
        </form>
        ${hint.length ? App.loginAccounts(hint, seedId) : ''}
        <p class="login-legal">${icon('shield')}인가된 사용자만 접속할 수 있습니다. 접속 및 처리 기록은 내부 규정에 따라 5년간 보관됩니다.</p>
      </section>
    </div>`;
    App.loginNotice = '';
    const f = root.querySelector('#loginForm');
    const mark = () => root.querySelectorAll('.acct').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.id === f.id.value.trim())));
    f.id.addEventListener('change', () => { const pw = App.hintPw(f.id.value.trim()); if (pw) f.pw.value = pw; mark(); });
    f.id.addEventListener('input', mark);
    root.querySelectorAll('.acct').forEach((b) => b.addEventListener('click', () => {
      f.id.value = b.dataset.id;
      f.pw.value = App.hintPw(b.dataset.id);
      root.querySelector('#loginErr').hidden = true;
      mark();
      f.querySelector('[type=submit]').focus();
    }));
    root.querySelectorAll('[data-showpw]').forEach((b) => b.addEventListener('click', () => {
      const on = b.getAttribute('aria-pressed') !== 'true';
      b.setAttribute('aria-pressed', String(on));
      b.textContent = on ? '숨기기' : '보기';
      root.querySelectorAll('.acct-pw').forEach((x) => { x.textContent = on ? x.dataset.pw : '••••••••'; });
    }));
    const err = (m) => { const e = root.querySelector('#loginErr'); e.innerHTML = `${icon('alert')}<div><p>${m}</p></div>`; e.hidden = false; };
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      const id = f.id.value.trim();
      const pw = f.pw.value;
      if (!id || !pw) { err('아이디와 비밀번호를 입력하세요.'); return; }
      const btn = f.querySelector('[type=submit]');
      btn.disabled = true;
      try {
        App.session = await App.api('/api/auth/login', { method: 'POST', json: { id, password: pw } });
      } catch (x) {
        btn.disabled = false;
        const b = x.body || {};
        if (x.status === 423) err(`<b>계정이 잠겼습니다.</b> ${esc(x.message)}`);
        else if (b.fails) err(`${esc(x.message)} <b>${b.fails}/${b.maxFails}회</b> 실패, ${b.maxFails}회가 되면 계정이 잠깁니다.`);
        else err(esc(x.message));
        f.pw.value = '';
        f.pw.focus();
        return;
      }
      localStorage.setItem('c2j.lastId', id);
      App.loginPw = pw;
      App.cache = {};
      if (App.session.mustChange) { App.onMustChange(); return; }
      const after = App.after && !App.after.startsWith('#/login') ? App.after : '#/';
      App.after = '';
      if (location.hash === after) App.route(); else location.hash = after;
    });
  };

  App.onLoggedOut = (expired) => {
    if (!App.session && document.getElementById('loginForm')) return;
    App.session = null;
    App.after = location.hash || '#/';
    App.loginNotice = expired ? '15분 동안 사용이 없어 로그아웃했습니다. 다시 로그인해 주세요.' : '';
    App.showLogin();
  };

  App.onLocked = (msg) => {
    App.session = null;
    App.after = location.hash || '#/';
    App.loginNotice = msg;
    App.showLogin();
  };

  const pwRule = (p) => p.length >= 10 && [/[a-z]/, /[A-Z]/, /\d/, /[^A-Za-z0-9]/].filter((r) => r.test(p)).length >= 3;
  App.onMustChange = () => {
    stopClock();
    const root = document.getElementById('root');
    const me = App.session || {};
    root.innerHTML = `<div class="login"><section class="login-main wide">
      <form class="login-card" id="pwForm" novalidate>
        <h2>비밀번호 변경</h2>
        <p class="login-sub">${esc(me.name || '')}님, 처음 로그인했습니다. 발급받은 임시 비밀번호를 새 비밀번호로 바꿔야 계속할 수 있습니다.</p>
        <div class="form-err alert err" id="pwErr" role="alert" hidden></div>
        <label class="field"><span>임시 비밀번호</span><span class="input">${icon('lock')}<input name="cur" type="password" autocomplete="current-password" value="${esc(App.loginPw || '')}" required></span></label>
        <label class="field"><span>새 비밀번호 <small>10자 이상, 영문 대·소문자·숫자·특수문자 중 3종류</small></span><span class="input">${icon('lock')}<input name="a" type="password" autocomplete="new-password" required></span></label>
        <label class="field"><span>새 비밀번호 확인</span><span class="input">${icon('lock')}<input name="b" type="password" autocomplete="new-password" required></span></label>
        <button class="btn primary block" type="submit">변경하고 시작</button>
      </form></section></div>`;
    const f = root.querySelector('#pwForm');
    (f.cur.value ? f.a : f.cur).focus();
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      const el = root.querySelector('#pwErr');
      const fail = (m) => { el.innerHTML = `${icon('alert')}<div><p>${esc(m)}</p></div>`; el.hidden = false; };
      if (!pwRule(f.a.value)) return fail('10자 이상이고 영문 대·소문자·숫자·특수문자 중 3종류 이상을 섞어 주세요.');
      if (f.a.value !== f.b.value) return fail('두 비밀번호가 같지 않습니다.');
      if (f.a.value === f.cur.value) return fail('임시 비밀번호와 다른 비밀번호를 쓰세요.');
      try {
        App.session = await App.api('/api/auth/password', { method: 'POST', json: { current: f.cur.value, next: f.a.value } });
      } catch (x) {
        if (x.status !== 401) fail(x.message);
        return;
      }
      App.loginPw = '';
      location.hash = '#/';
      App.route();
      App.toast('비밀번호를 변경했습니다');
    });
  };

  App.logout = async () => {
    try { await App.api('/api/auth/logout', { method: 'POST' }); } catch (e) { /* 이미 끝난 세션 */ }
    App.session = null;
    App.cache = {};
    App.after = '#/';
    location.hash = '#/';
    App.showLogin();
  };

  // ---------- 세션 시계 ----------
  const WARN = 120;
  let tick = null;
  let warned = false;
  const remaining = () => (App.session ? App.session.idleSeconds - (Date.now() - App.lastApi) / 1000 : 0);
  App.extend = async (quiet) => {
    try {
      App.session = Object.assign(App.session || {}, await App.api('/api/auth/me'));
      warned = false;
      if (!quiet) App.toast('세션을 15분 연장했습니다');
    } catch (e) { /* 401 이면 로그인 화면으로 넘어간다 */ }
  };
  function stopClock() { clearInterval(tick); tick = null; }
  function startClock() {
    if (tick) return;
    tick = setInterval(() => {
      if (!App.session) return;
      const r = remaining();
      const el = document.getElementById('sessLeft');
      if (el) {
        const s = Math.max(0, Math.floor(r));
        el.textContent = `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
        el.closest('.sess').classList.toggle('warn', r < WARN);
      }
      if (r <= 0) { stopClock(); App.api('/api/auth/me').catch(() => {}); return; }
      if (r < WARN && !warned) {
        warned = true;
        App.modal({ title: '세션이 곧 만료됩니다', submit: '계속 사용',
          body: '<p>2분 안에 아무 동작이 없으면 자동으로 로그아웃합니다. 작성 중인 의견은 저장되지 않습니다.</p>',
          onSubmit: () => App.extend(true) });
      }
    }, 1000);
  }
  // 화면을 쓰고 있으면(누르기·입력) 1분에 한 번 서버 세션을 연장한다
  ['click', 'keydown'].forEach((t) => document.addEventListener(t, () => {
    if (App.session && tick && remaining() > WARN && Date.now() - App.lastApi > 60000) App.extend(true);
  }, true));

  // ---------- 셸 ----------
  const canSee = (k) => {
    const r = App.role();
    if (k === 'audit') return r === 'sec' || r === 'approver';
    if (k === 'admin') return r === 'sec';
    return true;
  };
  App.canSee = canSee;
  let shellFor = '';
  App.renderShell = (active) => {
    const me = App.session;
    const root = document.getElementById('root');
    const key = `${me.id}|${me.role}`;
    if (shellFor !== key || !document.getElementById('main')) {
      shellFor = key;
      root.innerHTML = `<div class="shell">
      <aside class="side" id="side">
        <a class="brand" href="#/"><span class="brand-mark" aria-hidden="true">${App.brandMark()}</span>
          <span class="brand-text"><b>${App.BRAND}</b><small>COBOL → Java</small></span></a>
        <div class="project"><span class="project-label">프로젝트</span><span class="project-name" id="projectName">${esc(App.cache.overview ? App.cache.overview.project : '—')}</span></div>
        <nav class="nav" aria-label="주 메뉴" id="nav"></nav>
        <div class="me">
          <div class="me-row">${App.avatar(me.name, me.role)}<div class="me-text"><b>${esc(me.name)}</b><small>${esc(me.roleLabel)} · ${esc(me.dept)}</small></div></div>
          <div class="me-row me-tools">
            <button class="sess" type="button" id="sessBtn" title="누르면 세션을 연장합니다">${icon('clock')}<span>자동 로그아웃 <b id="sessLeft" class="num">15:00</b></span></button>
            <button class="icon-btn" type="button" id="logoutBtn" aria-label="로그아웃" title="로그아웃">${icon('logout')}</button>
          </div>
        </div>
        <div class="side-foot"><span>변환 엔진 c2j 0.1</span><span>원본 기준 GnuCOBOL 3.1.2</span></div>
      </aside>
      <header class="topbar">
        <button class="icon-btn" id="menuBtn" aria-label="메뉴 열기" aria-expanded="false" aria-controls="side">${icon('menu')}</button>
        <a class="brand brand-sm" href="#/"><span class="brand-mark" aria-hidden="true">${App.brandMark()}</span><b>${App.BRAND}</b></a>
        <span class="sp"></span>${App.avatar(me.name, me.role, true)}
      </header>
      <div class="scrim" id="scrim" hidden></div>
      <main id="main" class="main" tabindex="-1"></main>
    </div>`;
      const side = document.getElementById('side');
      const scrim = document.getElementById('scrim');
      const btn = document.getElementById('menuBtn');
      const close = () => { side.classList.remove('open'); scrim.hidden = true; btn.setAttribute('aria-expanded', 'false'); };
      btn.addEventListener('click', () => { side.classList.add('open'); scrim.hidden = false; btn.setAttribute('aria-expanded', 'true'); });
      scrim.addEventListener('click', close);
      side.addEventListener('click', (e) => { if (e.target.closest('a')) close(); });
      document.addEventListener('keydown', (e) => { if (e.key === 'Escape') close(); });
      document.getElementById('logoutBtn').addEventListener('click', App.logout);
      document.getElementById('sessBtn').addEventListener('click', () => App.extend(false));
      App.overview().then((d) => { const pn = document.getElementById('projectName'); if (pn) pn.textContent = d.project; }).catch(() => {});
    } else {
      document.getElementById('side').classList.remove('open');
      document.getElementById('scrim').hidden = true;
    }
    drawNav(active);
    startClock();
    App.refreshTurn();
  };
  let turn = 0;
  let navActive = '';
  function drawNav(active) {
    navActive = active;
    const nav = [
      ['inventory', '#/', 'grid', '인벤토리'],
      // [변환만] 변환 외 메뉴는 주석 처리했다. 주석을 풀고 core.js 라우트도 함께 풀면 돌아온다.
      // ['graph', '#/graph', 'link', '의존성 지도'],
      ['programs', '#/programs', 'code', '코드 비교'],
      // ['runs', '#/runs', 'shield', '동등성 검증'],
      // ['nist', '#/nist', 'check', 'NIST 회귀'],
      // ['javamap', '#/javamap', 'map', 'Java 지도'],
      // ['approvals', '#/approvals', 'stamp', '승인', turn],
      // ['rules', '#/rules', 'filter', '비교 규칙'],
      // canSee('audit') && ['audit', '#/audit', 'list', '감사 기록'],
    ].filter(Boolean);
    // const admin = canSee('admin') ? [['users', '#/admin/users', 'users', '사용자·권한'], ['ai', '#/admin/ai', 'send', 'AI 외부 전송']] : [];
    const admin = []; // [변환만]
    const link = ([k, href, ic, label, cnt]) => `<a href="${href}" data-nav="${k}" ${active === k ? 'aria-current="page"' : ''}>${icon(ic)}<span>${label}</span>${cnt ? `<span class="nav-cnt" aria-label="내 차례 ${cnt}건">${cnt}</span>` : ''}</a>`;
    const el = document.getElementById('nav');
    if (el) el.innerHTML = nav.map(link).join('') + (admin.length ? `<span class="nav-group">관리</span>${admin.map(link).join('')}` : '');
  }
  /** 내 차례 건수(메뉴 배지). 승인 목록 응답을 받으면 같이 갱신한다. */
  App.refreshTurn = async (list) => {
    try {
      const d = list || (await App.api('/api/approvals'));
      App.cache.approvals = d;
      if (d.myTurn !== turn) { turn = d.myTurn; drawNav(navActive); }
    } catch (e) { /* 메뉴 배지만 못 그린다 */ }
  };
})();
