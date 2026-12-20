/* Java 지도: 왼쪽에서 찾고 고르면 오른쪽 Floorplan 지도가 그 프로그램으로 간다. 원본과 다른 프로그램을 먼저 보여 준다 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  const STATUS = {
    '원본 대조됨': ['ok', 'check', '원본 대조됨', 'ok'],
    '불일치 기록 있음': ['err', 'x', '원본과 다름', 'bad'],
    '대조 전': ['mute', 'shield', '대조 전', 'none'],
  };
  const st = (p) => STATUS[p.status] || STATUS['대조 전'];
  const SHORT = { card: '카드 배치', bank: '이자 배치', signon: '인증' };
  const narrow = () => window.matchMedia('(max-width: 1023px)').matches;
  // Floorplan 의 질문 칸은 Claude CLI·Codex 가 있어야 동작한다. 콘솔에서는 쓰지 않으므로 숨긴다
  const HIDE_ASK = '#ask,#ask-sheet,#ask-warn,#ask-live{display:none!important}';
  const runsOf = (p) => (p.runs.length ? p.runs : p.viaRuns || []);
  const frameSrc = (p) => (p ? `/javamap/#v=n%3A${encodeURIComponent(p.node)}&s=f%3A${encodeURIComponent(p.file)}` : '/javamap/');

  App.views.javamap = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(6);
    let [d, ov] = await Promise.all([App.api('/api/javamap'), App.overview().catch(() => ({ programs: [] }))]);
    if (!alive()) return;
    // 코드 비교·검증 기록은 이 콘솔 프로젝트에 들어 있는 프로그램만 연다
    const known = new Set((ov.programs || []).map((p) => p.id));
    const isDev = App.session.role === 'dev';
    let filter = ['ok', 'bad'].includes(query.filter) ? query.filter : 'all';
    let q = '';
    let current = null;
    let poll = null;

    const head = () => `
      <div class="crumbs"><a href="#/">인벤토리</a><span>/</span><span>Java 지도</span></div>
      <div class="page-head">
        <div><h1>Java 지도</h1>
          <p class="page-sub">왼쪽에서 프로그램을 고르면 지도에서 무엇을 읽고 쓰는지, 누가 부르는지 보여 줍니다.</p></div>
        <div class="actions">
          ${d.available ? `<a class="btn" href="/javamap/" target="_blank" rel="noopener" id="jmOpen">${icon('external')}새 창으로 열기</a>` : ''}
          ${!d.available && d.canRebuild ? `<button class="btn primary" type="button" id="jmRebuild" ${isDev ? '' : 'disabled title="전환 개발자만 만들 수 있습니다"'}>${icon('refresh')}지도 만들기</button>` : ''}
        </div>
      </div>`;

    // ---------- 한 줄 요약 ----------
    const strip = () => {
      const c = d.counts;
      const r = d.rebuild || { state: 'idle' };
      const running = r.state === 'running';
      return `<div class="jm-strip" id="jmStrip">
        <span class="stat"><b>${n(c.programs)}</b>개 프로그램</span>
        <span class="stat ok"><b>${n(c.ok)}</b>개 원본 대조됨</span>
        ${c.bad ? `<button class="stat bad" type="button" id="jmBad" title="원본과 결과가 다른 프로그램만 보기"><b>${n(c.bad)}</b>개 원본과 다름 · 먼저 확인</button>` : ''}
        <span class="stat"><b>${n(c.datasets)}</b>개 데이터셋 · 읽기·쓰기 연결 ${n(c.dataEdges)}개</span>
        <span class="sp"></span>
        <span class="built">${esc(App.time(d.builtAt))} 기준</span>
        ${d.canRebuild ? `<button class="linkbtn" type="button" id="jmRebuild" ${!isDev || running ? 'disabled' : ''} ${!isDev ? 'title="전환 개발자만 다시 만들 수 있습니다"' : ''}>${running ? `만드는 중 ${Math.min(r.step + 1, r.steps.length)}/${r.steps.length}` : '다시 만들기'}</button>` : ''}
      </div>`;
    };

    // ---------- 왼쪽 목록 ----------
    const match = (p) => {
      if (filter !== 'all' && st(p)[3] !== filter) return false;
      if (!q) return true;
      return [p.name, p.prog, p.cls, p.desc].join(' ').toLowerCase().includes(q);
    };
    const segHtml = () => {
      const c = d.counts;
      return [['all', '전체', c.programs, ''], ['bad', '원본과 다름', c.bad, c.bad ? 'err' : ''], ['ok', '대조됨', c.ok, '']]
        .map(([k, l, v, cls]) => `<button type="button" role="tab" data-filter="${k}" aria-selected="${filter === k}">${l}<span class="n ${cls}">${n(v)}</span></button>`).join('');
    };
    const rowsHtml = () => {
      const groups = [];
      for (const p of d.programs) if (!groups.includes(p.node)) groups.push(p.node);
      let html = '';
      for (const g of groups) {
        const ps = d.programs.filter((p) => p.node === g && match(p)).sort((a, b) => (st(a)[3] === 'bad' ? 0 : 1) - (st(b)[3] === 'bad' ? 0 : 1));
        if (!ps.length) continue;
        html += `<h3 class="jm-group"><span>${esc(SHORT[g] || ps[0].group || g)}</span><span>${n(ps.length)}</span></h3>`;
        html += ps.map((p) => `<button class="jm-row" type="button" data-file="${esc(p.file)}" data-prog="${esc(p.prog)}" aria-current="${current === p.file}">
          <span class="jm-dot ${st(p)[0]}" title="${st(p)[2]}"></span><span class="nm">${esc(p.name)}</span><span class="pg">${esc(p.prog)}</span></button>`).join('');
      }
      return html || `<div class="jm-none">찾는 프로그램이 없습니다.<button class="btn sm" type="button" id="jmClear">조건 지우기</button></div>`;
    };

    // ---------- 오른쪽 지도 ----------
    const mapHead = () => {
      const p = current && d.programs.find((x) => x.file === current);
      if (!p) return `<div class="jm-mhead"><div class="jm-mtitle"><h2>전체 지도</h2><span class="hint">포털 화면·서버, 변환된 업무 프로그램, 데이터셋, c2j 런타임</span></div></div>`;
      const [cls, ic, label] = st(p);
      const diffs = runsOf(p).filter((r) => !r.same);
      const intended = runsOf(p).filter((r) => r.intended);
      return `<div class="jm-mhead">
        <button class="btn sm jm-back" type="button" id="jmBack">${icon('left')}목록</button>
        <div class="jm-mtitle"><h2>${esc(p.name)} <span class="badge ${cls}">${icon(ic)}${label}</span></h2>
          <span class="hint mono">${esc(p.prog)}.cbl → ${esc(p.cls)}</span></div>
        <div class="jm-mactions">
          ${known.has(p.prog) ? `<a class="btn sm" href="#/programs/${esc(p.prog)}">${icon('code')}코드 비교</a><a class="btn sm" href="#/runs?program=${esc(p.prog)}">${icon('shield')}검증 기록</a>` : ''}
          <button class="btn sm" type="button" id="jmAll">전체 보기</button>
        </div>
      </div>
      ${diffs.map((r) => `<div class="jm-diff" role="note">${icon('alert')}<div><b>입력 <span class="mono">${esc(r.dataset)}</span>에서 원본과 다름</b>${r.diff ? ` · ${esc(r.diff.file)} ${n(r.diff.record)}번째 줄부터
        <dl><dt>원본</dt><dd class="mono">${esc(r.diff.cobol)}</dd><dt>변환본</dt><dd class="mono">${esc(r.diff.java)}</dd></dl>` : ''}</div></div>`).join('')}
      ${intended.map((r) => `<div class="jm-diff intended" role="note">${icon('equal')}<div><b>입력 <span class="mono">${esc(r.dataset)}</span>: 의도한 차이</b> · ${esc(r.intended.file)} ${n(r.intended.lines)}줄이 모두 규칙 <span class="mono">${esc(r.intended.rule)}</span> ${esc(r.intended.title)}으로 설명됩니다
        <dl><dt>원본</dt><dd class="mono">${esc(r.intended.cobol)}</dd><dt>변환본</dt><dd class="mono">${esc(r.intended.java)}</dd></dl></div></div>`).join('')}
      ${p.via ? `<p class="jm-via">${esc(p.via)} 실행으로 함께 대조했습니다.</p>` : ''}`;
    };

    const building = (r) => `<div class="empty" role="status" aria-live="polite">${icon('refresh')}<h3>지도를 만드는 중입니다</h3>
      <p>변환본과 동등성 기록으로 지도를 다시 그립니다. 1분 안팎 걸립니다.</p>
      <ol class="jm-steps">${r.steps.map((s, i) => `<li class="${i < r.step ? 'done' : i === r.step ? 'now' : ''}">${esc(s)}</li>`).join('')}</ol></div>`;
    const failed = (r) => `<div class="empty" role="alert">${icon('alert')}<h3>지도를 만들지 못했습니다</h3>
      <p>${esc(r.error || '원인을 알 수 없습니다')}</p>
      <p class="jm-note">${d.available ? '이전 지도는 그대로 남아 있습니다.' : ''} 이름표 파일(harness/java-map/labels.json)이나 서버 로그를 확인한 뒤 다시 만드세요.</p>
      ${d.available ? '<button class="btn" type="button" data-dismiss>이전 지도 보기</button>' : ''}</div>`;
    const noMap = () => `<div class="empty">${icon('map')}<h3>아직 만든 지도가 없습니다</h3>
      <p>지도를 만들면 변환된 프로그램과 데이터셋, 런타임의 관계를 한눈에 볼 수 있습니다.</p>
      ${!d.canRebuild ? `<p class="jm-note">서버에서 ${App.cmd('./scripts/java-map.sh')} 를 실행하세요.</p>` : !isDev ? '<p class="jm-note">전환 개발자가 지도를 만들 수 있습니다.</p>' : ''}</div>`;

    function render() {
      const r = d.rebuild || { state: 'idle' };
      if (!d.available) {
        main.innerHTML = `${head()}<section class="card">${r.state === 'running' ? building(r) : r.state === 'failed' ? failed(r) : noMap()}</section>`;
        bindRebuild();
        return;
      }
      main.innerHTML = `${head()}${strip()}
      <div class="jm-layout" id="jmLayout" data-view="${current && narrow() ? 'map' : 'list'}">
        <section class="card jm-side" aria-label="변환된 프로그램">
          <div class="jm-tools">
            <label class="input">${icon('search')}<input id="jmQ" type="search" placeholder="이름·프로그램 찾기" aria-label="프로그램 찾기" value="${esc(q)}"></label>
            <div class="jm-seg" role="tablist" aria-label="판정으로 거르기" id="jmSeg">${segHtml()}</div>
          </div>
          <div class="jm-rows" id="jmList">${rowsHtml()}</div>
          <div class="t-foot"><span id="jmFoot">${n(d.programs.filter(match).length)}개 표시 / 전체 ${n(d.programs.length)}개</span></div>
        </section>
        <section class="card jm-map" aria-label="지도">
          <div id="jmHead">${mapHead()}</div>
          <div class="jm-frame"><iframe id="jmFrame" title="전환된 Java 시스템 지도" src="${frameSrc(current && d.programs.find((x) => x.file === current))}"></iframe><div id="jmOverlay" hidden></div></div>
          <div class="t-foot"><span>지도 만든 시각 <b class="num">${esc(App.time(d.builtAt))}</b></span><span>변환본 소스와 동등성 기록 기준 · Floorplan 0.11.0</span></div>
        </section>
      </div>`;
      bindAll();
      bindStrip();
      overlay(r);
    }

    function overlay(r) {
      const o = document.getElementById('jmOverlay');
      if (!o) return;
      const html = r.state === 'running' ? building(r) : r.state === 'failed' && !d.dismissed ? failed(r) : '';
      o.innerHTML = html;
      o.hidden = !html;
      const x = o.querySelector('[data-dismiss]');
      if (x) x.addEventListener('click', () => { d.dismissed = true; o.hidden = true; });
    }

    function redrawList() {
      document.getElementById('jmList').innerHTML = rowsHtml();
      document.getElementById('jmFoot').textContent = `${n(d.programs.filter(match).length)}개 표시 / 전체 ${n(d.programs.length)}개`;
      const c = document.getElementById('jmClear');
      if (c) c.addEventListener('click', () => { q = ''; document.getElementById('jmQ').value = ''; setFilter('all'); });
    }
    function setFilter(f) {
      filter = f;
      document.getElementById('jmSeg').innerHTML = segHtml();
      redrawList();
    }
    function redrawHead() {
      document.getElementById('jmHead').innerHTML = mapHead();
      const all = document.getElementById('jmAll');
      if (all) all.addEventListener('click', () => show(null));
      const back = document.getElementById('jmBack');
      if (back) back.addEventListener('click', () => {
        document.getElementById('jmLayout').dataset.view = 'list';
        const row = document.querySelector(`.jm-row[aria-current="true"]`);
        if (row) row.focus();
      });
    }
    function show(file, fromUser) {
      current = file;
      const p = file && d.programs.find((x) => x.file === file);
      document.getElementById('jmFrame').src = frameSrc(p);
      document.getElementById('jmOpen').href = frameSrc(p);
      redrawHead();
      redrawList();
      if (p && fromUser && narrow()) {
        document.getElementById('jmLayout').dataset.view = 'map';
        const bar = document.querySelector('.topbar');
        window.scrollTo({ top: document.getElementById('jmLayout').getBoundingClientRect().top + window.scrollY - (bar ? bar.offsetHeight : 0) - 12 });
        document.getElementById('jmBack').focus();
      }
    }

    function bindAll() {
      const fr = document.getElementById('jmFrame');
      // Floorplan 의 첫 방문 투어는 지도를 가린다. 콘솔에서는 왼쪽 목록이 안내를 맡으므로 저절로 열지 않는다(Start here 로는 연다)
      try { if (d.project) localStorage.setItem(`floorplan:tour-seen:${d.project}`, 'true'); } catch (e) { /* 저장을 막은 브라우저 */ }
      fr.addEventListener('load', () => {
        try {
          const doc = fr.contentDocument;
          if (doc && !doc.getElementById('c2j-hide-ask')) {
            const s = doc.createElement('style');
            s.id = 'c2j-hide-ask';
            s.textContent = HIDE_ASK;
            doc.head.appendChild(s);
          }
        } catch (e) { /* 같은 출처가 아니면 그대로 둔다 */ }
      });
      const list = document.getElementById('jmList');
      list.addEventListener('click', (e) => {
        const b = e.target.closest('.jm-row');
        if (b) show(b.dataset.file, true);
      });
      list.addEventListener('keydown', (e) => {
        if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
        const all = [...list.querySelectorAll('.jm-row')];
        const i = all.indexOf(document.activeElement);
        if (i < 0) return;
        e.preventDefault();
        const next = all[Math.max(0, Math.min(all.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1)))];
        show(next.dataset.file, false);
        const again = list.querySelector(`.jm-row[data-file="${CSS.escape(next.dataset.file)}"]`);
        if (again) again.focus();
      });
      document.getElementById('jmSeg').addEventListener('click', (e) => {
        const b = e.target.closest('[data-filter]');
        if (b) setFilter(b.dataset.filter);
      });
      document.getElementById('jmQ').addEventListener('input', (e) => { q = e.target.value.trim().toLowerCase(); redrawList(); });
      redrawHead();
      redrawList();
    }

    // 요약 줄의 "먼저 확인": 원본과 다른 것만 거르고 첫 번째를 지도에 띄운다
    function bindStrip() {
      bindRebuild();
      const bad = document.getElementById('jmBad');
      if (bad) bad.addEventListener('click', () => {
        setFilter('bad');
        const first = d.programs.find((p) => st(p)[3] === 'bad');
        if (first) show(first.file, true);
      });
    }
    function bindRebuild() {
      const b = document.getElementById('jmRebuild');
      if (!b) return;
      b.addEventListener('click', async () => {
        b.disabled = true;
        try {
          d.rebuild = await App.api('/api/javamap/rebuild', { method: 'POST', json: {} });
        } catch (err) {
          if (err.body && err.body.rebuild) d.rebuild = err.body.rebuild;
          else { App.toast(err.message); b.disabled = false; return; }
        }
        d.dismissed = false;
        refreshRunning();
        watch();
      });
    }
    function refreshRunning() {
      if (!d.available) { render(); return; }
      overlay(d.rebuild);
      const s = document.getElementById('jmStrip');
      if (s) { s.outerHTML = strip(); bindStrip(); }
    }

    function watch() {
      clearInterval(poll);
      poll = setInterval(async () => {
        if (!alive()) { clearInterval(poll); return; }
        let r;
        try { r = await App.api('/api/javamap/status'); } catch (e) { return; }
        if (!alive()) { clearInterval(poll); return; }
        d.rebuild = r;
        if (r.state === 'running') { refreshRunning(); return; }
        clearInterval(poll);
        if (r.state === 'done') {
          d = await App.api('/api/javamap');
          if (!alive()) return;
          d.rebuild = { state: 'idle' };
          current = null;
          render();
          App.toast(`지도를 새로 만들었습니다. 변환본 ${n(d.counts.programs)}개, 데이터셋 ${n(d.counts.datasets)}개`);
        } else {
          render();
        }
      }, 1000);
    }

    render();
    if (d.rebuild && d.rebuild.state === 'running') watch();
  };
})();
