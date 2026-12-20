/* 코드 비교: 원본 COBOL ↔ 생성 Java 줄 대응 */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  const COBOL_KW = new Set(('ACCEPT ACCESS ADD ADVANCING AFTER ALL ALTER ALTERNATE AND ASSIGN AT BEFORE BY CALL CLOSE COMP COMP-3 COMPUTE ' +
    'CONTINUE COPY DATA DELIMITED DISPLAY DIVIDE DIVISION DYNAMIC ELSE END END-EVALUATE END-IF END-PERFORM END-READ END-STRING ' +
    'END-WRITE END-REWRITE ENVIRONMENT EVALUATE EXIT FD FILE FILE-CONTROL FILLER FROM FUNCTION GIVING GO GOBACK IDENTIFICATION IF ' +
    'INDEXED INITIALIZE INPUT INPUT-OUTPUT INTO INVALID IS KEY LINKAGE MODE MOVE MULTIPLY NEXT NOT OCCURS OF OPEN OR ORGANIZATION ' +
    'OTHER OUTPUT PERFORM PIC PICTURE PROCEDURE PROGRAM-ID RANDOM READ RECORD REDEFINES REWRITE ROUNDED RUN SECTION SELECT SEQUENTIAL ' +
    'SET SIZE STATUS STOP STRING SUBTRACT THAN THEN TO TRUE UNTIL USING VALUE VALUES VARYING WHEN WITH WORKING-STORAGE WRITE ZERO ZEROS ' +
    'ZEROES SPACE SPACES HIGH-VALUES LOW-VALUES EQUAL GREATER LESS I-O EXTEND LINE').split(' '));
  const JAVA_KW = new Set(('abstract boolean break byte case catch char class continue default do double else extends final finally ' +
    'for if implements import instanceof int long new null package private protected public return short static super switch this ' +
    'throw throws true false try void while var record').split(' '));

  // 고정 형식의 열(7·8·73열)은 바이트 위치다. 한글은 UTF-8 로 3바이트이므로 글자 위치로 바꿔 자른다.
  function byteCol(line, col) {
    let bytes = 0;
    for (let i = 0; i < line.length; i++) {
      if (bytes >= col) return i;
      const c = line.codePointAt(i);
      bytes += c < 0x80 ? 1 : c < 0x800 ? 2 : c < 0x10000 ? 3 : 4;
      if (c >= 0x10000) i++;
    }
    return line.length;
  }
  function hiCobol(line) {
    const c6 = byteCol(line, 6), c7 = byteCol(line, 7), c72 = byteCol(line, 72);
    const seq = line.slice(0, c6);
    const ind = line.slice(c6, c7);
    const body = line.slice(c7, c72);
    const tail = line.slice(c72);
    if (ind === '*' || ind === '/') {
      return { cmt: true, html: `<span class="tok-seq">${esc(seq)}</span><span class="tok-c">${esc(line.slice(c6, c72))}</span><span class="tok-seq">${esc(tail)}</span>` };
    }
    let out = '';
    const re = /('[^']*'?|"[^"]*"?)|([A-Za-z0-9][A-Za-z0-9-]*)|(\s+)|(.)/g;
    let m;
    while ((m = re.exec(body))) {
      if (m[1]) out += `<span class="tok-s">${esc(m[1])}</span>`;
      else if (m[2]) {
        const w = m[2];
        if (COBOL_KW.has(w.toUpperCase())) out += `<span class="tok-k">${esc(w)}</span>`;
        else if (/^[+-]?\d+$/.test(w)) out += `<span class="tok-n">${esc(w)}</span>`;
        else out += esc(w);
      } else out += esc(m[0]);
    }
    return { cmt: false, html: `<span class="tok-seq">${esc(seq)}</span>${esc(ind)}${out}<span class="tok-seq">${esc(tail)}</span>` };
  }
  function hiJava(line) {
    const ci = line.indexOf('//');
    let code = line;
    let cmt = '';
    if (ci >= 0 && !/"[^"]*\/\/[^"]*"/.test(line)) { code = line.slice(0, ci); cmt = line.slice(ci); }
    let out = '';
    const re = /("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*')|([A-Za-z_][A-Za-z0-9_]*)|(\d+)|(\s+)|(.)/g;
    let m;
    while ((m = re.exec(code))) {
      if (m[1]) out += `<span class="tok-s">${esc(m[1])}</span>`;
      else if (m[2]) out += JAVA_KW.has(m[2]) ? `<span class="tok-k">${m[2]}</span>` : /^[A-Z]/.test(m[2]) ? `<span class="tok-t">${m[2]}</span>` : m[2];
      else if (m[3]) out += `<span class="tok-n">${m[3]}</span>`;
      else out += esc(m[0]);
    }
    return out + (cmt ? `<span class="tok-c">${esc(cmt)}</span>` : '');
  }

  App.views.code = async (main, params, query, alive) => {
    main.innerHTML = App.skeleton(10);
    const ov = await App.overview();
    if (!params.id) {
      const first = ov.programs.find((p) => p.status === 'verified') || ov.programs[0];
      if (first) location.replace(`#/programs/${first.id}`);
      else main.innerHTML = `<div class="card"><div class="empty">${icon('file')}<h3>분석된 프로그램이 없습니다</h3><p>콘솔 서버의 --src 경로에 COBOL 소스가 있는지 확인해 주세요.</p></div></div>`;
      return;
    }
    const p = await App.api(`/api/programs/${encodeURIComponent(params.id)}`);
    if (!alive()) return;
    const info = ov.programs.find((x) => x.id === p.id) || {};
    const idx = ov.programs.findIndex((x) => x.id === p.id);
    const prev = ov.programs[idx - 1];
    const next = ov.programs[idx + 1];
    const hasJava = Array.isArray(p.java);
    const map = p.javaToCobol || [];
    const cobolToJava = new Map();
    map.forEach((c, j) => { if (c) { if (!cobolToJava.has(c)) cobolToJava.set(c, []); cobolToJava.get(c).push(j + 1); } });
    const blockLines = new Map();
    (p.blockers || []).forEach((b, i) => { if (b.inSource && b.line) { if (!blockLines.has(b.line)) blockLines.set(b.line, []); blockLines.get(b.line).push(i); } });
    const mapped = cobolToJava.size;
    // 원본 커버리지(모든 데이터셋 합): 어느 데이터셋도 지나지 않은 문장 줄과 갈래
    const cov = p.coverage;
    const uncovered = new Set();
    if (cov) {
      const main = (p.file || '').split(/[\\/]/).pop();
      (cov.statements.missed || []).forEach((x) => { if (!x.file || x.file === main) uncovered.add(x.line); });
    }

    main.innerHTML = `
      <div class="crumbs"><a href="#/">인벤토리</a><span>/</span><span>코드 비교</span><span>/</span><span class="mono">${esc(p.id)}</span></div>
      <div class="page-head">
        <div>
          <h1><span class="mono" style="font-size:20px">${esc(p.id)}</span>${p.title ? `<span class="h-title">${esc(p.title)}</span>` : ''}${App.statusBadge(info.status || (hasJava ? 'unverified' : 'blocked'))}</h1>
          ${p.summary ? `<p class="page-sub prog-desc">${esc(p.summary)}${p.origin && p.title ? ` <span class="origin" title="소스 머리 주석">원문: ${esc(p.origin)}</span>` : ''}</p>` : ''}
          <div class="meta">
            <span>원본 <b class="mono" style="font-weight:500">${esc(p.file)}</b></span>
            <span>코드 <b>${n(info.lines)}</b>줄</span>
            <span>문장 <b>${n(p.statements)}</b></span>
            <span>문단 <b>${n(p.paragraphs)}</b></span>
            <span title="${esc((p.files || []).map((f) => f.dd).join(', '))}">파일 <b>${n((p.files || []).length)}</b></span>
            ${(p.copybooks || []).length ? `<span>COPY <b>${n(p.copybooks.length)}</b></span>` : ''}
            ${cov ? `<span title="데이터셋 ${esc(cov.datasets.join(', '))}를 합친 원본 커버리지">분기 커버리지 <b>${cov.branches.pct}%</b></span>` : ''}
            ${hasJava ? `<span>대응된 문장 줄 <b>${n(mapped)}</b></span>` : `<span style="color:#ad6800">막는 구문 <b style="color:inherit">${n(p.blockers.length)}</b>건</span>`}
          </div>
        </div>
        <div class="actions prog-bar">
          <a class="icon-btn" ${prev ? `href="#/programs/${esc(prev.id)}"` : 'aria-disabled="true" style="opacity:.35;pointer-events:none"'} aria-label="이전 프로그램">${icon('left')}</a>
          <select class="select" id="pick" aria-label="프로그램 선택">${ov.programs.map((x) => `<option value="${esc(x.id)}" ${x.id === p.id ? 'selected' : ''}>${esc(x.id)} · ${App.statusInfo(x.status)[2]}</option>`).join('')}</select>
          <a class="icon-btn" ${next ? `href="#/programs/${esc(next.id)}"` : 'aria-disabled="true" style="opacity:.35;pointer-events:none"'} aria-label="다음 프로그램">${icon('right')}</a>
          ${hasJava ? `<button class="btn" type="button" id="dl">${icon('download')}Java 내려받기</button>` : ''}
          <!-- [변환만] 변환 외 화면으로 가는 버튼 숨김
          <a class="btn" href="#/graph?focus=${encodeURIComponent('pgm:' + p.id)}">${icon('link')}의존성 지도</a>
          ${info.runs ? `<a class="btn" href="#/runs?program=${esc(p.id)}">${icon('shield')}검증 결과</a>` : ''}
          ${hasJava ? `<a class="btn" href="#/approvals/${esc(p.id)}">${icon('stamp')}승인 상태</a>` : ''}
          -->
          <button class="btn" type="button" id="aiBtn" aria-pressed="false" aria-controls="aiPane" hidden>${icon('review')}AI 검토</button>
        </div>
      </div>
      <div class="pane-tabs tabs" role="tablist" aria-label="보기 전환">
        <button class="tab" role="tab" type="button" data-show="cobol" aria-selected="true">COBOL 원본</button>
        <button class="tab" role="tab" type="button" data-show="java" aria-selected="false">${hasJava ? 'Java 변환본' : `막는 구문 ${p.blockers.length}`}</button>
      </div>
      <div class="split" id="split" data-show="cobol">
        <section class="pane" data-pane="cobol" aria-label="COBOL 원본">
          <div class="pane-head">${icon('file')}<span class="path">${esc(p.file)}</span><span class="lang">COBOL</span><span class="sp"></span>
            ${cov ? `<label class="check cov-tg"><input type="checkbox" id="covToggle" ${query.cov === '1' ? 'checked' : ''}>실행 안 된 줄 <span class="num">${n(uncovered.size)}</span></label>` : ''}
            <label class="input" style="width:118px;height:28px"><input id="goto" inputmode="numeric" placeholder="줄 이동" aria-label="COBOL 줄 번호로 이동"></label>
          </div>
          <div class="code ${cov && query.cov === '1' ? 'show-cov' : ''}" id="cobol" tabindex="0">${p.cobol.map((l, i) => {
            const ln = i + 1;
            const h = hiCobol(l);
            const cls = ['ln', h.cmt ? 'cmt' : '', blockLines.has(ln) ? 'blk' : '', uncovered.has(ln) ? 'uncov' : '', (hasJava && !cobolToJava.has(ln)) || (!hasJava && !blockLines.has(ln)) ? 'nomap' : ''].filter(Boolean).join(' ');
            return `<div class="${cls}" data-c="${ln}"><span class="no">${ln}</span><span class="tx">${h.html || ' '}</span></div>`;
          }).join('')}</div>
        </section>
        <section class="pane" data-pane="java" aria-label="${hasJava ? 'Java 변환본' : '변환을 막는 구문'}">
          ${hasJava ? `
          <div class="pane-head">${icon('file')}<span class="path">${esc(p.javaFile)}</span><span class="lang">Java 21</span><span class="sp"></span>
            <span class="map-hint">${icon('link')}줄을 누르면 대응 줄 표시</span>
            <button class="icon-btn" type="button" id="copyJava" aria-label="Java 코드 복사">${icon('copy')}</button>
          </div>
          <div class="code" id="java" tabindex="0">${p.java.map((l, i) => `<div class="ln${map[i] ? '' : ' nomap'}" data-j="${i + 1}"><span class="no">${i + 1}</span><span class="tx">${hiJava(l) || ' '}</span></div>`).join('')}</div>`
          : `
          <div class="pane-head">${icon('alert')}<span class="path">변환을 막는 구문</span><span class="lang">${n(p.blockers.length)}건</span></div>
          <div class="java-empty">
            ${p.fatal ? `<div class="alert err">${icon('alert')}<div><b>소스를 분석하지 못했습니다</b><p class="mono">${esc(p.fatal)}</p></div></div>` :
            `<div class="alert warn">${icon('alert')}<div><b>Java 코드를 만들지 않았습니다</b><p>아래 구문을 변환기가 아직 처리하지 못합니다. 하나라도 남아 있으면 잘못된 코드를 내지 않도록 변환을 멈춥니다. 항목을 누르면 원본 위치로 이동합니다.</p></div></div>`}
            <div class="blockers" id="blockers">${(p.blockers || []).map((b, i) => `
              <button type="button" data-b="${i}" ${b.inSource ? '' : 'disabled'}>
                <span class="b-line">${b.inSource ? `${b.line}행` : esc(`${b.file || ''}:${b.line}`)}</span>
                <span>${esc(b.summary)}</span>
                <span class="b-msg">${esc(b.message)}</span>
              </button>`).join('')}</div>
          </div>`}
        </section>
        <section class="pane ai-pane" id="aiPane" aria-label="AI 검토"></section>
      </div>`;

    const cobolEl = document.getElementById('cobol');
    const javaEl = document.getElementById('java');
    let lit = [];
    const clear = () => { lit.forEach((e) => e.classList.remove('hl')); lit = []; };
    const light = (el) => { if (el) { el.classList.add('hl'); lit.push(el); } };
    const center = (pane, el) => { if (pane && el) pane.scrollTop = Math.max(0, el.offsetTop - pane.clientHeight / 3); };
    const showSide = (side) => {
      const split = document.getElementById('split');
      split.dataset.show = side;
      main.querySelectorAll('[data-show]').forEach((t) => { if (t.classList.contains('tab')) t.setAttribute('aria-selected', String(t.dataset.show === side)); });
    };

    const selectCobol = (ln, scrollCobol, scrollJava) => {
      clear();
      const cEl = cobolEl.querySelector(`[data-c="${ln}"]`);
      light(cEl);
      const js = cobolToJava.get(ln) || [];
      js.forEach((j) => light(javaEl && javaEl.querySelector(`[data-j="${j}"]`)));
      if (scrollCobol) center(cobolEl, cEl);
      if (scrollJava && javaEl && js.length) center(javaEl, javaEl.querySelector(`[data-j="${js[0]}"]`));
      (blockLines.get(ln) || []).forEach((bi) => { const b = main.querySelector(`[data-b="${bi}"]`); if (b) b.setAttribute('aria-current', 'true'); });
      return js.length;
    };

    cobolEl.addEventListener('click', (e) => {
      const row = e.target.closest('[data-c]');
      if (!row || row.classList.contains('nomap')) return;
      main.querySelectorAll('[data-b][aria-current]').forEach((b) => b.removeAttribute('aria-current'));
      const ln = Number(row.dataset.c);
      const cnt = selectCobol(ln, false, true);
      if (hasJava && cnt && window.matchMedia('(max-width: 860px)').matches) { showSide('java'); center(javaEl, javaEl.querySelector('.hl')); }
    });
    if (javaEl) {
      javaEl.addEventListener('click', (e) => {
        const row = e.target.closest('[data-j]');
        if (!row) return;
        const c = map[Number(row.dataset.j) - 1];
        if (!c) return;
        selectCobol(c, true, false);
        if (window.matchMedia('(max-width: 860px)').matches) { showSide('cobol'); center(cobolEl, cobolEl.querySelector('.hl')); }
      });
    }
    const blockersEl = document.getElementById('blockers');
    if (blockersEl) {
      blockersEl.addEventListener('click', (e) => {
        const b = e.target.closest('[data-b]');
        if (!b) return;
        main.querySelectorAll('[data-b][aria-current]').forEach((x) => x.removeAttribute('aria-current'));
        const item = p.blockers[Number(b.dataset.b)];
        selectCobol(item.line, true, false);
        b.setAttribute('aria-current', 'true');
        if (window.matchMedia('(max-width: 860px)').matches) { showSide('cobol'); center(cobolEl, cobolEl.querySelector('.hl')); }
      });
    }
    main.querySelectorAll('.tab[data-show]').forEach((t) => t.addEventListener('click', () => showSide(t.dataset.show)));
    document.getElementById('pick').addEventListener('change', (e) => App.go(`#/programs/${e.target.value}`));
    const gotoEl = document.getElementById('goto');
    gotoEl.addEventListener('keydown', (e) => {
      if (e.key !== 'Enter') return;
      const ln = parseInt(gotoEl.value, 10);
      if (!ln || ln < 1 || ln > p.cobol.length) { App.toast(`1~${p.cobol.length} 사이의 줄 번호를 입력해 주세요`); return; }
      showSide('cobol');
      selectCobol(ln, true, true);
    });
    const dl = document.getElementById('dl');
    if (dl) dl.addEventListener('click', async () => {
      try {
        await App.api(`/api/programs/${encodeURIComponent(p.id)}/download`, { method: 'POST' });
      } catch (e) {
        if (e.status !== 401) App.toast(e.message);
        return;
      }
      const blob = new Blob([p.java.join('\n')], { type: 'text/x-java' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = p.javaFile;
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 1000);
    });
    // AI 검토 패널
    const split = document.getElementById('split');
    const tabsEl = main.querySelector('.pane-tabs');
    const aiBtn = document.getElementById('aiBtn');
    const aiPane = document.getElementById('aiPane');
    let ai = null;
    const setAi = (open) => {
      split.classList.toggle('ai-open', open);
      tabsEl.classList.toggle('ai-open', open);
      aiBtn.setAttribute('aria-pressed', String(open));
      if (open && !ai) {
        ai = App.aiPanel(aiPane, p, (lang, ln) => {
          const narrow = window.matchMedia('(max-width: 860px)').matches;
          if (narrow) setAi(false);
          if (lang === 'cobol' || !javaEl) {
            if (ln < 1 || ln > p.cobol.length) { App.toast(`COBOL ${ln}행은 없습니다`); return; }
            showSide('cobol');
            selectCobol(ln, true, true);
          } else {
            const row = javaEl.querySelector(`[data-j="${ln}"]`);
            if (!row) { App.toast(`Java ${ln}행은 없습니다`); return; }
            showSide('java');
            const c = map[ln - 1];
            if (c) selectCobol(c, true, false); else clear();
            light(row);
            center(javaEl, row);
          }
        }, alive);
      }
      const q = new URLSearchParams((location.hash.split('?')[1]) || '');
      if (open) q.set('ai', '1'); else q.delete('ai');
      const qs = q.toString();
      history.replaceState(null, '', `#/programs/${encodeURIComponent(p.id)}${qs ? `?${qs}` : ''}`);
    };
    aiBtn.addEventListener('click', () => setAi(!split.classList.contains('ai-open')));
    aiPane.addEventListener('click', (e) => { if (e.target.closest('[data-ai-close]')) setAi(false); });
    window.addEventListener('hashchange', () => { if (ai) ai.abort(); }, { once: true });
    if (query.ai === '1') setAi(true);

    const covTg = document.getElementById('covToggle');
    if (covTg) covTg.addEventListener('change', () => document.getElementById('cobol').classList.toggle('show-cov', covTg.checked));

    const cj = document.getElementById('copyJava');
    if (cj) cj.addEventListener('click', () => App.copy(p.java.join('\n'), 'Java 코드'));

    // 처음 열 때: 지정한 줄 또는 첫 번째 막는 구문 / 첫 실행 문장으로
    const start = Number(query.line) || (p.blockers || []).find((b) => b.inSource)?.line || 0;
    if (start) selectCobol(start, true, true);
  };
})();
