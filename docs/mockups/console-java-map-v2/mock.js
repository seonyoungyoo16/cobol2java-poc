/* Java 지도 v2 시안: 목록에서 고르면 그 프로그램 한 장(데이터 흐름·원본 대조·문단). 전체 지도는 버튼으로 */
(function () {
  'use strict';
  const J = window.JM;
  const MAP = 'http://localhost:8796/';
  const $ = (id) => document.getElementById(id);
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const icon = (n) => `<svg class="i" aria-hidden="true"><use href="#i-${n}"></use></svg>`;
  const ST = { '원본 대조됨': ['ok', '원본 대조됨', 'ok'], '불일치 기록 있음': ['err', '원본과 다름', 'bad'], '대조 전': ['mute', '대조 전', 'none'] };
  const st = (p) => ST[p.status] || ST['대조 전'];
  const P = Object.fromEntries(J.programs.map((p) => [p.prog, p]));
  const GROUPS = ['카드 배치', '이자 배치', '인증'];
  const narrow = () => matchMedia('(max-width: 1023px)').matches;

  const bad = J.programs.filter((p) => st(p)[2] === 'bad');
  let filter = 'all';
  let q = '';
  let cur = (bad[0] || J.programs[0]).prog;
  let openDs = null;

  // ---------- 한 줄 요약 ----------
  function strip() {
    const c = J.counts;
    const t = new Date(J.builtAt);
    const hhmm = `${String(t.getHours()).padStart(2, '0')}:${String(t.getMinutes()).padStart(2, '0')}`;
    $('strip').innerHTML = `
      <span class="stat"><b>${c.programs}</b>개 프로그램</span>
      <span class="stat ok"><b>${c.ok}</b>개 원본 대조됨</span>
      ${c.bad ? `<button class="stat" type="button" id="badBtn" title="원본과 다른 결과가 기록된 프로그램만 보기"><b>${c.bad}</b>개 원본과 다름 · 먼저 확인</button>` : ''}
      <span class="stat"><b>${c.datasets}</b>개 데이터셋</span>
      <span class="sp"></span>
      <span class="built">${t.getFullYear()}-${String(t.getMonth() + 1).padStart(2, '0')}-${String(t.getDate()).padStart(2, '0')} ${hhmm} 기준</span>
      <button class="linkbtn" type="button" id="rebuildBtn">다시 만들기</button>`;
    const b = $('badBtn');
    if (b) b.addEventListener('click', () => { setFilter('bad'); select(bad[0].prog); });
    $('rebuildBtn').addEventListener('click', rebuild);
  }

  // ---------- 목록 ----------
  function seg() {
    const c = J.counts;
    const items = [['all', '전체', c.programs, ''], ['bad', '원본과 다름', c.bad, c.bad ? 'err' : ''], ['ok', '대조됨', c.ok, '']];
    $('seg').innerHTML = items.map(([k, l, n, cls]) => `<button type="button" role="tab" data-f="${k}" aria-selected="${filter === k}">${l}<span class="n ${cls}">${n}</span></button>`).join('');
    $('seg').querySelectorAll('button').forEach((b) => b.addEventListener('click', () => setFilter(b.dataset.f)));
  }
  function match(p) {
    if (filter !== 'all' && st(p)[2] !== filter) return false;
    if (!q) return true;
    const hay = [p.name, p.prog, p.cls, ...p.io.map((x) => `${x.dd} ${J.datasets[x.dd].name}`)].join(' ').toLowerCase();
    return hay.includes(q);
  }
  function rows() {
    let html = '';
    for (const g of GROUPS) {
      const ps = J.programs.filter((p) => p.group === g && match(p)).sort((a, b) => (st(a)[2] === 'bad' ? 0 : 1) - (st(b)[2] === 'bad' ? 0 : 1));
      if (!ps.length) continue;
      html += `<h3 class="jm2-group"><span>${g}</span><span>${ps.length}</span></h3>`;
      html += ps.map((p) => `<button class="jm2-row" type="button" data-p="${p.prog}" aria-current="${p.prog === cur}">
        <span class="dot ${st(p)[0]}" title="${st(p)[1]}"></span><span class="nm">${esc(p.name)}</span><span class="pg">${p.prog}</span></button>`).join('');
    }
    $('rows').innerHTML = html || `<p class="jm2-empty">찾는 프로그램이 없습니다.<br><button class="btn sm" type="button" id="clearQ" style="margin-top:8px">조건 지우기</button></p>`;
    $('rows').querySelectorAll('.jm2-row').forEach((b) => b.addEventListener('click', () => select(b.dataset.p, true)));
    const c = $('clearQ');
    if (c) c.addEventListener('click', () => { q = ''; $('q').value = ''; setFilter('all'); });
  }
  function setFilter(f) { filter = f; seg(); rows(); }

  // ---------- 상세 ----------
  const MODE = { '읽기': ['in', '읽기'], '쓰기': ['out', '쓰기'], '덧붙여 쓰기': ['out', '덧붙임'], '읽고 고침': ['out', '고침'] };
  const dsBtn = (x) => {
    const d = J.datasets[x.dd];
    const [, short] = MODE[x.mode];
    return `<button class="ds" type="button" data-ds="${x.dd}" aria-expanded="${openDs === x.dd}">
      <span class="nm">${esc(d.name)}</span><span class="dd">${x.dd}</span><span class="md ${x.mode === '읽고 고침' ? 'upd' : ''}">${short}</span></button>`;
  };
  function runsOf(p) { return p.runs.length ? p.runs : p.viaRuns; }

  function detail() {
    const p = P[cur];
    const [cls, label] = st(p);
    const ins = p.io.filter((x) => MODE[x.mode][0] === 'in');
    const outs = p.io.filter((x) => MODE[x.mode][0] === 'out');
    const runs = runsOf(p);
    const diffs = runs.filter((r) => !r.same);
    const callers = p.callers.map((c) => (P[c] ? `<button class="chip" type="button" data-go="${c}">${esc(P[c].name)} <span class="pg">${c}</span></button>` : `<span class="chip ext">${esc(c)}</span>`)).join('');
    const calls = p.calls.map((c) => (P[c] ? `<button class="chip" type="button" data-go="${c}">${esc(P[c].name)} <span class="pg">${c}</span></button>` : `<span class="chip ext">${esc(c)} · 변환 안 됨</span>`)).join('');
    const d = openDs && J.datasets[openDs];

    const diffBox = diffs.map((r) => `<div class="jm2-diff" role="note">
        <div class="t">${icon('alert')}<span>입력 <span class="mono">${esc(r.dataset)}</span>으로 돌렸을 때 원본과 결과가 다릅니다</span></div>
        ${r.diff ? `<div class="where">${esc(r.diff.file)} · ${r.diff.record}번째 줄에서 처음 달라짐</div>
        <dl class="jm2-cmp"><dt>원본</dt><dd>${esc(r.diff.cobol)}</dd><dt>변환본</dt><dd>${esc(r.diff.java)}</dd></dl>
        <div class="foot"><span>같은 파일 ${r.diff.same.length}개: ${r.diff.same.map(esc).join(', ')}</span><a class="btn sm" href="#/runs?program=${p.prog}">${icon('shield')}검증 기록에서 보기</a></div>` : ''}
      </div>`).join('');

    $('detail').innerHTML = `
      <div class="jm2-dhead">
        <div class="backrow"><button class="btn sm" type="button" id="backBtn">${icon('back')}목록</button></div>
        <div class="jm2-dtitle">
          <h2>${esc(p.name)} <span class="badge ${cls}">${icon(cls === 'ok' ? 'check' : cls === 'err' ? 'x' : 'shield')}${label}</span></h2>
          <div class="cls"><span>${p.prog}.cbl</span>${icon('arrow')}<span>${esc(p.cls)}</span></div>
          <p>${esc(p.desc)}</p>
        </div>
        <div class="actions">
          <a class="btn" href="#/programs/${p.prog}">${icon('code')}코드 비교</a>
          <button class="btn" type="button" id="mapBtn">${icon('map')}지도에서 보기</button>
        </div>
      </div>
      <div class="jm2-body">
        <div class="col-a">
          ${diffs.length ? `<div class="jm2-sec">${diffBox}</div>` : ''}
          <div class="jm2-sec">
            <h3>데이터 흐름 <small>데이터셋을 누르면 같은 데이터를 쓰는 다른 프로그램이 보입니다</small></h3>
            <div class="flow">
              <div class="flow-col"><span class="lab">읽는 데이터 ${ins.length}</span>${ins.map(dsBtn).join('') || '<div class="flow-none">없음</div>'}</div>
              <div class="flow-arrow">${icon('arrow')}</div>
              <div class="prog-box"><b>${esc(p.name)}</b><span class="pg">${p.prog}</span></div>
              <div class="flow-arrow">${icon('arrow')}</div>
              <div class="flow-col"><span class="lab">쓰는 데이터 ${outs.length}</span>${outs.map(dsBtn).join('') || '<div class="flow-none">없음</div>'}</div>
            </div>
            ${callers || calls ? `<div class="calls">${callers ? `<span>부르는 곳</span>${callers}` : ''}${calls ? `<span>부르는 대상</span>${calls}` : ''}</div>` : ''}
            ${d ? `<div class="ds-more">
              <div class="t"><b>${esc(d.name)} <span class="mono">${d.dd}</span></b><span class="badge mute">${esc(d.org)}</span></div>
              <p>${esc(d.summary)}</p>
              <div class="who">${d.users.filter((u) => u.prog !== p.prog).map((u) => `<button class="chip" type="button" data-go="${u.prog}">${esc(P[u.prog].name)} <span class="pg">${u.prog} · ${u.mode}</span></button>`).join('') || '<span class="hint">이 데이터를 쓰는 다른 변환 프로그램은 없습니다.</span>'}</div>
            </div>` : ''}
          </div>
        </div>
        <div class="col-b">
          <div class="jm2-sec">
            <h3>원본 대조 <small>같은 입력으로 원본 COBOL과 변환 Java를 돌려 결과 파일을 바이트 단위로 비교</small></h3>
            ${p.via ? `<p class="via">이 프로그램을 부르는 ${p.via}의 실행으로 함께 확인했습니다.</p>` : ''}
            ${runs.length ? `<table class="mini"><thead><tr><th>입력</th><th>결과</th><th class="num">날짜</th></tr></thead><tbody>
              ${runs.map((r) => `<tr><td class="mono">${esc(r.dataset)}</td><td><span class="badge ${r.same ? 'ok' : 'err'}">${r.same ? '같음' : '다름'}</span></td><td class="num">${r.at}</td></tr>`).join('')}
            </tbody></table>` : '<p class="hint">원본과 대조한 기록이 없습니다.</p>'}
          </div>
          <div class="jm2-sec">
            <details class="paras"><summary>${icon('right')}문단 → 메서드 <small>${p.paras.length}개 · 원본 문단이 Java 메서드 하나씩으로</small></summary>
              <table class="mini"><thead><tr><th>원본 문단</th><th class="num">원본 행</th><th>Java 메서드</th></tr></thead><tbody>
              ${p.paras.map((x) => `<tr><td class="mono">${esc(x.para)}</td><td class="num">${x.line}</td><td class="mono">${esc(x.method)}()</td></tr>`).join('')}
              </tbody></table></details>
          </div>
        </div>
      </div>`;
    $('detail').querySelectorAll('.ds').forEach((b) => b.addEventListener('click', () => { openDs = openDs === b.dataset.ds ? null : b.dataset.ds; detail(); }));
    $('detail').querySelectorAll('[data-go]').forEach((b) => b.addEventListener('click', () => select(b.dataset.go, true)));
    $('mapBtn').addEventListener('click', () => full(p));
    $('backBtn').addEventListener('click', () => { $('jm2').dataset.view = 'list'; const r = document.querySelector(`.jm2-row[data-p="${cur}"]`); if (r) r.focus(); });
  }

  function select(prog, fromUser) {
    if (cur !== prog) openDs = null;
    cur = prog;
    if (!match(P[prog])) { filter = 'all'; seg(); }
    rows();
    detail();
    if (narrow() && fromUser) {
      $('jm2').dataset.view = 'detail';
      const bar = document.querySelector('.topbar');
      scrollTo({ top: $('jm2').getBoundingClientRect().top + scrollY - (bar ? bar.offsetHeight : 0) - 12 });
      $('backBtn').focus();
    }
  }

  // ---------- 전체 지도 ----------
  function full(p) {
    const src = p ? `${MAP}#v=n%3A${p.node}&s=f%3A${encodeURIComponent(p.file)}` : MAP;
    $('fullFrame').src = src;
    $('fullNew').href = src;
    $('fullHint').textContent = p ? `${p.name} (${p.prog})` : '프로그램·데이터셋·런타임 전체';
    $('full').hidden = false;
    $('fullClose').focus();
  }
  function closeFull() { $('full').hidden = true; $('fullFrame').src = 'about:blank'; ($('mapBtn') || $('fullBtn')).focus(); }
  $('fullBtn').addEventListener('click', () => full(null));
  $('fullClose').addEventListener('click', closeFull);
  addEventListener('keydown', (e) => { if (e.key === 'Escape' && !$('full').hidden) closeFull(); });

  // ---------- 다시 만들기 (시안: 진행만 흉내) ----------
  function rebuild() {
    const b = $('rebuildBtn');
    const steps = ['변환본 다시 만들기', '서버·화면·런타임 모으기', '동등성 기록 붙이기', '지도 빌드', '지도 점검'];
    let i = 0;
    b.disabled = true;
    const tick = () => {
      if (i < steps.length) { b.textContent = `만드는 중 ${i + 1}/5 · ${steps[i]}`; i++; setTimeout(tick, 700); return; }
      J.builtAt = new Date().toISOString();
      strip();
      const t = document.createElement('div');
      t.className = 'toast';
      t.textContent = `지도를 새로 만들었습니다. 변환본 ${J.counts.programs}개, 데이터셋 ${J.counts.datasets}개`;
      $('toasts').appendChild(t);
      setTimeout(() => t.remove(), 3500);
    };
    tick();
  }

  $('q').addEventListener('input', (e) => { q = e.target.value.trim().toLowerCase(); rows(); });
  $('rows').addEventListener('keydown', (e) => {
    if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
    const all = [...$('rows').querySelectorAll('.jm2-row')];
    const i = all.indexOf(document.activeElement);
    if (i < 0) return;
    e.preventDefault();
    const n = all[Math.max(0, Math.min(all.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1)))];
    n.focus();
    select(n.dataset.p, false);
    n.focus();
  });
  $('jm2').dataset.view = 'list';
  strip(); seg(); rows(); detail();
})();
