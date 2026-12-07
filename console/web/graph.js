/* 의존성 지도: JCL Job → 단계 → 프로그램 → 카피북 → 데이터셋·테이블 (CALL·COPY·파일·SQL), 전환 순서와 영향도 */
(function () {
  'use strict';
  const { esc, n, icon } = App;
  const KIND = {
    JOB: ['Job', 'k-job'], STEP: ['단계', 'k-step'], PROGRAM: ['프로그램', 'k-pgm'], UTILITY: ['유틸리티', 'k-util'],
    COPYBOOK: ['카피북', 'k-cpy'], DATASET: ['데이터셋', 'k-ds'], TABLE: ['테이블', 'k-tbl'],
  };
  const EDGE = {
    CONTAINS: ['포함', 'e-plain'], EXECUTES: ['실행', 'e-plain'], CALLS: ['호출', 'e-call'], INCLUDES: ['COPY', 'e-cpy'],
    READS: ['읽기', 'e-read'], WRITES: ['쓰기', 'e-write'], UPDATES: ['갱신', 'e-upd'], USES: ['DD 사용', 'e-use'],
  };
  const CALL_KIND = { static: '정적 CALL', dynamic: '동적 CALL', 'cics-link': 'CICS LINK', 'cics-xctl': 'CICS XCTL' };
  const VIEWS = [['batch', '배치 흐름(JCL)'], ['online', '온라인 화면'], ['all', '전체 프로그램']];
  const state = { view: 'batch', cpy: true, util: false, ext: false, focus: null, tab: 'dynamic' };

  App.views.graph = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(10);
    state.view = VIEWS.some((v) => v[0] === query.view) ? query.view : 'batch';
    state.cpy = query.cpy !== '0';
    state.util = query.util === '1';
    state.ext = query.ext === '1';
    state.focus = query.focus || null;
    const g = await App.api('/api/graph');
    if (!alive()) return;
    const byId = new Map(g.nodes.map((x) => [x.id, x]));
    const out = new Map();
    const inc = new Map();
    g.edges.forEach((e) => {
      if (!out.has(e.from)) out.set(e.from, []);
      if (!inc.has(e.to)) inc.set(e.to, []);
      out.get(e.from).push(e);
      inc.get(e.to).push(e);
    });
    const a = g.analysis;
    const c = a.counts;
    // 다른 보기에서만 보이는 노드를 고르면 '전체'로 바꾼다
    if (state.focus && byId.has(state.focus) && !visibleSet().has(state.focus)) state.view = 'all';
    if (state.focus && byId.has(state.focus) && !visibleSet().has(state.focus)) { state.cpy = true; state.util = true; state.ext = true; }

    main.innerHTML = `
      <div class="crumbs"><span>${esc(g.project)}</span><span>/</span><span>의존성 지도</span></div>
      <div class="page-head">
        <div>
          <h1>의존성 지도</h1>
          <p class="page-sub">JCL <b class="num">${n(c.JOB)}</b>개 · 단계 <b class="num">${n(c.STEP)}</b>개 · 프로그램 <b class="num">${n(c.PROGRAM)}</b>개 · 카피북 <b class="num">${n(c.COPYBOOK)}</b>개 · 데이터셋 <b class="num">${n(c.DATASET)}</b>개 · 테이블 <b class="num">${n(c.TABLE)}</b>개 사이의 관계 <b class="num">${n(c.edges)}</b>개를 소스에서 읽었습니다.</p>
        </div>
        <div class="actions">
          <button class="btn" type="button" id="exCypher">${icon('download')}Neo4j 스크립트</button>
          <button class="btn" type="button" id="exZip">${icon('download')}CSV 묶음(LOAD CSV)</button>
        </div>
      </div>

      <div class="graph-layout">
        <section class="card graph-card" aria-labelledby="mapTitle">
          <div class="card-head"><h2 id="mapTitle">지도</h2>
            <label class="input graph-search"><span class="sr" hidden>노드 찾기</span>${icon('search')}<input id="gq" type="search" placeholder="프로그램·Job·카피북·데이터셋 찾기" aria-label="노드 찾기" list="gqList"></label>
            <datalist id="gqList">${g.nodes.filter((x) => x.kind !== 'STEP').map((x) => `<option value="${esc(x.name)}">${esc(x.title || KIND[x.kind][0])}</option>`).join('')}</datalist>
          </div>
          <div class="toolbar graph-tools">
            <div class="seg" role="radiogroup" aria-label="보기 범위">${VIEWS.map(([k, l]) => `<button type="button" role="radio" data-view="${k}" aria-checked="${state.view === k}">${l}</button>`).join('')}</div>
            <label class="check"><input type="checkbox" id="optCpy" ${state.cpy ? 'checked' : ''}>카피북</label>
            <label class="check"><input type="checkbox" id="optUtil" ${state.util ? 'checked' : ''}>유틸리티 단계</label>
            <label class="check"><input type="checkbox" id="optExt" ${state.ext ? 'checked' : ''}>소스 없는 호출 대상</label>
            <span class="sp"></span>
            <span class="graph-legend" aria-label="관계 범례">${['CALLS', 'INCLUDES', 'READS', 'WRITES', 'UPDATES'].map((t) => `<span><i class="lg ${EDGE[t][1]}"></i>${EDGE[t][0]}</span>`).join('')}</span>
          </div>
          <div class="graph-scroll" id="gscroll"><svg id="gsvg" role="group" aria-label="의존성 지도"></svg></div>
          <div class="t-foot" id="gfoot"></div>
        </section>
        <aside class="card graph-side" id="gside" aria-live="polite"></aside>
      </div>

      <div class="graph-analysis">
        <section class="card" aria-labelledby="waveTitle">
          <div class="card-head"><h2 id="waveTitle">전환 순서 <span class="hint">말단(다른 소스 프로그램을 부르지 않음)부터 · 화면 이동(XCTL)은 순서 계산에서 뺌</span></h2></div>
          <div class="table-wrap"><table class="t bordered" id="waveTable"></table></div>
        </section>
        <section class="card" aria-labelledby="cpyTitle">
          <div class="card-head"><h2 id="cpyTitle">카피북 영향도 <span class="hint">프로그램 ${n(a.commonCopybookMin)}개 이상이 쓰면 공통 모듈</span></h2></div>
          <div class="table-wrap cpy-wrap"><table class="t bordered" id="cpyTable"></table></div>
        </section>
        <section class="card" aria-labelledby="grpTitle">
          <div class="card-head"><h2 id="grpTitle">함께 전환할 묶음 <span class="hint">CALL과 공통이 아닌 카피북을 함께 쓰는 프로그램</span></h2></div>
          <div class="card-body groups" id="groups"></div>
        </section>
        <section class="card" aria-labelledby="chkTitle">
          <div class="card-head"><h2 id="chkTitle">확인 필요 <span class="hint">정적 분석으로 경로가 끊기는 곳 · 담당자 확인·실행 기록 대상</span></h2></div>
          <div class="toolbar" style="padding-bottom:0"><div class="tabs" role="tablist" aria-label="확인 필요 항목">
            <button class="tab" role="tab" type="button" data-ctab="dynamic">동적 호출<span class="cnt">${n(a.dynamicCalls.length)}</span></button>
            <button class="tab" role="tab" type="button" data-ctab="unresolved">소스 없는 대상<span class="cnt">${n(a.unresolvedCalls.length)}</span></button>
            <button class="tab" role="tab" type="button" data-ctab="unbound">JCL 연결 없는 파일<span class="cnt">${n(a.unboundFiles.length)}</span></button>
          </div></div>
          <div class="table-wrap"><table class="t bordered" id="chkTable"></table></div>
        </section>
      </div>`;

    // ── 보이는 노드 고르기 ────────────────────────────────
    function visibleSet() {
      const vis = new Set();
      const isSrc = (x) => x && x.kind === 'PROGRAM' && !x.missing;
      const addPgm = (id, seen) => {
        const x = byId.get(id);
        if (!x || seen.has(id)) return;
        if (x.missing && !state.ext) return;
        seen.add(id);
        vis.add(id);
        (out.get(id) || []).forEach((e) => {
          if (e.type === 'CALLS' && (state.view !== 'batch' || e.kind !== 'cics-xctl')) addPgm(e.to, seen);
          if (e.type === 'INCLUDES' && state.cpy) vis.add(e.to);
          if (['READS', 'WRITES', 'UPDATES'].includes(e.type)) vis.add(e.to);
        });
      };
      const seen = new Set();
      if (state.view === 'batch') {
        g.nodes.filter((x) => x.kind === 'JOB').forEach((j) => {
          const steps = (out.get(j.id) || []).filter((e) => e.type === 'CONTAINS').map((e) => e.to);
          const keep = steps.filter((s) => state.util || (out.get(s) || []).some((e) => e.type === 'EXECUTES' && isSrc(byId.get(e.to))));
          if (!keep.length) return;
          vis.add(j.id);
          keep.forEach((s) => {
            vis.add(s);
            (out.get(s) || []).forEach((e) => {
              if (e.type !== 'EXECUTES') return;
              const t = byId.get(e.to);
              if (isSrc(t)) addPgm(e.to, seen);
              else if (state.util && t && t.kind === 'UTILITY' && !(out.get(s) || []).some((x) => x.type === 'EXECUTES' && isSrc(byId.get(x.to)))) vis.add(e.to);
            });
            if (state.util && !(out.get(s) || []).some((e) => e.type === 'EXECUTES' && isSrc(byId.get(e.to)))) {
              (out.get(s) || []).filter((e) => e.type === 'USES' && !/LOADLIB|SDSN|DBRMLIB/.test(e.to)).forEach((e) => vis.add(e.to));
            }
          });
        });
      } else {
        g.nodes.filter((x) => isSrc(x) && (state.view === 'all' || x.online)).forEach((x) => addPgm(x.id, seen));
        if (state.view === 'all') {
          g.nodes.filter((x) => x.kind === 'JOB').forEach((j) => {
            const steps = (out.get(j.id) || []).filter((e) => e.type === 'CONTAINS').map((e) => e.to)
              .filter((s) => (out.get(s) || []).some((e) => e.type === 'EXECUTES' && vis.has(e.to)));
            if (steps.length) { vis.add(j.id); steps.forEach((s) => vis.add(s)); }
          });
        }
      }
      return vis;
    }

    // ── 배치: 열(종류) + 무게중심 정렬 ─────────────────────
    function layout(vis) {
      const depth = new Map();
      const pdepth = (id, stack) => {
        if (depth.has(id)) return depth.get(id);
        if (stack.has(id)) return 0;
        stack.add(id);
        let d = 0;
        (inc.get(id) || []).forEach((e) => {
          if (e.type === 'CALLS' && e.kind !== 'cics-xctl' && vis.has(e.from) && e.from !== id) d = Math.max(d, pdepth(e.from, stack) + 1);
        });
        stack.delete(id);
        depth.set(id, Math.min(d, 1));
        return depth.get(id);
      };
      const colOf = (x) => {
        switch (x.kind) {
          case 'JOB': return 0;
          case 'STEP': return 1;
          case 'PROGRAM': case 'UTILITY': return 2 + pdepth(x.id, new Set());
          case 'COPYBOOK': return 4;
          default: return 5;
        }
      };
      const cols = [[], [], [], [], [], []];
      [...vis].map((id) => byId.get(id)).filter(Boolean).forEach((x) => cols[colOf(x)].push(x.id));
      cols.forEach((cl) => cl.sort());
      const used = cols.map((cl, i) => [cl, i]).filter(([cl]) => cl.length);
      const pos = new Map();
      const index = () => used.forEach(([cl]) => cl.forEach((id, i) => pos.set(id, i)));
      index();
      const nb = (id) => [...(out.get(id) || []).map((e) => e.to), ...(inc.get(id) || []).map((e) => e.from)].filter((x) => vis.has(x));
      for (let it = 0; it < 6; it++) {
        const order = it % 2 === 0 ? used : [...used].reverse();
        order.forEach(([cl]) => {
          const bc = new Map(cl.map((id) => {
            const ps = nb(id).map((x) => pos.get(x)).filter((v) => v != null);
            return [id, ps.length ? ps.reduce((s, v) => s + v, 0) / ps.length : pos.get(id)];
          }));
          cl.sort((x, y) => bc.get(x) - bc.get(y) || x.localeCompare(y));
          cl.forEach((id, i) => pos.set(id, i));
        });
        // 열마다 높이가 달라 위치를 0~1로 맞춘다
        used.forEach(([cl]) => cl.forEach((id, i) => pos.set(id, cl.length > 1 ? (i / (cl.length - 1)) * 100 : 50)));
      }
      return used.map(([cl]) => cl);
    }

    // ── 그리기 ────────────────────────────────────────────
    const NODE_H = 44;
    const GAP_Y = 10;
    let sel = state.focus && byId.has(state.focus) ? state.focus : null;
    function closure(id, vis) {
      // 영향 범위: 아래로(쓰는 것) + 위로(이것에 기대는 것). XCTL 은 1단계만
      const down = new Set([id]);
      const up = new Set([id]);
      const walk = (start, set, dir) => {
        const q = [start];
        while (q.length) {
          const cur = q.shift();
          const es = dir === 'down' ? out.get(cur) || [] : inc.get(cur) || [];
          es.forEach((e) => {
            const nx = dir === 'down' ? e.to : e.from;
            if (!vis.has(nx) || set.has(nx)) return;
            if (e.kind === 'cics-xctl' && cur !== start) return;
            set.add(nx);
            q.push(nx);
          });
        }
      };
      walk(id, down, 'down');
      walk(id, up, 'up');
      return new Set([...down, ...up]);
    }
    function draw() {
      const vis = visibleSet();
      if (sel && !vis.has(sel)) sel = null;
      const cols = layout(vis);
      const scroll = document.getElementById('gscroll');
      const avail = Math.max(scroll.clientWidth - 24, 300);
      const colW = Math.max(230, Math.floor(avail / Math.max(cols.length, 1)));
      const nodeW = Math.min(colW - 56, 300);
      const rows = Math.max(1, ...cols.map((cl) => cl.length));
      const H = rows * (NODE_H + GAP_Y) + 40;
      const W = cols.length * colW + 24;
      const xy = new Map();
      cols.forEach((cl, ci) => {
        const top = 24;
        cl.forEach((id, ri) => xy.set(id, { x: 12 + ci * colW + (colW - nodeW) / 2, y: top + ri * (NODE_H + GAP_Y), c: ci }));
      });
      const hi = sel ? closure(sel, vis) : null;
      const svg = document.getElementById('gsvg');
      svg.setAttribute('viewBox', `0 0 ${W} ${H}`);
      svg.setAttribute('width', W);
      svg.setAttribute('height', H);
      const edgesSvg = [];
      g.edges.forEach((e) => {
        const s = xy.get(e.from);
        const t = xy.get(e.to);
        if (!s || !t) return;
        const on = !hi || (hi.has(e.from) && hi.has(e.to));
        const cls = `edge ${EDGE[e.type][1]}${e.kind === 'cics-xctl' ? ' e-xctl' : ''}${e.candidate ? ' e-cand' : ''}${on ? '' : ' dim'}`;
        let d;
        if (t.c > s.c) {
          const x1 = s.x + nodeW, y1 = s.y + NODE_H / 2, x2 = t.x, y2 = t.y + NODE_H / 2;
          const mx = (x1 + x2) / 2;
          d = `M${x1},${y1} C${mx},${y1} ${mx},${y2} ${x2},${y2}`;
        } else {
          const x1 = s.x + nodeW, y1 = s.y + NODE_H / 2, x2 = t.x + nodeW, y2 = t.y + NODE_H / 2;
          const bulge = 26 + Math.min(80, Math.abs(y2 - y1) / 6);
          d = `M${x1},${y1} C${x1 + bulge},${y1} ${x2 + bulge},${y2} ${x2},${y2}`;
        }
        edgesSvg.push(`<path class="${cls}" d="${d}" marker-end="url(#arr-${e.type})"><title>${esc(byId.get(e.from).name)} → ${esc(byId.get(e.to).name)}: ${EDGE[e.type][0]}${e.kind ? ` (${CALL_KIND[e.kind] || e.kind})` : ''}${e.dd ? ` · DD ${esc(e.dd)}` : ''}${e.ops ? ` · ${esc(e.ops)}` : ''}</title></path>`);
      });
      const label = (x) => {
        let nm = x.kind === 'STEP' ? x.name : x.name;
        const max = Math.floor((nodeW - 22) / 7.2);
        if (nm.length > max) nm = `…${nm.slice(nm.length - max + 1)}`;
        return nm;
      };
      const sub = (x) => {
        if (x.title) return x.title;
        if (x.kind === 'STEP') return x.program ? `PGM=${x.program}` : x.proc ? `PROC=${x.proc}` : '';
        if (x.kind === 'DATASET') return x.unbound ? (x.cics ? 'CICS 파일' : 'DD 이름만 앎') : x.temporary ? '임시 데이터셋' : '데이터셋';
        if (x.missing) return '소스 없음';
        return KIND[x.kind][0];
      };
      const cut = (s) => {
        const max = Math.floor((nodeW - 22) / 11.5);
        return s.length > max ? `${s.slice(0, max - 1)}…` : s;
      };
      const nodesSvg = [...xy.entries()].map(([id, p]) => {
        const x = byId.get(id);
        const on = !hi || hi.has(id);
        const st = x.status ? App.statusInfo(x.status) : null;
        return `<g class="gn ${KIND[x.kind][1]}${x.missing ? ' missing' : ''}${id === sel ? ' sel' : ''}${on ? '' : ' dim'}" transform="translate(${p.x},${p.y})" data-id="${esc(id)}" tabindex="0" role="button" aria-pressed="${id === sel}" aria-label="${esc(`${KIND[x.kind][0]} ${x.name}${x.title ? `, ${x.title}` : ''}`)}">
          <rect width="${nodeW}" height="${NODE_H}" rx="6"/><rect class="bar" width="4" height="${NODE_H}" rx="2"/>
          <text class="n1" x="12" y="18">${esc(label(x))}</text>
          <text class="n2" x="12" y="34">${esc(cut(sub(x)))}</text>
          ${st ? `<circle class="st st-${st[0]}" cx="${nodeW - 10}" cy="10" r="4"><title>${st[2]}</title></circle>` : ''}
          <title>${esc(`${KIND[x.kind][0]} ${x.name}${x.title ? ` · ${x.title}` : ''}`)}</title></g>`;
      }).join('');
      const markers = Object.keys(EDGE).map((t) => `<marker id="arr-${t}" viewBox="0 0 8 8" refX="7" refY="4" markerUnits="userSpaceOnUse" markerWidth="8" markerHeight="8" orient="auto-start-reverse"><path class="${EDGE[t][1]}" d="M0,0 L8,4 L0,8 z"/></marker>`).join('');
      const heads = ['Job', '단계', '프로그램', '호출되는 프로그램', '카피북', '데이터셋·테이블'];
      const colHead = cols.map((cl, ci) => {
        const k = byId.get(cl[0]).kind;
        const x = xy.get(cl[0]);
        const label = k === 'JOB' ? heads[0] : k === 'STEP' ? heads[1] : k === 'COPYBOOK' ? heads[4] : ['DATASET', 'TABLE'].includes(k) ? heads[5] : (x && x.c === ci && ci > 0 && cols[ci - 1] && ['PROGRAM', 'UTILITY'].includes(byId.get(cols[ci - 1][0]).kind) ? heads[3] : heads[2]);
        return `<text class="colh" x="${12 + ci * colW + colW / 2}" y="12" text-anchor="middle">${label} ${cl.length}</text>`;
      }).join('');
      svg.innerHTML = `<defs>${markers}</defs>${colHead}<g class="edges">${edgesSvg.join('')}</g><g class="nodes">${nodesSvg}</g>`;
      document.getElementById('gfoot').innerHTML = `<span>노드 ${n(xy.size)}개 · 관계 ${n(edgesSvg.length)}개 표시</span><span>${sel ? '선택한 노드와 이어진 범위만 진하게 표시 · Esc로 해제' : '노드를 누르면 영향 범위를 표시합니다'}</span>`;
      side();
      syncUrl();
    }

    // ── 옆 패널: 선택한 노드 ──────────────────────────────
    function side() {
      const el = document.getElementById('gside');
      if (!sel) {
        el.innerHTML = `<div class="card-head"><h2>선택한 항목</h2></div>
          <div class="card-body side-help">
            <p>지도에서 노드를 누르거나 위 검색창에서 이름을 찾으면, 그 항목이 쓰는 것과 그 항목에 기대는 것이 함께 표시됩니다.</p>
            <dl class="kv">
              <dt>배치 흐름</dt><dd>JCL Job이 어떤 단계에서 어떤 프로그램을 실행하고, 프로그램이 어떤 데이터셋을 읽고 쓰는지 봅니다.</dd>
              <dt>온라인 화면</dt><dd>CICS 화면 프로그램 사이의 이동(XCTL)·호출(LINK)과 CICS 파일·DB2 테이블을 봅니다.</dd>
              <dt>카피북</dt><dd>여러 프로그램이 같이 쓰는 카피북은 자바 전환 때 공통 DTO 후보이고, 바꾸면 함께 봐야 할 범위입니다.</dd>
            </dl>
          </div>`;
        return;
      }
      const x = byId.get(sel);
      const o = out.get(sel) || [];
      const i = inc.get(sel) || [];
      const groupBy = (es, dir) => {
        const m = new Map();
        es.forEach((e) => {
          const key = `${dir}:${e.type}`;
          if (!m.has(key)) m.set(key, []);
          m.get(key).push(e);
        });
        return [...m.entries()];
      };
      const DIR_LABEL = {
        'out:CONTAINS': '포함한 단계', 'out:EXECUTES': '실행하는 프로그램', 'out:CALLS': '부르는 프로그램', 'out:INCLUDES': 'COPY 하는 카피북',
        'out:READS': '읽는 데이터', 'out:WRITES': '쓰는 데이터', 'out:UPDATES': '갱신하는 데이터', 'out:USES': 'DD로 쓰는 데이터셋',
        'in:CONTAINS': '속한 Job', 'in:EXECUTES': '실행하는 단계', 'in:CALLS': '이 프로그램을 부르는 곳', 'in:INCLUDES': '이 카피북을 쓰는 프로그램',
        'in:READS': '읽는 프로그램', 'in:WRITES': '쓰는 프로그램', 'in:UPDATES': '갱신하는 프로그램', 'in:USES': 'DD로 쓰는 단계',
      };
      const chips = (es, dir) => es.map((e) => {
        const t = byId.get(dir === 'out' ? e.to : e.from);
        const note = [e.kind ? CALL_KIND[e.kind] || e.kind : '', e.candidate ? '후보' : '', e.dd ? `DD ${e.dd}` : '', e.ops || '', e.line ? `${e.line}줄` : ''].filter(Boolean).join(' · ');
        return `<li><button type="button" class="chip-link" data-go="${esc(t.id)}"><span class="mono">${esc(t.name)}</span>${t.title ? `<span class="ct">${esc(t.title)}</span>` : ''}</button>${note ? `<span class="cn">${esc(note)}</span>` : ''}</li>`;
      }).join('');
      const groups = [...groupBy(i, 'in'), ...groupBy(o, 'out')];
      const props = [];
      if (x.file) props.push(['소스 파일', x.file]);
      if (x.lines) props.push(['코드 줄', n(x.lines)]);
      if (x.kind === 'PROGRAM' && !x.missing) props.push(['유형', x.online ? (x.sql ? '온라인(CICS) · DB2' : '온라인(CICS)') : x.sql ? '배치 · DB2' : '배치']);
      if (x.status) props.push(['변환 상태', App.statusInfo(x.status)[2]]);
      if (x.description) props.push(['JOB 설명(원문)', x.description]);
      if (x.program) props.push(['실행 프로그램', x.program]);
      if (x.proc) props.push(['프로시저', x.proc]);
      if (x.kind === 'DATASET') props.push(['구분', x.unbound ? (x.cics ? 'CICS 파일 이름(데이터셋 이름은 CSD 정의)' : 'JCL에 연결되지 않은 DD 이름') : x.temporary ? '임시 데이터셋(&&)' : '카탈로그 데이터셋']);
      if (x.missing) props.push(['소스', '이 범위에 소스가 없습니다(외부 모듈·런타임 서비스·다른 저장소)']);
      if (x.kind === 'COPYBOOK') props.push(['파일', x.found ? '카피북 폴더에 있음' : '카피북 폴더에 없음']);
      const w = x.kind === 'PROGRAM' ? a.waves.find((v) => v.program === x.name) : null;
      if (w) props.push(['전환 웨이브', `${w.wave}웨이브`]);
      el.innerHTML = `<div class="card-head"><h2>선택한 항목</h2><button class="icon-btn" type="button" id="unsel" aria-label="선택 해제">${icon('x')}</button></div>
        <div class="card-body side-body">
          <span class="kind-tag ${KIND[x.kind][1]}">${KIND[x.kind][0]}</span>
          <h3 class="mono side-name">${esc(x.name)}</h3>
          ${x.title ? `<p class="side-title">${esc(x.title)}</p>` : ''}
          ${x.summary ? `<p class="side-sum">${esc(x.summary)}</p>` : ''}
          ${x.origin && x.title ? `<p class="side-origin">원문: ${esc(x.origin)}</p>` : ''}
          ${props.length ? `<dl class="kv">${props.map(([k, v]) => `<dt>${k}</dt><dd>${esc(v)}</dd>`).join('')}</dl>` : ''}
          ${x.status ? `<div class="actions" style="margin:10px 0"><a class="btn sm" href="#/programs/${esc(x.name)}">${icon('code')}코드 비교</a></div>` : ''}
          ${groups.map(([k, es]) => `<div class="rel"><h4>${DIR_LABEL[k] || k} <span class="cnt">${n(es.length)}</span></h4><ul>${chips(es, k.split(':')[0])}</ul></div>`).join('')}
        </div>`;
      document.getElementById('unsel').addEventListener('click', () => select(null));
      el.querySelectorAll('[data-go]').forEach((b) => b.addEventListener('click', () => select(b.dataset.go, true)));
    }

    function select(id, scroll) {
      if (id && !visibleSet().has(id)) {
        state.view = 'all'; state.cpy = true; state.util = true; state.ext = true;
        syncControls();
      }
      sel = id;
      state.focus = id;
      draw();
      if (id && scroll) {
        const nd = document.querySelector(`#gsvg [data-id="${CSS.escape(id)}"]`);
        if (nd) {
          nd.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' });
          nd.focus({ preventScroll: true });
        }
      }
    }
    function syncControls() {
      main.querySelectorAll('[data-view]').forEach((b) => b.setAttribute('aria-checked', String(b.dataset.view === state.view)));
      document.getElementById('optCpy').checked = state.cpy;
      document.getElementById('optUtil').checked = state.util;
      document.getElementById('optExt').checked = state.ext;
    }
    function syncUrl() {
      const p = new URLSearchParams();
      if (state.view !== 'batch') p.set('view', state.view);
      if (!state.cpy) p.set('cpy', '0');
      if (state.util) p.set('util', '1');
      if (state.ext) p.set('ext', '1');
      if (sel) p.set('focus', sel);
      const qs = p.toString();
      history.replaceState(null, '', `#/graph${qs ? `?${qs}` : ''}`);
    }

    // ── 분석 표 (셀 하나에 값 하나) ───────────────────────
    const kindOf = (w) => (w.online ? (w.sql ? '온라인 · DB2' : '온라인') : w.sql ? '배치 · DB2' : '배치');
    const goBtn = (id, label) => `<button type="button" class="link-btn" data-go="${esc(id)}">${esc(label)}</button>`;
    document.getElementById('waveTable').innerHTML = `
      <thead><tr><th class="r">웨이브</th><th>프로그램</th><th>업무 기능</th><th>유형</th><th class="r">부르는 프로그램</th><th class="r">부르는 곳</th><th class="r">실행 Job</th><th class="r">카피북</th><th class="r">데이터</th><th class="r">코드 줄</th><th>변환 상태</th></tr></thead>
      <tbody>${a.waves.map((w) => `<tr>
        <td class="r num">${n(w.wave)}</td>
        <td>${goBtn(`pgm:${w.program}`, w.program)}</td>
        <td class="nowrap">${w.title ? esc(w.title) : '<span class="muted">—</span>'}</td>
        <td class="nowrap">${kindOf(w)}</td>
        <td class="r" title="${esc(w.calls.join(', '))}">${n(w.calls.length)}</td>
        <td class="r" title="${esc(w.calledBy.join(', '))}">${n(w.calledBy.length)}</td>
        <td class="r" title="${esc(w.jobs.join(', '))}">${n(w.jobs.length)}</td>
        <td class="r">${n(w.copybooks)}</td>
        <td class="r">${n(w.data)}</td>
        <td class="r">${n(w.lines)}</td>
        <td>${w.status ? App.statusBadge(w.status) : '<span class="muted">콘솔 범위 밖</span>'}</td>
      </tr>`).join('')}</tbody>`;
    document.getElementById('cpyTable').innerHTML = `
      <thead><tr><th>카피북</th><th>설명</th><th class="r">쓰는 프로그램</th><th>구분</th><th>폴더</th></tr></thead>
      <tbody>${a.copybooks.map((cb) => `<tr>
        <td>${goBtn(`cpy:${cb.copybook}`, cb.copybook)}</td>
        <td class="col-desc"><span class="clamp" title="${esc(cb.programs.join(', '))}">${cb.title ? esc(cb.title) : esc(cb.programs.join(', '))}</span></td>
        <td class="r">${n(cb.count)}</td>
        <td class="nowrap">${cb.common ? '<span class="badge warn">공통 모듈</span>' : '<span class="badge mute">업무 전용</span>'}</td>
        <td class="nowrap">${cb.found ? '<span class="muted">있음</span>' : '<span class="badge err">없음</span>'}</td>
      </tr>`).join('')}</tbody>`;
    document.getElementById('groups').innerHTML = a.groups.length ? `<ol class="grp-list">${a.groups.map((gr, gi) => `
      <li><div class="grp-head"><b>묶음 ${gi + 1}</b><span class="muted">프로그램 ${n(gr.programs.length)}개${gr.sharedCopybooks.length ? ` · 함께 쓰는 카피북 ${n(gr.sharedCopybooks.length)}개` : ''}</span></div>
        <div class="chips">${gr.programs.map((p) => `<button type="button" class="chip mono" data-go="pgm:${esc(p)}">${esc(p)}</button>`).join('')}</div>
        ${gr.sharedCopybooks.length ? `<div class="chips sub-chips">${gr.sharedCopybooks.map((cb) => `<button type="button" class="chip mono ghost" data-go="cpy:${esc(cb)}">${esc(cb)}</button>`).join('')}</div>` : ''}
      </li>`).join('')}</ol>` : '<div class="empty sm"><p>묶을 프로그램이 없습니다.</p></div>';
    const chk = {
      dynamic: () => `<thead><tr><th>프로그램</th><th>변수</th><th>방식</th><th class="r">줄</th><th class="r">후보 수</th><th>값으로 찾은 후보</th></tr></thead>
        <tbody>${a.dynamicCalls.length ? a.dynamicCalls.map((d) => `<tr><td>${goBtn(`pgm:${d.program}`, d.program)}</td><td class="mono-sm">${esc(d.variable)}</td><td class="nowrap">${CALL_KIND[d.kind] || esc(d.kind)}</td><td class="r">${n(d.line)}</td><td class="r">${n(d.candidates.length)}</td><td class="col-desc"><span class="clamp mono-sm" title="${esc(d.candidates.join(', '))}">${d.candidates.length ? esc(d.candidates.join(', ')) : '<span class="muted">값을 찾지 못함 · 실행 기록 확인 필요</span>'}</span></td></tr>`).join('') : '<tr><td colspan="6"><div class="empty sm"><p>동적 호출이 없습니다.</p></div></td></tr>'}</tbody>`,
      unresolved: () => `<thead><tr><th>프로그램</th><th>대상</th><th>방식</th><th class="r">줄</th><th>근거</th></tr></thead>
        <tbody>${a.unresolvedCalls.length ? a.unresolvedCalls.map((u) => `<tr><td>${goBtn(`pgm:${u.program}`, u.program)}</td><td class="mono-sm">${esc(u.target)}</td><td class="nowrap">${CALL_KIND[u.kind] || esc(u.kind)}</td><td class="r">${n(u.line)}</td><td class="nowrap">${u.candidate ? '동적 호출 후보' : '소스에 이름이 있음'}</td></tr>`).join('') : '<tr><td colspan="5"><div class="empty sm"><p>모든 호출 대상의 소스가 있습니다.</p></div></td></tr>'}</tbody>`,
      unbound: () => `<thead><tr><th>프로그램</th><th>DD 이름</th><th>입출력</th></tr></thead>
        <tbody>${a.unboundFiles.length ? a.unboundFiles.map((u) => `<tr><td>${goBtn(`pgm:${u.program}`, u.program)}</td><td class="mono-sm">${esc(u.dd)}</td><td>${EDGE[u.type][0]}</td></tr>`).join('') : '<tr><td colspan="3"><div class="empty sm"><p>모든 파일이 JCL DD로 이어집니다.</p></div></td></tr>'}</tbody>`,
    };
    const drawChk = () => {
      main.querySelectorAll('[data-ctab]').forEach((t) => t.setAttribute('aria-selected', String(t.dataset.ctab === state.tab)));
      document.getElementById('chkTable').innerHTML = chk[state.tab]();
    };
    main.querySelectorAll('[data-ctab]').forEach((t) => t.addEventListener('click', () => { state.tab = t.dataset.ctab; drawChk(); }));
    drawChk();

    // ── 이벤트 ────────────────────────────────────────────
    main.querySelector('.graph-analysis').addEventListener('click', (e) => {
      const b = e.target.closest('[data-go]');
      if (!b) return;
      select(b.dataset.go, true);
      document.getElementById('mapTitle').scrollIntoView({ block: 'start', behavior: 'smooth' });
    });
    const svg = document.getElementById('gsvg');
    svg.addEventListener('click', (e) => {
      const nd = e.target.closest('[data-id]');
      select(nd ? (nd.dataset.id === sel ? null : nd.dataset.id) : null);
      if (nd) { const again = svg.querySelector(`[data-id="${CSS.escape(nd.dataset.id)}"]`); if (again) again.focus({ preventScroll: true }); }
    });
    svg.addEventListener('keydown', (e) => {
      const nd = e.target.closest('[data-id]');
      if (nd && (e.key === 'Enter' || e.key === ' ')) {
        e.preventDefault();
        select(nd.dataset.id === sel ? null : nd.dataset.id);
        const again = svg.querySelector(`[data-id="${CSS.escape(nd.dataset.id)}"]`);
        if (again) again.focus({ preventScroll: true });
      }
    });
    main.addEventListener('keydown', (e) => { if (e.key === 'Escape' && sel && !e.target.closest('input')) select(null); });
    main.querySelectorAll('[data-view]').forEach((b) => b.addEventListener('click', () => { state.view = b.dataset.view; syncControls(); draw(); }));
    document.getElementById('optCpy').addEventListener('change', (e) => { state.cpy = e.target.checked; draw(); });
    document.getElementById('optUtil').addEventListener('change', (e) => { state.util = e.target.checked; draw(); });
    document.getElementById('optExt').addEventListener('change', (e) => { state.ext = e.target.checked; draw(); });
    const gq = document.getElementById('gq');
    const find = () => {
      const q = gq.value.trim().toUpperCase();
      if (!q) return;
      const hit = g.nodes.find((x) => x.kind !== 'STEP' && x.name.toUpperCase() === q)
        || g.nodes.find((x) => x.kind !== 'STEP' && (x.name.toUpperCase().includes(q) || (x.title || '').toUpperCase().includes(q)));
      if (hit) select(hit.id, true);
      else App.toast(`‘${gq.value.trim()}’에 맞는 항목이 없습니다`);
    };
    gq.addEventListener('change', find);
    gq.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); find(); } });
    const dl = async (btn, fmt, name) => {
      btn.disabled = true;
      try {
        const r = await App.download(`/api/graph/export?format=${fmt}`, name);
        App.toast(`${r.name}을 내려받았습니다 (${App.bytes(r.size)})`);
      } catch (err) {
        App.toast(err.message);
      } finally {
        btn.disabled = false;
      }
    };
    document.getElementById('exCypher').addEventListener('click', (e) => dl(e.currentTarget, 'cypher', 'paritas-graph.cypher'));
    document.getElementById('exZip').addEventListener('click', (e) => dl(e.currentTarget, 'zip', 'paritas-graph-csv.zip'));
    let rt = 0;
    const onResize = () => { clearTimeout(rt); rt = setTimeout(() => { if (document.getElementById('gsvg')) draw(); }, 150); };
    window.addEventListener('resize', onResize);
    window.addEventListener('hashchange', () => window.removeEventListener('resize', onResize), { once: true });
    draw();
    if (sel) select(sel, true);
  };
})();
