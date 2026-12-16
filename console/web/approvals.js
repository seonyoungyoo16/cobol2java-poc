/* 승인: 목록(탭), 상세(단계·대상 해시·조건·검증 실행·내 처리·이력), 처리 대화상자, 증적 보고서 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  const B = App;

  const progMap = async () => {
    const d = await App.overview();
    return Object.fromEntries(d.programs.map((p) => [p.id, p]));
  };

  // ---------------------------------------------------------------- 목록
  App.views.approvals = async (main, params, q, alive) => {
    main.innerHTML = App.skeleton(6);
    const d = await App.api('/api/approvals');
    if (!alive()) return;
    App.refreshTurn(d);
    const tab = q.tab || (d.myTurn ? 'mine' : 'all');
    const rows = d.items.filter((x) => x.state !== 'blocked');
    const tabs = [['mine', '내 차례', (x) => x.myTurn], ['all', '전체', () => true], ['requested', '검토 대기'], ['reviewed', '승인 대기'], ['approved', '확정'], ['rejected', '반려'], ['invalid', '무효']]
      .map(([k, label, fn]) => [k, label, fn || ((x) => x.state === k)]);
    const cur = tabs.find((t) => t[0] === tab) || tabs[0];
    const list = rows.filter(cur[2]);
    const me = App.me();
    const emptyMsg = {
      mine: ['처리할 건이 없습니다', `${App.ROLES[me.role].label}로 처리할 승인 건이 생기면 여기에 표시됩니다.`],
      invalid: ['무효가 된 승인이 없습니다', '원본이나 변환본 해시가 바뀌면 진행 중이던 승인이 무효로 바뀌어 여기에 표시됩니다.'],
    }[cur[0]] || ['해당하는 건이 없습니다', '다른 탭을 확인하세요.'];
    main.innerHTML = `${B.head([['승인']], '승인', '프로그램 버전(원본·변환본 해시)마다 요청 → 검토 → 이관 승인을 서로 다른 담당자가 처리합니다.')}
      <section class="card">
        <div class="toolbar"><div class="tabs" role="tablist" aria-label="승인 상태">${tabs.map(([k, label, fn]) => `<a class="tab" role="tab" href="#/approvals?tab=${k}" aria-selected="${k === cur[0]}">${label}<span class="cnt">${rows.filter(fn).length}</span></a>`).join('')}</div></div>
        ${list.length ? `<div class="table-wrap"><table class="t">
          <thead><tr><th>프로그램</th><th class="hide-sm">소스 파일</th><th>상태</th><th class="hide-sm">요청자</th><th>마지막 처리</th><th class="hide-sm">처리자</th><th class="hide-sm">처리 일시</th><th class="hide-sm">대상 변환본</th><th class="hide-sm">다음 처리</th><th><span class="vh">처리</span></th></tr></thead>
          <tbody>${list.map((x) => `<tr${x.myTurn ? ' class="my-turn"' : ''}><td class="nowrap"><a class="prog" href="#/approvals/${esc(x.id)}">${esc(x.id)}</a></td>
              <td class="hide-sm mono ell" title="${esc(x.file)}">${esc(x.file)}</td>
              <td class="nowrap">${B.badge(x.state)}</td>
              <td class="hide-sm nowrap">${x.requesterName ? esc(x.requesterName) : '<span class="sub">—</span>'}</td>
              <td class="nowrap">${x.last ? (App.VERB[x.last.action] || esc(x.last.action)) : '<span class="sub">아직 없음</span>'}</td>
              <td class="hide-sm nowrap">${x.last ? esc(x.last.actorName) : '<span class="sub">—</span>'}</td>
              <td class="hide-sm nowrap num">${x.last ? B.fmt(x.last.at) : '<span class="sub">—</span>'}</td>
              <td class="hide-sm mono" title="${esc(x.javaSha || '')}">${B.short(x.javaSha, 12)}</td>
              <td class="hide-sm ell" title="${esc(x.next)}">${esc(x.next)}</td>
              <td class="nowrap"><a class="btn sm ${x.myTurn ? 'primary' : ''}" href="#/approvals/${esc(x.id)}">${x.myTurn ? '처리' : '열기'}</a></td></tr>`).join('')}</tbody></table></div>`
          : `<div class="empty">${icon('stamp')}<h3>${emptyMsg[0]}</h3><p>${emptyMsg[1]}</p></div>`}
        <div class="t-foot"><span>보완 필요 프로그램 ${d.items.length - rows.length}개는 변환을 막는 구문이 해결되면 승인 대상이 됩니다.</span></div>
      </section>`;
  };

  // ---------------------------------------------------------------- 상세
  function stepper(d) {
    const h = d.history;
    let from = -1;
    h.forEach((x, i) => { if (x.action === 'request') from = i; });
    const cur = from < 0 ? [] : h.slice(from);
    const find = (act) => cur.find((x) => x.action === act);
    const rej = find('reject');
    const steps = [['request', '승인 요청', '전환 개발자'], ['review', '검토', '검토자'], ['approve', '이관 승인', '승인자']];
    let waiting = false;
    return `<ol class="stepper">${steps.map(([act, label, role], i) => {
      const x = find(act);
      let cls = 'todo';
      let sub = role;
      if (x) { cls = 'done'; sub = `${esc(x.actorName)} · ${B.fmt(x.at)}`; } else if (rej && !waiting) { cls = 'rej'; sub = `${esc(rej.actorName)} 반려 · ${B.fmt(rej.at)}`; waiting = true; } else if (!waiting && ['requested', 'reviewed'].includes(d.state)) { cls = 'cur'; sub = `${role} 처리 대기`; waiting = true; }
      return `<li class="${cls}"><span class="st-dot">${cls === 'done' ? icon('check') : cls === 'rej' ? icon('x') : i + 1}</span><span class="st-text"><b>${label}</b><small>${sub}</small></span></li>`;
    }).join('')}</ol>`;
  }
  const ACT = { request: ['승인 요청', 'primary', 'send'], review: ['검토 완료', 'primary', 'check'], approve: ['이관 승인', 'primary', 'stamp'], reject: ['반려', 'danger', 'x'] };

  App.views.approval = async (main, params, q, alive) => {
    const id = params.id;
    main.innerHTML = App.skeleton(8);
    let d;
    try {
      d = await App.api(`/api/approvals/${encodeURIComponent(id)}`);
    } catch (e) {
      if (e.status !== 404) throw e;
      main.innerHTML = `<div class="card"><div class="empty">${icon('alert')}<h3>없는 프로그램입니다</h3><p><span class="mono">${esc(id)}</span>를 찾지 못했습니다.</p><a class="btn" href="#/approvals">승인 목록으로</a></div></div>`;
      return;
    }
    const progs = await progMap();
    if (!alive()) return;
    const p = progs[id] || {};
    const t = d.current;
    const me = App.me();
    const runs = d.runs.filter((r) => r.current);
    const old = d.runs.length - runs.length;
    const reqT = d.requestTarget;
    const actionCard = d.can.actions.length
      ? `<div class="card-body stack"><p class="sub">${{ request: '현재 해시와 검증 결과로 승인을 요청합니다.', review: '검증 충분성을 확인하고 검토를 마칩니다.', approve: '이 버전을 운영 이관 대상으로 확정합니다.' }[d.can.actions[0]]}</p>
          <div class="act-btns">${d.can.actions.map((x) => `<button class="btn ${ACT[x][1]}" type="button" data-act="${x}">${icon(ACT[x][2])}${ACT[x][0]}</button>`).join('')}</div></div>`
      : `<div class="card-body"><p class="why">${icon('lock')}${esc(d.can.why)}</p></div>`;
    main.innerHTML = `${B.head([['승인', '#/approvals'], [id]], `<span class="mono">${esc(id)}</span>${B.badge(d.state)}`,
      `<span class="mono">${esc(t.cobolFile)}</span> → <span class="mono">${esc(t.javaFile || '—')}</span>${p.lines ? ` · ${n(p.lines)}줄` : ''}`,
      `<a class="btn" href="#/programs/${esc(id)}">${icon('code')}코드 비교</a>${d.state === 'approved' ? `<a class="btn primary" href="#/reports/${esc(id)}">${icon('file')}증적 보고서</a>` : ''}`)}
      ${d.state === 'blocked' ? `<div class="alert warn">${icon('alert')}<div><b>승인 대상이 아닙니다</b><p>변환을 막는 구문 ${n(p.blockers || 0)}건이 남아 있습니다. 변환기를 보완하고 검증을 마치면 승인을 요청할 수 있습니다.</p></div></div>` : `
      ${d.state === 'invalid' ? `<div class="alert err">${icon('alert')}<div><b>진행 중이던 승인이 무효가 되었습니다</b><p>${esc((d.history.filter((h) => h.action === 'invalidate').pop() || {}).comment || '')} 전환 개발자가 현재 버전으로 다시 요청해야 합니다.</p></div></div>` : ''}
      <div class="card step-card">${stepper(d)}</div>
      <div class="grid-main">
        <div class="stack">
          <section class="card"><div class="card-head"><h2>${icon('hash')}승인 대상 버전</h2><span class="hint">이 해시가 바뀌면 승인은 자동으로 무효가 됩니다</span></div>
            <div class="card-body"><dl class="kv hashkv">
              <dt>원본 COBOL</dt><dd><span class="mono">${esc(t.cobolFile)}</span><code class="hash">${esc(t.cobolSha)}</code></dd>
              <dt>변환 Java</dt><dd><span class="mono">${esc(t.javaFile || '—')}</span><code class="hash">${esc(t.javaSha || '—')}</code>
                ${reqT && reqT.javaSha && reqT.javaSha !== t.javaSha ? '<span class="badge err">요청 때와 다름</span>' : ''}</dd>
              <dt>변환 엔진</dt><dd><span>${esc(d.converter)} · 런타임 ${esc(d.runtime)}</span></dd>
              <dt>원본 실행 환경</dt><dd><span class="mono">${esc(d.baseline)}</span></dd></dl></div></section>
          <section class="card"><div class="card-head"><h2>승인 요청 조건</h2></div>
            <ul class="checks">${d.conditions.map((c) => `<li class="${c.ok ? 'ok' : 'no'}">${icon(c.ok ? 'check' : 'x')}<span>${esc(c.label)}</span><small>${esc(c.sub)}</small></li>`).join('')}</ul></section>
          <section class="card"><div class="card-head"><h2>검증 실행</h2><span class="hint">현재 변환본 기준 ${runs.length}건${old ? ` · 이전 변환본 실행 ${old}건 제외` : ''}</span></div>
            ${runs.length ? `<div class="table-wrap"><table class="t">
              <thead><tr><th>데이터셋</th><th class="hide-sm hide-lg">호출 프로그램</th><th class="hide-sm">빠진 입력</th><th class="r">레코드</th><th>결과</th><th class="r">일치 산출물</th><th class="hide-sm">산출물 해시 (SYSOUT)</th><th class="hide-sm">실행 시각</th></tr></thead>
              <tbody>${runs.map((r) => { const so = (r.artifactDetails || [])[0] || {};
                return `<tr><td class="nowrap"><a href="#/runs/${esc(r.program)}/${esc(r.dataset)}">${esc(App.dataset(r.dataset))}</a></td>
                <td class="hide-sm hide-lg mono nowrap" ${r.calledBy ? `title="${esc(r.calledBy)}의 CALL로 실행"` : ''}>${r.calledBy ? esc(r.calledBy) : '<span class="sub">—</span>'}</td>
                <td class="hide-sm mono nowrap" ${r.missing ? `title="${esc(r.missing)} 없이 실행"` : ''}>${r.missing ? esc(r.missing) : '<span class="sub">—</span>'}</td>
                <td class="r">${n(r.records)}</td>
                <td class="nowrap">${r.allSame ? `<span class="badge ok">${icon('check')}같음</span>` : '<span class="badge err">다름</span>'}</td>
                <td class="r num">${r.sameArtifacts}/${r.artifacts}</td>
                <td class="hide-sm mono" title="${esc(so.cobolSha256 || '')}">${B.short(so.cobolSha256, 16)}</td><td class="hide-sm nowrap">${B.fmt(r.generatedAt)}</td></tr>`; }).join('')}</tbody></table></div>`
              : `<div class="empty sm"><p>현재 변환본으로 실행한 검증이 없습니다. 동등성 검증을 실행한 뒤 승인을 요청하세요.</p></div>`}</section>
          ${App.riskCard(d.risk, d.id)}
          ${d.state === 'blocked' ? '' : App.captureCard(d.id)}
        </div>
        <div class="stack">
          <section class="card act-card"><div class="card-head"><h2>내 처리</h2><span class="hint">${esc(me.name)} · ${esc(me.roleLabel)}</span></div>${actionCard}</section>
          <section class="card"><div class="card-head"><h2>처리 이력</h2></div>
            ${d.history.length ? `<ol class="timeline">${[...d.history].reverse().map((h) => `<li class="tl-${esc(h.action)}">${B.avatar(h.actorName, h.actorRole, true)}<div>
              <p><b>${esc(h.actorName)}</b> · ${App.VERB[h.action] || esc(h.action)}</p><time>${B.fmt(h.at)}</time>
              ${h.comment ? `<blockquote>${esc(h.comment)}</blockquote>` : ''}
              <p class="sub mono">변환본 ${B.short(h.target && h.target.javaSha, 12)}${h.runs ? ` · 검증 ${h.runs}건` : ''}</p></div></li>`).join('')}</ol>` : '<div class="empty sm"><p>아직 처리 이력이 없습니다.</p></div>'}
          </section>
        </div>
      </div>`}`;
    main.querySelectorAll('[data-act]').forEach((b) => b.addEventListener('click', () => openAction(d, runs.length, b.dataset.act)));
    App.mountCapture(main, d.id);
  };

  function openAction(d, runCount, act) {
    const id = d.id;
    const sha = B.short(d.current.javaSha, 12);
    const title = { request: '승인 요청', review: '검토 완료', approve: '이관 승인', reject: '반려' }[act];
    const high = d.risk ? d.risk.high : 0;
    const checklist = act === 'review' ? `<fieldset class="field"><legend>검토 확인 항목</legend>
        <label class="check"><input type="checkbox" name="c1">검증 데이터가 정상·경계·오류 경로를 포함한다</label>
        <label class="check"><input type="checkbox" name="c2">모든 산출물이 원본과 같음을 해시로 확인했다</label>
        <label class="check"><input type="checkbox" name="c3">AI 검토 의견을 확인하고 필요한 조치를 했다</label>
        ${high ? `<label class="check"><input type="checkbox" name="c4">높음 위험 규칙 ${n(high)}건을 하나씩 확인하고 검증 데이터가 그 경로를 지나는지 봤다</label>` : ''}</fieldset>` : '';
    const lead = {
      request: `<span class="mono">${esc(id)}</span> 현재 버전(변환본 <span class="mono">${sha}</span>)과 검증 ${runCount}건으로 검토를 요청합니다.`,
      review: `<span class="mono">${esc(id)}</span> 검토를 마치면 승인자에게 넘어갑니다.`,
      approve: `<span class="mono">${esc(id)}</span> 변환본 <span class="mono">${sha}</span>를 운영 이관 대상으로 확정합니다. 확정 후에는 증적 보고서를 발행할 수 있습니다.`,
      reject: `<span class="mono">${esc(id)}</span>를 반려하면 전환 개발자가 보완 후 다시 요청해야 합니다.`,
    }[act];
    App.modal({ title, submit: title, danger: act === 'reject',
      body: `<p>${lead}</p>${checklist}
        <label class="field"><span>${act === 'reject' ? '반려 사유' : '의견'} <small>${act === 'reject' ? '10자 이상, 요청자에게 그대로 전달됩니다' : '처리 이력과 증적 보고서에 남습니다'}</small></span>
          <textarea name="comment" rows="3" required></textarea></label>
        ${App.reauthField()}`,
      onSubmit: async (f) => {
        const c = f.comment.value.trim();
        if (act === 'review' && !(f.c1.checked && f.c2.checked && f.c3.checked && (!f.c4 || f.c4.checked))) return '검토 확인 항목을 모두 확인해야 검토를 마칠 수 있습니다.';
        if (act === 'reject' && c.length < 10) return '반려 사유를 10자 이상 적어 주세요.';
        if (!c) return '의견을 적어 주세요.';
        const checks = act === 'review' ? [f.c1.checked, f.c2.checked, f.c3.checked, ...(f.c4 ? [f.c4.checked] : [])] : [];
        try {
          await App.api(`/api/approvals/${encodeURIComponent(id)}/${act}`, { method: 'POST', json: { comment: c, password: f.pw.value, checks } });
        } catch (e) {
          if (e.status === 401 || e.status === 423) return undefined;
          return e.message;
        }
        App.toast(`${id} ${title} 처리했습니다`);
        setTimeout(App.route, 0);
        return undefined;
      } });
  }

  // ---------------------------------------------------------------- 증적 보고서
  const STEP = { request: '승인 요청', review: '검토', approve: '이관 승인', reject: '반려' };
  function reportHtml(r) {
    const t = r.target;
    const arts = r.runs.flatMap((run) => (run.artifactDetails || []).map((a, i) => ({ run, a, i, cnt: run.artifactDetails.length })));
    return `<article class="doc" id="doc">
      <header class="doc-head"><div><p class="doc-kind">COBOL 전환 동등성 증적 보고서</p><h2>${esc(t.program)} 이관 승인 증적</h2></div>
        <dl class="doc-meta"><dt>문서 번호</dt><dd class="mono">${esc(r.docNo)}</dd><dt>발행</dt><dd>${B.fmt(r.issuedAt)} · ${esc(r.issuedBy)}</dd><dt>프로젝트</dt><dd>${esc(App.cache.overview ? App.cache.overview.project : '')}</dd></dl></header>
      <section><h3>1. 승인 대상</h3><table class="dt"><tbody>
        <tr><th>원본 COBOL</th><td class="mono">${esc(t.cobolFile)}</td></tr>
        <tr><th>원본 SHA-256</th><td class="mono"><small>${esc(t.cobolSha)}</small></td></tr>
        <tr><th>변환 Java</th><td class="mono">${esc(t.javaFile)}</td></tr>
        <tr><th>변환본 SHA-256</th><td class="mono"><small>${esc(t.javaSha)}</small></td></tr>
        <tr><th>변환 엔진</th><td>${esc(t.converter)}</td></tr>
        <tr><th>런타임</th><td>${esc(t.runtime)}</td></tr>
        <tr><th>원본 실행 환경</th><td class="mono">${esc(t.baseline)}</td></tr></tbody></table></section>
      <section><h3>2. 동등성 검증 결과</h3><p>검증 ${r.runs.length}건, 산출물 ${arts.length}개 모두 원본과 바이트 단위로 같습니다.</p>
        <table class="dt"><thead><tr><th>데이터셋</th><th>산출물</th><th class="r">레코드</th><th class="r">크기</th><th>SHA-256 (원본 = 변환본)</th><th>판정</th></tr></thead><tbody>
        ${arts.map(({ run, a, i, cnt }) => `<tr>${i === 0 ? `<td rowspan="${cnt}">${esc(App.dataset(run.dataset))}</td>` : ''}<td class="mono">${esc(a.file)}</td><td class="r">${a.records == null ? '—' : n(a.records)}</td><td class="r">${App.bytes(a.cobolBytes || 0)}</td><td class="mono"><small>${esc(a.cobolSha256)}</small></td><td>${a.same && a.cobolSha256 === a.javaSha256 ? '같음' : '다름'}</td></tr>`).join('')}
        </tbody></table></section>
      <section><h3>3. 승인 이력</h3><table class="dt"><thead><tr><th>단계</th><th>처리자</th><th>역할</th><th>일시</th><th>의견</th></tr></thead><tbody>
        ${r.signatures.map((h) => `<tr><td>${STEP[h.action] || esc(h.action)}</td><td>${esc(h.actorName)}</td><td>${App.ROLES[h.actorRole] ? App.ROLES[h.actorRole].label : ''}</td><td class="nowrap">${B.fmt(h.at, true)}</td><td>${esc(h.comment)}</td></tr>`).join('')}
        </tbody></table><p class="doc-note">요청자·검토자·승인자는 서로 다른 사용자이며, 각 처리 때 비밀번호로 본인을 다시 확인했습니다.</p></section>
      <section><h3>4. 감사 기록 발췌</h3><table class="dt"><thead><tr><th class="r">번호</th><th>일시</th><th>사용자</th><th>행위</th><th>기록 해시</th></tr></thead><tbody>
        ${r.audit.map((a) => `<tr><td class="r">${a.seq}</td><td class="nowrap">${B.fmt(a.at, true)}</td><td>${esc(a.actorName || a.actor)}</td><td>${App.ACTIONS[a.action] || esc(a.action)}</td><td class="mono"><small>${esc(String(a.hash).slice(0, 32))}…</small></td></tr>`).join('')}
        </tbody></table></section>
      <section><h3>5. 증적 패키지 구성</h3><table class="dt"><thead><tr><th>파일</th><th>SHA-256</th></tr></thead><tbody>
        ${Object.entries(r.files).map(([k, v]) => `<tr><td class="mono">${esc(k)}</td><td class="mono"><small>${esc(v)}</small></td></tr>`).join('')}
        </tbody></table><p class="doc-note">패키지의 <span class="mono">manifest.sha256</span>로 각 파일을 <span class="mono">sha256sum -c</span>로 검증할 수 있습니다.</p></section>
    </article>`;
  }

  App.views.report = async (main, params, q, alive) => {
    const id = params.id;
    main.innerHTML = App.skeleton(10);
    let r;
    try {
      r = await App.api(`/api/reports/${encodeURIComponent(id)}`);
    } catch (e) {
      if (e.status !== 409 && e.status !== 404) throw e;
      main.innerHTML = `${B.head([['승인', '#/approvals'], [id, `#/approvals/${esc(id)}`], ['증적 보고서']], '증적 보고서')}
        <div class="card"><div class="empty">${icon('file')}<h3>아직 발행할 수 없습니다</h3><p>${esc(e.message)}</p><a class="btn" href="#/approvals/${esc(id)}">승인 상태 보기</a></div></div>`;
      return;
    }
    await App.overview().catch(() => {});
    if (!alive()) return;
    main.innerHTML = `${B.head([['승인', '#/approvals'], [id, `#/approvals/${esc(id)}`], ['증적 보고서']], `증적 보고서 <span class="mono">${esc(id)}</span>`, `문서 번호 <span class="mono">${esc(r.docNo)}</span>`,
      `<button class="btn" type="button" id="printBtn">${icon('printer')}인쇄·PDF</button><button class="btn primary" type="button" id="zipBtn">${icon('download')}증적 패키지 내려받기</button>`)}
      <div class="report-layout"><div class="doc-wrap">${reportHtml(r)}</div>
        <aside class="stack report-side">
          <section class="card"><div class="card-head"><h2>${icon('download')}증적 패키지</h2></div>
            <ul class="pkg">${[...Object.keys(r.files), 'evidence.html', 'manifest.sha256'].map((k) => `<li><span class="mono">${esc(k)}</span>${r.files[k] ? `<code class="hash">${B.short(r.files[k], 20)}</code>` : `<small>${k === 'evidence.html' ? '이 보고서' : '파일별 SHA-256 목록'}</small>`}</li>`).join('')}</ul></section>
          <section class="card"><div class="card-head"><h2>내려받기 기록</h2></div>
            <ol class="feed" id="exports"></ol></section>
        </aside></div>`;
    const drawExports = (ex) => {
      main.querySelector('#exports').innerHTML = ex.length ? ex.map((x) => `<li>${B.avatar(x.actorName, x.role, true)}<div><p><b>${esc(x.actorName)}</b> · <span class="mono">${esc(x.detail.file)}</span></p><time>${B.fmt(x.at)}</time>${x.detail.sha256 ? `<p class="sub mono">${B.short(x.detail.sha256, 20)}</p>` : ''}</div></li>`).join('') : '<li><p class="sub">아직 내려받은 사람이 없습니다.</p></li>';
    };
    drawExports(r.exports);
    main.querySelector('#printBtn').addEventListener('click', () => window.print());
    main.querySelector('#zipBtn').addEventListener('click', async (e) => {
      const b = e.currentTarget;
      b.disabled = true;
      try {
        const f = await App.download(`/api/reports/${encodeURIComponent(id)}/package.zip`, `${r.docNo}.zip`);
        App.toast(`${f.name} (${App.bytes(f.size)})를 내려받았습니다`);
        const buf = await crypto.subtle.digest('SHA-256', await f.blob.arrayBuffer());
        const sha = [...new Uint8Array(buf)].map((x) => x.toString(16).padStart(2, '0')).join('');
        r.exports.unshift({ actorName: App.me().name, role: App.me().role, at: new Date().toISOString(), detail: { file: f.name, sha256: sha } });
        if (alive()) drawExports(r.exports);
      } catch (x) {
        if (x.status !== 401) App.toast(x.message);
      } finally {
        b.disabled = false;
      }
    });
  };
})();
