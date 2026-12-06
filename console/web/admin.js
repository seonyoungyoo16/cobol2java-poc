/* 감사 기록, 사용자·권한, AI 외부 전송 정책 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  const B = App;
  const RESULT = { ok: ['성공', 'ok'], denied: ['거부', 'warn'], fail: ['실패', 'err'] };
  const res = (r) => RESULT[r] || [r, 'mute'];
  const roleLabel = (r) => (App.ROLES[r] ? App.ROLES[r].label : r === 'system' ? '시스템' : '—');
  const PAGE = 15;

  // ---------------------------------------------------------------- 감사 기록
  const view = { period: 'all', actor: '', action: '', result: '', q: '', page: 0, sel: null, check: null };
  const qs = () => new URLSearchParams({ period: view.period, actor: view.actor, action: view.action, result: view.result, q: view.q }).toString();
  const detailHtml = (r) => `<dl class="kv audit-kv">
      <dt>번호</dt><dd class="num">${r.seq}</dd><dt>일시</dt><dd>${B.fmt(r.at, true)}</dd>
      <dt>사용자</dt><dd>${esc(r.actorName)} <span class="mono sub">${esc(r.actor)}</span></dd>
      <dt>역할</dt><dd>${roleLabel(r.role)}</dd>
      <dt>접속 IP</dt><dd class="mono">${esc(r.ip)}</dd><dt>행위</dt><dd>${App.ACTIONS[r.action] || esc(r.action)} <span class="mono sub">${esc(r.action)}</span></dd>
      <dt>대상</dt><dd>${esc(r.target) || '—'}</dd><dt>결과</dt><dd><span class="badge ${res(r.result)[1]}">${res(r.result)[0]}</span></dd></dl>
    ${r.detail && Object.keys(r.detail).length ? `<h3 class="mini">세부 내용</h3><pre class="json">${esc(JSON.stringify(r.detail, null, 2))}</pre>` : ''}
    <h3 class="mini">해시 체인</h3><dl class="kv audit-kv"><dt>앞 기록 해시</dt><dd><code class="hash">${esc(r.prevHash)}</code></dd><dt>이 기록 해시</dt><dd><code class="hash">${esc(r.hash)}</code></dd></dl>`;

  async function auditPage(main, alive) {
    const sec = App.role() === 'sec';
    const d = await App.api(`/api/audit?${qs()}&page=${view.page}&size=${PAGE}`);
    if (!alive()) return;
    view.page = d.page;
    const rows = d.items;
    const sel = view.sel && rows.find((r) => r.seq === view.sel);
    const check = view.check;
    const lc = d.lastCheck;
    main.innerHTML = `${B.head([['감사 기록']], '감사 기록', `접속·조회·승인·외부 전송을 모두 남깁니다. 기록은 추가만 되고 수정하거나 지울 수 없으며 ${d.retentionYears}년간 보관합니다.`,
      sec ? `<button class="btn" type="button" id="verifyBtn">${icon('shield')}무결성 점검</button><button class="btn" type="button" id="csvBtn">${icon('download')}CSV 내보내기</button>` : '')}
      ${check ? (check.ok
        ? `<div class="alert ok-alert">${icon('check')}<div><b>점검 시점까지의 기록 ${n(check.count)}건이 해시 체인으로 모두 이어져 있습니다</b><p>마지막 해시 <span class="mono">${B.short(check.lastHash, 24)}</span> · 점검 ${B.fmt(check.at)}</p></div></div>`
        : `<div class="alert err">${icon('alert')}<div><b>${check.brokenAt}번 기록부터 체인이 깨졌습니다</b><p>${esc(check.why)}${check.file ? ` (<span class="mono">${esc(check.file)}</span>)` : ''}. 이후 기록은 신뢰할 수 없습니다. 원본 백업과 대조하세요.</p></div></div>`) : ''}
      <div class="chain-strip">
        <span>${icon('hash')}전체 <b class="num">${n(d.count)}</b>건</span>
        <span>마지막 기록 해시 <code class="mono">${B.short(d.lastHash, 20)}</code></span>
        <span>최근 무결성 점검 ${lc ? `${B.fmt(lc.at)} · ${esc(lc.actorName)}${lc.result !== 'ok' ? ' · <b style="color:var(--err)">실패</b>' : ''}` : '없음'}</span>
      </div>
      <div class="audit-layout ${sel ? 'has-sel' : ''}">
        <section class="card">
          <div class="toolbar filters">
            <select class="select" id="fPeriod" aria-label="기간"><option value="all">전체 기간</option><option value="today">오늘</option><option value="week">최근 7일</option></select>
            <select class="select" id="fActor" aria-label="사용자"><option value="">모든 사용자</option>${d.users.map((u) => `<option value="${esc(u.id)}">${esc(u.name)} (${esc(u.id)})</option>`).join('')}<option value="system">시스템</option></select>
            <select class="select" id="fAction" aria-label="행위"><option value="">모든 행위</option>${App.ACTION_GROUPS.map(([g, xs]) => `<optgroup label="${g}">${xs.map((x) => `<option value="${x}">${App.ACTIONS[x]}</option>`).join('')}</optgroup>`).join('')}</select>
            <select class="select" id="fResult" aria-label="결과"><option value="">모든 결과</option><option value="ok">성공</option><option value="denied">거부</option><option value="fail">실패</option></select>
            <label class="input grow">${icon('search')}<input id="fQ" type="search" placeholder="대상·세부 내용 검색" value="${esc(view.q)}"></label>
          </div>
          ${rows.length ? `<div class="table-wrap"><table class="t audit-t">
            <thead><tr><th class="r hide-sm">번호</th><th>일시</th><th>사용자</th><th class="hide-lg">역할</th><th>행위</th><th class="hide-sm">대상</th><th>결과</th><th class="hide-md">접속 IP</th><th class="hide-md">기록 해시</th></tr></thead>
            <tbody>${rows.map((r) => `<tr tabindex="0" data-seq="${r.seq}" ${view.sel === r.seq ? 'aria-selected="true"' : ''}>
              <td class="r num hide-sm">${r.seq}</td><td class="nowrap num">${B.fmt(r.at, true)}</td>
              <td class="nowrap">${esc(r.actorName)}</td><td class="hide-lg nowrap">${roleLabel(r.role)}</td>
              <td class="nowrap">${App.ACTIONS[r.action] || esc(r.action)}</td><td class="hide-sm mono ell" title="${esc(r.target)}">${esc(r.target)}</td>
              <td><span class="badge ${res(r.result)[1]}">${res(r.result)[0]}</span></td>
              <td class="hide-md mono">${esc(r.ip)}</td><td class="hide-md mono">${B.short(r.hash, 12)}</td></tr>`).join('')}</tbody></table></div>`
            : `<div class="empty">${icon('search')}<h3>조건에 맞는 기록이 없습니다</h3><p>기간이나 필터를 넓혀 보세요.</p><button class="btn" type="button" id="resetF">필터 초기화</button></div>`}
          <div class="t-foot"><span>${n(d.total)}건 중 ${d.total ? `${view.page * PAGE + 1}–${Math.min(d.total, view.page * PAGE + PAGE)}` : 0}</span>
            <div class="pager"><button class="icon-btn" type="button" id="prev" ${view.page ? '' : 'disabled'} aria-label="이전 쪽">${icon('left')}</button><span class="num">${view.page + 1} / ${d.pages}</span><button class="icon-btn" type="button" id="next" ${view.page < d.pages - 1 ? '' : 'disabled'} aria-label="다음 쪽">${icon('right')}</button></div></div>
        </section>
        <aside class="card audit-detail">${sel ? `<div class="card-head"><h2>기록 ${sel.seq}</h2><button class="icon-btn" type="button" id="closeSel" aria-label="닫기">${icon('x')}</button></div><div class="card-body">${detailHtml(sel)}</div>`
          : `<div class="empty">${icon('list')}<h3>기록을 선택하세요</h3><p>세부 내용과 해시 체인을 볼 수 있습니다.</p></div>`}</aside>
      </div>`;
    const again = () => auditPage(main, alive).catch((e) => App.toast(e.message));
    const set = (k, v) => { view[k] = v; view.page = 0; view.sel = null; again(); };
    const bind = (id, k) => { const el = main.querySelector(id); el.value = view[k]; el.addEventListener('change', () => set(k, el.value)); };
    bind('#fPeriod', 'period'); bind('#fActor', 'actor'); bind('#fAction', 'action'); bind('#fResult', 'result');
    let tmr;
    main.querySelector('#fQ').addEventListener('input', (e) => {
      clearTimeout(tmr);
      tmr = setTimeout(async () => {
        view.q = e.target.value; view.page = 0; view.sel = null;
        await again();
        const q = main.querySelector('#fQ');
        if (q) { q.focus(); q.setSelectionRange(q.value.length, q.value.length); }
      }, 300);
    });
    const reset = main.querySelector('#resetF');
    if (reset) reset.addEventListener('click', () => { Object.assign(view, { period: 'all', actor: '', action: '', result: '', q: '', page: 0, sel: null }); again(); });
    main.querySelector('#prev').addEventListener('click', () => { view.page--; view.sel = null; again(); });
    main.querySelector('#next').addEventListener('click', () => { view.page++; view.sel = null; again(); });
    const open = (seq) => {
      if (window.matchMedia('(max-width: 1279px)').matches) {
        App.modal({ title: `기록 ${seq}`, body: detailHtml(rows.find((r) => r.seq === seq)) });
      } else { view.sel = seq; again(); }
    };
    main.querySelectorAll('tr[data-seq]').forEach((tr) => {
      tr.addEventListener('click', () => open(Number(tr.dataset.seq)));
      tr.addEventListener('keydown', (e) => { if (e.key === 'Enter') open(Number(tr.dataset.seq)); });
    });
    const cs = main.querySelector('#closeSel');
    if (cs) cs.addEventListener('click', () => { view.sel = null; again(); });
    if (!sec) return;
    main.querySelector('#verifyBtn').addEventListener('click', async (e) => {
      e.currentTarget.disabled = true;
      try {
        const r = await App.api('/api/audit/verify', { method: 'POST' });
        view.check = { ...r, at: new Date().toISOString() };
      } catch (x) {
        if (x.status !== 401) App.toast(x.message);
      }
      again();
    });
    main.querySelector('#csvBtn').addEventListener('click', async (e) => {
      const b = e.currentTarget;
      b.disabled = true;
      try {
        const f = await App.download(`/api/audit/export.csv?${qs()}`, 'audit.csv');
        App.toast(`${f.name} (${n(d.total)}건)를 내려받았습니다`);
        again();
      } catch (x) {
        if (x.status !== 401) App.toast(x.message);
        b.disabled = false;
      }
    });
  }
  App.views.audit = (main, p, q, alive) => { view.check = null; view.sel = null; view.page = 0; return auditPage(main, alive); };

  // ---------------------------------------------------------------- 사용자·권한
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
  const roleOptions = (sel) => Object.entries(App.ROLES).map(([k, r]) => `<option value="${k}" ${k === sel ? 'selected' : ''}>${r.label}</option>`).join('');
  const post = async (path, json) => {
    try {
      await App.api(path, { method: 'POST', json });
    } catch (e) {
      if (e.status === 401 || e.status === 423) return undefined;
      return e.message;
    }
    return null;
  };

  async function usersPage(main, alive) {
    const me = App.me();
    const d = await App.api('/api/admin/users');
    if (!alive()) return;
    const users = d.users;
    main.innerHTML = `${B.head([['관리'], ['사용자·권한']], '사용자·권한', '역할은 하나만 줄 수 있습니다. 승인 흐름에서는 같은 사람이 두 단계를 처리할 수 없습니다.',
      `<button class="btn primary" type="button" id="addUser">${icon('plus')}사용자 추가</button>`)}
      <div class="grid-main wide-side users-grid">
        <section class="card"><div class="table-wrap"><table class="t">
          <thead><tr><th>사용자</th><th class="hide-sm">아이디</th><th class="hide-sm">부서</th><th>역할</th><th>상태</th><th class="r hide-sm">연속 실패</th><th class="hide-sm">마지막 로그인</th><th><span class="vh">잠금 해제</span></th><th><span class="vh">역할 변경</span></th></tr></thead>
          <tbody>${users.map((u) => `<tr>
            <td class="nowrap"><div class="who">${B.avatar(u.name, u.role, true)}<b>${esc(u.name)}</b></div></td>
            <td class="hide-sm mono nowrap">${esc(u.id)}</td>
            <td class="hide-sm ell" title="${esc(u.dept)}">${esc(u.dept)}</td><td class="nowrap">${esc(u.roleLabel)}</td>
            <td class="nowrap">${u.locked ? `<span class="badge err">${icon('lock')}잠김</span>` : u.mustChange ? '<span class="badge warn">첫 로그인 전</span>' : '<span class="badge ok">사용 중</span>'}</td>
            <td class="r num hide-sm">${n(u.fails || 0)}</td>
            <td class="hide-sm nowrap">${u.lastLogin ? B.fmt(u.lastLogin) : '—'}</td>
            <td class="nowrap">${u.locked ? `<button class="btn sm" type="button" data-unlock="${esc(u.id)}">${icon('unlock')}잠금 해제</button>` : ''}</td>
            <td class="nowrap">${u.id !== me.id ? `<button class="btn sm" type="button" data-role="${esc(u.id)}">역할 변경</button>` : '<span class="sub">본인</span>'}</td></tr>`).join('')}</tbody></table></div></section>
        <section class="card"><div class="card-head"><h2>역할별 권한</h2></div><div class="table-wrap"><table class="t perm">
          <thead><tr><th>기능</th>${Object.values(App.ROLES).map((r) => `<th class="c">${r.short}</th>`).join('')}</tr></thead>
          <tbody>${PERMS.map(([l, ...v]) => `<tr><td>${l}</td>${v.map((x) => `<td class="c">${x ? `<span class="yes" aria-label="가능">${icon('check')}</span>` : '<span class="no" aria-label="불가">·</span>'}</td>`).join('')}</tr>`).join('')}</tbody></table></div></section>
      </div>`;
    const again = () => usersPage(main, alive).catch((e) => App.toast(e.message));
    const byId = (id) => users.find((u) => u.id === id);
    main.querySelectorAll('[data-unlock]').forEach((b) => b.addEventListener('click', () => {
      const u = byId(b.dataset.unlock);
      App.modal({ title: '계정 잠금 해제', submit: '잠금 해제',
        body: `<p><b>${esc(u.name)}</b> (<span class="mono">${esc(u.id)}</span>) 계정의 잠금을 풀고 실패 횟수를 0으로 되돌립니다. 본인 확인 후 해제하세요.</p>
          <label class="field"><span>해제 사유</span><textarea name="comment" rows="2" required>본인 전화 확인 후 해제</textarea></label>${App.reauthField()}`,
        onSubmit: async (f) => {
          if (!f.comment.value.trim()) return '해제 사유를 적어 주세요.';
          const err = await post(`/api/admin/users/${encodeURIComponent(u.id)}/unlock`, { reason: f.comment.value.trim(), password: f.pw.value });
          if (err !== null) return err;
          App.toast(`${u.name} 계정 잠금을 해제했습니다`);
          again();
          return undefined;
        } });
    }));
    main.querySelectorAll('[data-role]').forEach((b) => b.addEventListener('click', () => {
      const u = byId(b.dataset.role);
      App.modal({ title: '역할 변경', submit: '변경',
        body: `<p><b>${esc(u.name)}</b> (<span class="mono">${esc(u.id)}</span>) 현재 역할: ${esc(u.roleLabel)}</p>
          <label class="field"><span>새 역할</span><select class="select" name="role">${roleOptions(u.role)}</select></label>
          <label class="field"><span>변경 사유</span><textarea name="comment" rows="2" required></textarea></label>
          <p class="sub">역할을 바꾸면 그 사용자의 로그인 세션이 끝나고 다시 로그인해야 합니다.</p>${App.reauthField()}`,
        onSubmit: async (f) => {
          if (f.role.value === u.role) return '현재와 같은 역할입니다.';
          if (!f.comment.value.trim()) return '변경 사유를 적어 주세요.';
          const err = await post(`/api/admin/users/${encodeURIComponent(u.id)}/role`, { role: f.role.value, reason: f.comment.value.trim(), password: f.pw.value });
          if (err !== null) return err;
          App.toast(`${u.name} 역할을 ${App.ROLES[f.role.value].label}로 바꿨습니다`);
          again();
          return undefined;
        } });
    }));
    main.querySelector('#addUser').addEventListener('click', () => {
      App.modal({ title: '사용자 추가', submit: '추가',
        body: `<div class="form-grid">
          <label class="field"><span>이름</span><input class="input-plain" name="name" autocomplete="off" required></label>
          <label class="field"><span>아이디 <small>영문 소문자·숫자·점</small></span><input class="input-plain" name="id" autocomplete="off" required></label>
          <label class="field"><span>부서</span><input class="input-plain" name="dept" autocomplete="off" required></label>
          <label class="field"><span>역할</span><select class="select" name="role">${roleOptions('dev')}</select></label></div>
          <p class="sub">임시 비밀번호는 추가한 뒤 한 번만 보여 줍니다. 첫 로그인 때 본인이 바꿔야 합니다.</p>
          ${App.reauthField()}`,
        onSubmit: async (f) => {
          const id = f.id.value.trim();
          if (!f.name.value.trim() || !id || !f.dept.value.trim()) return '이름, 아이디, 부서를 모두 입력하세요.';
          if (!/^[a-z0-9.]{3,20}$/.test(id)) return '아이디는 영문 소문자·숫자·점 3~20자입니다.';
          let out;
          try {
            out = await App.api('/api/admin/users', { method: 'POST', json: { id, name: f.name.value.trim(), dept: f.dept.value.trim(), role: f.role.value, password: f.pw.value } });
          } catch (e) {
            return e.status === 401 || e.status === 423 ? undefined : e.message;
          }
          setTimeout(() => {
            App.modal({ title: '사용자를 추가했습니다',
              body: `<p><b>${esc(out.name)}</b> (<span class="mono">${esc(out.id)}</span>) · ${esc(out.roleLabel)}</p>
                <label class="field"><span>임시 비밀번호 <small>이 창을 닫으면 다시 볼 수 없습니다. 본인에게 따로 전달하세요.</small></span>
                <span class="cmd"><code>${esc(out.temporaryPassword)}</code><button class="icon-btn" type="button" data-copy="${esc(out.temporaryPassword)}" aria-label="임시 비밀번호 복사">${icon('copy')}</button></span></label>` });
            again();
          }, 0);
          return undefined;
        } });
    });
  }
  App.views.users = (main, p, q, alive) => usersPage(main, alive);

  // ---------------------------------------------------------------- AI 외부 전송 정책
  const MODELS = [['claude-opus-5-5', 'Claude Opus 5.5', '정밀 검토'], ['claude-sonnet-5-5', 'Claude Sonnet 5.5', '빠른 검토']];
  const hostOf = (u) => { try { return new URL(u).hostname; } catch (e) { return ''; } };
  const describe = (p) => (p.mode === 'block' ? '차단' : `사내 게이트웨이 허용 (${hostOf(p.url)})`);
  const modeLabel = (p) => (p.mode === 'block' ? '차단' : '사내 게이트웨이로만 허용');

  async function aiPage(main, alive) {
    const pol = await App.api('/api/admin/ai-policy');
    if (!alive()) return;
    const sends = pol.log;
    main.innerHTML = `${B.head([['관리'], ['AI 외부 전송']], 'AI 외부 전송', '코드 비교 화면의 AI 검토가 원본 소스를 외부 모델로 보낼 수 있는지 정합니다. 기본값은 차단입니다.')}
      <div class="policy-state ${esc(pol.mode)}">
        <span class="ps-icon">${icon(pol.mode === 'block' ? 'lock' : 'send')}</span>
        <div><span class="ps-label">현재 정책</span><b>${pol.mode === 'block' ? '외부 전송 차단' : '사내 게이트웨이로만 허용'}</b>
          <small>${pol.changedAt ? `${B.fmt(pol.changedAt)} · ${esc(pol.changedByName)} 변경` : '처음 설정 그대로'}${pol.mode === 'gateway' ? ` · <span class="mono">${esc(pol.url)}</span> · 오늘 ${pol.today}/${pol.daily}건` : ''}</small></div>
      </div>
      <div class="grid-main wide-side">
        <form class="card" id="polForm" novalidate>
          <div class="card-head"><h2>정책 설정</h2><span class="hint">저장하면 변경 전후 값이 감사 기록에 남습니다</span></div>
          <div class="card-body stack">
            <fieldset class="field"><legend>전송 방식</legend>
              <div class="radio-cards">
                <label class="rc"><input type="radio" name="mode" value="block" ${pol.mode === 'block' ? 'checked' : ''}><span><b>차단</b><small>AI 검토 요청을 받지 않습니다. 저장된 검토 결과는 계속 볼 수 있습니다.</small></span></label>
                <label class="rc"><input type="radio" name="mode" value="gateway" ${pol.mode === 'gateway' ? 'checked' : ''}><span><b>사내 게이트웨이로만 허용</b><small>등록된 게이트웨이 주소로만 보냅니다. 전송마다 요청자와 내용 해시를 남깁니다.</small></span></label>
              </div></fieldset>
            <div class="gw-fields stack">
              <label class="field"><span>게이트웨이 주소 <small>https, 같은 PC(127.0.0.1)는 http · 등록 호스트만</small></span><input class="input-plain mono" name="url" value="${esc(pol.url)}" spellcheck="false"></label>
              <div class="field"><span>등록 호스트</span><div class="chips">${pol.hosts.map((h) => `<span class="chip mono">${esc(h)}</span>`).join('') || '<span class="sub">없음 · 서버 설정 ai.hosts에 등록</span>'}</div></div>
              <fieldset class="field"><legend>허용 모델</legend>${MODELS.map(([id, label, note]) => `<label class="check"><input type="checkbox" name="model" value="${id}" ${pol.models.includes(id) ? 'checked' : ''}>${label} <span class="sub">${note} · <span class="mono">${id}</span></span></label>`).join('')}</fieldset>
              <div class="form-grid">
                <label class="field"><span>하루 전송 한도 <small>프로젝트 전체, 1~200건</small></span><input class="input-plain num" name="daily" type="number" min="1" max="200" value="${pol.daily}"></label>
                <div class="field"><span>전송 전 확인</span><label class="switch"><input type="checkbox" checked disabled>항상 켜짐 <span class="sub">보낼 파일·크기·목적지를 보여 준 뒤 전송</span></label></div>
              </div>
              <div class="field"><span>보내는 범위</span><p class="sub">원본 COBOL, 사용하는 카피북, 변환 Java, 런타임 규칙 문서, 검증 기록 요약(데이터셋 이름·입력 파일 크기·레코드 수·일치 여부). 검증 데이터 내용·입력 파일·고객 데이터는 보내지 않습니다.</p></div>
            </div>
            <label class="field"><span>변경 사유 <small>필수</small></span><textarea name="reason" rows="2"></textarea></label>
            <div class="form-err alert err" id="polErr" role="alert" hidden></div>
            <div class="act-btns"><button class="btn primary" type="submit">${icon('check')}저장</button></div>
          </div>
        </form>
        <section class="card"><div class="card-head"><h2>전송·차단 기록</h2><a class="hint" href="#/audit">감사 기록에서 보기</a></div>
          ${sends.length ? `<ol class="feed">${sends.map((r) => `<li>${B.avatar(r.actorName, r.role, true)}<div>
            <p><b>${esc(r.actorName)}</b> · ${App.ACTIONS[r.action]}${r.target && r.action !== 'AI_POLICY_CHANGED' ? ` <span class="mono">${esc(r.target)}</span>` : ''}</p>
            <time>${B.fmt(r.at)}</time>
            ${r.action === 'AI_SENT' ? `<p class="sub">${esc(r.detail.host)} · ${esc(r.detail.model)} · 파일 ${r.detail.files}개 ${App.bytes(r.detail.bytes || 0)}<br><span class="mono">SHA-256 ${B.short(r.detail.sha256, 16)}</span></p>` : ''}
            ${r.action === 'AI_POLICY_CHANGED' ? `<p class="sub">${esc(r.detail.before)} → ${esc(r.detail.after)}<br>${esc(r.detail.reason)}</p>` : ''}
            ${r.action === 'AI_FAILED' ? `<p class="sub">${esc(r.detail.message || '')}<br>${r.detail.transmitted === false ? '외부로 나간 내용 없음 · 하루 한도에서 제외' : '게이트웨이까지 전송됨'}</p>` : ''}
            ${r.action === 'AI_BLOCKED' ? `<p class="sub">${esc(r.detail.reason)}</p>` : ''}</div></li>`).join('')}</ol>` : '<div class="empty"><p>아직 전송·차단 기록이 없습니다.</p></div>'}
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
      const next = { mode: f.mode.value, url: f.url.value.trim(), models: [...f.querySelectorAll('[name=model]:checked')].map((x) => x.value), daily: Number(f.daily.value) };
      if (next.mode === 'gateway') {
        let u;
        try { u = new URL(next.url); } catch (x) { return fail('게이트웨이 주소 형식이 올바르지 않습니다.'); }
        const local = ['127.0.0.1', 'localhost', '[::1]'].includes(u.hostname);
        if (!(u.protocol === 'https:' || (u.protocol === 'http:' && local))) return fail('게이트웨이 주소는 https만 쓸 수 있습니다. 같은 PC의 게이트웨이(127.0.0.1)만 http를 쓸 수 있습니다.');
        if (!pol.hosts.includes(u.hostname)) return fail(`등록되지 않은 호스트입니다: <span class="mono">${esc(u.hostname)}</span>. 등록 호스트: ${esc(pol.hosts.join(', ') || '없음')}`);
        if (!next.models.length) return fail('허용할 모델을 하나 이상 고르세요.');
        if (!(next.daily >= 1 && next.daily <= 200)) return fail('하루 전송 한도는 1~200건입니다.');
      } else {
        next.url = pol.url; next.models = pol.models; next.daily = pol.daily;
      }
      const reason = f.reason.value.trim();
      if (!reason) return fail('변경 사유를 적어 주세요.');
      if (describe(next) === describe(pol) && next.daily === pol.daily && next.models.join() === pol.models.join() && (next.mode === 'block' || next.url === pol.url)) return fail('바뀐 설정이 없습니다.');
      errEl.hidden = true;
      App.modal({ title: 'AI 외부 전송 정책 변경', submit: '변경 저장',
        body: `<table class="t compact"><thead><tr><th></th><th>변경 전</th><th>변경 후</th></tr></thead><tbody>
            <tr><td>전송 방식</td><td>${modeLabel(pol)}</td><td><b>${modeLabel(next)}</b></td></tr>
            <tr><td>게이트웨이 호스트</td><td class="mono">${pol.mode === 'block' ? '—' : esc(hostOf(pol.url))}</td><td class="mono">${next.mode === 'block' ? '—' : esc(hostOf(next.url))}</td></tr>
            ${MODELS.map(([id, label]) => `<tr><td>${label}</td><td>${pol.models.includes(id) ? '허용' : '허용 안 함'}</td><td>${next.models.includes(id) ? '허용' : '허용 안 함'}</td></tr>`).join('')}
            <tr><td>하루 한도</td><td>${pol.daily}건</td><td>${next.daily}건</td></tr></tbody></table>
          <p class="sub">사유: ${esc(reason)}</p>${App.reauthField()}`,
        onSubmit: async (mf) => {
          const err = await post('/api/admin/ai-policy', { ...next, reason, password: mf.pw.value });
          if (err !== null) return err;
          App.toast('AI 외부 전송 정책을 저장했습니다');
          aiPage(main, alive).catch((x) => App.toast(x.message));
          return undefined;
        } });
      return undefined;
    });
  }
  App.views.aiPolicy = (main, p, q, alive) => aiPage(main, alive);
})();
