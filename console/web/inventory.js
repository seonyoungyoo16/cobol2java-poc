/* 인벤토리: 작업 대기열 + 프로그램 표 + 전환 현황 + 막는 구문 순위 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  // const FILTER_KEYS = ['approval', 'org', 'feature', 'size'];
  const FILTER_KEYS = ['org', 'feature', 'size']; // [변환만] 승인 상태 필터 숨김
  const FILTER_LABEL = { approval: '승인 상태', org: '파일', feature: '막는 구문', size: '규모' };
  const SORTS = ['id', 'title', 'lines', 'statements', 'blockers', 'riskScore'];
  const state = { status: 'all', q: '', sort: 'id', dir: 1, f: { approval: [], org: [], feature: [], size: [] } };
  const TABS = [
    ['all', '전체'], ['verified', '동등성 확인'], ['unverified', '검증 전'], ['mismatch', '불일치'], ['blocked', '보완 필요'],
  ];

  App.views.inventory = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(8);
    // 주소의 조건으로 시작한다 (#/?status=blocked&feature=OCCURS,GO&sort=-lines)
    state.status = TABS.some((t) => t[0] === query.status) ? query.status : 'all';
    state.q = query.q || '';
    const sq = query.sort || 'id';
    state.sort = SORTS.includes(sq.replace(/^-/, '')) ? sq.replace(/^-/, '') : 'id';
    state.dir = sq.startsWith('-') ? -1 : 1;
    FILTER_KEYS.forEach((k) => (state.f[k] = query[k] ? query[k].split(',').filter(Boolean) : []));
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

      <!-- [변환만] 승인 현황 숨김
      <div class="queue" role="group" aria-label="승인 현황">
        <a class="q ${ap.myTurn ? 'warn' : ''}" href="#/approvals?tab=mine"><span class="q-label">${icon('stamp')}내 차례</span><span class="q-value">${n(ap.myTurn)}<small>건</small></span><span class="q-foot">${esc(me.roleLabel)}로 처리할 건</span></a>
        <a class="q" href="#/approvals?tab=requested"><span class="q-label">${icon('review')}검토 대기</span><span class="q-value">${n(acount('requested'))}<small>건</small></span><span class="q-foot">검토자 확인 전</span></a>
        <a class="q" href="#/approvals?tab=reviewed"><span class="q-label">${icon('clock')}승인 대기</span><span class="q-value">${n(acount('reviewed'))}<small>건</small></span><span class="q-foot">이관 승인 전</span></a>
        <a class="q ok" href="#/approvals?tab=approved"><span class="q-label">${icon('check')}확정</span><span class="q-value">${n(acount('approved'))}<small>/ ${n(ap.items.filter((x) => x.state !== 'blocked').length)}</small></span><span class="q-foot">이관 승인 끝난 프로그램 · 보완 필요 ${n(count('blocked'))}개</span></a>
      </div>
      -->

      <div class="grid-main inv-grid">
        <section class="card" aria-labelledby="progTitle">
          <div class="card-head"><h2 id="progTitle">프로그램</h2>
            <label class="input" style="width:260px"><span class="sr" hidden>프로그램 검색</span>${icon('search')}<input id="q" type="search" placeholder="프로그램, 업무 기능, 파일, COPY 검색" value="${esc(state.q)}" aria-label="프로그램 검색"><kbd>/</kbd></label>
          </div>
          <div class="toolbar" style="padding-bottom:0"><div class="tabs" role="tablist" aria-label="상태">
            ${TABS.map(([k, l]) => `<button class="tab" role="tab" type="button" data-tab="${k}" aria-selected="${state.status === k}">${l}<span class="cnt">${k === 'all' ? progs.length : count(k)}</span></button>`).join('')}
          </div></div>
          <div class="fbar" id="progFilters" role="group" aria-label="열 필터"></div>
          <div class="table-wrap"><table class="t bordered" id="progTable"></table></div>
          <div class="t-foot" id="progFoot"></div>
        </section>

        <div class="stack inv-side">
          <!-- [변환만] 승인 처리·전환(검증) 현황 숨김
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
          -->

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

    // ── 열 필터 ─────────────────────────────────────────────
    const featOf = {};
    // 같은 코드(SYNTAX)에 설명이 여럿이라 설명 문구로 구분한다
    d.features.forEach((f) => f.programs.forEach((p) => (featOf[p] = featOf[p] || []).push(f.summary)));
    const orgsOf = (p) => [...new Set((p.files || []).map((f) => orgLabel(f.organization)))];
    const sizeOf = (p) => ((p.lines || 0) < 200 ? 's' : (p.lines || 0) < 500 ? 'm' : 'l');
    const stateLabel = {};
    ap.items.forEach((x) => (stateLabel[x.state] = x.stateLabel));
    const keysOf = {
      approval: (p) => [amap[p.id] ? amap[p.id].state : 'norecord'],
      org: (p) => (orgsOf(p).length ? orgsOf(p) : ['none']),
      feature: (p) => (featOf[p.id] && featOf[p.id].length ? featOf[p.id] : ['none']),
      size: (p) => [sizeOf(p)],
    };
    // 승인 상태 none = 요청 전(상태 기계의 시작). 승인 기록 자체가 없으면 norecord
    const APPROVAL_ORDER = ['none', 'requested', 'reviewed', 'approved', 'rejected', 'invalid', 'blocked', 'norecord'];
    const valuesOf = (k) => {
      const seen = new Set();
      progs.forEach((p) => keysOf[k](p).forEach((v) => seen.add(v)));
      let order;
      if (k === 'approval') order = APPROVAL_ORDER.filter((v) => seen.has(v)).concat([...seen].filter((v) => !APPROVAL_ORDER.includes(v)));
      else if (k === 'feature') order = [...new Set(d.features.map((f) => f.summary))].filter((v) => seen.has(v)).concat(seen.has('none') ? ['none'] : []);
      else if (k === 'size') order = ['s', 'm', 'l'];
      else order = [...seen].filter((v) => v !== 'none').sort().concat(seen.has('none') ? ['none'] : []);
      return order;
    };
    const labelOf = (k, v) => {
      if (k === 'approval') return v === 'norecord' ? '승인 기록 없음' : stateLabel[v] || v;
      if (v === 'none') return { org: '파일 없음', feature: '막는 구문 없음' }[k];
      if (k === 'size') return { s: '200줄 미만', m: '200~499줄', l: '500줄 이상' }[v];
      if (k === 'org') return { KSDS: 'KSDS (인덱스)', 순차: '순차 파일', '줄 순차': '줄 순차 파일' }[v] || v;
      return v;
    };
    const active = () => FILTER_KEYS.filter((k) => state.f[k].length);
    // except: 해당 열 필터만 빼고 적용 (항목별 개수 계산용)
    const filterRows = (except, override) => {
      const q = state.q.trim().toLowerCase();
      let rows = progs.filter((p) => state.status === 'all' || p.status === state.status);
      if (q) rows = rows.filter((p) => [p.id, p.file, p.title, p.summary, ...(p.copybooks || []), ...(p.files || []).map((f) => f.dd)].join(' ').toLowerCase().includes(q));
      FILTER_KEYS.forEach((k) => {
        if (k === except) return;
        const sel = override && k in override ? override[k] : state.f[k];
        if (sel.length) rows = rows.filter((p) => keysOf[k](p).some((v) => sel.includes(v)));
      });
      return rows;
    };
    const summary = (k) => {
      const sel = state.f[k];
      if (!sel.length) return '';
      return sel.length === 1 ? labelOf(k, sel[0]) : `${labelOf(k, sel[0])} 외 ${sel.length - 1}`;
    };

    // 주소에 상태를 남긴다: 새로 고침·공유해도 같은 목록
    const syncUrl = () => {
      const p = new URLSearchParams();
      if (state.status !== 'all') p.set('status', state.status);
      if (state.q.trim()) p.set('q', state.q.trim());
      if (state.sort !== 'id' || state.dir !== 1) p.set('sort', `${state.dir > 0 ? '' : '-'}${state.sort}`);
      FILTER_KEYS.forEach((k) => { if (state.f[k].length) p.set(k, state.f[k].join(',')); });
      const qs = p.toString();
      history.replaceState(null, '', `#/${qs ? `?${qs}` : ''}`);
    };

    const renderFilterBar = (count) => {
      const bar = document.getElementById('progFilters');
      const any = active().length;
      bar.innerHTML = `${FILTER_KEYS.map((k) => {
        const on = state.f[k].length > 0;
        return `<span class="fbtn${on ? ' on' : ''}"><button type="button" class="fbtn-main" data-filter="${k}" aria-haspopup="dialog" aria-expanded="false">${on ? `<span class="fbtn-k">${FILTER_LABEL[k]}</span><span class="fbtn-v">${esc(summary(k))}</span>` : `${FILTER_LABEL[k]}`}${icon('down')}</button>${on ? `<button type="button" class="fbtn-x" data-unfilter="${k}" aria-label="${FILTER_LABEL[k]} 필터 해제">${icon('x')}</button>` : ''}</span>`;
      }).join('')}
        ${any ? '<button type="button" class="link-btn" id="clearFilters">필터 초기화</button>' : ''}
        <span class="fbar-count" aria-live="polite"><b class="num">${n(count)}</b>개 표시${count !== progs.length ? ` <span>/ 전체 ${n(progs.length)}</span>` : ''}</span>`;
      bar.querySelectorAll('[data-filter]').forEach((b) => b.addEventListener('click', () => openPop(b)));
      bar.querySelectorAll('[data-unfilter]').forEach((b) => b.addEventListener('click', () => { state.f[b.dataset.unfilter] = []; renderTable(); focusFilter(b.dataset.unfilter); }));
      const c = document.getElementById('clearFilters');
      if (c) c.addEventListener('click', () => { clearFilters(); renderTable(); focusFilter(FILTER_KEYS[0]); });
    };
    const focusFilter = (k) => { const b = document.querySelector(`#progFilters [data-filter="${k}"]`); if (b) b.focus(); };
    const clearFilters = () => FILTER_KEYS.forEach((k) => (state.f[k] = []));

    const renderTable = () => {
      const rows = filterRows();
      const key = state.sort;
      rows.sort((a, b) => {
        if (key === 'id' || key === 'title') return String(a[key] || '￿').localeCompare(String(b[key] || '￿'), 'ko') * state.dir;
        const va = a[key] == null ? -1 : a[key];
        const vb = b[key] == null ? -1 : b[key];
        return (va - vb) * state.dir;
      });
      const fb = (k) => `<button type="button" class="th-filter" data-filter="${k}" aria-haspopup="dialog" aria-expanded="false" aria-label="${FILTER_LABEL[k]} 필터${state.f[k].length ? ` (${state.f[k].length}개 선택됨)` : ''}" aria-pressed="${state.f[k].length > 0}">${icon('filter')}</button>`;
      const arrow = (s) => `<span class="arrow">${state.sort === s ? (state.dir > 0 ? '▲' : '▼') : '↕'}</span>`;
      const aria = (s) => `aria-sort="${state.sort === s ? (state.dir > 0 ? 'ascending' : 'descending') : 'none'}"`;
      // 정렬·필터가 함께 있는 머리글: 정렬은 글자 버튼, 필터는 깔때기 버튼
      const th = (s, label, cls, k) => `<th class="${cls || ''}${k && state.f[k].length ? ' filtered' : ''}" ${s ? aria(s) : ''}><span class="th-in">${s ? `<button type="button" class="th-sort" data-sort="${s}">${label}${arrow(s)}</button>` : `<span>${label}</span>`}${k ? fb(k) : ''}</span></th>`;
      document.getElementById('progTable').innerHTML = `
        <thead><tr>${th('id', '프로그램')}${th('title', '업무 기능')}${th(null, '설명', 'hide-sm col-desc')}${th(null, '소스 파일', 'hide-sm hide-lg')}${th(null, '상태')}<!-- [변환만] ${th(null, '승인 상태', '', 'approval')}${th(null, '처리 차례', 'hide-sm')} -->${th('lines', '코드 줄', 'r hide-sm', 'size')}${th('statements', '문장', 'r hide-sm hide-lg')}${th(null, '파일', 'r hide-sm hide-lg', 'org')}${th('blockers', '막는 구문', 'r', 'feature')}<!-- [변환만] ${th('riskScore', '위험', 'hide-sm')}${th(null, '검증', 'hide-sm')}${th(null, '승인', 'hide-sm')} --></tr></thead>
        <tbody>${rows.length ? rows.map((p) => {
          const a = amap[p.id];
          const files = p.files || [];
          return `
          <tr>
            <td data-col="id"><a class="prog" href="#/programs/${esc(p.id)}" title="코드 비교 열기">${esc(p.id)}</a></td>
            <td data-col="title" class="nowrap">${p.title ? esc(p.title) : '<span class="muted">—</span>'}</td>
            <td data-col="summary" class="hide-sm col-desc"><span class="clamp" title="${esc(p.summary || '')}">${p.summary ? esc(p.summary) : '<span class="muted">설명 없음</span>'}</span></td>
            <td data-col="file" class="hide-sm hide-lg mono-sm">${esc(p.file)}</td>
            <td data-col="status">${App.statusBadge(p.status)}</td>
            <!-- [변환만] 승인·처리 차례 열 숨김
            <td data-col="approval" class="nowrap">${a ? App.badge(a.state) : '<span class="muted">—</span>'}</td>
            <td data-col="turn" class="hide-sm nowrap">${a && a.myTurn ? '<span class="badge warn">내 차례</span>' : '<span class="muted">—</span>'}</td>
            -->
            <td data-col="lines" class="r hide-sm">${n(p.lines)}</td>
            <td data-col="statements" class="r hide-sm hide-lg">${n(p.statements)}</td>
            <td data-col="files" class="r hide-sm hide-lg" title="${esc(files.map((f) => `${f.dd} (${orgLabel(f.organization)})`).join(', '))}">${files.length ? n(files.length) : '<span class="muted">—</span>'}</td>
            <td data-col="blockers" class="r">${p.blockers ? `<span style="color:#ad6800;font-weight:600">${n(p.blockers)}</span>` : '<span style="color:var(--text-3)">0</span>'}</td>
            <!-- [변환만] 위험·검증·승인 열 숨김
            <td data-col="risk" class="hide-sm nowrap">${p.risk ? App.riskBadge(p.risk.grade, p.risk.score, `#/approvals/${p.id}`, `높음 ${n(p.risk.high)} · 보통 ${n(p.risk.medium)} · 낮음 ${n(p.risk.low)}`) : '<span class="muted">—</span>'}</td>
            <td data-col="runs" class="hide-sm nowrap">${p.runs ? `<a href="#/runs?program=${esc(p.id)}">${n(p.runs)}회</a>${p.intendedRuns ? `<span class="intended-note" title="다른 곳이 모두 문서화된 규칙으로 설명된 실행"> · 의도한 차이 ${n(p.intendedRuns)}</span>` : ''}` : '<span class="muted">미검증</span>'}</td>
            <td data-col="act" class="hide-sm nowrap">${a && a.state === 'approved' ? `<a href="#/reports/${esc(p.id)}">증적 보기</a>` : a && a.state !== 'blocked' ? `<a href="#/approvals/${esc(p.id)}">승인 처리</a>` : '<span class="muted">—</span>'}</td>
            -->
          </tr>`;
        }).join('') : `<tr><td colspan="9"><div class="empty">${icon('filter')}<h3>조건에 맞는 프로그램이 없습니다</h3>
            <p>${[state.status !== 'all' ? `상태 ‘${TABS.find((t) => t[0] === state.status)[1]}’` : '', state.q.trim() ? `검색어 ‘${esc(state.q.trim())}’` : '', ...active().map((k) => `${FILTER_LABEL[k]} ‘${esc(summary(k))}’`)].filter(Boolean).join(', ')} 조건을 모두 만족하는 프로그램이 없습니다.</p>
            <button class="btn sm" type="button" id="resetFilter">조건 모두 지우기</button></div></td></tr>`}
        </tbody>`;
      document.getElementById('progFoot').innerHTML = `<span>${n(rows.length)}개 표시 / 전체 ${n(progs.length)}개</span><span>원본 기준 GnuCOBOL 3.1.2</span>`;
      const reset = document.getElementById('resetFilter');
      if (reset) reset.addEventListener('click', () => { state.q = ''; state.status = 'all'; clearFilters(); document.getElementById('q').value = ''; syncTabs(); renderTable(); });
      renderFilterBar(rows.length);
      syncUrl();
    };

    // ── 필터 팝오버(넓은 화면) / 아래에서 올라오는 시트(좁은 화면) ──
    let pop = null;
    let popBtn = null;
    const closePop = (focusBack) => {
      if (!pop) return;
      pop.remove();
      const bd = document.querySelector('.fsheet-bd');
      if (bd) bd.remove();
      document.removeEventListener('mousedown', outside, true);
      window.removeEventListener('resize', place);
      if (popBtn) popBtn.setAttribute('aria-expanded', 'false');
      const k = pop.dataset.k;
      const from = popBtn && popBtn.classList.contains('th-filter') ? 'th' : 'bar';
      pop = null; popBtn = null;
      if (focusBack) {
        const b = from === 'th' ? document.querySelector(`#progTable [data-filter="${k}"]`) : document.querySelector(`#progFilters [data-filter="${k}"]`);
        if (b) b.focus();
      }
    };
    function outside(e) { if (pop && !pop.contains(e.target) && !e.target.closest('[data-filter]')) closePop(false); }
    const sheet = () => window.innerWidth < 768;
    function place() {
      if (!pop || !popBtn) return;
      if (sheet()) { pop.classList.add('sheet'); pop.style.top = ''; pop.style.left = ''; return; }
      pop.classList.remove('sheet');
      const r = popBtn.getBoundingClientRect();
      const w = pop.offsetWidth;
      const left = popBtn.classList.contains('th-filter') ? r.right - w : r.left;
      pop.style.top = `${r.bottom + window.scrollY + 6}px`;
      pop.style.left = `${Math.max(8, Math.min(window.innerWidth - w - 8, left + window.scrollX))}px`;
    }
    const openPop = (btn) => {
      const k = btn.dataset.filter;
      if (pop && pop.dataset.k === k && popBtn === btn) { closePop(true); return; }
      closePop(false);
      popBtn = btn;
      btn.setAttribute('aria-expanded', 'true');
      const values = valuesOf(k);
      const picked = new Set(state.f[k]);
      const base = filterRows(k);
      const countOf = (v) => base.filter((p) => keysOf[k](p).includes(v)).length;
      pop = document.createElement('div');
      pop.className = 'fpop';
      pop.dataset.k = k;
      pop.setAttribute('role', 'dialog');
      pop.setAttribute('aria-label', `${FILTER_LABEL[k]} 필터`);
      const searchable = values.length > 6;
      pop.innerHTML = `
        <div class="fpop-head"><span>${FILTER_LABEL[k]}</span><button type="button" class="icon-btn fpop-close" aria-label="닫기">${icon('x')}</button></div>
        ${searchable ? `<div class="fpop-search"><label class="input">${icon('search')}<input type="search" placeholder="${FILTER_LABEL[k]} 찾기" aria-label="${FILTER_LABEL[k]} 항목 찾기"></label></div>` : ''}
        <label class="fpop-opt fpop-all"><input type="checkbox" data-all><span>전체 선택</span></label>
        <div class="fpop-list" role="group" aria-label="${FILTER_LABEL[k]} 항목">${values.map((v) => {
          const c = countOf(v);
          return `<label class="fpop-opt${c ? '' : ' zero'}" data-label="${esc(labelOf(k, v).toLowerCase())}"><input type="checkbox" value="${esc(v)}" ${picked.has(v) ? 'checked' : ''}><span class="fpop-name">${esc(labelOf(k, v))}</span><span class="cnt">${n(c)}</span></label>`;
        }).join('')}<p class="fpop-none" hidden>찾는 항목이 없습니다</p></div>
        <div class="fpop-foot"><button type="button" class="btn sm" data-act="reset">초기화</button><button type="button" class="btn sm primary" data-act="ok"></button></div>`;
      if (sheet()) { const bd = document.createElement('div'); bd.className = 'fsheet-bd'; bd.addEventListener('click', () => closePop(true)); document.body.appendChild(bd); }
      document.body.appendChild(pop);
      place();
      const boxes = () => [...pop.querySelectorAll('.fpop-list input')];
      const visible = () => boxes().filter((i) => !i.closest('.fpop-opt').hidden);
      const allBox = pop.querySelector('[data-all]');
      const ok = pop.querySelector('[data-act="ok"]');
      const sel = () => boxes().filter((i) => i.checked).map((i) => i.value);
      const refresh = () => {
        const vis = visible();
        const on = vis.filter((i) => i.checked).length;
        allBox.checked = vis.length > 0 && on === vis.length;
        allBox.indeterminate = on > 0 && on < vis.length;
        const preview = filterRows(null, { [k]: sel() }).length;
        ok.textContent = `${n(preview)}개 보기`;
        ok.disabled = false;
      };
      pop.querySelector('.fpop-list').addEventListener('change', refresh);
      allBox.addEventListener('change', () => { visible().forEach((i) => (i.checked = allBox.checked)); refresh(); });
      const search = pop.querySelector('.fpop-search input');
      if (search) search.addEventListener('input', () => {
        const q = search.value.trim().toLowerCase();
        let shown = 0;
        pop.querySelectorAll('.fpop-list .fpop-opt').forEach((o) => { o.hidden = q && !o.dataset.label.includes(q); if (!o.hidden) shown++; });
        pop.querySelector('.fpop-none').hidden = shown > 0;
        refresh();
      });
      const apply = (vals) => { state.f[k] = vals; closePop(true); renderTable(); };
      ok.addEventListener('click', () => apply(sel()));
      pop.querySelector('[data-act="reset"]').addEventListener('click', () => apply([]));
      pop.querySelector('.fpop-close').addEventListener('click', () => closePop(true));
      pop.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') { e.preventDefault(); closePop(true); return; }
        if (e.key === 'Enter' && e.target.type === 'checkbox') { e.preventDefault(); ok.click(); return; }
        if ((e.key === 'ArrowDown' || e.key === 'ArrowUp') && (e.target.type === 'checkbox' || e.target.type === 'search')) {
          e.preventDefault();
          const list = [allBox, ...visible()];
          const i = list.indexOf(e.target);
          const next = e.key === 'ArrowDown' ? list[Math.min(list.length - 1, i + 1)] : (i <= 0 && search ? search : list[Math.max(0, i - 1)]);
          next.focus();
        }
        if (e.key === 'Tab') { // 대화상자 안에서만 이동
          const f = [...pop.querySelectorAll('input:not([hidden]), button')].filter((x) => x.offsetParent !== null);
          if (e.shiftKey && document.activeElement === f[0]) { e.preventDefault(); f[f.length - 1].focus(); }
          else if (!e.shiftKey && document.activeElement === f[f.length - 1]) { e.preventDefault(); f[0].focus(); }
        }
      });
      document.addEventListener('mousedown', outside, true);
      window.addEventListener('resize', place);
      refresh();
      (search || pop.querySelector('.fpop-list input') || ok).focus();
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
    let qTimer = 0;
    qInput.addEventListener('input', () => { state.q = qInput.value; clearTimeout(qTimer); qTimer = setTimeout(renderTable, 120); });
    document.getElementById('progTable').addEventListener('click', (e) => {
      const fbtn = e.target.closest('[data-filter]');
      if (fbtn) { openPop(fbtn); return; }
      const sbtn = e.target.closest('[data-sort]');
      if (sbtn) sortClick(sbtn.dataset.sort);
    });
    function sortClick(k) {
      state.dir = state.sort === k ? -state.dir : (k === 'id' ? 1 : -1);
      state.sort = k;
      renderTable();
      const again = document.querySelector(`#progTable [data-sort="${k}"]`);
      if (again) again.focus();
    }
    window.addEventListener('hashchange', () => closePop(false), { once: true });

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
