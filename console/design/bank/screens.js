/* 로그인, 인벤토리, 코드 비교(AI 패널), 동등성 검증, 승인 목록·상세, 증적 보고서 */
(function () {
  'use strict';
  const B = window.Bank;
  const { S, esc, n, icon, fmt, bytes, short, prog, runsOf, ROLES, STATES } = B;

  // ---------- 로그인 ----------
  const pwRule = (p) => p.length >= 10 && [/[a-z]/, /[A-Z]/, /\d/, /[^A-Za-z0-9]/].filter((r) => r.test(p)).length >= 3;
  B.loginPage = (root, opts = {}) => {
    const seedId = opts.keepEmpty ? '' : (localStorage.getItem('c2j.bank.lastId') || 'dy.kim');
    const u = B.user(seedId);
    root.innerHTML = `<div class="login">
      <section class="login-side" aria-hidden="true">
        <div class="login-brand"><span class="brand-mark"><svg viewBox="0 0 32 32"><rect width="32" height="32" rx="7"/><path d="M12 10l-5 6 5 6M20 10l5 6-5 6"/></svg></span><b>레거시 전환 콘솔</b></div>
        <h1>원본과 같다는 것을<br>증명하고, 승인하고, 남깁니다</h1>
        <ul class="login-points">
          <li>${icon('shield')}<span><b>동등성 검증</b>원본 COBOL과 변환 Java의 실행 결과를 바이트 단위로 대조</span></li>
          <li>${icon('stamp')}<span><b>직무 분리 승인</b>요청·검토·이관 승인을 서로 다른 담당자가 처리</span></li>
          <li>${icon('hash')}<span><b>변경 불가 감사 기록</b>모든 접속과 처리를 해시 체인으로 연결해 보관</span></li>
        </ul>
        <p class="login-proj">${esc(S.project.name || 'CardDemo 배치')} · 프로그램 ${S.programs.length}개</p>
      </section>
      <section class="login-main">
        <form class="login-card" id="loginForm" novalidate>
          <h2>로그인</h2>
          <p class="login-sub">사내 계정으로 로그인하세요.</p>
          ${B.loginNotice ? `<div class="alert warn">${icon('clock')}<div><p>${esc(B.loginNotice)}</p></div></div>` : ''}
          <div class="form-err alert err" id="loginErr" role="alert" hidden></div>
          <label class="field"><span>아이디</span>
            <span class="input">${icon('users')}<input name="id" list="ids" autocomplete="username" value="${esc(seedId)}" required></span></label>
          <datalist id="ids">${B.state.users.map((x) => `<option value="${esc(x.id)}">${esc(x.name)} · ${ROLES[x.role].label}</option>`).join('')}</datalist>
          <label class="field"><span>비밀번호</span>
            <span class="input">${icon('lock')}<input name="pw" type="password" autocomplete="current-password" value="${u && !opts.keepEmpty ? esc(u.password) : ''}" required></span></label>
          <button class="btn primary block" type="submit">로그인</button>
          <p class="login-help">비밀번호를 잊었거나 계정이 잠기면 정보보호부 보안관리자에게 잠금 해제를 요청하세요.</p>
        </form>
        <p class="login-legal">${icon('shield')}인가된 사용자만 접속할 수 있습니다. 접속 및 처리 기록은 내부 규정에 따라 5년간 보관됩니다.</p>
      </section>
    </div>`;
    B.loginNotice = '';
    const f = root.querySelector('#loginForm');
    f.id.addEventListener('change', () => { const x = B.user(f.id.value.trim()); if (x) f.pw.value = x.password; });
    const err = (m) => { const e = root.querySelector('#loginErr'); e.innerHTML = `${icon('alert')}<div><p>${m}</p></div>`; e.hidden = false; };
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      const id = f.id.value.trim();
      const pw = f.pw.value;
      if (!id || !pw) { err('아이디와 비밀번호를 입력하세요.'); return; }
      const x = B.user(id);
      if (!x) { await B.audit('LOGIN_FAIL', '', 'fail', { reason: '없는 아이디' }, id); err('아이디 또는 비밀번호가 맞지 않습니다.'); f.pw.value = ''; return; }
      if (x.locked) { await B.audit('LOGIN_FAIL', '', 'denied', { reason: '잠긴 계정' }, id); err('<b>계정이 잠겼습니다.</b> 비밀번호를 5회 잘못 입력했습니다. 정보보호부 보안관리자에게 잠금 해제를 요청하세요.'); f.pw.value = ''; return; }
      if (pw !== x.password) {
        x.fails += 1;
        await B.audit('LOGIN_FAIL', '', 'fail', { reason: '비밀번호 불일치', fails: x.fails }, id);
        if (x.fails >= 5) { x.locked = true; B.save(); await B.audit('ACCOUNT_LOCKED', id, 'ok', { fails: x.fails }, id); err('<b>계정이 잠겼습니다.</b> 비밀번호를 5회 잘못 입력했습니다. 정보보호부 보안관리자에게 잠금 해제를 요청하세요.'); } else {
          B.save();
          err(`아이디 또는 비밀번호가 맞지 않습니다. <b>${x.fails}/5회</b> 실패, 5회가 되면 계정이 잠깁니다.`);
        }
        f.pw.value = '';
        f.pw.focus();
        return;
      }
      x.fails = 0;
      x.lastLogin = B.now();
      B.state.session = { userId: id, lastActive: B.now(), csrf: (await B.sha256(id + B.now())).slice(0, 32) };
      localStorage.setItem('c2j.bank.lastId', id);
      B.save();
      await B.audit('LOGIN_OK');
      if (x.mustChange) { changePw(root, x); return; }
      location.hash = '#' + (B.after && B.after !== '/login' ? B.after : '/');
      B.go();
    });
  };
  function changePw(root, x) {
    root.innerHTML = `<div class="login"><section class="login-main wide">
      <form class="login-card" id="pwForm" novalidate>
        <h2>비밀번호 변경</h2>
        <p class="login-sub">${esc(x.name)}님, 처음 로그인했습니다. 발급받은 임시 비밀번호를 새 비밀번호로 바꿔야 계속할 수 있습니다.</p>
        <div class="form-err alert err" id="pwErr" role="alert" hidden></div>
        <label class="field"><span>새 비밀번호 <small>10자 이상, 영문 대·소문자·숫자·특수문자 중 3종류</small></span><span class="input">${icon('lock')}<input name="a" type="password" autocomplete="new-password" required></span></label>
        <label class="field"><span>새 비밀번호 확인</span><span class="input">${icon('lock')}<input name="b" type="password" autocomplete="new-password" required></span></label>
        <button class="btn primary block" type="submit">변경하고 시작</button>
      </form></section></div>`;
    const f = root.querySelector('#pwForm');
    f.a.focus();
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      const el = root.querySelector('#pwErr');
      const fail = (m) => { el.innerHTML = `${icon('alert')}<div><p>${m}</p></div>`; el.hidden = false; };
      if (!pwRule(f.a.value)) return fail('10자 이상이고 영문 대·소문자·숫자·특수문자 중 3종류 이상을 섞어 주세요.');
      if (f.a.value !== f.b.value) return fail('두 비밀번호가 같지 않습니다.');
      if (f.a.value === x.password) return fail('임시 비밀번호와 다른 비밀번호를 쓰세요.');
      x.password = f.a.value;
      x.mustChange = false;
      B.save();
      location.hash = '#/';
      B.go();
      B.toast('비밀번호를 변경했습니다');
    });
  }
  B.pwRule = pwRule;

  // ---------- 공용 조각 ----------
  const head = (crumbs, title, sub, actions = '') => `
    <div class="crumbs">${crumbs.map(([t, h]) => (h ? `<a href="${h}">${esc(t)}</a>` : `<span>${esc(t)}</span>`)).join('<span>/</span>')}</div>
    <div class="page-head"><div><h1>${title}</h1>${sub ? `<p class="page-sub">${sub}</p>` : ''}</div><div class="actions">${actions}</div></div>`;
  B.head = head;
  const nextActor = (a) => ({ none: '전환 개발자', rejected: '전환 개발자', invalid: '전환 개발자', requested: '검토자', reviewed: '승인자', approved: '—', blocked: '—' }[a.state]);
  const lastEvent = (a) => a.history[a.history.length - 1];
  const VERB = { request: '승인 요청', review: '검토 완료', approve: '이관 승인', reject: '반려', invalidate: '승인 무효' };

  // ---------- 인벤토리 ----------
  B.route(/^\/$/, 'inventory', (main) => {
    const me = B.me();
    const mine = B.myTurn();
    const count = (s) => S.programs.filter((p) => B.approval(p.id).state === s).length;
    const t = S.totals || {};
    const feed = S.programs.flatMap((p) => B.approval(p.id).history.map((h) => ({ ...h, id: p.id }))).sort((a, b) => b.at - a.at).slice(0, 8);
    main.innerHTML = `${head([[S.project.name || 'CardDemo 배치'], ['인벤토리']], '인벤토리',
      `COBOL 프로그램 <b class="num">${S.programs.length}</b>개 · 코드 <b class="num">${n(S.programs.reduce((s, p) => s + p.lines, 0))}</b>줄 · 동등성 확인 <b class="num">${S.programs.filter((p) => p.status === 'verified').length}</b>개`)}
      <div class="queue">
        <a class="q ${mine.length ? 'warn' : ''}" href="#/approvals?tab=mine"><span class="q-label">${icon('stamp')}내 차례</span><span class="q-value">${mine.length}<small>건</small></span><span class="q-foot">${ROLES[me.role].label}로 처리할 건</span></a>
        <a class="q" href="#/approvals?tab=requested"><span class="q-label">${icon('review')}검토 대기</span><span class="q-value">${count('requested')}<small>건</small></span><span class="q-foot">검토자 확인 전</span></a>
        <a class="q" href="#/approvals?tab=reviewed"><span class="q-label">${icon('clock')}승인 대기</span><span class="q-value">${count('reviewed')}<small>건</small></span><span class="q-foot">이관 승인 전</span></a>
        <a class="q ok" href="#/approvals?tab=approved"><span class="q-label">${icon('check')}확정</span><span class="q-value">${count('approved')}<small>/ ${S.programs.filter((p) => p.status !== 'blocked').length}</small></span><span class="q-foot">이관 승인 끝난 프로그램</span></a>
      </div>
      <div class="grid-main">
        <section class="card"><div class="card-head"><h2>프로그램</h2><span class="hint">승인은 원본·변환본 해시에 묶입니다. 해시가 바뀌면 다시 승인받습니다.</span></div>
          <div class="table-wrap"><table class="t">
            <thead><tr><th>프로그램</th><th class="r hide-sm">코드 줄</th><th>동등성</th><th>승인 상태</th><th class="hide-sm">다음 처리</th><th class="hide-sm">바로가기</th></tr></thead>
            <tbody>${S.programs.map((p) => {
              const a = B.approval(p.id);
              const turn = mine.includes(p.id);
              return `<tr${turn ? ' class="my-turn"' : ''}><td><a class="prog" href="#/approvals/${p.id}">${p.id}</a><span class="sub">${esc(p.file)}</span></td>
                <td class="r hide-sm">${n(p.lines)}</td>
                <td>${p.status === 'blocked' ? `<span class="badge err">보완 필요 ${p.blockers}건</span>` : `<span class="badge ok">${icon('check')}같음 ${runsOf(p.id).length}회</span>`}</td>
                <td>${B.badge(a.state)}${turn ? ' <span class="badge warn">내 차례</span>' : ''}</td>
                <td class="hide-sm">${a.state === 'blocked' ? '<span class="sub">변환 보완 후</span>' : esc(nextActor(a))}</td>
                <td class="hide-sm"><div class="row-actions">${p.id === 'CBTRN01C' ? `<a href="#/programs/${p.id}">코드 비교</a>` : ''}${a.state !== 'blocked' ? `<a href="#/approvals/${p.id}">승인</a>` : ''}${a.state === 'approved' ? `<a href="#/reports/${p.id}">증적</a>` : ''}</div></td></tr>`;
            }).join('')}</tbody></table></div></section>
        <section class="card"><div class="card-head"><h2>최근 승인 처리</h2><a class="hint" href="#/approvals">전체 보기</a></div>
          <ol class="feed">${feed.map((h) => `<li>${B.avatar(h.actor, true)}<div><p><b>${esc(B.who(h.actor))}</b> · ${VERB[h.action]} <a class="mono" href="#/approvals/${h.id}">${h.id}</a></p><time>${fmt(h.at)}</time></div></li>`).join('')}</ol></section>
      </div>`;
  });

  // ---------- 코드 비교 + AI 패널 ----------
  const KW = /\b(PERFORM|UNTIL|IF|ELSE|END-IF|END-PERFORM|MOVE|TO|DISPLAY|READ|INTO|AT|END|NOT|INVALID|KEY|CALL|USING|GOBACK|OPEN|CLOSE|INPUT|OUTPUT|EVALUATE|WHEN|OTHER|END-EVALUATE|END-READ|ADD|COMPUTE)\b/g;
  const cobolLine = (l) => {
    const seq = esc(l.slice(0, 6));
    let body = esc(l.slice(6));
    if (/^\*/.test(l.slice(6))) return `<span class="tok-seq">${seq}</span><span class="tok-c">${body}</span>`;
    body = body.replace(/(&#39;[^&]*&#39;)/g, '<span class="tok-s">$1</span>').replace(KW, '<span class="tok-k">$1</span>');
    return `<span class="tok-seq">${seq}</span>${body}`;
  };
  function md(text) {
    const inline = (s) => esc(s).replace(/`([^`]+)`/g, '<code>$1</code>').replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>')
      .replace(/(COBOL|Java)\s*(\d+)(?:\s*[~\-–]\s*(\d+))?\s*행/g, (m, lang, a, b) => `<span class="ref">${lang} ${a}${b ? `~${b}` : ''}행</span>`);
    const out = [];
    let list = null;
    const flush = () => { if (list) { out.push(`<ul>${list.map((x) => `<li>${inline(x.t)}${x.s.length ? `<ul>${x.s.map((y) => `<li>${inline(y)}</li>`).join('')}</ul>` : ''}</li>`).join('')}</ul>`); list = null; } };
    for (const raw of text.split('\n')) {
      const h = raw.match(/^#{1,4}\s+(.*)/);
      if (h) { flush(); out.push(`<h3>${inline(h[1])}</h3>`); continue; }
      const li = raw.match(/^(\s*)[-*]\s+(.*)/);
      if (li) { if (li[1].length >= 2 && list) list[list.length - 1].s.push(li[2]); else (list || (list = [])).push({ t: li[2], s: [] }); continue; }
      if (!raw.trim()) { flush(); continue; }
      flush();
      out.push(`<p>${inline(raw)}</p>`);
    }
    flush();
    return out.join('');
  }
  B.route(/^\/programs\/(\w+)$/, 'programs', async (main, m) => {
    const id = prog(m[1]) ? m[1] : 'CBTRN01C';
    const p = prog(id);
    const me = B.me();
    const pol = B.state.policy;
    const allowed = pol.mode === 'gateway';
    const mayUse = ['dev', 'qa'].includes(me.role);
    const totalBytes = S.sendFiles.reduce((s, f) => s + f.bytes, 0);
    const today = B.state.audit.filter((r) => r.action === 'AI_SENT' && fmt(r.at).slice(0, 10) === fmt(B.now()).slice(0, 10)).length;
    await B.audit('SOURCE_VIEWED', id);
    const snippet = S.snippet.lines.map((l, i) => `<div class="ln${i === 7 ? ' hl' : ''}"><span class="no">${S.snippet.from + i}</span><span class="tx">${cobolLine(l)}</span></div>`).join('');
    const policyNote = allowed
      ? `<div class="alert info">${icon('send')}<div><b>사내 게이트웨이로만 전송합니다</b><p><span class="mono">${esc(pol.host)}</span> · 오늘 ${today}/${pol.daily}건 · 보내기 전에 파일 목록을 확인합니다.</p></div></div>`
      : `<div class="alert warn">${icon('lock')}<div><b>AI 외부 전송이 꺼져 있습니다</b><p>정보보호부 정책에 따라 원본 소스를 외부 AI로 보내지 않습니다. 필요하면 보안관리자에게 허용을 요청하세요.</p><p class="sub">정책 변경 ${fmt(pol.changedAt)} · ${esc(B.who(pol.changedBy))}</p></div></div>`;
    main.innerHTML = `${head([['코드 비교', '#/programs/CBTRN01C'], [id]], `<span class="mono">${id}</span>${B.badge(B.approval(id).state)}`,
      `<span class="mono">${esc(p.file)}</span> · ${n(p.lines)}줄 · 변환본 <span class="mono">${esc(p.javaClass || '')}</span>`,
      `<a class="btn" href="#/approvals/${id}">${icon('stamp')}승인 상태</a>`)}
      <div class="split ai-open" data-show="cobol">
        <section class="pane" data-pane="cobol"><div class="pane-head">${icon('file')}<span class="path">${esc(p.file)}</span><span class="lang">원본 COBOL</span><span class="sp"></span><span class="lang mono">${short(p.cobolSha, 12)}</span></div>
          <div class="code">${snippet}</div></section>
        <section class="pane ai-pane" data-pane="ai"><div class="pane-head">${icon('review')}<span class="path" style="font-family:var(--font)">AI 검토</span><span class="lang">변환 검토</span></div>
          <div class="ai-body" id="aiBody">
            ${policyNote}
            ${mayUse ? `<div class="ai-controls">
              <label class="ai-field"><span>모델</span><select class="select" id="aiModel" ${allowed ? '' : 'disabled'}>${pol.models.map((x) => `<option value="${x}">${x === 'claude-opus-5-5' ? 'Claude Opus 5.5 · 정밀' : 'Claude Sonnet 5.5 · 빠름'}</option>`).join('')}</select></label>
              <button class="btn ${allowed ? 'primary' : ''}" type="button" id="aiRun" ${allowed ? '' : 'disabled'}>${icon('send')}검토 요청</button></div>` : `<p class="sub">AI 검토 요청은 전환 개발자와 검토자만 할 수 있습니다.</p>`}
            <div class="ai-meta"><span class="badge info">저장된 검토</span><span>${esc(S.review.modelLabel)}</span><span>${fmt(Date.parse(S.review.createdAt))}</span><span class="tok">입력 ${n(S.review.inputTokens)} · 출력 ${n(S.review.outputTokens)} 토큰</span></div>
            <article class="ai-doc" id="aiDoc">${md(S.review.text)}</article>
            <p class="ai-foot">${icon('shield')}AI 의견은 참고용입니다. 제안을 반영한 코드는 동등성 검증과 승인 절차를 다시 거칩니다.</p>
          </div></section>
      </div>`;
    const run = main.querySelector('#aiRun');
    if (!run) return;
    run.addEventListener('click', async () => {
      const model = main.querySelector('#aiModel').value;
      const sha = await B.sha256(S.sendFiles.map((f) => `${f.name}:${f.bytes}`).join('\n') + B.now());
      B.modal({ title: 'AI 검토 요청 전 확인', submit: '전송하고 검토', wide: true,
        body: `<dl class="kv"><dt>목적지</dt><dd class="mono">${esc(pol.url)}</dd><dt>모델</dt><dd class="mono">${esc(model)}</dd><dt>오늘 사용</dt><dd>${today}/${pol.daily}건</dd></dl>
          <table class="t compact"><thead><tr><th>보낼 파일</th><th class="r">크기</th></tr></thead><tbody>
          ${S.sendFiles.map((f) => `<tr><td class="mono">${esc(f.name)}</td><td class="r">${bytes(f.bytes)}</td></tr>`).join('')}
          <tr class="sum"><td>합계 ${S.sendFiles.length}개</td><td class="r">${bytes(totalBytes)}</td></tr></tbody></table>
          <p class="sub">검증 데이터와 입력 파일은 보내지 않습니다. 전송 내용의 SHA-256 <span class="mono">${short(sha, 16)}</span>와 요청자가 감사 기록에 남습니다.</p>`,
        onSubmit: async () => {
          if (today >= pol.daily) return '오늘 전송 한도를 모두 썼습니다. 내일 다시 요청하거나 보안관리자에게 한도 조정을 요청하세요.';
          await B.audit('AI_SENT', id, 'ok', { model, host: pol.host, bytes: totalBytes, files: S.sendFiles.length, sha256: sha });
          stream(main);
        } });
    });
  });
  function stream(main) {
    const doc = main.querySelector('#aiDoc');
    const meta = main.querySelector('.ai-meta');
    meta.innerHTML = `<span class="badge info">${icon('refresh', 'spin')}작성 중</span><span>${esc(S.review.modelLabel)}</span>`;
    const text = S.review.text;
    let i = 0;
    const step = () => {
      i = Math.min(text.length, i + 24);
      doc.innerHTML = md(text.slice(0, i));
      if (i < text.length) setTimeout(step, 30); else { meta.innerHTML = `<span class="badge ok">${icon('check')}저장됨</span><span>${esc(S.review.modelLabel)}</span><span>${fmt(B.now())}</span>`; B.toast('AI 검토를 저장했습니다'); }
    };
    step();
  }

  // ---------- 동등성 검증 ----------
  B.route(/^\/runs$/, 'runs', (main) => {
    main.innerHTML = `${head([['동등성 검증']], '동등성 검증', `원본 COBOL과 변환 Java 실행 결과 비교 <b class="num">${S.runs.length}</b>건 · 모두 같음 <b class="num">${S.runs.filter((r) => r.allSame).length}</b>건`)}
      <section class="card"><div class="table-wrap"><table class="t">
        <thead><tr><th>프로그램</th><th>데이터셋</th><th class="r">레코드</th><th class="hide-sm">산출물</th><th>결과</th><th class="hide-sm">승인 상태</th><th class="hide-sm">실행 시각</th></tr></thead>
        <tbody>${S.runs.map((r) => `<tr><td><a class="prog" href="#/approvals/${r.program}">${r.program}</a></td><td>${esc(r.dataset)}</td><td class="r">${n(r.records)}</td>
          <td class="hide-sm"><div class="chips">${r.artifactNames.map((a) => `<span class="chip mono">${esc(a)}</span>`).join('')}</div></td>
          <td>${r.allSame ? `<span class="badge ok">${icon('check')}같음 ${r.sameArtifacts}/${r.artifacts}</span>` : `<span class="badge err">다름</span>`}</td>
          <td class="hide-sm">${B.badge(B.approval(r.program).state)}</td><td class="hide-sm nowrap">${fmt(Date.parse(r.generatedAt))}</td></tr>`).join('')}</tbody></table></div></section>`;
  });

  // ---------- 승인 목록 ----------
  B.route(/^\/approvals$/, 'approvals', (main, m, q) => {
    const tab = q.tab || 'mine';
    const mine = B.myTurn();
    const rows = S.programs.filter((p) => p.status !== 'blocked');
    const tabs = [['mine', '내 차례', (p) => mine.includes(p.id)], ['all', '전체', () => true], ['requested', '검토 대기'], ['reviewed', '승인 대기'], ['approved', '확정'], ['rejected', '반려'], ['invalid', '무효']]
      .map(([k, label, fn]) => [k, label, fn || ((p) => B.approval(p.id).state === k)]);
    const cur = tabs.find((t) => t[0] === tab) || tabs[0];
    const list = rows.filter(cur[2]);
    const emptyMsg = { mine: ['처리할 건이 없습니다', `${ROLES[B.me().role].label}로 처리할 승인 건이 생기면 여기에 표시됩니다.`], invalid: ['무효가 된 승인이 없습니다', '원본이나 변환본 해시가 바뀌면 진행 중이던 승인이 무효로 바뀌어 여기에 표시됩니다.'] }[tab] || ['해당하는 건이 없습니다', '다른 탭을 확인하세요.'];
    main.innerHTML = `${head([['승인']], '승인', '프로그램 버전(원본·변환본 해시)마다 요청 → 검토 → 이관 승인을 서로 다른 담당자가 처리합니다.')}
      <section class="card">
        <div class="toolbar"><div class="tabs" role="tablist" aria-label="승인 상태">${tabs.map(([k, label, fn]) => `<a class="tab" role="tab" href="#/approvals?tab=${k}" aria-selected="${k === cur[0]}">${label}<span class="cnt">${rows.filter(fn).length}</span></a>`).join('')}</div></div>
        ${list.length ? `<div class="table-wrap"><table class="t">
          <thead><tr><th>프로그램</th><th>상태</th><th class="hide-sm">요청자</th><th>마지막 처리</th><th class="hide-sm">대상 변환본</th><th class="hide-sm">다음 처리</th><th></th></tr></thead>
          <tbody>${list.map((p) => {
            const a = B.approval(p.id);
            const ev = lastEvent(a);
            const req = B.requester(a);
            return `<tr${mine.includes(p.id) ? ' class="my-turn"' : ''}><td><a class="prog" href="#/approvals/${p.id}">${p.id}</a><span class="sub">${esc(p.file)}</span></td>
              <td>${B.badge(a.state)}</td>
              <td class="hide-sm">${req ? `${esc(B.who(req))}` : '<span class="sub">—</span>'}</td>
              <td>${ev ? `${esc(B.who(ev.actor))} · ${VERB[ev.action]}<span class="sub">${fmt(ev.at)}</span>` : '<span class="sub">아직 없음</span>'}</td>
              <td class="hide-sm mono">${short(p.javaSha, 12)}</td>
              <td class="hide-sm">${esc(nextActor(a))}</td>
              <td><a class="btn sm ${mine.includes(p.id) ? 'primary' : ''}" href="#/approvals/${p.id}">${mine.includes(p.id) ? '처리' : '열기'}</a></td></tr>`;
          }).join('')}</tbody></table></div>` : `<div class="empty">${icon('stamp')}<h3>${emptyMsg[0]}</h3><p>${emptyMsg[1]}</p></div>`}
        <div class="t-foot"><span>보완 필요 프로그램 ${S.programs.length - rows.length}개는 변환을 막는 구문이 해결되면 승인 대상이 됩니다.</span></div>
      </section>`;
  });

  // ---------- 승인 상세 ----------
  function stepper(a) {
    const req = [...a.history].reverse().findIndex((h) => h.action === 'request');
    const cur = req < 0 ? [] : a.history.slice(a.history.length - 1 - req);
    const find = (act) => cur.find((h) => h.action === act);
    const rej = find('reject');
    const steps = [['request', '승인 요청', '전환 개발자'], ['review', '검토', '검토자'], ['approve', '이관 승인', '승인자']];
    let waiting = false;
    return `<ol class="stepper">${steps.map(([act, label, role], i) => {
      const h = find(act);
      let cls = 'todo';
      let sub = role;
      if (h) { cls = 'done'; sub = `${esc(B.who(h.actor))} · ${fmt(h.at)}`; } else if (rej && !waiting) { cls = 'rej'; sub = `${esc(B.who(rej.actor))} 반려 · ${fmt(rej.at)}`; waiting = true; } else if (!waiting && a.state !== 'none' && a.state !== 'invalid') { cls = 'cur'; sub = `${role} 처리 대기`; waiting = true; }
      return `<li class="${cls}"><span class="st-dot">${cls === 'done' ? icon('check') : cls === 'rej' ? icon('x') : i + 1}</span><span class="st-text"><b>${label}</b><small>${sub}</small></span></li>`;
    }).join('')}</ol>`;
  }
  B.route(/^\/approvals\/(\w+)$/, 'approvals', (main, m) => {
    const id = m[1];
    const p = prog(id);
    if (!p) { main.innerHTML = `<div class="card"><div class="empty">${icon('alert')}<h3>없는 프로그램입니다</h3><p><span class="mono">${esc(id)}</span>를 찾지 못했습니다.</p><a class="btn" href="#/approvals">승인 목록으로</a></div></div>`; return; }
    const a = B.approval(id);
    const can = B.can(id);
    const conds = B.conditions(id);
    const runs = runsOf(id);
    const reqH = [...a.history].reverse().find((h) => h.action === 'request');
    const ACT = {
      request: ['승인 요청', 'primary', 'send'], review: ['검토 완료', 'primary', 'check'], approve: ['이관 승인', 'primary', 'stamp'], reject: ['반려', 'danger', 'x'],
    };
    const actionCard = can.actions.length
      ? `<div class="card-body stack"><p class="sub">${{ request: '현재 해시와 검증 결과로 승인을 요청합니다.', review: '검증 충분성을 확인하고 검토를 마칩니다.', approve: '이 버전을 운영 이관 대상으로 확정합니다.' }[can.actions[0]]}</p>
          <div class="act-btns">${can.actions.map((x) => `<button class="btn ${ACT[x][1]}" type="button" data-act="${x}">${icon(ACT[x][2])}${ACT[x][0]}</button>`).join('')}</div></div>`
      : `<div class="card-body"><p class="why">${icon('lock')}${esc(can.why)}</p></div>`;
    main.innerHTML = `${head([['승인', '#/approvals'], [id]], `<span class="mono">${id}</span>${B.badge(a.state)}`,
      `<span class="mono">${esc(p.file)}</span> → <span class="mono">${esc(p.javaClass || '—')}</span> · ${n(p.lines)}줄`,
      `${p.id === 'CBTRN01C' ? `<a class="btn" href="#/programs/${id}">${icon('code')}코드 비교</a>` : ''}${a.state === 'approved' ? `<a class="btn primary" href="#/reports/${id}">${icon('file')}증적 보고서</a>` : ''}`)}
      ${a.state === 'blocked' ? `<div class="alert warn">${icon('alert')}<div><b>승인 대상이 아닙니다</b><p>변환을 막는 구문 ${p.blockers}건이 남아 있습니다. 변환기를 보완하고 검증을 마치면 승인을 요청할 수 있습니다.</p></div></div>` : `
      <div class="card step-card">${stepper(a)}</div>
      <div class="grid-main">
        <div class="stack">
          <section class="card"><div class="card-head"><h2>${icon('hash')}승인 대상 버전</h2><span class="hint">이 해시가 바뀌면 승인은 자동으로 무효가 됩니다</span></div>
            <div class="card-body"><dl class="kv hashkv">
              <dt>원본 COBOL</dt><dd><span class="mono">${esc(p.file)}</span><code class="hash">${p.cobolSha}</code></dd>
              <dt>변환 Java</dt><dd><span class="mono">${esc(p.javaClass)}.java</span><code class="hash">${p.javaSha}</code>
                ${reqH && reqH.target.javaSha !== p.javaSha ? `<span class="badge err">요청 때와 다름</span>` : ''}</dd>
              <dt>변환 엔진</dt><dd><span>c2j 0.1 · 런타임 c2j-rt 0.1</span></dd>
              <dt>원본 실행 환경</dt><dd><span>GnuCOBOL 3.1.2 · <span class="mono">-fsign=EBCDIC</span></span></dd></dl></div></section>
          <section class="card"><div class="card-head"><h2>승인 요청 조건</h2></div>
            <ul class="checks">${conds.map((c) => `<li class="${c.ok ? 'ok' : 'no'}">${icon(c.ok ? 'check' : 'x')}<span>${c.label}</span><small>${c.sub}</small></li>`).join('')}</ul></section>
          <section class="card"><div class="card-head"><h2>검증 실행</h2><span class="hint">현재 변환본 기준 ${runs.length}건</span></div>
            <div class="table-wrap"><table class="t">
              <thead><tr><th>데이터셋</th><th class="r">레코드</th><th>결과</th><th class="hide-sm">산출물 해시 (SYSOUT)</th><th class="hide-sm">실행 시각</th></tr></thead>
              <tbody>${runs.map((r) => { const d = S.runDetail[`${r.program}/${r.dataset}`]; const so = d.artifacts[0];
                return `<tr><td>${esc(r.dataset)}${d.missing ? `<span class="sub">${esc(d.missing)} 없이 실행</span>` : ''}</td><td class="r">${n(r.records)}</td>
                <td>${r.allSame ? `<span class="badge ok">${icon('check')}같음 ${r.sameArtifacts}/${r.artifacts}</span>` : '<span class="badge err">다름</span>'}</td>
                <td class="hide-sm mono">${short(so.sha, 16)}</td><td class="hide-sm nowrap">${fmt(Date.parse(r.generatedAt))}</td></tr>`; }).join('')}</tbody></table></div></section>
        </div>
        <div class="stack">
          <section class="card act-card"><div class="card-head"><h2>내 처리</h2><span class="hint">${esc(B.me().name)} · ${ROLES[B.me().role].label}</span></div>${actionCard}</section>
          <section class="card"><div class="card-head"><h2>처리 이력</h2></div>
            ${a.history.length ? `<ol class="timeline">${[...a.history].reverse().map((h) => `<li class="tl-${h.action}">${B.avatar(h.actor, true)}<div>
              <p><b>${esc(B.who(h.actor))}</b> · ${VERB[h.action]}</p><time>${fmt(h.at)}</time>
              ${h.comment ? `<blockquote>${esc(h.comment)}</blockquote>` : ''}
              <p class="sub mono">변환본 ${short(h.target.javaSha, 12)}${h.runs ? ` · 검증 ${h.runs}건` : ''}</p></div></li>`).join('')}</ol>` : `<div class="empty sm"><p>아직 처리 이력이 없습니다.</p></div>`}
          </section>
        </div>
      </div>`}`;
    main.querySelectorAll('[data-act]').forEach((b) => b.addEventListener('click', () => openAction(id, b.dataset.act)));
  });

  function openAction(id, act) {
    const p = prog(id);
    const title = { request: '승인 요청', review: '검토 완료', approve: '이관 승인', reject: '반려' }[act];
    const checklist = act === 'review' ? `<fieldset class="field"><legend>검토 확인 항목</legend>
        <label class="check"><input type="checkbox" name="c1">검증 데이터가 정상·경계·오류 경로를 포함한다</label>
        <label class="check"><input type="checkbox" name="c2">모든 산출물이 원본과 같음을 해시로 확인했다</label>
        <label class="check"><input type="checkbox" name="c3">AI 검토 의견을 확인하고 필요한 조치를 했다</label></fieldset>` : '';
    const lead = {
      request: `<span class="mono">${id}</span> 현재 버전(변환본 <span class="mono">${short(p.javaSha, 12)}</span>)과 검증 ${runsOf(id).length}건으로 검토를 요청합니다.`,
      review: `<span class="mono">${id}</span> 검토를 마치면 승인자에게 넘어갑니다.`,
      approve: `<span class="mono">${id}</span> 변환본 <span class="mono">${short(p.javaSha, 12)}</span>를 운영 이관 대상으로 확정합니다. 확정 후에는 증적 보고서를 발행할 수 있습니다.`,
      reject: `<span class="mono">${id}</span>를 반려하면 전환 개발자가 보완 후 다시 요청해야 합니다.`,
    }[act];
    B.modal({ title, submit: title, danger: act === 'reject',
      body: `<p>${lead}</p>${checklist}
        <label class="field"><span>${act === 'reject' ? '반려 사유' : '의견'} <small>${act === 'reject' ? '10자 이상, 요청자에게 그대로 전달됩니다' : '처리 이력과 증적 보고서에 남습니다'}</small></span>
          <textarea name="comment" rows="3" required></textarea></label>
        ${B.reauthField()}`,
      onSubmit: async (f) => {
        const c = f.comment.value.trim();
        if (act === 'review' && !(f.c1.checked && f.c2.checked && f.c3.checked)) return '검토 확인 항목을 모두 확인해야 검토를 마칠 수 있습니다.';
        if (act === 'reject' && c.length < 10) return '반려 사유를 10자 이상 적어 주세요.';
        if (!c) return '의견을 적어 주세요.';
        if (!B.checkPw(f)) { await B.audit('DENIED', id, 'denied', { reason: '본인 확인 실패', action: act }); return '비밀번호가 맞지 않습니다.'; }
        if (!B.can(id).actions.includes(act)) return '이미 다른 사용자가 처리했습니다. 화면을 새로 고쳐 주세요.';
        await B.act(id, act, c);
        B.toast(`${id} ${title} 처리했습니다`);
        setTimeout(B.go, 0);
      } });
  }

  // ---------- 증적 보고서 ----------
  async function reportData(id) {
    const p = prog(id);
    const a = B.approval(id);
    const runs = runsOf(id);
    const approveH = [...a.history].reverse().find((h) => h.action === 'approve');
    const docNo = `EVD-${fmt(approveH.at).slice(0, 10).replace(/-/g, '')}-${id}`;
    const audit = B.state.audit.filter((r) => r.target === id || r.target.startsWith(id + '/'));
    const files = {
      'approvals.json': JSON.stringify({ program: id, state: a.state, history: a.history }, null, 2),
      'runs.json': JSON.stringify(runs.map((r) => ({ ...r, artifacts: S.runDetail[`${r.program}/${r.dataset}`].artifacts })), null, 2),
      'audit-excerpt.jsonl': audit.map((r) => JSON.stringify(r)).join('\n') + '\n',
      'target.json': JSON.stringify({ program: id, cobolFile: p.file, cobolSha256: p.cobolSha, javaClass: p.javaClass, javaSha256: p.javaSha, converter: 'c2j 0.1', runtime: 'c2j-rt 0.1', baseline: 'GnuCOBOL 3.1.2 -fsign=EBCDIC' }, null, 2),
    };
    const shas = {};
    for (const [k, v] of Object.entries(files)) shas[k] = await B.sha256(v);
    return { p, a, runs, approveH, docNo, audit, files, shas };
  }
  function reportHtml(d) {
    const { p, a, runs, approveH, docNo, audit, shas } = d;
    const steps = a.history.filter((h) => h.action !== 'invalidate');
    const lastReq = steps.map((h) => h.action).lastIndexOf('request');
    const sign = steps.slice(lastReq);
    return `<article class="doc" id="doc">
      <header class="doc-head"><div><p class="doc-kind">COBOL 전환 동등성 증적 보고서</p><h2>${esc(p.id)} 이관 승인 증적</h2></div>
        <dl class="doc-meta"><dt>문서 번호</dt><dd class="mono">${docNo}</dd><dt>발행</dt><dd>${fmt(B.now())} · ${esc(B.me().name)}</dd><dt>프로젝트</dt><dd>${esc(S.project.name || 'CardDemo 배치')}</dd></dl></header>
      <section><h3>1. 승인 대상</h3><table class="dt"><tbody>
        <tr><th>원본 COBOL</th><td class="mono">${esc(p.file)}<br><small>${p.cobolSha}</small></td></tr>
        <tr><th>변환 Java</th><td class="mono">${esc(p.javaClass)}.java<br><small>${p.javaSha}</small></td></tr>
        <tr><th>변환 엔진</th><td>c2j 0.1 · 런타임 c2j-rt 0.1</td></tr>
        <tr><th>원본 실행 환경</th><td>GnuCOBOL 3.1.2 (<span class="mono">-fsign=EBCDIC</span>), 실행 시각 고정 2026-12-05 09:30:15 UTC</td></tr></tbody></table></section>
      <section><h3>2. 동등성 검증 결과</h3><p>검증 ${runs.length}건, 산출물 ${runs.reduce((s, r) => s + r.artifacts, 0)}개 모두 원본과 바이트 단위로 같습니다.</p>
        <table class="dt"><thead><tr><th>데이터셋</th><th>산출물</th><th class="r">레코드</th><th class="r">크기</th><th>SHA-256 (원본 = 변환본)</th><th>판정</th></tr></thead><tbody>
        ${runs.flatMap((r) => S.runDetail[`${r.program}/${r.dataset}`].artifacts.map((x, i) => `<tr>${i === 0 ? `<td rowspan="${r.artifacts}">${esc(r.dataset)}</td>` : ''}<td class="mono">${esc(x.name)}</td><td class="r">${n(x.records)}</td><td class="r">${bytes(x.bytes)}</td><td class="mono"><small>${x.sha}</small></td><td>${x.same && x.sha === x.javaSha ? '같음' : '다름'}</td></tr>`)).join('')}
        </tbody></table></section>
      <section><h3>3. 승인 이력</h3><table class="dt"><thead><tr><th>단계</th><th>처리자</th><th>역할</th><th>일시</th><th>의견</th></tr></thead><tbody>
        ${sign.map((h) => { const u = B.user(h.actor); return `<tr><td>${{ request: '승인 요청', review: '검토', approve: '이관 승인', reject: '반려' }[h.action]}</td><td>${esc(B.who(h.actor))}</td><td>${u ? ROLES[u.role].label : ''}</td><td class="nowrap">${fmt(h.at, true)}</td><td>${esc(h.comment)}</td></tr>`; }).join('')}
        </tbody></table><p class="doc-note">요청자·검토자·승인자는 서로 다른 사용자이며, 각 처리 때 비밀번호로 본인을 다시 확인했습니다.</p></section>
      <section><h3>4. 감사 기록 발췌</h3><table class="dt"><thead><tr><th class="r">번호</th><th>일시</th><th>사용자</th><th>행위</th><th>기록 해시</th></tr></thead><tbody>
        ${audit.map((r) => `<tr><td class="r">${r.seq}</td><td class="nowrap">${fmt(r.at, true)}</td><td>${esc(B.who(r.actor))}</td><td>${B.ACTIONS[r.action]}</td><td class="mono"><small>${r.hash.slice(0, 32)}…</small></td></tr>`).join('')}
        </tbody></table></section>
      <section><h3>5. 증적 패키지 구성</h3><table class="dt"><thead><tr><th>파일</th><th>SHA-256</th></tr></thead><tbody>
        ${Object.entries(shas).map(([k, v]) => `<tr><td class="mono">${k}</td><td class="mono"><small>${v}</small></td></tr>`).join('')}
        </tbody></table><p class="doc-note">패키지의 <span class="mono">manifest.sha256</span>로 각 파일을 <span class="mono">sha256sum -c</span>로 검증할 수 있습니다. 승인 일시 ${fmt(approveH.at, true)}.</p></section>
    </article>`;
  }
  B.route(/^\/reports\/(\w+)$/, 'approvals', async (main, m) => {
    const id = m[1];
    const a = B.approval(id);
    if (!prog(id) || a.state !== 'approved') {
      main.innerHTML = `${head([['승인', '#/approvals'], [id, `#/approvals/${id}`], ['증적 보고서']], '증적 보고서')}
        <div class="card"><div class="empty">${icon('file')}<h3>아직 발행할 수 없습니다</h3><p>이관 승인이 끝난 버전만 증적 보고서를 만들 수 있습니다.</p><a class="btn" href="#/approvals/${esc(id)}">승인 상태 보기</a></div></div>`;
      return;
    }
    const d = await reportData(id);
    await B.audit('REPORT_VIEWED', id);
    main.innerHTML = `${head([['승인', '#/approvals'], [id, `#/approvals/${id}`], ['증적 보고서']], `증적 보고서 <span class="mono">${id}</span>`, `문서 번호 <span class="mono">${d.docNo}</span>`,
      `<button class="btn" type="button" id="printBtn">${icon('printer')}인쇄·PDF</button><button class="btn primary" type="button" id="zipBtn">${icon('download')}증적 패키지 내려받기</button>`)}
      <div class="report-layout"><div class="doc-wrap">${reportHtml(d)}</div>
        <aside class="stack report-side">
          <section class="card"><div class="card-head"><h2>${icon('download')}증적 패키지</h2></div>
            <ul class="pkg">${[...Object.keys(d.shas), 'evidence.html', 'manifest.sha256'].map((k) => `<li><span class="mono">${k}</span>${d.shas[k] ? `<code class="hash">${short(d.shas[k], 20)}</code>` : `<small>${k === 'evidence.html' ? '이 보고서' : '파일별 SHA-256 목록'}</small>`}</li>`).join('')}</ul></section>
          <section class="card"><div class="card-head"><h2>내려받기 기록</h2></div>
            <ol class="feed" id="exports"></ol></section>
        </aside></div>`;
    const exportsList = () => {
      const ex = B.state.audit.filter((r) => r.action === 'EVIDENCE_EXPORTED' && r.target === id).reverse();
      main.querySelector('#exports').innerHTML = ex.length ? ex.map((r) => `<li>${B.avatar(r.actor, true)}<div><p><b>${esc(B.who(r.actor))}</b> · <span class="mono">${esc(r.detail.file)}</span></p><time>${fmt(r.at)}</time>${r.detail.sha256 ? `<p class="sub mono">${short(r.detail.sha256, 20)}</p>` : ''}</div></li>`).join('') : '<li><p class="sub">아직 내려받은 사람이 없습니다.</p></li>';
    };
    exportsList();
    main.querySelector('#printBtn').addEventListener('click', () => window.print());
    main.querySelector('#zipBtn').addEventListener('click', async () => {
      const html = `<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>${d.docNo}</title><style>body{font:13px/1.6 "Malgun Gothic",sans-serif;max-width:960px;margin:24px auto;padding:0 24px}table{border-collapse:collapse;width:100%;margin:8px 0 16px}th,td{border:1px solid #ccc;padding:4px 8px;text-align:left;vertical-align:top}.mono,small{font-family:Consolas,monospace;font-size:11px}.r{text-align:right}</style></head><body>${reportHtml(d)}</body></html>`;
        const files = { ...d.files, 'evidence.html': html };
      const enc = new TextEncoder();
      let manifest = '';
      for (const [k, v] of Object.entries(files)) manifest += `${await B.sha256(v)}  ${k}\n`;
      files['manifest.sha256'] = manifest;
      const blob = zip(Object.entries(files).map(([k, v]) => [k, enc.encode(v)]));
      const pkgSha = await B.sha256(await blob.arrayBuffer());
      const name = `${d.docNo}.zip`;
      const url = URL.createObjectURL(blob);
      const link = Object.assign(document.createElement('a'), { href: url, download: name });
      document.body.appendChild(link); link.click(); link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      await B.audit('EVIDENCE_EXPORTED', id, 'ok', { file: name, sha256: pkgSha, bytes: blob.size });
      B.toast(`${name} (${bytes(blob.size)})를 내려받았습니다`);
      exportsList();
    });
  });

  // 압축 없는 ZIP (저장 방식). 파일 이름은 ASCII.
  const CRC = (() => { const t = []; for (let i = 0; i < 256; i++) { let c = i; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[i] = c >>> 0; } return t; })();
  const crc32 = (u) => { let c = 0xffffffff; for (const b of u) c = CRC[(c ^ b) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
  function zip(entries) {
    const parts = [];
    const central = [];
    let off = 0;
    const d = new Date(B.now());
    const time = (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1);
    const date = ((d.getFullYear() - 1980) << 9) | ((d.getMonth() + 1) << 5) | d.getDate();
    for (const [name, data] of entries) {
      const nm = new TextEncoder().encode(name);
      const crc = crc32(data);
      const lh = new DataView(new ArrayBuffer(30));
      [[0, 0x04034b50, 4], [4, 20, 2], [6, 0x0800, 2], [8, 0, 2], [10, time, 2], [12, date, 2], [14, crc, 4], [18, data.length, 4], [22, data.length, 4], [26, nm.length, 2], [28, 0, 2]]
        .forEach(([o, v, s]) => (s === 4 ? lh.setUint32(o, v, true) : lh.setUint16(o, v, true)));
      const ch = new DataView(new ArrayBuffer(46));
      [[0, 0x02014b50, 4], [4, 20, 2], [6, 20, 2], [8, 0x0800, 2], [10, 0, 2], [12, time, 2], [14, date, 2], [16, crc, 4], [20, data.length, 4], [24, data.length, 4], [28, nm.length, 2], [30, 0, 2], [32, 0, 2], [34, 0, 2], [36, 0, 2], [38, 0, 4], [42, off, 4]]
        .forEach(([o, v, s]) => (s === 4 ? ch.setUint32(o, v, true) : ch.setUint16(o, v, true)));
      parts.push(lh, nm, data);
      central.push(ch, nm);
      off += 30 + nm.length + data.length;
    }
    const size = central.reduce((s, x) => s + x.byteLength, 0);
    const end = new DataView(new ArrayBuffer(22));
    [[0, 0x06054b50, 4], [4, 0, 2], [6, 0, 2], [8, entries.length, 2], [10, entries.length, 2], [12, size, 4], [16, off, 4], [20, 0, 2]]
      .forEach(([o, v, s]) => (s === 4 ? end.setUint32(o, v, true) : end.setUint16(o, v, true)));
    return new Blob([...parts, ...central, end], { type: 'application/zip' });
  }
})();
