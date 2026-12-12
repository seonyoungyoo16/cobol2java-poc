// Java 지도 화면 시안. 표 데이터는 out/java-map 의 지도 파일에서 뽑은 실제 값.
// 상태 보기: 주소 뒤에 ?state=empty (지도 없음) · ?state=error (만들기 실패)
(() => {
  const MAP = 'http://localhost:8796/';
  const ROWS = window.JM_ROWS;
  const $ = (id) => document.getElementById(id);
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  const icon = (n) => `<svg class="i" aria-hidden="true"><use href="#i-${n}"></use></svg>`;
  let filter = 'all';
  let current = null;
  let builtAt = '2026-12-12 19:22';

  const badge = (r) => r.status === '불일치 기록 있음'
    ? `<span class="badge err">${icon('x')}불일치 기록</span>`
    : r.status === '원본 대조됨' ? `<span class="badge ok">${icon('check')}원본 대조됨</span>`
    : `<span class="badge mute">대조 전</span>`;
  const evidence = (r) => r.total
    ? `${r.via ? `${r.via} 실행으로 ` : ''}대조 ${r.total}건 중 ${r.ok}건 일치${r.bad ? ` · <span class="jm-bad">불일치 ${esc(r.bad)}</span>` : ''}`
    : '정답 기록과 자동 테스트로 대조';

  function counts() {
    const ok = ROWS.filter((r) => r.status === '원본 대조됨').length;
    const bad = ROWS.filter((r) => r.status === '불일치 기록 있음').length;
    $('qAll').textContent = ROWS.length; $('qOk').textContent = ok; $('qBad').textContent = bad;
    $('tAll').textContent = ROWS.length; $('tOk').textContent = ok; $('tBad').textContent = bad;
  }

  function renderList() {
    const rows = ROWS.filter((r) => filter === 'all' || (filter === 'ok' ? r.status === '원본 대조됨' : r.status === '불일치 기록 있음'));
    $('list').innerHTML = rows.map((r) => `
      <li class="jm-row" tabindex="0" data-file="${esc(r.file)}" aria-current="${current === r.file}">
        <span class="jm-name">${esc(r.name)}<span class="mono">${esc(r.prog)}</span></span>
        ${badge(r)}
        <span class="jm-desc">${esc(r.desc)}</span>
        <span class="jm-meta"><span>${evidence(r)}</span><span>문단 ${r.paras}개</span>${r.at ? `<span>최근 ${esc(r.at)}</span>` : ''}</span>
        <span class="jm-actions">
          <a class="btn sm" href="#/programs/${esc(r.prog)}">${icon('code')}코드 비교</a>
          <a class="btn sm" href="#/runs?prog=${esc(r.prog)}">${icon('shield')}검증 기록</a>
        </span>
      </li>`).join('') || `<li class="empty"><h3>해당하는 프로그램이 없습니다</h3></li>`;
    $('listFoot').textContent = `${rows.length}개 표시 / 전체 ${ROWS.length}개`;
  }

  function show(file) {
    current = file;
    const r = ROWS.find((x) => x.file === file);
    $('frame').src = `${MAP}#v=n%3A${r.node}&s=f%3A${encodeURIComponent(file)}`;
    $('mapTitle').innerHTML = `${esc(r.name)} <span class="hint mono">${esc(r.cls)}</span>`;
    renderList();
    // 목록이 지도 아래에 있는 폭에서는 지도로 올려 준다
    if (window.innerWidth < 1700) document.querySelector('.jm-map').scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'start' });
  }

  $('list').addEventListener('click', (e) => {
    if (e.target.closest('a')) return;
    const li = e.target.closest('.jm-row'); if (li) show(li.dataset.file);
  });
  $('list').addEventListener('keydown', (e) => {
    const li = e.target.closest('.jm-row');
    if (li && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); show(li.dataset.file); }
  });
  document.querySelectorAll('[data-filter]').forEach((b) => b.addEventListener('click', () => {
    filter = b.dataset.filter;
    document.querySelectorAll('[data-filter]').forEach((x) => x.setAttribute('aria-selected', String(x === b)));
    document.querySelectorAll('.q[data-q]').forEach((x) => x.setAttribute('aria-pressed', String(x.dataset.q === filter)));
    renderList();
  }));
  document.querySelectorAll('.q[data-q]').forEach((q) => q.addEventListener('click', () => {
    document.querySelector(`[data-filter="${q.dataset.q}"]`).click();
  }));
  $('allBtn').addEventListener('click', () => {
    current = null; $('frame').src = MAP; $('mapTitle').innerHTML = '전체 지도'; renderList();
  });
  $('openBtn').addEventListener('click', () => window.open($('frame').src || MAP, '_blank', 'noopener'));

  const STEPS = ['변환본 12개 다시 만들기', '데이터셋 명세 읽기', '동등성 기록 붙이기', '지도 빌드', '지도 점검'];
  function overlay(html) { $('overlay').innerHTML = html; $('overlay').hidden = !html; }
  function building(step) {
    overlay(`<div class="empty" role="status" aria-live="polite">${icon('refresh')}<h3>지도를 만드는 중입니다</h3>
      <p>변환본과 동등성 기록으로 지도를 다시 그립니다. 1분 안팎 걸립니다.</p>
      <ol class="jm-steps">${STEPS.map((s, i) => `<li class="${i < step ? 'done' : i === step ? 'now' : ''}">${s}</li>`).join('')}</ol></div>`);
  }
  $('rebuildBtn').addEventListener('click', () => {
    const btn = $('rebuildBtn'); btn.disabled = true;
    let i = 0; building(0);
    const t = setInterval(() => {
      i += 1;
      if (i < STEPS.length) { building(i); return; }
      clearInterval(t); btn.disabled = false; overlay('');
      builtAt = '2026-12-12 19:41'; $('builtAt').textContent = builtAt;
      $('frame').src = $('frame').src;
      toast('지도를 새로 만들었습니다. 변환본 12개, 데이터셋 25개');
    }, 700);
  });

  function toast(msg) {
    const el = document.createElement('div'); el.className = 'toast'; el.textContent = msg;
    $('toasts').appendChild(el); setTimeout(() => el.remove(), 3200);
  }

  const state = new URLSearchParams(location.search).get('state');
  if (state === 'empty') {
    overlay(`<div class="empty">${icon('map')}<h3>아직 만든 지도가 없습니다</h3>
      <p>지도를 만들면 변환된 프로그램과 데이터셋, 런타임의 관계를 한눈에 볼 수 있습니다.</p>
      <button class="btn primary" type="button" onclick="document.getElementById('rebuildBtn').click()">${icon('refresh')}지도 만들기</button></div>`);
    $('builtAt').textContent = '—';
  } else if (state === 'error') {
    overlay(`<div class="empty" role="alert">${icon('alert')}<h3>지도를 만들지 못했습니다</h3>
      <p>이름표에 없는 데이터셋 <b class="mono">USRSEC</b>가 있습니다. 이름표 파일(harness/java-map/labels.json)에 이름과 설명을 넣은 뒤 다시 만드세요. 이전 지도는 그대로 남아 있습니다.</p>
      <button class="btn" type="button" onclick="document.getElementById('overlay').hidden=true">이전 지도 보기</button></div>`);
  }

  $('frame').src = MAP;
  counts(); renderList();
})();
