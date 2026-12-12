/* Java 지도: 변환된 Java 프로그램·데이터셋·런타임 관계(Floorplan 지도)와 프로그램별 원본 대조 판정 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  const STATUS = {
    '원본 대조됨': ['ok', 'check', '원본 대조됨', 'ok'],
    '불일치 기록 있음': ['err', 'x', '불일치 기록', 'bad'],
    '대조 전': ['mute', 'shield', '대조 전', 'none'],
  };
  const st = (s) => STATUS[s] || STATUS['대조 전'];
  const isWide = () => window.matchMedia('(min-width: 1700px)').matches;
  // Floorplan 의 질문 칸은 Claude CLI·Codex 가 있어야 동작한다. 콘솔에서는 쓰지 않으므로 숨긴다
  const HIDE_ASK = '#ask,#ask-sheet,#ask-warn,#ask-live{display:none!important}';

  const evidence = (p) => {
    const runs = p.runs.length ? p.runs : p.viaRuns;
    if (!runs.length) return p.golden.length ? `정답 기록과 자동 테스트로 대조 (${esc(p.golden.join(', '))})` : '원본과 대조한 기록이 없습니다';
    const ok = runs.filter((r) => r.same).length;
    const bad = runs.filter((r) => !r.same).map((r) => r.dataset);
    return `${p.via ? `${esc(p.via)} 실행으로 ` : ''}대조 ${n(runs.length)}건 중 ${n(ok)}건 일치${bad.length ? ` · <span class="jm-bad">불일치 ${esc(bad.join(', '))}</span>` : ''}`;
  };
  const latest = (p) => (p.runs.length ? p.runs : p.viaRuns).map((r) => r.at).sort().pop() || '';

  App.views.javamap = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(6);
    let [d, ov] = await Promise.all([App.api('/api/javamap'), App.overview().catch(() => ({ programs: [] }))]);
    if (!alive()) return;
    // 코드 비교·검증 기록은 이 콘솔 프로젝트에 들어 있는 프로그램만 연다
    const known = new Set((ov.programs || []).map((p) => p.id));
    const isDev = App.session.role === 'dev';
    let filter = ['ok', 'bad'].includes(query.filter) ? query.filter : 'all';
    let current = null;
    let poll = null;

    const head = () => `
      <div class="crumbs"><a href="#/">인벤토리</a><span>/</span><span>Java 지도</span></div>
      <div class="page-head">
        <div><h1>Java 지도</h1>
          <p class="page-sub">변환이 끝난 Java 프로그램이 어떤 데이터셋을 읽고 쓰는지, 누가 부르고 어떤 런타임 기능을 쓰는지 지도로 봅니다. 각 프로그램에는 원본과 대조한 결과가 붙어 있습니다.</p></div>
        <div class="actions">
          ${d.available ? `<a class="btn" href="/javamap/" target="_blank" rel="noopener" id="jmOpen">${icon('external')}새 창으로 열기</a>` : ''}
          ${d.canRebuild ? `<button class="btn primary" type="button" id="jmRebuild" ${isDev ? '' : 'disabled title="전환 개발자만 다시 만들 수 있습니다"'}>${icon('refresh')}${d.available ? '지도 다시 만들기' : '지도 만들기'}</button>` : ''}
        </div>
      </div>`;

    const cards = () => {
      const c = d.counts;
      return `<div class="queue">
        <button class="q" type="button" data-q="all" aria-pressed="${filter === 'all'}"><span class="q-label">${icon('code')}변환된 프로그램</span><span class="q-value">${n(c.programs)}<small>개</small></span><span class="q-foot">${esc(groupsLine())}</span></button>
        <button class="q ok" type="button" data-q="ok" aria-pressed="${filter === 'ok'}"><span class="q-label">${icon('check')}원본 대조됨</span><span class="q-value">${n(c.ok)}<small>개</small></span><span class="q-foot">기록한 대조가 모두 일치</span></button>
        <button class="q ${c.bad ? 'err' : ''}" type="button" data-q="bad" aria-pressed="${filter === 'bad'}"><span class="q-label">${icon('x')}불일치 기록</span><span class="q-value">${n(c.bad)}<small>개</small></span><span class="q-foot">대조 중 하나 이상 다름</span></button>
        <div class="q" style="cursor:default"><span class="q-label">${icon('db')}데이터셋</span><span class="q-value">${n(c.datasets)}<small>개</small></span><span class="q-foot">읽기·쓰기 연결 ${n(c.dataEdges)}개</span></div>
      </div>`;
    };
    const groupsLine = () => {
      const g = { card: '카드 배치', bank: '이자 배치', signon: '인증' };
      const cnt = {};
      d.programs.forEach((p) => { cnt[p.node] = (cnt[p.node] || 0) + 1; });
      return Object.entries(cnt).map(([k, v]) => `${g[k] || k} ${v}`).join(' · ');
    };

    const rows = () => d.programs.filter((p) => filter === 'all' || st(p.status)[3] === filter);
    const listHtml = () => rows().map((p) => {
      const [cls, ic, label] = st(p.status);
      const at = latest(p);
      return `<li class="jm-row" tabindex="0" data-file="${esc(p.file)}" aria-current="${current === p.file}">
        <span class="jm-name">${esc(p.name)}<span class="mono">${esc(p.prog)}</span></span>
        <span class="badge ${cls}">${icon(ic)}${label}</span>
        <span class="jm-desc">${esc(p.desc)}</span>
        <span class="jm-meta"><span>${evidence(p)}</span><span>문단 ${n(p.paragraphs)}개</span>${at ? `<span>최근 ${esc(at)}</span>` : ''}</span>
        <span class="jm-actions">${known.has(p.prog) ? `
          <a class="btn sm" href="#/programs/${esc(p.prog)}">${icon('code')}코드 비교</a>
          <a class="btn sm" href="#/runs?program=${esc(p.prog)}">${icon('shield')}검증 기록</a>` : '<span class="jm-note">이 프로젝트에 없는 프로그램이라 코드 비교는 다른 프로젝트에서 봅니다</span>'}
        </span>
      </li>`;
    }).join('') || '<li class="empty"><h3>해당하는 프로그램이 없습니다</h3></li>';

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
        bindHead();
        return;
      }
      main.innerHTML = `${head()}${cards()}
      <div class="jm-grid">
        <section class="card jm-map" aria-label="지도">
          <div class="card-head"><h2 id="jmTitle">전체 지도</h2><button class="btn sm" type="button" id="jmAll">전체 보기</button></div>
          <div class="jm-frame"><iframe id="jmFrame" title="전환된 Java 시스템 지도" src="/javamap/"></iframe><div id="jmOverlay" hidden></div></div>
          <div class="t-foot"><span>지도 만든 시각 <b class="num">${esc(App.time(d.builtAt))}</b></span><span>변환본 소스와 동등성 기록 기준 · Floorplan 0.11.0</span></div>
        </section>
        <section class="card" aria-label="변환된 프로그램">
          <div class="card-head"><h2>변환된 프로그램</h2>
            <div class="tabs" role="tablist" aria-label="판정으로 거르기">
              <button class="tab" role="tab" data-filter="all" aria-selected="${filter === 'all'}">전체 <span class="cnt">${n(d.counts.programs)}</span></button>
              <button class="tab" role="tab" data-filter="ok" aria-selected="${filter === 'ok'}">원본 대조됨 <span class="cnt">${n(d.counts.ok)}</span></button>
              <button class="tab" role="tab" data-filter="bad" aria-selected="${filter === 'bad'}">불일치 기록 <span class="cnt">${n(d.counts.bad)}</span></button>
            </div>
          </div>
          <ul class="jm-list" id="jmList">${listHtml()}</ul>
          <div class="t-foot"><span id="jmFoot">${n(rows().length)}개 표시 / 전체 ${n(d.programs.length)}개</span><span>누르면 지도에서 보여 줍니다</span></div>
        </section>
      </div>`;
      bindHead();
      bindMap();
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

    function frameSrc(p) {
      return p ? `/javamap/#v=n%3A${encodeURIComponent(p.node)}&s=f%3A${encodeURIComponent(p.file)}` : '/javamap/';
    }
    function show(file) {
      current = file;
      const p = d.programs.find((x) => x.file === file);
      const fr = document.getElementById('jmFrame');
      fr.src = frameSrc(p);
      document.getElementById('jmTitle').innerHTML = `${esc(p.name)} <span class="hint mono">${esc(p.cls)}</span>`;
      document.getElementById('jmOpen').href = frameSrc(p);
      redrawList();
      if (!isWide()) document.querySelector('.jm-map').scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'start' });
    }
    function redrawList() {
      document.getElementById('jmList').innerHTML = listHtml();
      document.getElementById('jmFoot').textContent = `${n(rows().length)}개 표시 / 전체 ${n(d.programs.length)}개`;
    }
    function setFilter(f) {
      filter = f;
      main.querySelectorAll('[data-filter]').forEach((x) => x.setAttribute('aria-selected', String(x.dataset.filter === f)));
      main.querySelectorAll('.q[data-q]').forEach((x) => x.setAttribute('aria-pressed', String(x.dataset.q === f)));
      redrawList();
    }

    function bindMap() {
      const fr = document.getElementById('jmFrame');
      // Floorplan 의 첫 방문 투어는 지도를 가린다. 콘솔에서는 오른쪽 목록이 안내를 맡으므로 저절로 열지 않는다(Start here 로는 연다)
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
        if (e.target.closest('a')) return;
        const li = e.target.closest('.jm-row');
        if (li) show(li.dataset.file);
      });
      list.addEventListener('keydown', (e) => {
        const li = e.target.closest('.jm-row');
        if (li && e.target === li && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); show(li.dataset.file); }
      });
      main.querySelectorAll('[data-filter]').forEach((b) => b.addEventListener('click', () => setFilter(b.dataset.filter)));
      main.querySelectorAll('.q[data-q]').forEach((b) => b.addEventListener('click', () => setFilter(b.dataset.q)));
      document.getElementById('jmAll').addEventListener('click', () => {
        current = null;
        fr.src = frameSrc(null);
        document.getElementById('jmTitle').textContent = '전체 지도';
        document.getElementById('jmOpen').href = '/javamap/';
        redrawList();
      });
    }

    function bindHead() {
      const b = document.getElementById('jmRebuild');
      if (!b) return;
      b.disabled = !isDev || (d.rebuild && d.rebuild.state === 'running');
      b.addEventListener('click', async () => {
        b.disabled = true;
        try {
          d.rebuild = await App.api('/api/javamap/rebuild', { method: 'POST', json: {} });
        } catch (err) {
          if (err.body && err.body.rebuild) d.rebuild = err.body.rebuild;
          else { App.toast(err.message); b.disabled = false; return; }
        }
        d.dismissed = false;
        if (d.available) overlay(d.rebuild); else render();
        watch();
      });
    }

    function watch() {
      clearInterval(poll);
      poll = setInterval(async () => {
        if (!alive() || !document.getElementById('main').contains(document.querySelector('.page-head'))) { clearInterval(poll); return; }
        let r;
        try { r = await App.api('/api/javamap/status'); } catch (e) { return; }
        if (!alive()) { clearInterval(poll); return; }
        d.rebuild = r;
        if (r.state === 'running') {
          if (d.available) overlay(r); else render();
          return;
        }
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
