/* NIST 회귀: 공인 COBOL85 검증 묶음(NIST CCVS85)을 원본 COBOL(GnuCOBOL)과 변환 Java 로 실행해 모듈별로 센 지표 (scripts/nist.sh) */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  const VERDICT = {
    REJECTED: ['warn', '변환 거부'],
    COMPILE_FAIL: ['err', 'Java 컴파일 실패'],
    MISMATCH: ['err', '결과 다름'],
    SAME: ['ok', '같음'],
    EXCLUDED: ['mute', '원본 제외'],
  };
  const ROLE = { MAIN: '실행 단위', STEP: '이어지는 단계', SUB: '피호출 프로그램' };
  const verdictBadge = (v) => { const x = VERDICT[v] || ['mute', v]; return `<span class="badge ${x[0]}">${esc(x[1])}</span>`; };
  const pct = (v) => (v === null || v === undefined ? '—' : `${v}%`);
  const nist = (x) => (x ? `${n(x.passed)}/${n(x.tests)}` : '—');

  App.views.nist = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(6);
    const d = await App.api('/api/nist');
    if (!alive()) return;
    const head = `
      <div class="crumbs"><a href="#/">인벤토리</a><span>/</span><span>NIST 회귀</span></div>
      <div class="page-head">
        <div><h1>NIST 회귀</h1>
          <p class="page-sub">공인 COBOL85 검증 묶음(NIST CCVS85)의 프로그램을 원본 COBOL과 변환된 Java로 같이 실행해 결과를 비교한 지표입니다. 변환기를 고칠 때마다 다시 돌려 떨어진 곳이 없는지 봅니다.</p></div>
      </div>`;
    if (!d.available) {
      main.innerHTML = `${head}
        <section class="card"><div class="empty">${icon('list')}<h3>아직 실행한 기록이 없습니다</h3>
          <p>검증 묶음 파일(vendor/nist/newcob.val.tar.gz)을 반입한 뒤 아래 명령으로 실행합니다.</p>${App.cmd(d.command)}</div></section>`;
      return;
    }
    const t = d.total;
    const base = t.programs - t.excluded;
    const mod = query.module || '';
    // 처음에는 조용한 오변환 후보(결과 다름·컴파일 실패)만, 모듈을 고르면 그 모듈의 거부까지 보인다
    const progs = mod ? d.programs.filter((p) => p.module === mod) : d.programs.filter((p) => p.verdict !== 'REJECTED');
    const reasons = d.rejectReasons.slice(0, 12);
    main.innerHTML = `${head}
      <div class="queue nist-queue">
        <div class="q ok" style="cursor:default"><span class="q-label">${icon('check')}같음</span><span class="q-value">${n(t.same)}<small>/ ${n(base)}개</small></span><span class="q-foot">인쇄 결과·종료 코드까지 바이트 단위로 같음</span></div>
        <div class="q ${t.mismatch + t.compileFail ? 'err' : ''}" style="cursor:default"><span class="q-label">${icon('x')}결과 다름·컴파일 실패</span><span class="q-value">${n(t.mismatch + t.compileFail)}<small>개</small></span><span class="q-foot">변환했지만 원본과 다르게 동작</span></div>
        <div class="q" style="cursor:default"><span class="q-label">${icon('stop')}변환 거부</span><span class="q-value">${n(t.rejected)}<small>개</small></span><span class="q-foot">미지원 구문을 진단하고 Java를 만들지 않음</span></div>
        <div class="q" style="cursor:default"><span class="q-label">${icon('filter')}원본 제외</span><span class="q-value">${n(t.excluded)}<small>개</small></span><span class="q-foot">GnuCOBOL이 컴파일하지 못해 분모에서 뺌</span></div>
      </div>
      <p class="sub nist-meta">${esc(d.suite.name)} · 프로그램 ${n(d.suite.programs)}개 · 묶음 SHA-256 <span class="mono" title="${esc(d.suite.sha256)}">${esc(String(d.suite.sha256).slice(0, 12))}</span> · 커밋 <span class="mono">${esc(d.commit || '—')}</span> · 실행 ${App.time(d.generatedAt)}</p>
      <div class="nist-grid">
        <section class="card">
          <div class="card-head"><h2>모듈별 결과</h2></div>
          <div class="table-wrap"><table class="t">
            <thead><tr><th>모듈</th><th>기능</th><th class="r">대상</th><th class="r hide-sm">원본 제외</th><th class="r">변환 거부</th><th class="r hide-sm">컴파일 실패</th><th class="r">결과 다름</th><th class="r">같음</th><th class="r">같음 비율</th></tr></thead>
            <tbody>${d.modules.map((m) => `
              <tr ${mod === m.module ? 'class="sel"' : ''}>
                <td class="nowrap"><a class="prog" href="#/nist?module=${esc(m.module)}">${esc(m.module)}</a></td>
                <td class="ell" title="${esc(m.name)}">${esc(m.name)}</td>
                <td class="r num">${n(m.programs)}</td>
                <td class="r num hide-sm">${n(m.excluded)}</td>
                <td class="r num">${n(m.rejected)}</td>
                <td class="r num hide-sm">${n(m.compileFail)}</td>
                <td class="r num">${n(m.mismatch)}</td>
                <td class="r num">${n(m.same)}</td>
                <td class="r num">${pct(m.samePct)}</td>
              </tr>`).join('')}</tbody>
          </table></div>
        </section>
        <section class="card">
          <div class="card-head"><h2>거부 사유</h2><span class="sub">많은 순 ${n(reasons.length)}가지</span></div>
          ${reasons.length ? `<div class="table-wrap"><table class="t">
            <thead><tr><th>변환기 진단</th><th class="r">프로그램</th></tr></thead>
            <tbody>${reasons.map((r) => `<tr><td class="mono nist-reason">${esc(r.category)}</td><td class="r num">${n(r.programs)}</td></tr>`).join('')}</tbody>
          </table></div>` : '<div class="empty"><p>거부된 프로그램이 없습니다.</p></div>'}
        </section>
      </div>
      <section class="card">
        <div class="card-head"><h2>${mod ? '거부·다름 프로그램' : '결과 다름·컴파일 실패 프로그램'}</h2>
          ${mod ? `<span class="chip">모듈: <b class="mono" style="margin:0 4px">${esc(mod)}</b><a href="#/nist" aria-label="모듈 필터 해제" style="display:inline-flex;color:var(--text-3)">${icon('x')}</a></span>` : ''}
          <span class="sub">${n(progs.length)}개</span>
        </div>
        ${progs.length ? `<div class="table-wrap"><table class="t">
          <thead><tr><th>프로그램</th><th>모듈</th><th class="hide-sm">구분</th><th>판정</th><th class="r hide-sm">NIST 판정(원본)</th><th class="r hide-sm">NIST 판정(변환본)</th><th>사유</th></tr></thead>
          <tbody>${progs.map((p) => `
            <tr>
              <td class="nowrap mono">${esc(p.program)}</td>
              <td class="nowrap mono">${esc(p.module)}</td>
              <td class="hide-sm nowrap">${esc(ROLE[p.role] || p.role)}</td>
              <td class="nowrap">${verdictBadge(p.verdict)}</td>
              <td class="r num hide-sm">${nist(p.cobolNist)}</td>
              <td class="r num hide-sm">${nist(p.javaNist)}</td>
              <td class="mono ell nist-reason" title="${esc(p.reason || '')}">${esc(p.reason || '—')}</td>
            </tr>`).join('')}</tbody>
        </table></div>` : `<div class="empty"><p>${mod ? '이 모듈에는 거부되거나 결과가 다른 프로그램이 없습니다.' : '원본과 다르게 동작한 프로그램이 없습니다. 거부된 프로그램은 모듈별 결과에서 모듈을 고르면 봅니다.'}</p></div>`}
      </section>
      <section class="card"><div class="card-body">
        <p class="sub" style="margin:0 0 8px">다시 실행 (모듈을 지정하면 그 모듈만):</p>${App.cmd('scripts/nist.sh')}
      </div></section>`;
  };
})();
