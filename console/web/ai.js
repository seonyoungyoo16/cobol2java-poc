/* AI 검토 패널: 코드 비교 화면 오른쪽. Claude 의견을 스트림으로 받아 보여 주고, 줄 표기를 누르면 해당 줄로 이동한다. */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  // 제한된 마크다운: ## 제목, - 목록, 번호 목록, ```코드```, `코드`, **굵게**. 먼저 이스케이프하고 형식만 입힌다.
  function inline(s) {
    let h = esc(s);
    h = h.replace(/`([^`]+)`/g, '<code>$1</code>');
    h = h.replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>');
    // 줄 표기 → 이동 버튼. "COBOL 120~126행", "Java 45행", "COBOL 172·180행"
    h = h.replace(/(COBOL|Java)\s*(\d+)(?:\s*[~\-–]\s*(\d+))?\s*행/g, (m, lang, a, b) =>
      `<button type="button" class="ref" data-lang="${lang === 'COBOL' ? 'cobol' : 'java'}" data-line="${a}">${lang} ${a}${b ? `~${b}` : ''}행</button>`);
    return h;
  }
  function render(md) {
    const out = [];
    const lines = md.replace(/\r/g, '').split('\n');
    let list = null;
    let code = null;
    let para = [];
    const flushPara = () => { if (para.length) { out.push(`<p>${inline(para.join(' '))}</p>`); para = []; } };
    const li = (x) => `<li>${inline(x.text)}${x.subs.length ? `<ul>${x.subs.map((t) => `<li>${inline(t)}</li>`).join('')}</ul>` : ''}</li>`;
    const flushList = () => { if (list) { out.push(`<${list.tag}>${list.items.map(li).join('')}</${list.tag}>`); list = null; } };
    const last = () => list.items[list.items.length - 1];
    for (const raw of lines) {
      if (code) {
        if (/^\s*```/.test(raw)) { out.push(`<pre class="ai-code"><code>${esc(code.join('\n'))}</code></pre>`); code = null; } else code.push(raw);
        continue;
      }
      if (/^\s*```/.test(raw)) { flushPara(); flushList(); code = []; continue; }
      const hm = raw.match(/^\s*#{1,4}\s+(.*)$/);
      if (hm) { flushPara(); flushList(); out.push(`<h3>${inline(hm[1])}</h3>`); continue; }
      const lm = raw.match(/^(\s*)([-*]|\d+[.)])\s+(.*)$/);
      if (lm) {
        flushPara();
        const tag = /\d/.test(lm[2]) ? 'ol' : 'ul';
        const nested = lm[1].length >= 2 && list;
        if (list && list.tag !== tag && !nested) flushList();
        if (!list) list = { tag, items: [] };
        if (nested) last().subs.push(lm[3]);
        else list.items.push({ text: lm[3], subs: [] });
        continue;
      }
      if (!raw.trim()) { flushPara(); flushList(); continue; }
      if (list && /^\s{2,}\S/.test(raw)) {
        const it = last();
        if (it.subs.length) it.subs[it.subs.length - 1] += ' ' + raw.trim(); else it.text += ' ' + raw.trim();
        continue;
      }
      flushList();
      para.push(raw.trim());
    }
    if (code) out.push(`<pre class="ai-code"><code>${esc(code.join('\n'))}</code></pre>`);
    flushPara();
    flushList();
    return out.join('');
  }
  App.renderReview = render;

  const tokens = (r) => `입력 ${n(r.inputTokens)} · 출력 ${n(r.outputTokens)} 토큰`;

  /**
   * host: 패널을 넣을 요소. p: 프로그램 응답. jump(lang, line): 줄 이동.
   */
  App.aiPanel = (host, p, jump, alive) => {
    let info = null;
    let ctrl = null;
    let text = '';
    let model = null;
    let state = 'loading';
    let error = '';
    let current = null;
    let raf = 0;

    const head = () => `
      <div class="pane-head">${icon('review')}<span class="path" style="font-family:var(--font)">AI 검토</span>
        <span class="lang">${info ? esc(info.taskLabel) : ''}</span><span class="sp"></span>
        <button class="icon-btn" type="button" data-ai-close aria-label="AI 검토 닫기">${icon('x')}</button>
      </div>`;
    const footer = `<p class="ai-foot">${icon('shield')}AI 의견은 참고용입니다. 제안을 반영한 코드는 동등성 검증을 다시 통과해야 합니다.</p>`;
    const what = () => info.task === 'review'
      ? '원본 COBOL과 변환된 Java를 함께 읽고, 결과가 달라질 수 있는 지점과 코드 다듬기 제안, 추가할 검증 데이터를 정리합니다.'
      : '변환을 막는 구문마다 원본에서의 의미와 Java 처리 방법, 변환기에 추가할 규칙을 정리합니다.';

    function policyNote() {
      const pol = info.policy;
      if (pol.mode !== 'gateway') {
        return `<div class="alert warn">${icon('lock')}<div><b>AI 외부 전송이 꺼져 있습니다</b><p>정보보호부 정책에 따라 원본 소스를 외부 AI로 보내지 않습니다. 필요하면 보안관리자에게 허용을 요청하세요.</p>${pol.changedAt ? `<p class="sub">정책 변경 ${App.fmt(pol.changedAt)} · ${esc(pol.changedByName || '')}</p>` : ''}</div></div>`;
      }
      return `<div class="alert info">${icon('send')}<div><b>사내 게이트웨이로만 전송합니다</b><p><span class="mono">${esc(pol.host)}</span> · 오늘 ${n(pol.today)}/${n(pol.daily)}건 · 보내기 전에 파일 목록을 확인합니다.</p></div></div>`;
    }

    function body() {
      if (state === 'loading') return `<div class="ai-body">${App.skeleton(5)}</div>`;
      if (state === 'load-error') return `<div class="ai-body">${App.errorView({ message: error }, false)}</div>`;
      const pol = info.policy;
      const open = pol.mode === 'gateway';
      const running = state === 'running';
      const r = current;
      let top = '';
      if (running) {
        top = `<div class="ai-status" role="status">${icon('refresh', 'spin')}<span>${text ? '작성 중' : '원본과 변환본을 읽고 있습니다'} · ${esc(info.models.find((m) => m.id === model)?.label || model)}</span>
          <span class="sp"></span><button class="btn sm" type="button" data-ai-stop>${icon('stop')}중지</button></div>`;
      } else if (state === 'error') {
        top = `<div class="alert err" role="alert">${icon('alert')}<div><b>검토를 마치지 못했습니다</b><p>${esc(error)}</p></div></div>`;
      }
      const meta = r && !running ? `<div class="ai-meta">
            <span class="badge info">${esc(r.modelLabel || r.model)}</span>
            <span>${App.time(r.createdAt)}</span><span>${r.seconds != null ? `${r.seconds}초` : ''}</span><span class="tok">${tokens(r)}</span>
          </div>
          ${r.stale ? `<div class="alert warn">${icon('alert')}<div><b>검토 뒤에 소스가 바뀌었습니다</b><p>원본이나 변환본이 이 검토 이후 달라졌습니다. 다시 검토해 주세요.</p></div></div>` : ''}
          ${r.truncated ? `<div class="alert warn">${icon('alert')}<div><b>응답이 길이 제한에서 끊겼습니다</b><p>뒷부분이 빠졌을 수 있습니다.</p></div></div>` : ''}` : '';
      let controls = '';
      if (!info.canRequest) {
        controls = '<p class="sub">AI 검토 요청은 전환 개발자와 검토자만 할 수 있습니다.</p>';
      } else if (open && !info.available) {
        controls = `<div class="alert warn">${icon('alert')}<div><b>AI 검토를 쓸 수 없습니다</b><p>${esc(info.unavailableReason)}</p></div></div>`;
      } else if (!running) {
        const models = info.models.filter((m) => !open || pol.models.includes(m.id));
        if (!models.some((m) => m.id === model) && models.length) model = models[0].id;
        controls = `<div class="ai-controls">
          <label class="ai-field"><span>모델</span>
            <select class="select" id="aiModel" ${open ? '' : 'disabled'} aria-label="AI 모델">
              ${models.map((m) => `<option value="${esc(m.id)}" ${m.id === model ? 'selected' : ''}>${esc(m.label)} · ${esc(m.note)}</option>`).join('')}
            </select></label>
          <button class="btn ${open && !r ? 'primary' : ''}" type="button" data-ai-run ${open ? '' : 'disabled'}>${icon(open ? 'send' : 'lock')}${r ? '다시 검토' : state === 'error' ? '다시 시도' : '검토 요청'}</button>
        </div>`;
      }
      const intro = !r && !running && state !== 'error' && open && info.canRequest ? `
        <div class="ai-intro">
          <p>${what()}</p>
          <p class="ai-note">${icon('send')}<span>이 프로그램의 원본 COBOL${info.task === 'review' ? '과 변환 Java' : ''}, 사용하는 카피북이 사내 게이트웨이 <span class="mono">${esc(pol.host)}</span>를 거쳐 AI 서버(${esc(info.models[0].provider)})로 전송됩니다.</span></p>
        </div>` : '';
      const shown = running ? text : r ? r.text : '';
      return `<div class="ai-body" id="aiBody">${policyNote()}${top}${intro}${controls}${meta}
        ${shown ? `<article class="ai-doc" id="aiDoc">${render(shown)}</article>` : ''}
        ${footer}</div>`;
    }

    function draw() {
      if (!alive()) return;
      host.innerHTML = head() + body();
    }
    function drawDoc() {
      raf = 0;
      if (!alive()) return;
      const bodyEl = document.getElementById('aiBody');
      let doc = document.getElementById('aiDoc');
      if (!bodyEl) return;
      const stick = bodyEl.scrollHeight - bodyEl.scrollTop - bodyEl.clientHeight < 60;
      if (!doc) { draw(); doc = document.getElementById('aiDoc'); } else doc.innerHTML = render(text);
      const st = host.querySelector('.ai-status span');
      if (st) st.textContent = `작성 중 · ${info.models.find((m) => m.id === model)?.label || model}`;
      const b2 = document.getElementById('aiBody');
      if (stick && b2) b2.scrollTop = b2.scrollHeight;
    }

    async function confirmSend() {
      const sel = document.getElementById('aiModel');
      if (sel) model = sel.value;
      let pv;
      try {
        pv = await App.api(`/api/assist/${encodeURIComponent(p.id)}/preview`);
      } catch (e) {
        if (e.status === 401) return;
        if (e.status === 403) { App.toast(e.message); reload(); return; }
        state = 'error'; error = e.message; draw();
        return;
      }
      const label = info.models.find((m) => m.id === model)?.label || model;
      App.modal({ title: 'AI 검토 요청 전 확인', submit: '전송하고 검토', wide: true,
        body: `<dl class="kv"><dt>목적지</dt><dd class="mono">${esc(pv.url)}</dd><dt>모델</dt><dd>${esc(label)} <span class="mono sub">${esc(model)}</span></dd><dt>오늘 사용</dt><dd>${n(pv.today)}/${n(pv.daily)}건</dd></dl>
          <table class="t compact"><thead><tr><th>보낼 파일</th><th class="r">크기</th></tr></thead><tbody>
          ${pv.files.map((f) => `<tr><td class="mono">${esc(f.name)}</td><td class="r">${App.bytes(f.bytes)}</td></tr>`).join('')}
          <tr class="sum"><td>합계 ${pv.files.length}개</td><td class="r">${App.bytes(pv.bytes)}</td></tr></tbody></table>
          <p class="sub">검증 데이터 내용과 입력 파일은 보내지 않습니다. 검증 기록은 데이터셋 이름·입력 파일 크기·레코드 수·일치 여부만 보냅니다. 전송 내용의 SHA-256 <span class="mono">${esc(String(pv.sha256).slice(0, 16))}…</span>와 요청자가 감사 기록에 남습니다.</p>`,
        onSubmit: () => {
          if (pv.today >= pv.daily) return '오늘 전송 한도를 모두 썼습니다. 내일 다시 요청하거나 보안관리자에게 한도 조정을 요청하세요.';
          setTimeout(() => start(pv.sha256), 0);
          return undefined;
        } });
    }

    async function reload() {
      try {
        const sel = model;
        info = await App.api(`/api/assist/${encodeURIComponent(p.id)}`);
        model = sel;
      } catch (e) { /* 그대로 둔다 */ }
      draw();
    }

    async function start(sha256) {
      ctrl = new AbortController();
      state = 'running';
      text = '';
      error = '';
      draw();
      try {
        const res = await App.api(`/api/assist/${encodeURIComponent(p.id)}`, {
          method: 'POST', json: { model, sha256 }, signal: ctrl.signal, raw: true,
        });
        const reader = res.body.getReader();
        const dec = new TextDecoder();
        let buf = '';
        let finished = false;
        for (;;) {
          const { value, done } = await reader.read();
          if (done) break;
          buf += dec.decode(value, { stream: true });
          let i;
          while ((i = buf.indexOf('\n')) >= 0) {
            const line = buf.slice(0, i).trim();
            buf = buf.slice(i + 1);
            if (!line) continue;
            const ev = JSON.parse(line);
            if (ev.type === 'delta') {
              text += ev.text;
              if (!raf) raf = requestAnimationFrame(drawDoc);
            } else if (ev.type === 'done') {
              current = ev.result;
              state = 'idle';
              finished = true;
            } else if (ev.type === 'error') {
              throw new Error(ev.message);
            }
          }
        }
        if (!finished) throw new Error('응답이 중간에 끊겼습니다. 다시 시도해 주세요.');
        App.toast('AI 검토를 저장했습니다');
      } catch (e) {
        if (e.name === 'AbortError') { state = 'idle'; App.toast('검토를 중지했습니다'); } else if (e.status === 401) { state = 'idle'; } else { state = 'error'; error = e.message; }
      } finally {
        ctrl = null;
        if (raf) { cancelAnimationFrame(raf); raf = 0; }
        draw();
        reload();
      }
    }

    host.addEventListener('click', (e) => {
      if (e.target.closest('[data-ai-run]')) confirmSend();
      else if (e.target.closest('[data-ai-stop]') && ctrl) ctrl.abort();
      else {
        const ref = e.target.closest('.ref');
        if (ref) jump(ref.dataset.lang, Number(ref.dataset.line));
      }
    });
    host.addEventListener('change', (e) => { if (e.target.id === 'aiModel') model = e.target.value; });

    (async () => {
      draw();
      try {
        info = await App.api(`/api/assist/${encodeURIComponent(p.id)}`);
        model = (info.saved && info.saved.requestedModel) || (info.models.find((m) => m.default) || info.models[0]).id;
        current = info.saved;
        state = 'idle';
      } catch (e) {
        state = 'load-error';
        error = e.message;
      }
      draw();
    })();

    return { abort: () => { if (ctrl) ctrl.abort(); } };
  };
})();
