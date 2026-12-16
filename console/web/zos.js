/* 운영(z/OS) 데이터 수집 JCL(승인 상세)과 운영 결과 3자 비교(검증 실행 상세) */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  const ROLE = { INPUT: '입력', OUTPUT: '출력', IO: '갱신' };
  const VERDICT = {
    ALL_SAME: ['ok', '셋 다 같음'],
    JAVA_DIFFERS: ['err', '변환본만 다름'],
    COBOL_DIFFERS: ['warn', '원본 실행 환경만 다름'],
    ZOS_DIFFERS: ['warn', '운영만 다름'],
    ALL_DIFFER: ['err', '셋 다 다름'],
    NO_ZOS: ['mute', '운영 결과 없음'],
  };

  // ------------------------------------------------------------------ 수집 JCL (승인 상세)

  App.captureCard = (program) => `<section class="card cap-card" id="capture" aria-label="운영 데이터 수집" data-program="${esc(program)}">
      <div class="card-head"><h2>운영 데이터 수집 <span class="hint">운영 Job 실행 전·뒤 데이터를 떠서 원본·변환본과 3자 비교</span></h2></div>
      <div class="card-body"><p class="cov-p">수집 계획을 불러오는 중입니다…</p></div></section>`;

  App.mountCapture = async (root, program, opts) => {
    const box = root.querySelector('#capture .card-body');
    if (!box) return;
    const o = opts || {};
    const qs = new URLSearchParams();
    if (o.member) qs.set('member', o.member);
    if (o.step) qs.set('step', o.step);
    if (o.hlq) qs.set('hlq', o.hlq);
    if (o.codepage) qs.set('codepage', o.codepage);
    let c;
    try {
      c = await App.api(`/api/programs/${encodeURIComponent(program)}/capture?${qs}`);
    } catch (e) {
      box.innerHTML = `<div class="alert err">${icon('alert')}<div><b>수집 JCL을 만들 수 없습니다</b><p>${esc(e.message)}</p></div></div>
        <button class="btn sm" type="button" data-cap-reset>기본값으로 다시 만들기</button>`;
      box.querySelector('[data-cap-reset]').addEventListener('click', () => App.mountCapture(root, program));
      return;
    }
    if (!c.jobs.length) {
      box.innerHTML = '<p class="cov-p">이 프로그램을 실행하는 Job JCL을 찾지 못했습니다. 의존성 지도 범위에 JCL 폴더가 있는지 확인하세요.</p>';
      return;
    }
    const opt = c.jobs.flatMap((j) => j.steps.map((s) => ({ v: `${j.member}|${s}`, label: `${j.member} · ${s}` })));
    const cur = `${c.member}|${c.step}`;
    box.innerHTML = `
      <div class="cap-form">
        <label><span>Job · 단계</span><select data-cap="job">${opt.map((x) => `<option value="${esc(x.v)}" ${x.v === cur ? 'selected' : ''}>${esc(x.label)}</option>`).join('')}</select></label>
        <label><span>스냅샷 데이터셋 앞머리</span><input data-cap="hlq" value="${esc(c.hlq)}" maxlength="26" spellcheck="false" autocomplete="off"></label>
        <label><span>코드 페이지</span><select data-cap="codepage">${['IBM037', 'IBM933'].map((x) => `<option ${x === c.codepage ? 'selected' : ''}>${x}</option>`).join('')}</select></label>
      </div>
      ${c.problems.length ? `<div class="alert warn">${icon('alert')}<div><b>수집에서 뺀 파일이 있습니다</b><p>${c.problems.map(esc).join('<br>')}</p></div></div>` : ''}
      <div class="table-wrap"><table class="t cap-t">
        <thead><tr><th>DD</th><th>운영 데이터셋</th><th>역할</th><th class="r">레코드 길이</th><th>실행 전 스냅샷</th><th>실행 뒤 스냅샷</th></tr></thead>
        <tbody>${c.dds.map((d) => `<tr><td class="mono nowrap">${esc(d.dd)}</td><td class="mono nowrap">${esc(d.dsn)}</td>
          <td class="nowrap">${ROLE[d.role] || esc(d.role)}</td><td class="r num">${n(d.recordLength)}</td>
          <td class="mono nowrap">${d.preDsn ? esc(d.preDsn) : '<span class="sub">—</span>'}</td>
          <td class="mono nowrap">${d.postDsn ? esc(d.postDsn) : '<span class="sub">—</span>'}</td></tr>`).join('')}</tbody></table></div>
      <ol class="cap-steps">
        <li><b>실행 전 JCL</b>을 원래 Job 직전에, <b>실행 뒤 JCL</b>을 직후에 제출합니다. 그 사이에 이 데이터셋을 바꾸는 다른 Job이 없어야 합니다.</li>
        <li>내려받은 폴더의 <span class="mono">ftp.txt</span>대로 스냅샷을 바이너리로 받아 <span class="mono">pre/</span>·<span class="mono">post/</span>에 두고, 원래 Job의 SYSOUT은 <span class="mono">SYSOUT.txt</span>로 저장합니다.</li>
        <li><span class="mono">scripts/zos-verify.sh ${esc(c.program)} &lt;폴더&gt;</span>를 실행하면 검증 실행에 <b>운영 데이터</b>로 3자 비교 결과가 남습니다.</li>
      </ol>
      <div class="cap-actions">
        <button class="btn sm" type="button" data-cap-show="pre.jcl">실행 전 JCL 보기</button>
        <button class="btn sm" type="button" data-cap-show="post.jcl">실행 뒤 JCL 보기</button>
        <button class="btn sm primary" type="button" data-cap-zip>${icon('download')}수집 폴더 내려받기</button>
      </div>
      <pre class="cap-jcl" hidden></pre>`;
    const read = () => {
      const [member, step] = box.querySelector('[data-cap="job"]').value.split('|');
      return { member, step, hlq: box.querySelector('[data-cap="hlq"]').value.trim(), codepage: box.querySelector('[data-cap="codepage"]').value };
    };
    box.querySelectorAll('[data-cap]').forEach((el) => el.addEventListener('change', () => App.mountCapture(root, program, read())));
    const pre = box.querySelector('.cap-jcl');
    box.querySelectorAll('[data-cap-show]').forEach((b) => b.addEventListener('click', () => {
      const f = b.dataset.capShow;
      const open = !pre.hidden && pre.dataset.file === f;
      pre.hidden = open;
      pre.dataset.file = f;
      pre.textContent = c.files[f];
      box.querySelectorAll('[data-cap-show]').forEach((x) => x.classList.toggle('on', !open && x === b));
    }));
    box.querySelector('[data-cap-zip]').addEventListener('click', async (e) => {
      const btn = e.currentTarget;
      btn.disabled = true;
      try {
        const q = new URLSearchParams(read());
        const f = await App.download(`/api/programs/${encodeURIComponent(program)}/capture.zip?${q}`, 'capture.zip');
        App.toast(`${f.name} 내려받음`);
      } catch (err) {
        App.toast(err.message);
      } finally {
        btn.disabled = false;
      }
    });
  };

  // ------------------------------------------------------------------ 3자 비교 (검증 실행 상세)

  const side = (present, same, rec) => !present ? '<span class="sub">—</span>'
    : same ? `<span class="badge ok">${icon('check')}같음</span>` : `<span class="badge err">${rec > 0 ? `${n(rec)}번째 레코드부터 다름` : '다름'}</span>`;

  App.threewayCard = (r) => {
    const t = r.threeway;
    if (!t) return '';
    const imp = r.zosImport || { files: [] };
    const cap = r.capture || {};
    const rows = t.artifacts || [];
    const zosOnly = rows.some((a) => a.verdict === 'ZOS_DIFFERS');
    const javaOnly = rows.some((a) => a.verdict === 'JAVA_DIFFERS' || a.verdict === 'ALL_DIFFER');
    return `<section class="card" style="margin-top:12px" aria-label="운영 결과 3자 비교">
      <div class="card-head"><h2>운영(z/OS) 결과와 3자 비교 <span class="hint">${esc(cap.job || '')}${cap.step ? ` · ${esc(cap.step)}` : ''} · 운영 결과 ${n(t.received)}건 받음</span></h2>
        ${t.allSame ? `<span class="badge ok">${icon('check')}운영과 같음</span>` : '<span class="badge warn">확인 필요</span>'}</div>
      <div class="card-body">
        ${javaOnly ? `<div class="alert err">${icon('alert')}<div><b>운영과 변환본이 다릅니다</b><p>운영 결과와 다른 산출물이 있습니다. 표에서 레코드 위치를 보고 원인을 확인하세요.</p></div></div>` : ''}
        ${zosOnly ? `<div class="alert warn">${icon('alert')}<div><b>원본과 변환본은 같고 운영만 다릅니다</b><p>실행 시각(FIXED_TIME), 받은 입력이 원래 Job 직전 상태인지, 운영 컴파일 옵션이 같은지 확인하세요.</p></div></div>` : ''}
        <div class="table-wrap"><table class="t tw-t">
          <thead><tr><th>산출물</th><th class="r">운영 레코드</th><th>원본 COBOL</th><th>변환 Java</th><th>판정</th></tr></thead>
          <tbody>${rows.map((a) => { const [cls, label] = VERDICT[a.verdict] || VERDICT.NO_ZOS;
            return `<tr><td class="mono nowrap">${esc(a.file)}</td><td class="r num">${a.zosPresent ? n(a.zosRecords) : '<span class="sub">—</span>'}</td>
              <td class="nowrap">${side(a.zosPresent, a.cobolSame, a.cobolDiffRecord)}</td><td class="nowrap">${side(a.zosPresent, a.javaSame, a.javaDiffRecord)}</td>
              <td class="nowrap"><span class="badge ${cls}">${label}</span></td></tr>`; }).join('')}</tbody></table></div>
        <h3 class="sub-h">받은 운영 파일 <span class="hint">코드 페이지 ${esc(imp.codepage || '')} · ${imp.importedAt ? App.fmt(imp.importedAt) : ''} 들여옴</span></h3>
        <div class="table-wrap"><table class="t tw-t">
          <thead><tr><th>시점</th><th>DD</th><th>받은 파일</th><th class="r">레코드</th><th>SHA-256</th><th class="r">변환 문제</th></tr></thead>
          <tbody>${imp.files.map((f) => `<tr><td class="nowrap">${f.phase === 'pre' ? '실행 전' : '실행 뒤'}</td><td class="mono nowrap">${esc(f.dd)}</td>
            <td class="mono nowrap">${esc(f.local)}</td><td class="r num">${n(f.records)}</td>
            <td class="mono nowrap" title="${esc(f.sha256)}">${App.short(f.sha256, 16)}</td>
            <td class="r num" ${f.firstIssues && f.firstIssues.length ? `title="${esc(f.firstIssues.join('\n'))}"` : ''}>${f.issues ? `<span class="badge warn">${n(f.issues)}</span>` : n(0)}</td></tr>`).join('')}</tbody></table></div>
        ${imp.missing && imp.missing.length ? `<p class="cov-p">${icon('alert')} 받지 못한 파일: <span class="mono">${imp.missing.map(esc).join(', ')}</span></p>` : ''}
      </div></section>`;
  };

})();
