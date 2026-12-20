/* 동등성 검증: 실행 목록 + 상세(증명 카드, 파일 구성, 레코드 나란히 보기) */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  const artifactLabel = (f, recLen) => {
    if (f === 'SYSOUT.txt') return '화면 출력 (SYSOUT)';
    if (f === 'rc.txt') return '종료 코드';
    const dd = f.replace(/\.dat$/, '');
    return recLen ? `출력 파일 ${dd} · ${n(recLen)}바이트 레코드` : `출력 파일 ${dd}`;
  };
  const rerun = (r) => r.driver
    ? `./scripts/verify-call.sh ${r.driver} ${r.program} ${r.dataset} ${r.inputDir || ''}`.trim()
    : `${r.missing ? `MISSING=${r.missing} ` : ''}./scripts/verify.sh ${r.program} ${r.dataset} ${r.inputDir || '<입력 폴더>'}`;
  const javaClass = (id) => id.charAt(0) + id.slice(1).toLowerCase().replace(/[-_]/g, '');
  const driverName = (path) => path.split('/').pop().replace(/\.[^.]*$/, '').toUpperCase();
  // 증거 스냅샷 상태 (RunEvidence): 판정이 기대는 원본·데이터·런타임이 지금도 같은가
  const EVIDENCE = {
    fresh: { cls: 'ok', label: '유효', tip: '원본·카피북·데이터셋·런타임이 실행 때와 같습니다' },
    stale: { cls: 'warn', label: '다시 확인 필요', tip: '실행 뒤 원본·카피북·데이터셋이나 c2j 런타임이 바뀌었습니다' },
    tampered: { cls: 'err', label: '기록 변경됨', tip: '실행 기록이나 증거 파일이 실행 뒤에 바뀌었습니다' },
    none: { cls: 'mute', label: '스냅샷 없음', tip: '증거 스냅샷을 남기기 전 형식의 실행입니다. 다시 실행하면 생깁니다' },
  };
  // 실행 판정 (Compare.Verdict): SAME 모두 같음 · INTENDED 다른 곳이 모두 문서화된 규칙으로 설명됨 · DIFF 설명되지 않는 차이
  App.verdict = (r) => r.verdict || (r.allSame ? 'SAME' : 'DIFF');
  const VERDICT = {
    SAME: { cls: 'ok', ic: 'check', label: '통과' },
    INTENDED: { cls: 'intended', ic: 'equal', label: '의도한 차이' },
    DIFF: { cls: 'err', ic: 'x', label: '불일치' },
  };
  App.verdictBadge = (r, labels) => {
    const v = VERDICT[App.verdict(r)];
    const label = (labels && labels[App.verdict(r)]) || v.label;
    return `<span class="badge ${v.cls}"${App.verdict(r) === 'INTENDED' ? ' title="다른 곳이 모두 문서화된 의도한 차이 규칙으로 설명됩니다"' : ''}>${icon(v.ic)}${esc(label)}</span>`;
  };
  App.evidenceBadge = (state) => { const e = EVIDENCE[state] || EVIDENCE.none; return `<span class="badge ${e.cls}" title="${esc(e.tip)}">${esc(e.label)}</span>`; };

  // ---------------------------------------------------------------- 목록
  App.views.runs = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(6);
    const [runs, ap] = await Promise.all([App.api('/api/runs'), App.api('/api/approvals')]);
    if (!alive()) return;
    const amap = Object.fromEntries(ap.items.map((x) => [x.id, x]));
    const prog = query.program || '';
    const list = prog ? runs.filter((r) => r.program === prog || (r.subprograms || []).includes(prog)) : runs;
    const pass = runs.filter((r) => App.verdict(r) === 'SAME').length;
    const intended = runs.filter((r) => App.verdict(r) === 'INTENDED').length;
    const bad = runs.length - pass - intended;
    const programs = new Set(runs.map((r) => r.program)).size;
    main.innerHTML = `
      <div class="crumbs"><a href="#/">인벤토리</a><span>/</span><span>동등성 검증</span></div>
      <div class="page-head">
        <div><h1>동등성 검증</h1>
          <p class="page-sub">같은 입력으로 원본 COBOL과 변환된 Java를 실행해 산출물을 바이트 단위로 비교한 기록입니다.</p></div>
      </div>
      ${runs.length ? `
      <div class="queue">
        <div class="q ok" style="cursor:default"><span class="q-label">${icon('check')}통과</span><span class="q-value">${n(pass)}<small>/ ${n(runs.length)}회</small></span><span class="q-foot">모든 산출물이 원본과 같음</span></div>
        <div class="q ${intended ? 'intended' : ''}" style="cursor:default"><span class="q-label">${icon('equal')}의도한 차이</span><span class="q-value">${n(intended)}<small>회</small></span><span class="q-foot">다른 곳이 모두 문서화된 규칙으로 설명됨</span></div>
        <div class="q ${bad ? 'err' : ''}" style="cursor:default"><span class="q-label">${icon('x')}불일치</span><span class="q-value">${n(bad)}<small>회</small></span><span class="q-foot">설명되지 않는 차이가 있음</span></div>
        <div class="q" style="cursor:default"><span class="q-label">${icon('code')}검증한 프로그램</span><span class="q-value">${n(programs)}<small>개</small></span><span class="q-foot">데이터셋 ${n(new Set(runs.map((r) => r.dataset)).size)}종</span></div>
      </div>` : ''}
      <section class="card">
        <div class="card-head"><h2>실행 기록</h2>
          ${prog ? `<span class="chip">프로그램: <b class="mono" style="margin:0 4px">${esc(prog)}</b><a href="#/runs" aria-label="프로그램 필터 해제" style="display:inline-flex;color:var(--text-3)">${icon('x')}</a></span>` : ''}
        </div>
        ${list.length ? `
        <div class="table-wrap"><table class="t">
          <thead><tr><th>프로그램</th><th class="hide-sm">CALL 대상</th><th>데이터셋</th><th class="hide-lg">데이터셋 설명</th><th>판정</th><th class="hide-sm">증거</th><th class="r hide-sm">일치 산출물</th><th class="hide-lg">컴파일 옵션</th><th class="hide-lg">산출물 파일</th><th class="r hide-sm">비교 레코드</th><th class="hide-sm">승인 상태</th><th class="hide-sm">실행 시각</th><th><span class="vh">상세</span></th></tr></thead>
          <tbody>${list.map((r) => { const subs = (r.subprograms || []).join(' · '); const note = App.datasetNote(r.dataset); const names = r.artifactNames.join(' · '); return `
            <tr>
              <td class="nowrap"><a class="prog" href="#/runs/${esc(r.program)}/${esc(r.dataset)}">${esc(r.program)}</a></td>
              <td class="hide-sm mono ell" ${subs ? `title="CALL ${esc(subs)}"` : ''}>${subs ? esc(subs) : '<span class="sub">—</span>'}</td>
              <td class="nowrap">${esc(App.dataset(r.dataset))}</td>
              <td class="hide-lg ell" ${note ? `title="${esc(note)}"` : ''}>${note ? esc(note) : '<span class="sub">—</span>'}</td>
              <td class="nowrap">${App.verdictBadge(r)}</td>
              <td class="hide-sm nowrap">${App.evidenceBadge(r.evidence)}</td>
              <td class="r num hide-sm">${n(r.sameArtifacts)}/${n(r.artifacts)}</td>
              <td class="hide-lg mono ell" ${r.options ? `title="${esc(r.options)}"` : ''}>${r.options ? esc(r.options) : '<span class="sub">기본</span>'}</td>
              <td class="hide-lg mono ell" title="${esc(names)}">${esc(names)}</td>
              <td class="r hide-sm">${n(r.records)}</td>
              <td class="hide-sm">${amap[r.program] ? `<a href="#/approvals/${esc(r.program)}">${App.badge(amap[r.program].state)}</a>` : '—'}</td>
              <td class="hide-sm num nowrap">${App.time(r.generatedAt)}</td>
              <td class="nowrap"><a href="#/runs/${esc(r.program)}/${esc(r.dataset)}">상세</a></td>
            </tr>`; }).join('')}</tbody></table></div>
        <div class="t-foot"><span>${n(list.length)}건${prog ? ` / 전체 ${n(runs.length)}건` : ''}</span><span>원본 GnuCOBOL 3.1.2 · 변환본 Java 21</span></div>`
        : `<div class="empty">${icon('shield')}<h3>${prog ? `${esc(prog)}의 검증 기록이 없습니다` : '아직 검증 기록이 없습니다'}</h3>
            <p>프로젝트 폴더에서 아래 명령으로 원본과 변환본을 실행해 비교하면 여기에 결과가 나타납니다.</p>
            ${App.cmd(`./scripts/verify.sh ${prog || '<프로그램>'} carddemo vendor/carddemo/app/data/ASCII`)}</div>`}
      </section>`;
  };

  // ---------------------------------------------------------------- 상세
  App.views.run = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(8);
    const r = await App.api(`/api/runs/${encodeURIComponent(params.program)}/${encodeURIComponent(params.dataset)}`);
    if (!alive()) return;
    const arts = r.artifactDetails;
    const failed = arts.filter((a) => !a.same);
    const unexplained = failed.filter((a) => !a.intended);
    const verdict = App.verdict(r);
    const proofCls = { SAME: 'ok', INTENDED: 'intended', DIFF: 'err' }[verdict];
    const recTotal = arts.filter((a) => a.file !== 'rc.txt').reduce((s, a) => s + a.records, 0);
    const state = { file: query.file || (failed[0] || arts[0]).file, onlyDiff: failed.length > 0, from: 0 };

    main.innerHTML = `
      <div class="crumbs"><a href="#/">인벤토리</a><span>/</span><a href="#/runs">동등성 검증</a><span>/</span><span class="mono">${esc(r.program)}</span><span>/</span><span>${esc(App.dataset(r.dataset))}</span></div>
      <div class="page-head">
        <div><h1><span class="mono">${esc(r.program)}</span><span style="font-weight:400;color:var(--text-2)">· ${esc(App.dataset(r.dataset))}</span></h1>
          <p class="page-sub">${esc(App.datasetNote(r.dataset))}${App.datasetNote(r.dataset) ? ' · ' : ''}${r.options ? `컴파일 옵션 <span class="mono">${esc(r.options)}</span> · ` : ''}실행 <span class="num">${App.time(r.generatedAt)}</span></p></div>
        <div class="actions"><a class="btn" href="#/programs/${esc(r.program)}">${icon('code')}코드 비교</a>
          <button class="btn" type="button" data-copy="${esc(rerun(r))}">${icon('terminal')}재실행 명령 복사</button></div>
      </div>

      <section class="proof ${proofCls}" aria-label="동등성 판정">
        <div class="gate">
          <span class="gate-label">동등성 판정</span>
          <span class="gate-state">${icon(VERDICT[verdict].ic)}${VERDICT[verdict].label}</span>
          <span class="gate-sub">${verdict === 'SAME' ? `산출물 ${n(arts.length)}개 모두 바이트 단위로 같습니다`
            : verdict === 'INTENDED' ? `산출물 ${n(arts.length)}개 중 ${n(failed.length)}개가 다르고, 다른 곳 ${n(failed.reduce((s, a) => s + a.intended.lines, 0))}줄이 모두 규칙 ${n(new Set(failed.map((a) => a.intended.rule)).size)}개로 설명됩니다`
            : `산출물 ${n(arts.length)}개 중 ${n(failed.length)}개가 다릅니다`}<br>비교 레코드 <span class="num">${n(recTotal)}</span>개</span>
          ${verdict === 'DIFF' && r.coveredByRules ? `<span class="badge info" style="margin-top:8px">${icon('filter')}승인된 비교 예외로 통과</span>` : ''}
        </div>
        <div class="prints">${arts.map((a) => `
          <div class="print">
            <span class="f">${esc(a.file)}<small>${esc(artifactLabel(a.file, a.recLen))}</small></span>
            <span class="hashes">
              <span>원본</span><code title="${esc(a.cobolSha256)}">${esc(a.cobolSha256)}</code>
              <span>변환본</span><code class="${a.same ? '' : 'diff'}" title="${esc(a.javaSha256)}">${esc(a.javaSha256)}</code>
            </span>
            <span style="text-align:right">${a.same ? `<span class="badge ok">${icon('check')}일치</span>` : a.intended ? `<span class="badge intended">${icon('equal')}의도한 차이</span>` : `<span class="badge err">${icon('x')}불일치</span>`}
              <span class="sub num" style="display:block;color:var(--text-3);font-size:12px;margin-top:2px">${App.bytes(a.cobolBytes)}${a.same ? '' : ` → ${App.bytes(a.javaBytes)}`}</span></span>
          </div>`).join('')}</div>
      </section>

      ${failed.filter((a) => a.intended).map((a) => intendedCard(a)).join('')}
      ${unexplained.map((a) => `
      <div class="alert err" style="margin-top:12px">${icon('alert')}<div>
        <b>${esc(a.file)} — ${a.diffRecord > 0 ? `${n(a.diffRecord)}번째 레코드의 ${n(a.diffOffsetInRecord + 1)}번째 바이트부터 다릅니다` : '한쪽 산출물이 없습니다'}</b>
        <p>원본 ${n(a.records)}건 · 변환본 ${n(a.javaRecords)}건 (파일 위치 ${n(a.diffFileOffset)})</p>
        ${classChips(a.classes)}
        ${fieldTable(a)}
        <div style="margin-top:8px"><button class="btn sm" type="button" data-jump="${esc(a.file)}">해당 레코드 보기</button></div></div></div>`).join('')}

      ${divergenceCard(r.divergence, r.program)}
      ${evidenceCard(r.evidence)}
      ${App.coverageCard(r.coverage, r.program, '이 데이터셋')}
      ${App.threewayCard(r)}
      ${boundaryCard(r.boundary, r.program)}

      <div class="grid-2" style="margin-top:16px">
        <section class="card"><div class="card-head"><h2>실행 조건</h2></div><div class="card-body">
          <dl class="kv">
            <dt>원본 실행</dt><dd>GnuCOBOL 3.1.2 <span class="mono">-fsign=EBCDIC${r.driver ? ' -fassign-clause=external' : ''}</span> · 인덱스 파일 BDB</dd>
            <dt>변환본 실행</dt><dd>Java 21 · c2j 런타임 <span class="mono">carddemo.batch.${esc(javaClass(r.driver ? driverName(r.driver) : r.program))}</span></dd>
            ${r.driver ? `<dt>호출 드라이버</dt><dd><span class="mono">${esc(r.driver)}</span> — 원본·변환본 모두 이 드라이버가 <span class="mono">CALL '${esc(r.program)}'</span>로 부름</dd>` : ''}
            <dt>시각 고정</dt><dd class="num">${r.driver ? '적용 안 함 (시각을 읽지 않는 프로그램)' : '2026-12-05 09:30:15 UTC'}</dd>
            <dt>데이터셋</dt><dd>${esc(App.dataset(r.dataset))}${r.inputDir ? ` <span class="mono" style="color:var(--text-3)">${esc(r.inputDir)}</span>` : ''}</dd>
            <dt>입력 파일</dt><dd>${r.inputs.length ? r.inputs.map((f) => `<span class="mono">${esc(f.name)}</span> <span style="color:var(--text-3)">${App.bytes(f.bytes)}</span>`).join('<br>') : '—'}</dd>
          </dl></div></section>
        <section class="card"><div class="card-head"><h2>파일 구성 <span class="hint">JCL DD · 소스의 SELECT/FD/OPEN에서 읽음</span></h2></div>
          <div class="table-wrap"><table class="t">
            <thead><tr><th>DD</th><th>조직</th><th class="hide-sm">접근</th><th class="r">레코드</th><th class="hide-sm">키 (위치:길이)</th><th class="hide-sm">보조 키</th><th>열기</th></tr></thead>
            <tbody>${r.files.map((f) => `<tr><td class="mono">${esc(f.dd)}</td><td class="nowrap">${esc(App.orgLabel(f.organization))}</td><td class="hide-sm nowrap">${f.access === 'RANDOM' ? '키 조회' : f.access === 'SEQUENTIAL' ? '순차' : esc(f.access)}</td><td class="r">${n(f.recordLength)}</td><td class="hide-sm mono">${f.key === '-' ? '—' : esc(f.key)}</td><td class="hide-sm mono">${!f.alternateKeys || f.alternateKeys === '-' ? '—' : esc(f.alternateKeys)}</td><td class="nowrap">${esc(openLabel(f.open))}</td></tr>`).join('')}</tbody>
          </table></div></section>
      </div>

      <section class="card" style="margin-top:16px" id="recCard">
        <div class="card-head"><h2>산출물 나란히 보기 <span class="hint">레코드 단위 · 출력 불가 바이트는 ·</span></h2>
          <div class="rec-tools">
            <div class="tabs" role="tablist" aria-label="산출물">${arts.map((a) => `<button class="tab" role="tab" type="button" data-file="${esc(a.file)}" aria-selected="${a.file === state.file}"><span class="mono">${esc(a.file)}</span>${a.same ? '' : `<span class="cnt fp-err">${icon('x')}</span>`}</button>`).join('')}</div>
            <label class="switch"><input type="checkbox" id="onlyDiff" ${state.onlyDiff ? 'checked' : ''}>다른 레코드만</label>
          </div>
        </div>
        <div id="recs"></div>
        <div class="t-foot" id="recFoot"></div>
      </section>`;

    const recs = document.getElementById('recs');
    const foot = document.getElementById('recFoot');
    const LIMIT = 200;
    let reqSeq = 0;
    const load = async () => {
      const my = ++reqSeq;
      recs.innerHTML = `<div class="card-body stack">${'<div class="sk"></div>'.repeat(5)}</div>`;
      let d;
      try {
        d = await App.api(`/api/runs/${encodeURIComponent(r.program)}/${encodeURIComponent(r.dataset)}/records?file=${encodeURIComponent(state.file)}&from=${state.from}&limit=${LIMIT}&onlyDiff=${state.onlyDiff}`);
      } catch (err) {
        if (my !== reqSeq) return;
        recs.innerHTML = `<div class="card-body">${App.errorView(err, true)}</div>`;
        recs.querySelector('[data-retry]').addEventListener('click', load);
        foot.innerHTML = '';
        return;
      }
      if (my !== reqSeq || !alive()) return;
      if (!d.rows.length) {
        recs.innerHTML = `<div class="empty">${icon('check')}<h3>${state.onlyDiff ? '다른 레코드가 없습니다' : '레코드가 없습니다'}</h3><p>${state.onlyDiff ? `${esc(d.file)}의 ${n(d.total)}개 레코드가 원본과 모두 같습니다.` : '이 산출물은 비어 있습니다.'}</p>${state.onlyDiff ? '<button class="btn sm" type="button" id="showAll">전체 레코드 보기</button>' : ''}</div>`;
        const sa = document.getElementById('showAll');
        if (sa) sa.addEventListener('click', () => { state.onlyDiff = false; document.getElementById('onlyDiff').checked = false; state.from = 0; load(); });
      } else {
        recs.innerHTML = `<div class="recs">${d.rows.map((row) => row.same
          ? `<div class="rec same"><span class="rn">${n(row.n)}</span><span class="rs">같음</span><span class="rt">${esc(row.cobol)}</span></div>`
          : `<div class="rec diff ${row.cls === 'allowed' ? 'allowed' : ''}"><span class="rn">${n(row.n)}</span><span class="rs">원본</span><span class="rt">${markAt(row.cobol, row.diffAt)}</span><span class="rs">변환본</span><span class="rt j">${markAt(row.java, row.diffAt)}</span>${recFields(row)}</div>`).join('')}</div>`;
        recs.querySelectorAll('[data-propose]').forEach((b) => b.addEventListener('click', () => App.proposeRule({
          program: r.program, file: state.file, field: b.dataset.propose, numeric: b.dataset.numeric === '1',
          onDone: () => App.toast('비교 규칙을 제안했습니다. 비교 규칙 화면에서 승인되면 반영됩니다.'),
        })));
      }
      const end = Math.min(d.from + d.rows.length, d.matching);
      foot.innerHTML = `<span>${d.matching ? `${n(d.from + 1)}–${n(end)}` : '0'} / ${n(d.matching)}${state.onlyDiff ? ` (전체 ${n(d.total)}개 중 다른 레코드)` : '개 레코드'}${d.recLen ? ` · 레코드 길이 ${n(d.recLen)}` : ' · 줄 단위'}</span>
        <span class="pager"><button class="icon-btn" type="button" id="pPrev" aria-label="이전 페이지" ${d.from > 0 ? '' : 'disabled'}>${icon('left')}</button>
        <button class="icon-btn" type="button" id="pNext" aria-label="다음 페이지" ${end < d.matching ? '' : 'disabled'}>${icon('right')}</button></span>`;
      document.getElementById('pPrev').addEventListener('click', () => { state.from = Math.max(0, state.from - LIMIT); load(); });
      document.getElementById('pNext').addEventListener('click', () => { state.from += LIMIT; load(); });
    };
    main.querySelectorAll('[data-file]').forEach((t) => t.addEventListener('click', () => {
      state.file = t.dataset.file;
      state.from = 0;
      main.querySelectorAll('[data-file]').forEach((x) => x.setAttribute('aria-selected', String(x === t)));
      load();
    }));
    document.getElementById('onlyDiff').addEventListener('change', (e) => { state.onlyDiff = e.target.checked; state.from = 0; load(); });
    main.querySelectorAll('[data-jump]').forEach((b) => b.addEventListener('click', () => {
      const t = main.querySelector(`[data-file="${CSS.escape(b.dataset.jump)}"]`);
      state.onlyDiff = true;
      document.getElementById('onlyDiff').checked = true;
      if (t) t.click(); else load();
      document.getElementById('recCard').scrollIntoView({ block: 'start' });
    }));
    load();
  };

  const CLS = [['same', '완전 일치', 'ok'], ['partial', '부분 일치', 'err'], ['allowed', '승인된 예외', 'info'], ['cobolOnly', '원본에만', 'warn'], ['javaOnly', '변환본에만', 'warn']];
  function classChips(c) {
    if (!c) return '';
    return `<div class="cls-chips" aria-label="레코드 분류">${CLS.filter(([k]) => k === 'same' || c[k]).map(([k, label, cls]) => `<span class="cls-chip ${cls}"><span>${label}</span><b class="num">${n(c[k])}</b></span>`).join('')}</div>`;
  }
  function fieldTable(a) {
    if (!a.fields || !a.fields.length) return '';
    return `<div class="table-wrap fld-wrap"><table class="t fld-t">
      <thead><tr><th>${a.layout ? '필드' : '단위'}</th><th class="r">다른 레코드</th><th class="r hide-sm">처음</th><th>원본</th><th>변환본</th><th class="hide-sm">예외</th></tr></thead>
      <tbody>${a.fields.map((f) => `<tr><td class="mono nowrap">${esc(f.field)}</td><td class="r num">${n(f.count)}</td><td class="r num hide-sm">${n(f.firstRecord)}</td>
        <td class="mono ell" title="${esc(f.cobol)}">${esc(f.cobol)}</td><td class="mono ell j" title="${esc(f.java)}">${esc(f.java)}</td>
        <td class="hide-sm nowrap">${f.allowed ? `<span class="badge info">${n(f.allowed)}건 허용</span>` : '<span class="sub">—</span>'}</td></tr>`).join('')}</tbody></table></div>
      ${a.layout ? '' : `<p class="sub" style="margin:6px 0 0">${a.recLen ? '이 파일은 카피북 레코드 배치를 만들 수 없어(OCCURS·REDEFINES) 레코드 전체로 비교합니다.' : '줄 단위 산출물이라 줄 전체로 비교합니다.'}</p>`}`;
  }
  function recFields(row) {
    if (!row.fields || !row.fields.length) return '';
    const can = App.canProposeRule();
    // 줄 단위 산출물: 필드 표가 레코드를 되풀이하므로 판정과 규칙 제안만 한 줄로
    if (row.fields.length === 1 && row.fields[0].field === '줄') {
      const f = row.fields[0];
      if (!f.allowedBy && !(can && !f.masked)) return '';
      return `<div class="rec-fields rec-line">${f.allowedBy ? `<span class="badge info" title="승인된 비교 규칙">예외 ${esc(f.allowedBy)}</span>` : ''}
        ${can && !f.allowedBy && !f.masked ? `<button class="btn sm" type="button" data-propose="줄" data-numeric="0">규칙 제안</button>` : ''}</div>`;
    }
    return `<div class="rec-fields"><table class="t fld-t">
      <thead><tr><th>필드</th><th>원본</th><th>변환본</th><th class="r hide-sm">차이</th><th>판정</th>${can ? '<th><span class="vh">규칙</span></th>' : ''}</tr></thead>
      <tbody>${row.fields.map((f) => `<tr><td class="mono nowrap">${esc(f.field)}</td><td class="mono ell" title="${esc(f.cobol)}">${esc(f.cobol)}</td><td class="mono ell j" title="${esc(f.java)}">${esc(f.java)}</td>
        <td class="r num hide-sm">${f.delta != null ? esc(f.delta) : '<span class="sub">—</span>'}</td>
        <td class="nowrap">${f.allowedBy ? `<span class="badge info" title="승인된 비교 규칙">예외 ${esc(f.allowedBy)}</span>` : '<span class="badge err">다름</span>'}</td>
        ${can ? `<td class="nowrap">${f.allowedBy || f.masked ? '' : `<button class="btn sm" type="button" data-propose="${esc(f.field)}" data-numeric="${f.delta != null ? 1 : 0}">규칙 제안</button>`}</td>` : ''}</tr>`).join('')}</tbody></table></div>`;
  }

  /** 원본 커버리지 카드: 문단·문장·분기 막대와 지나지 않은 갈래. 실행 상세와 승인 화면이 같이 쓴다. */
  App.coverageCard = (cov, program, scope) => {
    if (!cov) {
      return `<div class="alert" style="margin-top:12px">${icon('list')}<div><b>원본 커버리지가 없는 실행입니다</b>
        <p>다시 실행하면 원본을 추적 모드로 한 번 더 돌려 문단·문장·분기 중 어디를 지났는지 남깁니다.</p></div></div>`;
    }
    const bar = (label, c) => `<div class="cov-m"><span class="cov-l">${label}</span>
      <span class="cov-bar" role="img" aria-label="${label} ${c.pct}%"><i style="width:${Math.max(0, Math.min(100, c.pct))}%"></i></span>
      <span class="cov-v num">${c.pct}%</span><span class="cov-n num">${n(c.hit)}/${n(c.total)}</span></div>`;
    const b = cov.branches || {};
    const notTaken = b.notTaken || (b.decisions || []).flatMap((d) => d.arms.filter((a) => !a.hit).map((a) => ({ line: d.line, verb: d.verb, label: a.label, armLine: a.line })));
    const missedParas = (cov.paragraphs || {}).missed || [];
    const shown = notTaken.slice(0, 12);
    return `<section class="card cov-card" style="margin-top:12px" aria-label="원본 커버리지">
      <div class="card-head"><h2>원본 커버리지 <span class="hint">${esc(scope)} 실행에서 원본 COBOL이 실제로 지난 곳 · GnuCOBOL 추적</span></h2>
        <a class="btn sm" href="#/programs/${esc(program)}?cov=1">${icon('file')}원본에서 보기</a></div>
      <div class="card-body">
        <div class="cov-ms">${bar('분기', b)}${bar('문장', cov.statements)}${bar('문단', cov.paragraphs)}</div>
        ${missedParas.length ? `<p class="cov-p">지나지 않은 문단 <span class="mono">${missedParas.map(esc).join(', ')}</span></p>` : ''}
        ${shown.length ? `<div class="tbl-wrap"><table class="tbl cov-t" aria-label="지나지 않은 갈래">
          <thead><tr><th>원본 줄</th><th>문장</th><th>지나지 않은 갈래</th><th>이동</th></tr></thead>
          <tbody>${shown.map((a) => `<tr><td class="num">${n(a.line)}</td><td class="mono">${esc(a.verb)}</td><td>${esc(a.label)}</td>
            <td><a class="btn sm" href="#/programs/${esc(program)}?line=${a.armLine || a.line}&cov=1">${a.armLine || a.line}행</a></td></tr>`).join('')}</tbody></table></div>
          ${notTaken.length > shown.length ? `<p class="cov-p">외 ${n(notTaken.length - shown.length)}개 갈래는 원본 화면에서 확인할 수 있습니다.</p>` : ''}`
          : `<p class="cov-p">${icon('check')}모든 갈래를 한 번 이상 지났습니다.</p>`}
      </div></section>`;
  };

  /** 분기 경계 입력: 자동으로 만든 레코드와 그 근거(원본 조건 줄). */
  function boundaryCard(bd, program) {
    if (!bd || !bd.cases) return '';
    const cases = bd.cases;
    return `<section class="card" style="margin-top:12px" aria-label="분기 경계 입력">
      <div class="card-head"><h2>자동으로 만든 경계 입력 <span class="hint">입력 첫 레코드에서 한 필드만 바꾼 레코드 ${n(cases.length)}건 · 원본 레코드 뒤에 붙임</span></h2></div>
      <div class="card-body">${cases.length ? `<div class="table-wrap"><table class="t bd-t">
        <thead><tr><th class="r">레코드</th><th>필드</th><th>넣은 값</th><th>근거</th><th>원본 조건</th></tr></thead>
        <tbody>${cases.map((c) => `<tr><td class="r num">${n(c.record)}</td><td class="mono nowrap">${esc(c.field)}</td>
          <td class="nowrap"><code class="bd-v" title="공백은 · 로 표시">${esc(c.value).replace(/ /g, '·')}</code></td><td>${esc(c.reason)}</td>
          <td class="nowrap"><a class="btn sm" href="#/programs/${esc(program)}?line=${c.line}">${n(c.line)}행</a></td></tr>`).join('')}</tbody></table></div>
        <p class="cov-p">여러 필드를 함께 바꿔야 하는 조건, 인덱스 파일 쪽 데이터를 바꿔야 하는 갈래, 계산 결과에 대한 조건은 자동으로 만들지 않습니다.</p>`
        : '<p class="cov-p">입력 필드를 상수와 비교하는 조건을 찾지 못해 만든 레코드가 없습니다.</p>'}</div></section>`;
  }

  /** 처음 갈라진 곳: 실행 경로가 갈라진 문장, 또는 같은 경로에서 첫 차이 레코드를 쓴 문장. */
  // 의도한 차이 규칙의 설명 (harness IntendedDiff). 판정은 비교기가 하고, 화면은 근거만 보여 준다
  const RULES = {
    'ID-01': {
      why: 'GnuCOBOL은 <span class="mono">-fnotrunc</span>(TRUNC=BIN)로 컴파일하면 BINARY가 아닌 숫자 항목도 소수점 없이 보이고 부호 위치를 옮깁니다. IBM TRUNC(BIN)은 BINARY 항목의 자르기만 바꾸므로 변환본은 기본 표시 형식을 유지합니다.',
      cond: '컴파일 옵션에 TRUNC=BIN이 있는 실행의 화면 출력(SYSOUT)만',
      how: '다른 줄마다 변환본의 숫자 표시를 같은 숫자열·같은 부호에 소수점 없는 형식(존 십진수는 뒤 부호, COMP-3은 앞 부호)으로 바꿔 원본과 바이트까지 같은지 확인합니다. 한 줄이라도 설명되지 않으면 불일치로 판정합니다.',
    },
  };
  function intendedCard(a) {
    const i = a.intended;
    const rule = RULES[i.rule] || {};
    return `
      <div class="alert intended" style="margin-top:12px">${icon('equal')}<div>
        <b>${esc(a.file)} — 다른 ${n(i.lines)}줄이 모두 「${esc(i.title)}」 규칙으로 설명됩니다</b>
        ${rule.why ? `<p>${rule.why}</p>` : ''}
        <div class="intended-pair"><span>원본</span><code>${esc(i.cobol)}</code><span>변환본</span><code>${esc(i.java)}</code></div>
        <dl class="rule-kv">
          <dt>규칙</dt><dd><span class="mono">${esc(i.rule)}</span> ${esc(i.title)} · 근거 문서 <span class="mono">${esc(i.doc)}</span></dd>
          ${rule.cond ? `<dt>적용 조건</dt><dd>${esc(rule.cond)}</dd>` : ''}
          ${rule.how ? `<dt>판정 방법</dt><dd>${esc(rule.how)}</dd>` : ''}
          <dt>설명된 줄</dt><dd class="num">${n(i.lines)} / ${n(i.lines)}줄 (첫 차이 ${n(i.firstLine)}번째 줄)</dd>
        </dl>
        <div style="margin-top:8px"><button class="btn sm" type="button" data-jump="${esc(a.file)}">해당 레코드 보기</button></div></div></div>`;
  }

  function divergenceCard(dv, program) {
    if (!dv) return '';
    const at = (x) => x ? `<a class="mono" href="#/programs/${esc(program)}?line=${x.line}">${n(x.line)}행 ${esc(x.verb)}</a>${x.paragraph ? ` <span class="sub">${esc(x.paragraph)}</span>` : ''}` : '<span class="sub">실행 끝</span>';
    let head;
    let body;
    if (!dv.pathSame) {
      head = `실행 경로가 ${n(dv.index)}번째 문장에서 갈라졌습니다${dv.paragraph ? ` — 문단 <span class="mono">${esc(dv.paragraph)}</span>` : ''}`;
      body = `<dl class="kv dv-kv">
          <dt>바로 앞 (같음)</dt><dd>${at(dv.last)}</dd>
          <dt>원본 다음</dt><dd>${at(dv.cobol)}</dd>
          <dt>변환본 다음</dt><dd class="dv-j">${at(dv.java)}</dd>
          <dt>실행한 문장 수</dt><dd class="num">원본 ${n(dv.cobolSteps)} · 변환본 ${n(dv.javaSteps)}</dd>
        </dl>
        <p class="cov-p">조건 판정이나 반복 횟수가 이 문장 직전에서 달라졌습니다. 바로 앞 문장의 조건과 그 조건이 읽는 필드부터 확인하세요.</p>`;
    } else {
      const p = dv.producer;
      head = p ? `실행 경로는 같고, 첫 차이 레코드는 <span class="mono">${esc(p.paragraph || '')}</span>의 ${n(p.line)}행 ${esc(p.verb)}가 썼습니다`
        : '실행 경로는 끝까지 같습니다';
      body = `<dl class="kv dv-kv">
          <dt>첫 차이</dt><dd><span class="mono">${esc((dv.firstDiff || {}).file || '')}</span> ${n((dv.firstDiff || {}).record || 0)}번째 레코드</dd>
          ${p ? `<dt>쓴 문장</dt><dd>${at(p)} <span class="sub">(이 산출물을 쓰는 ${n(p.nth)}번째 실행)</span></dd>` : ''}
          <dt>실행한 문장 수</dt><dd class="num">원본·변환본 모두 ${n(dv.cobolSteps)}</dd>
        </dl>
        <p class="cov-p">흐름은 같고 값이 다릅니다. 이 문장이 내보내는 필드의 PIC·부호·편집 변환을 확인하세요.</p>`;
    }
    return `<section class="card dv-card" style="margin-top:12px" aria-label="처음 갈라진 곳">
      <div class="card-head"><h2>처음 갈라진 곳 <span class="hint">원본·변환본이 실행한 원본 문장 순서를 맞춘 결과</span></h2></div>
      <div class="card-body"><p class="dv-head">${head}</p>${body}</div></section>`;
  }

  function evidenceCard(ev) {
    if (!ev) return '';
    const state = ev.state || 'none';
    if (state === 'none') {
      return `<div class="alert" style="margin-top:12px">${icon('hash')}<div><b>증거 스냅샷이 없는 실행입니다</b>
        <p>원본·카피북·데이터셋·런타임 해시를 묶은 스냅샷은 다시 실행하면 남습니다. 그 전까지는 소스가 바뀌어도 이 기록에 표시되지 않습니다.</p></div></div>`;
    }
    const c = ev.counts || {};
    const reasons = ev.reasons || [];
    const tc = ev.toolchain || {};
    const rt = tc['runtime/src/main/java'] || {};
    return `<section class="card ev-card ${state}" style="margin-top:12px" aria-label="증거 스냅샷">
      <div class="card-head"><h2>증거 스냅샷 <span class="hint">이 판정이 기대는 파일의 SHA-256 · ${App.time(ev.createdAt)}</span></h2>${App.evidenceBadge(state)}</div>
      <div class="card-body">
        ${reasons.length ? `<ul class="ev-reasons">${reasons.map((x) => `<li class="${x.severity === 'tampered' ? 'err' : 'warn'}">${icon('alert')}<span>${esc(x.text)}</span><code>${esc(x.path)}</code></li>`).join('')}</ul>` : ''}
        <dl class="kv ev-kv">
          <dt>원본</dt><dd>COBOL·드라이버·스텁 ${n(c.sources || 0)}개 · 카피북 ${n(c.copybooks || 0)}개</dd>
          <dt>데이터</dt><dd>데이터셋 파일 ${n(c.datasetFiles || 0)}개 · 실행 입력 ${n(c.inputs || 0)}개 · 생성 Java ${n(c.java || 0)}개</dd>
          <dt>c2j 런타임</dt><dd><code title="${esc(rt.recorded || '')}">${esc((rt.recorded || '').slice(0, 16))}</code> ${rt.same ? '<span class="sub">지금과 같음</span>' : '<span class="sub" style="color:var(--warn-text,#ad6800)">지금과 다름</span>'}</dd>
          <dt>GnuCOBOL 이미지</dt><dd><code>${esc((ev.gnucobolImage || '—').replace('sha256:', '').slice(0, 16))}</code>${ev.options ? ` · 옵션 <span class="mono">${esc(ev.options)}</span>` : ''}</dd>
          <dt>봉인</dt><dd><code title="${esc(ev.seal || '')}">${esc((ev.seal || '').slice(0, 16))}</code> ${ev.sealOk ? '<span class="sub">내용과 맞음</span>' : '<span class="sub" style="color:var(--err)">내용과 다름</span>'}</dd>
        </dl>
      </div></section>`;
  }

  function markAt(text, at) {
    if (text == null) return '<span style="color:var(--text-3);font-family:var(--font)">(레코드 없음)</span>';
    if (at < 0 || at >= text.length) return esc(text);
    return `${esc(text.slice(0, at))}<mark>${esc(text.charAt(at))}</mark>${esc(text.slice(at + 1))}`;
  }
  function openLabel(o) {
    return o.split(',').map((m) => ({ INPUT: '읽기', OUTPUT: '쓰기', 'I-O': '갱신', EXTEND: '추가', NONE: '열지 않음' }[m] || m)).join(' · ');
  }
})();
