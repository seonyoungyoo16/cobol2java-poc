/* 감사 기록, 사용자·권한, AI 외부 전송 정책 */
(function () {
  'use strict';
  const B = window.Bank;
  const { esc, n, icon, fmt, bytes, short, ROLES, ACTIONS, ACTION_GROUPS } = B;
  const RESULT = { ok: ['성공', 'ok'], denied: ['거부', 'warn'], fail: ['실패', 'err'] };
  const PAGE = 15;

  // ---------- 감사 기록 ----------
  const view = { period: 'all', actor: '', action: '', result: '', q: '', page: 0, sel: null, check: null };
  function filtered() {
    const now = B.now();
    const since = { all: 0, today: Date.parse(fmt(now).slice(0, 10) + 'T00:00:00+09:00'), week: now - 7 * 864e5 }[view.period];
    return B.state.audit.filter((r) => r.at >= since && (!view.actor || r.actor === view.actor) && (!view.action || r.action === view.action)
      && (!view.result || r.result === view.result) && (!view.q || `${r.target} ${JSON.stringify(r.detail)}`.toLowerCase().includes(view.q.toLowerCase()))).reverse();
  }
  const detailHtml = (r) => `<dl class="kv audit-kv">
      <dt>번호</dt><dd class="num">${r.seq}</dd><dt>일시</dt><dd>${fmt(r.at, true)}</dd>
      <dt>사용자</dt><dd>${esc(B.who(r.actor))} <span class="mono sub">${esc(r.actor)}</span></dd>
      <dt>역할</dt><dd>${r.role && ROLES[r.role] ? ROLES[r.role].label : r.role === 'system' ? '시스템' : '—'}</dd>
      <dt>접속 IP</dt><dd class="mono">${esc(r.ip)}</dd><dt>행위</dt><dd>${ACTIONS[r.action]} <span class="mono sub">${r.action}</span></dd>
      <dt>대상</dt><dd>${esc(r.target) || '—'}</dd><dt>결과</dt><dd><span class="badge ${RESULT[r.result][1]}">${RESULT[r.result][0]}</span></dd></dl>
    ${Object.keys(r.detail).length ? `<h3 class="mini">세부 내용</h3><pre class="json">${esc(JSON.stringify(r.detail, null, 2))}</pre>` : ''}
    <h3 class="mini">해시 체인</h3><dl class="kv audit-kv"><dt>앞 기록 해시</dt><dd><code class="hash">${r.prevHash}</code></dd><dt>이 기록 해시</dt><dd><code class="hash">${r.hash}</code></dd></dl>`;
  function auditPage(main) {
    const me = B.me();
    const sec = me.role === 'sec';
    const list = filtered();
    const pages = Math.max(1, Math.ceil(list.length / PAGE));
    view.page = Math.min(view.page, pages - 1);
    const rows = list.slice(view.page * PAGE, view.page * PAGE + PAGE);
    const lastCheck = [...B.state.audit].reverse().find((r) => r.action === 'AUDIT_VERIFIED');
    const sel = view.sel && B.state.audit.find((r) => r.seq === view.sel);
    const head = B.state.audit[B.state.audit.length - 1];
    const check = view.check;
    main.innerHTML = `${B.head([['감사 기록']], '감사 기록', '접속·조회·승인·외부 전송을 모두 남깁니다. 기록은 추가만 되고 수정하거나 지울 수 없으며 5년간 보관합니다.',
      sec ? `<button class="btn" type="button" id="verifyBtn">${icon('shield')}무결성 점검</button><button class="btn" type="button" id="csvBtn">${icon('download')}CSV 내보내기</button>` : '')}
      ${check ? (check.ok
        ? `<div class="alert ok-alert">${icon('check')}<div><b>점검 시점까지의 기록 ${n(check.count)}건이 해시 체인으로 모두 이어져 있습니다</b><p>마지막 해시 <span class="mono">${short(check.last, 24)}</span> · 점검 ${fmt(check.at)}</p></div></div>`
        : `<div class="alert err">${icon('alert')}<div><b>${check.at}번 기록부터 체인이 깨졌습니다</b><p>${esc(check.why)}. 이후 기록은 신뢰할 수 없습니다. 원본 백업과 대조하세요.</p></div></div>`) : ''}
      <div class="chain-strip">
        <span>${icon('hash')}전체 <b class="num">${n(B.state.audit.length)}</b>건</span>
        <span>마지막 기록 해시 <code class="mono">${short(head.hash, 20)}</code></span>
        <span>최근 무결성 점검 ${lastCheck ? `${fmt(lastCheck.at)} · ${esc(B.who(lastCheck.actor))}` : '없음'}</span>
      </div>
      <div class="audit-layout ${sel ? 'has-sel' : ''}">
        <section class="card">
          <div class="toolbar filters">
            <select class="select" id="fPeriod" aria-label="기간"><option value="all">전체 기간</option><option value="today">오늘</option><option value="week">최근 7일</option></select>
            <select class="select" id="fActor" aria-label="사용자"><option value="">모든 사용자</option>${B.state.users.map((u) => `<option value="${u.id}">${esc(u.name)} (${u.id})</option>`).join('')}<option value="system">시스템</option></select>
            <select class="select" id="fAction" aria-label="행위"><option value="">모든 행위</option>${ACTION_GROUPS.map(([g, xs]) => `<optgroup label="${g}">${xs.map((x) => `<option value="${x}">${ACTIONS[x]}</option>`).join('')}</optgroup>`).join('')}</select>
            <select class="select" id="fResult" aria-label="결과"><option value="">모든 결과</option><option value="ok">성공</option><option value="denied">거부</option><option value="fail">실패</option></select>
            <label class="input grow">${icon('search')}<input id="fQ" type="search" placeholder="대상·세부 내용 검색" value="${esc(view.q)}"></label>
          </div>
          ${rows.length ? `<div class="table-wrap"><table class="t audit-t">
            <thead><tr><th class="r">번호</th><th>일시</th><th>사용자</th><th>행위</th><th class="hide-sm">대상</th><th>결과</th><th class="hide-md">접속 IP</th><th class="hide-md">기록 해시</th></tr></thead>
            <tbody>${rows.map((r) => `<tr tabindex="0" data-seq="${r.seq}" ${view.sel === r.seq ? 'aria-selected="true"' : ''}>
              <td class="r num">${r.seq}</td><td class="nowrap num">${fmt(r.at, true)}</td>
              <td class="nowrap">${esc(B.who(r.actor))}<span class="sub">${r.role && ROLES[r.role] ? ROLES[r.role].label : ''}</span></td>
              <td>${ACTIONS[r.action]}</td><td class="hide-sm mono">${esc(r.target)}</td>
              <td><span class="badge ${RESULT[r.result][1]}">${RESULT[r.result][0]}</span></td>
              <td class="hide-md mono">${esc(r.ip)}</td><td class="hide-md mono">${short(r.hash, 12)}</td></tr>`).join('')}</tbody></table></div>`
            : `<div class="empty">${icon('search')}<h3>조건에 맞는 기록이 없습니다</h3><p>기간이나 필터를 넓혀 보세요.</p><button class="btn" type="button" id="resetF">필터 초기화</button></div>`}
          <div class="t-foot"><span>${n(list.length)}건 중 ${list.length ? `${view.page * PAGE + 1}–${Math.min(list.length, view.page * PAGE + PAGE)}` : 0}</span>
            <div class="pager"><button class="icon-btn" type="button" id="prev" ${view.page ? '' : 'disabled'} aria-label="이전 쪽">${icon('left')}</button><span class="num">${view.page + 1} / ${pages}</span><button class="icon-btn" type="button" id="next" ${view.page < pages - 1 ? '' : 'disabled'} aria-label="다음 쪽">${icon('right')}</button></div></div>
        </section>
        <aside class="card audit-detail">${sel ? `<div class="card-head"><h2>기록 ${sel.seq}</h2><button class="icon-btn" type="button" id="closeSel" aria-label="닫기">${icon('x')}</button></div><div class="card-body">${detailHtml(sel)}</div>`
          : `<div class="empty">${icon('list')}<h3>기록을 선택하세요</h3><p>세부 내용과 해시 체인을 볼 수 있습니다.</p></div>`}</aside>
      </div>`;
    const set = (k, v) => { view[k] = v; view.page = 0; auditPage(main); };
    const bind = (id, k) => { const el = main.querySelector(id); el.value = view[k]; el.addEventListener('change', () => set(k, el.value)); };
    bind('#fPeriod', 'period'); bind('#fActor', 'actor'); bind('#fAction', 'action'); bind('#fResult', 'result');
    let tmr;
    main.querySelector('#fQ').addEventListener('input', (e) => { clearTimeout(tmr); tmr = setTimeout(() => { set('q', e.target.value); const q = main.querySelector('#fQ'); q.focus(); q.setSelectionRange(q.value.length, q.value.length); }, 250); });
    const reset = main.querySelector('#resetF');
    if (reset) reset.addEventListener('click', () => { Object.assign(view, { period: 'all', actor: '', action: '', result: '', q: '', page: 0 }); auditPage(main); });
    main.querySelector('#prev').addEventListener('click', () => { view.page--; auditPage(main); });
    main.querySelector('#next').addEventListener('click', () => { view.page++; auditPage(main); });
    const open = (seq) => {
      view.sel = seq;
      if (window.matchMedia('(max-width: 1279px)').matches) {
        B.modal({ title: `기록 ${seq}`, body: detailHtml(B.state.audit.find((r) => r.seq === seq)), onSubmit: () => {} });
        view.sel = null;
      } else auditPage(main);
    };
    main.querySelectorAll('tr[data-seq]').forEach((tr) => {
      tr.addEventListener('click', () => open(Number(tr.dataset.seq)));
      tr.addEventListener('keydown', (e) => { if (e.key === 'Enter') open(Number(tr.dataset.seq)); });
    });
    const cs = main.querySelector('#closeSel');
    if (cs) cs.addEventListener('click', () => { view.sel = null; auditPage(main); });
    if (!sec) return;
    main.querySelector('#verifyBtn').addEventListener('click', async (e) => {
      e.currentTarget.disabled = true;
      const r = await B.verifyChain();
      view.check = { ...r, at: r.ok ? B.now() : r.at };
      await B.audit('AUDIT_VERIFIED', `감사 기록 1~${B.state.audit.length}번`, r.ok ? 'ok' : 'fail', r.ok ? { broken: 0, last: r.last } : { brokenAt: r.at, why: r.why });
      auditPage(main);
    });
    main.querySelector('#csvBtn').addEventListener('click', async () => {
      const cols = ['seq', 'at', 'actor', 'role', 'ip', 'action', 'target', 'result', 'detail', 'prevHash', 'hash'];
      const q = (v) => `"${String(v).replace(/"/g, '""')}"`;
      const csv = '﻿' + [cols.join(','), ...list.slice().reverse().map((r) => cols.map((c) => q(c === 'at' ? fmt(r.at, true) : c === 'detail' ? JSON.stringify(r.detail) : r[c])).join(','))].join('\r\n');
      const name = `audit-${fmt(B.now()).slice(0, 10).replace(/-/g, '')}.csv`;
      const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
      const a = Object.assign(document.createElement('a'), { href: url, download: name });
      document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      await B.audit('AUDIT_EXPORTED', name, 'ok', { rows: list.length, filter: { period: view.period, actor: view.actor, action: view.action, result: view.result, q: view.q } });
      B.toast(`${name} (${n(list.length)}건)를 내려받았습니다`);
    });
  }
  B.route(/^\/audit$/, 'audit', (main) => { view.check = null; view.sel = null; auditPage(main); }, 'audit', '감사 기록');

  // ---------- 사용자·권한 ----------
  const PERMS = [
    ['화면 조회 (인벤토리·코드·검증)', 1, 1, 1, 1],
    ['승인 요청', 1, 0, 0, 0],
    ['검토 완료·반려', 0, 1, 0, 0],
    ['이관 승인·반려', 0, 0, 1, 0],
    ['증적 보고서 발행', 1, 1, 1, 0],
    ['AI 검토 요청 (정책 허용 시)', 1, 1, 0, 0],
    ['감사 기록 조회', 0, 0, 1, 1],
    ['무결성 점검·감사 내보내기', 0, 0, 0, 1],
    ['사용자·역할·잠금 해제', 0, 0, 0, 1],
    ['AI 외부 전송 정책', 0, 0, 0, 1],
  ];
  function usersPage(main) {
    const me = B.me();
    main.innerHTML = `${B.head([['관리'], ['사용자·권한']], '사용자·권한', '역할은 하나만 줄 수 있습니다. 승인 흐름에서는 같은 사람이 두 단계를 처리할 수 없습니다.',
      `<button class="btn primary" type="button" id="addUser">${icon('plus')}사용자 추가</button>`)}
      <div class="grid-main wide-side">
        <section class="card"><div class="table-wrap"><table class="t">
          <thead><tr><th>사용자</th><th class="hide-sm">부서</th><th>역할</th><th>상태</th><th class="hide-sm">마지막 로그인</th><th></th></tr></thead>
          <tbody>${B.state.users.map((u) => `<tr>
            <td><div class="who">${B.avatar(u.id, true)}<div><b>${esc(u.name)}</b><span class="sub mono">${esc(u.id)}</span></div></div></td>
            <td class="hide-sm">${esc(u.dept)}</td><td>${ROLES[u.role].label}</td>
            <td>${u.locked ? `<span class="badge err">${icon('lock')}잠김</span><span class="sub">비밀번호 ${u.fails}회 실패</span>` : u.mustChange ? '<span class="badge warn">첫 로그인 전</span>' : '<span class="badge ok">사용 중</span>'}</td>
            <td class="hide-sm nowrap">${u.lastLogin ? fmt(u.lastLogin) : '—'}</td>
            <td><div class="row-actions">${u.locked ? `<button class="btn sm" type="button" data-unlock="${u.id}">${icon('unlock')}잠금 해제</button>` : ''}
              ${u.id !== me.id ? `<button class="btn sm" type="button" data-role="${u.id}">역할 변경</button>` : '<span class="sub">본인</span>'}</div></td></tr>`).join('')}</tbody></table></div></section>
        <section class="card"><div class="card-head"><h2>역할별 권한</h2></div><div class="table-wrap"><table class="t perm">
          <thead><tr><th>기능</th>${Object.values(ROLES).map((r) => `<th class="c">${r.short}</th>`).join('')}</tr></thead>
          <tbody>${PERMS.map(([l, ...v]) => `<tr><td>${l}</td>${v.map((x) => `<td class="c">${x ? `<span class="yes" aria-label="가능">${icon('check')}</span>` : '<span class="no" aria-label="불가">·</span>'}</td>`).join('')}</tr>`).join('')}</tbody></table></div></section>
      </div>`;
    main.querySelectorAll('[data-unlock]').forEach((b) => b.addEventListener('click', () => {
      const u = B.user(b.dataset.unlock);
      B.modal({ title: '계정 잠금 해제', submit: '잠금 해제',
        body: `<p><b>${esc(u.name)}</b> (<span class="mono">${u.id}</span>) 계정의 잠금을 풀고 실패 횟수를 0으로 되돌립니다. 본인 확인 후 해제하세요.</p>
          <label class="field"><span>해제 사유</span><textarea name="comment" rows="2" required>본인 전화 확인 후 해제</textarea></label>${B.reauthField()}`,
        onSubmit: async (f) => {
          if (!f.comment.value.trim()) return '해제 사유를 적어 주세요.';
          if (!B.checkPw(f)) return '비밀번호가 맞지 않습니다.';
          u.locked = false; u.fails = 0; B.save();
          await B.audit('ACCOUNT_UNLOCKED', u.id, 'ok', { reason: f.comment.value.trim() });
          B.toast(`${u.name} 계정 잠금을 해제했습니다`);
          usersPage(main);
        } });
    }));
    main.querySelectorAll('[data-role]').forEach((b) => b.addEventListener('click', () => {
      const u = B.user(b.dataset.role);
      B.modal({ title: '역할 변경', submit: '변경',
        body: `<p><b>${esc(u.name)}</b> (<span class="mono">${u.id}</span>) 현재 역할: ${ROLES[u.role].label}</p>
          <label class="field"><span>새 역할</span><select class="select" name="role">${Object.entries(ROLES).map(([k, r]) => `<option value="${k}" ${k === u.role ? 'selected' : ''}>${r.label}</option>`).join('')}</select></label>
          <label class="field"><span>변경 사유</span><textarea name="comment" rows="2" required></textarea></label>${B.reauthField()}`,
        onSubmit: async (f) => {
          if (f.role.value === u.role) return '현재와 같은 역할입니다.';
          if (!f.comment.value.trim()) return '변경 사유를 적어 주세요.';
          if (!B.checkPw(f)) return '비밀번호가 맞지 않습니다.';
          const before = u.role;
          u.role = f.role.value; B.save();
          await B.audit('ROLE_CHANGED', u.id, 'ok', { before: ROLES[before].label, after: ROLES[u.role].label, reason: f.comment.value.trim() });
          B.toast(`${u.name} 역할을 ${ROLES[u.role].label}로 바꿨습니다`);
          usersPage(main);
        } });
    }));
    main.querySelector('#addUser').addEventListener('click', () => {
      const temp = 'Tmp' + Math.random().toString(36).slice(2, 8) + '#' + String(B.now()).slice(-3);
      B.modal({ title: '사용자 추가', submit: '추가',
        body: `<div class="form-grid">
          <label class="field"><span>이름</span><input class="input-plain" name="name" required></label>
          <label class="field"><span>아이디 <small>영문 소문자·숫자·점</small></span><input class="input-plain" name="id" required></label>
          <label class="field"><span>부서</span><input class="input-plain" name="dept" required></label>
          <label class="field"><span>역할</span><select class="select" name="role">${Object.entries(ROLES).map(([k, r]) => `<option value="${k}">${r.label}</option>`).join('')}</select></label></div>
          <label class="field"><span>임시 비밀번호 <small>첫 로그인 때 바꿔야 합니다. 본인에게 따로 전달하세요.</small></span><input class="input-plain mono" name="temp" value="${temp}" readonly></label>
          ${B.reauthField()}`,
        onSubmit: async (f) => {
          const id = f.id.value.trim();
          if (!f.name.value.trim() || !id || !f.dept.value.trim()) return '이름, 아이디, 부서를 모두 입력하세요.';
          if (!/^[a-z0-9.]{3,20}$/.test(id)) return '아이디는 영문 소문자·숫자·점 3~20자입니다.';
          if (B.user(id)) return '이미 있는 아이디입니다.';
          if (!B.checkPw(f)) return '비밀번호가 맞지 않습니다.';
          B.state.users.push({ id, name: f.name.value.trim(), role: f.role.value, dept: f.dept.value.trim(), ip: '10.20.31.' + (60 + B.state.users.length), password: f.temp.value, fails: 0, locked: false, lastLogin: null, mustChange: true });
          B.save();
          await B.audit('USER_CREATED', id, 'ok', { role: ROLES[f.role.value].label, dept: f.dept.value.trim() });
          B.toast(`${f.name.value.trim()} 사용자를 추가했습니다`);
          usersPage(main);
        } });
    });
  }
  B.route(/^\/admin\/users$/, 'users', usersPage, 'admin', '사용자·권한');

  // ---------- AI 외부 전송 정책 ----------
  const MODELS = [['claude-opus-5-5', 'Claude Opus 5.5', '정밀 검토'], ['claude-sonnet-5-5', 'Claude Sonnet 5.5', '빠른 검토']];
  const describe = (p) => (p.mode === 'block' ? '차단' : `사내 게이트웨이 허용 (${p.host})`);
  function aiPage(main) {
    const pol = B.state.policy;
    const sends = B.state.audit.filter((r) => ['AI_SENT', 'AI_BLOCKED', 'AI_POLICY_CHANGED'].includes(r.action)).reverse();
    main.innerHTML = `${B.head([['관리'], ['AI 외부 전송']], 'AI 외부 전송', '코드 비교 화면의 AI 검토가 원본 소스를 외부 모델로 보낼 수 있는지 정합니다. 기본값은 차단입니다.')}
      <div class="policy-state ${pol.mode}">
        <span class="ps-icon">${icon(pol.mode === 'block' ? 'lock' : 'send')}</span>
        <div><span class="ps-label">현재 정책</span><b>${pol.mode === 'block' ? '외부 전송 차단' : '사내 게이트웨이로만 허용'}</b>
          <small>${fmt(pol.changedAt)} · ${esc(B.who(pol.changedBy))} 변경${pol.mode === 'gateway' ? ` · <span class="mono">${esc(pol.url)}</span>` : ''}</small></div>
      </div>
      <div class="grid-main wide-side">
        <form class="card" id="polForm" novalidate>
          <div class="card-head"><h2>정책 설정</h2><span class="hint">저장하면 변경 전후 값이 감사 기록에 남습니다</span></div>
          <div class="card-body stack">
            <fieldset class="field"><legend>전송 방식</legend>
              <div class="radio-cards">
                <label class="rc"><input type="radio" name="mode" value="block" ${pol.mode === 'block' ? 'checked' : ''}><span><b>차단</b><small>AI 검토 요청을 받지 않습니다. 저장된 검토 결과는 계속 볼 수 있습니다.</small></span></label>
                <label class="rc"><input type="radio" name="mode" value="gateway" ${pol.mode === 'gateway' ? 'checked' : ''}><span><b>사내 게이트웨이로만 허용</b><small>등록된 https 주소로만 보냅니다. 전송마다 요청자와 내용 해시를 남깁니다.</small></span></label>
              </div></fieldset>
            <div class="gw-fields stack">
              <label class="field"><span>게이트웨이 주소 <small>https만, 등록 호스트만 허용</small></span><input class="input-plain mono" name="url" value="${esc(pol.url)}" spellcheck="false"></label>
              <div class="field"><span>등록 호스트</span><div class="chips">${pol.hosts.map((h) => `<span class="chip mono">${esc(h)}</span>`).join('')}</div></div>
              <fieldset class="field"><legend>허용 모델</legend>${MODELS.map(([id, label, note]) => `<label class="check"><input type="checkbox" name="model" value="${id}" ${pol.models.includes(id) ? 'checked' : ''}>${label} <span class="sub">${note} · <span class="mono">${id}</span></span></label>`).join('')}</fieldset>
              <div class="form-grid">
                <label class="field"><span>하루 전송 한도 <small>프로젝트 전체, 1~200건</small></span><input class="input-plain num" name="daily" type="number" min="1" max="200" value="${pol.daily}"></label>
                <div class="field"><span>전송 전 확인</span><label class="switch"><input type="checkbox" checked disabled>항상 켜짐 <span class="sub">보낼 파일·크기·목적지를 보여 준 뒤 전송</span></label></div>
              </div>
              <div class="field"><span>보내는 범위</span><p class="sub">원본 COBOL, 사용하는 카피북, 변환 Java. 검증 데이터·입력 파일·고객 데이터는 보내지 않습니다.</p></div>
            </div>
            <label class="field"><span>변경 사유 <small>필수</small></span><textarea name="reason" rows="2"></textarea></label>
            <div class="form-err alert err" id="polErr" role="alert" hidden></div>
            <div class="act-btns"><button class="btn primary" type="submit">${icon('check')}저장</button></div>
          </div>
        </form>
        <section class="card"><div class="card-head"><h2>전송·차단 기록</h2><a class="hint" href="#/audit">감사 기록에서 보기</a></div>
          ${sends.length ? `<ol class="feed">${sends.map((r) => `<li>${B.avatar(r.actor, true)}<div>
            <p><b>${esc(B.who(r.actor))}</b> · ${ACTIONS[r.action]}${r.target && r.action !== 'AI_POLICY_CHANGED' ? ` <span class="mono">${esc(r.target)}</span>` : ''}</p>
            <time>${fmt(r.at)}</time>
            ${r.action === 'AI_SENT' ? `<p class="sub">${esc(r.detail.host)} · ${esc(r.detail.model)} · 파일 ${r.detail.files}개 ${bytes(r.detail.bytes)}<br><span class="mono">SHA-256 ${short(r.detail.sha256, 16)}</span></p>` : ''}
            ${r.action === 'AI_POLICY_CHANGED' ? `<p class="sub">${esc(r.detail.before)} → ${esc(r.detail.after)}<br>${esc(r.detail.reason)}</p>` : ''}
            ${r.action === 'AI_BLOCKED' ? `<p class="sub">${esc(r.detail.reason)}</p>` : ''}</div></li>`).join('')}</ol>` : `<div class="empty"><p>기록이 없습니다.</p></div>`}
        </section>
      </div>`;
    const f = main.querySelector('#polForm');
    const sync = () => main.querySelector('.gw-fields').classList.toggle('off', f.mode.value === 'block');
    f.querySelectorAll('[name=mode]').forEach((r) => r.addEventListener('change', sync));
    sync();
    f.addEventListener('submit', (e) => {
      e.preventDefault();
      const errEl = main.querySelector('#polErr');
      const fail = (m) => { errEl.innerHTML = `${icon('alert')}<div><p>${m}</p></div>`; errEl.hidden = false; };
      const next = { ...pol, mode: f.mode.value, url: f.url.value.trim(), models: [...f.querySelectorAll('[name=model]:checked')].map((x) => x.value), daily: Number(f.daily.value) };
      if (next.mode === 'gateway') {
        let u;
        try { u = new URL(next.url); } catch (x) { return fail('게이트웨이 주소 형식이 올바르지 않습니다.'); }
        if (u.protocol !== 'https:') return fail('게이트웨이 주소는 https만 쓸 수 있습니다.');
        if (!pol.hosts.includes(u.hostname)) return fail(`등록되지 않은 호스트입니다: <span class="mono">${esc(u.hostname)}</span>. 등록 호스트: ${pol.hosts.join(', ')}`);
        if (!next.models.length) return fail('허용할 모델을 하나 이상 고르세요.');
        if (!(next.daily >= 1 && next.daily <= 200)) return fail('하루 전송 한도는 1~200건입니다.');
        next.host = u.hostname;
      }
      const reason = f.reason.value.trim();
      if (!reason) return fail('변경 사유를 적어 주세요.');
      if (describe(next) === describe(pol) && next.daily === pol.daily && next.models.join() === pol.models.join()) return fail('바뀐 설정이 없습니다.');
      errEl.hidden = true;
      B.modal({ title: 'AI 외부 전송 정책 변경', submit: '변경 저장',
        body: `<table class="t compact"><thead><tr><th></th><th>변경 전</th><th>변경 후</th></tr></thead><tbody>
            <tr><td>전송 방식</td><td>${esc(describe(pol))}</td><td><b>${esc(describe(next))}</b></td></tr>
            <tr><td>허용 모델</td><td class="mono">${pol.models.join('<br>')}</td><td class="mono">${next.models.join('<br>')}</td></tr>
            <tr><td>하루 한도</td><td>${pol.daily}건</td><td>${next.daily}건</td></tr></tbody></table>
          <p class="sub">사유: ${esc(reason)}</p>${B.reauthField()}`,
        onSubmit: async (mf) => {
          if (!B.checkPw(mf)) return '비밀번호가 맞지 않습니다.';
          const before = describe(pol);
          Object.assign(B.state.policy, next, { changedAt: B.now(), changedBy: B.me().id });
          B.save();
          await B.audit('AI_POLICY_CHANGED', 'AI 외부 전송', 'ok', { before, after: describe(next), models: next.models, daily: next.daily, reason });
          B.toast('AI 외부 전송 정책을 저장했습니다');
          aiPage(main);
        } });
    });
  }
  B.route(/^\/admin\/ai$/, 'ai', aiPage, 'admin', 'AI 외부 전송');
})();
