/* 인벤토리: 작업 대기열 + 프로그램 표 + 전환 현황 + 막는 구문 순위 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  const state = { status: 'all', q: '', sort: 'id', dir: 1 };
  const TABS = [
    ['all', '전체'], ['verified', '동등성 확인'], ['unverified', '검증 전'], ['mismatch', '불일치'], ['blocked', '보완 필요'],
  ];

  App.views.inventory = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(8);
    const [d, ap] = await Promise.all([App.overview(true), App.api('/api/approvals')]);
    if (!alive()) return;
    App.refreshTurn(ap);
    const amap = Object.fromEntries(ap.items.map((x) => [x.id, x]));
    const acount = (st) => ap.items.filter((x) => x.state === st).length;
    const me = App.me();
    const feed = ap.items.filter((x) => x.last).sort((a, b) => (a.last.at < b.last.at ? 1 : -1)).slice(0, 8);
    const progs = d.programs;
    const count = (s) => progs.filter((p) => p.status === s).length;
    const blockerTotal = progs.reduce((a, p) => a + (p.blockers || 0), 0);
    const lineOf = (s) => progs.filter((p) => p.status === s).reduce((a, p) => a + (p.lines || 0), 0);
    const totalLines = d.totals.lines || 1;
    const pct = (v) => ((v / totalLines) * 100).toFixed(1);
    const maxFeature = Math.max(1, ...d.features.map((f) => f.count));

    main.innerHTML = `
      <div class="crumbs"><span>${esc(d.project)}</span><span>/</span><span>인벤토리</span></div>
      <div class="page-head">
        <div>
          <h1>인벤토리</h1>
          <p class="page-sub">COBOL 프로그램 <b class="num">${n(d.totals.programs)}</b>개 · 코드 <b class="num">${n(d.totals.lines)}</b>줄 · 문장 <b class="num">${n(d.totals.statements)}</b>개를 변환기로 분석했습니다.</p>
        </div>
        <div class="actions"><button class="btn" type="button" id="reload">${icon('refresh')}다시 분석</button></div>
      </div>

      <div class="queue" role="group" aria-label="승인 현황">
        <a class="q ${ap.myTurn ? 'warn' : ''}" href="#/approvals?tab=mine"><span class="q-label">${icon('stamp')}내 차례</span><span class="q-value">${n(ap.myTurn)}<small>건</small></span><span class="q-foot">${esc(me.roleLabel)}로 처리할 건</span></a>
        <a class="q" href="#/approvals?tab=requested"><span class="q-label">${icon('review')}검토 대기</span><span class="q-value">${n(acount('requested'))}<small>건</small></span><span class="q-foot">검토자 확인 전</span></a>
        <a class="q" href="#/approvals?tab=reviewed"><span class="q-label">${icon('clock')}승인 대기</span><span class="q-value">${n(acount('reviewed'))}<small>건</small></span><span class="q-foot">이관 승인 전</span></a>
        <a class="q ok" href="#/approvals?tab=approved"><span class="q-label">${icon('check')}확정</span><span class="q-value">${n(acount('approved'))}<small>/ ${n(ap.items.filter((x) => x.state !== 'blocked').length)}</small></span><span class="q-foot">이관 승인 끝난 프로그램 · 보완 필요 ${n(count('blocked'))}개</span></a>
      </div>

      <div class="grid-main">
        <section class="card" aria-labelledby="progTitle">
          <div class="card-head"><h2 id="progTitle">프로그램</h2>
            <label class="input" style="width:260px"><span class="sr" hidden>프로그램 검색</span>${icon('search')}<input id="q" type="search" placeholder="프로그램, 파일, COPY 검색" value="${esc(state.q)}" aria-label="프로그램 검색"><kbd>/</kbd></label>
          </div>
          <div class="toolbar" style="padding-bottom:0"><div class="tabs" role="tablist" aria-label="상태">
            ${TABS.map(([k, l]) => `<button class="tab" role="tab" type="button" data-tab="${k}" aria-selected="${state.status === k}">${l}<span class="cnt">${k === 'all' ? progs.length : count(k)}</span></button>`).join('')}
          </div></div>
          <div class="table-wrap"><table class="t" id="progTable"></table></div>
          <div class="t-foot" id="progFoot"></div>
        </section>

        <div class="stack">
          <section class="card"><div class="card-head"><h2>최근 승인 처리</h2><a class="hint" href="#/approvals?tab=all">전체 보기</a></div>
            ${feed.length ? `<ol class="feed">${feed.map((x) => `<li>${App.avatar(x.last.actorName, x.last.actorRole, true)}<div><p><b>${esc(x.last.actorName)}</b> · ${App.VERB[x.last.action] || esc(x.last.action)} <a class="mono" href="#/approvals/${esc(x.id)}">${esc(x.id)}</a></p><time>${App.fmt(x.last.at)}</time></div></li>`).join('')}</ol>`
              : `<div class="empty sm"><p>아직 승인 처리 기록이 없습니다.</p></div>`}</section>
          <section class="card">
            <div class="card-head"><h2>전환 현황 <span class="hint">코드 줄 기준</span></h2></div>
            <div class="card-body">
              <div style="display:flex;align-items:baseline;gap:8px;margin-bottom:10px">
                <span style="font-size:28px;font-weight:700" class="num">${pct(lineOf('verified'))}%</span>
                <span style="color:var(--text-2)">동등성 확인 <span class="num">${n(lineOf('verified'))}</span> / ${n(d.totals.lines)}줄</span>
              </div>
              <div class="progress" role="img" aria-label="동등성 확인 ${pct(lineOf('verified'))}%, 검증 전 ${pct(lineOf('unverified'))}%, 불일치 ${pct(lineOf('mismatch'))}%, 보완 필요 ${pct(lineOf('blocked'))}%">
                <span class="p-ok" style="width:${pct(lineOf('verified'))}%"></span>
                <span class="p-un" style="width:${pct(lineOf('unverified'))}%"></span>
                <span class="p-err" style="width:${pct(lineOf('mismatch'))}%"></span>
                <span class="p-warn" style="width:${pct(lineOf('blocked') + lineOf('parse-failed'))}%"></span>
              </div>
              <div class="legend">
                <span><i style="background:var(--ok)"></i>동등성 확인 <span class="num">${n(lineOf('verified'))}</span></span>
                <span><i style="background:#9aa4b2"></i>검증 전 <span class="num">${n(lineOf('unverified'))}</span></span>
                <span><i style="background:var(--err)"></i>불일치 <span class="num">${n(lineOf('mismatch'))}</span></span>
                <span><i style="background:#f0b44c"></i>보완 필요 <span class="num">${n(lineOf('blocked'))}</span></span>
              </div>
            </div>
          </section>

          <section class="card">
            <div class="card-head"><h2>변환을 막는 구문 <span class="hint">많이 나온 순 · 변환기 보완 우선순위</span></h2></div>
            ${d.features.length ? `<ol class="rank">${d.features.slice(0, 8).map((f) => `
              <li>
                <span class="r-name">${esc(f.summary)}</span><span class="r-count">${n(f.count)}<span style="color:var(--text-3);font-weight:400;font-size:12px">건</span></span>
                <span class="r-bar"><span style="width:${(f.count / maxFeature) * 100}%"></span></span>
                <span class="chips">${f.programs.map((p) => `<a class="chip mono" href="#/programs/${esc(p)}">${esc(p)}</a>`).join('')}</span>
              </li>`).join('')}</ol>
              ${d.features.length > 8 ? `<div class="t-foot">외 ${n(d.features.length - 8)}종 · 프로그램별 위치는 코드 비교에서 확인</div>` : ''}`
              : `<div class="empty">${icon('check')}<h3>막는 구문이 없습니다</h3><p>모든 프로그램을 바로 변환할 수 있습니다.</p></div>`}
          </section>
        </div>
      </div>`;

    const renderTable = () => {
      const q = state.q.trim().toLowerCase();
      let rows = progs.filter((p) => state.status === 'all' || p.status === state.status);
      if (q) {
        rows = rows.filter((p) => [p.id, p.file, ...(p.copybooks || []), ...(p.files || []).map((f) => f.dd)].join(' ').toLowerCase().includes(q));
      }
      const key = state.sort;
      rows.sort((a, b) => {
        const va = a[key] == null ? -1 : a[key];
        const vb = b[key] == null ? -1 : b[key];
        return (typeof va === 'string' ? va.localeCompare(vb) : va - vb) * state.dir;
      });
      const th = (k, label, cls) => `<th class="sortable ${cls || ''}" data-sort="${k}" aria-sort="${state.sort === k ? (state.dir > 0 ? 'ascending' : 'descending') : 'none'}" tabindex="0">${label}<span class="arrow">${state.sort === k ? (state.dir > 0 ? '▲' : '▼') : '↕'}</span></th>`;
      document.getElementById('progTable').innerHTML = `
        <thead><tr>${th('id', '프로그램')}<th>상태</th><th>승인 상태</th>${th('lines', '코드 줄', 'r hide-sm')}${th('statements', '문장', 'r hide-sm')}<th class="hide-sm">파일</th>${th('blockers', '막는 구문', 'r')}<th class="hide-sm">바로가기</th></tr></thead>
        <tbody>${rows.length ? rows.map((p) => `
          <tr${amap[p.id] && amap[p.id].myTurn ? ' class="my-turn"' : ''}>
            <td><a class="prog" href="#/programs/${esc(p.id)}">${esc(p.id)}</a><span class="sub">${esc(p.file)}</span></td>
            <td>${App.statusBadge(p.status)}</td>
            <td class="nowrap">${amap[p.id] ? `${App.badge(amap[p.id].state)}${amap[p.id].myTurn ? ' <span class="badge warn">내 차례</span>' : ''}` : '—'}</td>
            <td class="r hide-sm">${n(p.lines)}</td>
            <td class="r hide-sm">${n(p.statements)}</td>
            <td class="hide-sm nowrap" title="${esc((p.files || []).map((f) => `${f.dd} (${orgLabel(f.organization)})`).join(', '))}">${(p.files || []).length ? `<span class="num">${(p.files || []).length}</span>개<span class="sub">${esc(orgSummary(p.files))}</span>` : '—'}</td>
            <td class="r">${p.blockers ? `<span style="color:#ad6800;font-weight:600">${n(p.blockers)}</span>` : '<span style="color:var(--text-3)">0</span>'}</td>
            <td class="hide-sm"><span class="row-actions"><a href="#/programs/${esc(p.id)}">코드 비교</a>${amap[p.id] && amap[p.id].state !== 'blocked' ? `<a href="#/approvals/${esc(p.id)}">승인</a>` : ''}${amap[p.id] && amap[p.id].state === 'approved' ? `<a href="#/reports/${esc(p.id)}">증적</a>` : ''}${p.runs ? `<a href="#/runs?program=${esc(p.id)}">검증 ${n(p.runs)}회</a>` : '<span style="color:var(--text-3)">미검증</span>'}</span></td>
          </tr>`).join('') : `<tr><td colspan="8"><div class="empty">${icon('search')}<h3>조건에 맞는 프로그램이 없습니다</h3><p>검색어나 상태 필터를 바꿔 보세요.</p><button class="btn sm" type="button" id="resetFilter">필터 초기화</button></div></td></tr>`}
        </tbody>`;
      document.getElementById('progFoot').innerHTML = `<span>${n(rows.length)}개 표시 / 전체 ${n(progs.length)}개</span><span>원본 기준 GnuCOBOL 3.1.2 · 실행 비교는 동등성 검증 메뉴</span>`;
      const reset = document.getElementById('resetFilter');
      if (reset) reset.addEventListener('click', () => { state.q = ''; state.status = 'all'; document.getElementById('q').value = ''; syncTabs(); renderTable(); });
    };
    const syncTabs = () => {
      main.querySelectorAll('[data-tab]').forEach((t) => t.setAttribute('aria-selected', String(t.dataset.tab === state.status)));
      main.querySelectorAll('[data-queue]').forEach((t) => t.setAttribute('aria-pressed', String(t.dataset.queue === state.status)));
    };

    main.querySelectorAll('[data-tab]').forEach((t) => t.addEventListener('click', () => { state.status = t.dataset.tab; syncTabs(); renderTable(); }));
    main.querySelectorAll('[data-queue]').forEach((t) => t.addEventListener('click', () => {
      state.status = state.status === t.dataset.queue ? 'all' : t.dataset.queue;
      syncTabs(); renderTable();
      document.getElementById('progTitle').scrollIntoView({ block: 'nearest' });
    }));
    const qInput = document.getElementById('q');
    qInput.addEventListener('input', () => { state.q = qInput.value; renderTable(); });
    document.getElementById('progTable').addEventListener('click', (e) => sortClick(e.target.closest('th[data-sort]')));
    document.getElementById('progTable').addEventListener('keydown', (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); sortClick(e.target.closest('th[data-sort]')); } });
    function sortClick(th) {
      if (!th) return;
      const k = th.dataset.sort;
      state.dir = state.sort === k ? -state.dir : (k === 'id' ? 1 : -1);
      state.sort = k;
      renderTable();
      const again = document.querySelector(`th[data-sort="${k}"]`);
      if (again) again.focus();
    }
    document.getElementById('reload').addEventListener('click', async (e) => {
      const b = e.currentTarget;
      b.disabled = true;
      b.innerHTML = `${icon('refresh')}분석 중…`;
      try {
        await App.api('/api/reload', { method: 'POST' });
        App.cache.overview = null;
        App.toast('소스를 다시 분석했습니다');
        App.route();
      } catch (err) {
        App.toast(err.message);
        b.disabled = false;
        b.innerHTML = `${icon('refresh')}다시 분석`;
      }
    });
    syncTabs();
    renderTable();
  };

  // '/' 로 검색 이동
  document.addEventListener('keydown', (e) => {
    const q = document.getElementById('q');
    if (e.key === '/' && q && !['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement.tagName)) {
      e.preventDefault();
      q.focus();
    }
  });

  function queueCard(key, cls, ic, label, value, foot) {
    return `<button type="button" class="q ${cls}" data-queue="${key}" aria-pressed="false">
      <span class="q-label">${icon(ic)}${label}</span>
      <span class="q-value">${n(value)}<small>개</small></span>
      <span class="q-foot">${foot}</span></button>`;
  }
  function orgLabel(o) {
    return { INDEXED: 'KSDS', SEQUENTIAL: '순차', 'LINE SEQUENTIAL': '줄 순차' }[o] || o;
  }
  function orgSummary(files) {
    const c = {};
    (files || []).forEach((f) => (c[orgLabel(f.organization)] = (c[orgLabel(f.organization)] || 0) + 1));
    return Object.entries(c).map(([k, v]) => `${k} ${v}`).join(' · ');
  }
  App.orgLabel = orgLabel;
})();
