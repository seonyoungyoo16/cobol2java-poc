/* 정적 위험 규칙: 등급 배지, 위험 카드(승인 상세·코드 비교에서 같이 쓴다) */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  const SEV = { high: ['err', '높음'], medium: ['warn', '보통'], low: ['mute', '낮음'] };
  const ORDER = { high: 0, medium: 1, low: 2 };

  /** 등급 배지. href 를 주면 배지 자체가 링크(표 칸 하나에 항목 하나). */
  App.riskBadge = (grade, score, href, title) => {
    const [cls, label] = SEV[grade] || SEV.low;
    const tag = href ? 'a' : 'span';
    return `<${tag} class="badge ${cls}${href ? ' badge-link' : ''}"${href ? ` href="${esc(href)}"` : ''} title="${esc(title || `위험 점수 ${n(score || 0)}`)}">${label}<span class="num risk-score">${n(score || 0)}</span></${tag}>`;
  };

  App.riskCard = (risk, program) => {
    if (!risk) return '';
    const list = [...(risk.findings || [])].sort((a, b) => (ORDER[a.severity] - ORDER[b.severity]) || (a.line - b.line));
    const first = list.slice(0, 12);
    const row = (f) => `<tr>
        <td class="nowrap"><span class="badge ${SEV[f.severity][0]}">${SEV[f.severity][1]}</span></td>
        <td class="nowrap" title="${esc(f.why)}"><span class="mono">${esc(f.rule)}</span> ${esc(f.title)}</td>
        <td class="nowrap">${f.inSource ? `<a class="btn sm" href="#/programs/${esc(program)}?line=${f.line}">${n(f.line)}행</a>` : `<span class="mono sub">${esc(f.file)}:${n(f.line)}</span>`}</td>
        <td class="mono-sm risk-msg">${esc(f.message)}</td></tr>`;
    return `<section class="card risk-card" id="risk" aria-label="정적 위험 규칙">
      <div class="card-head"><h2>위험 규칙 <span class="hint">변환은 되지만 원본과 갈라지기 쉬운 구문 · 규칙 ${n(risk.rules)}종</span></h2>${App.riskBadge(risk.grade, risk.score)}</div>
      <div class="card-body">
        <div class="risk-counts">
          <span><b class="num">${n(risk.high)}</b> 높음</span><span><b class="num">${n(risk.medium)}</b> 보통</span><span><b class="num">${n(risk.low)}</b> 낮음</span>
        </div>
        ${risk.high ? `<p class="cov-p">${icon('alert')} 높음 ${n(risk.high)}건이 있어 검토 완료 때 이 항목들을 확인했다는 확인이 하나 더 필요합니다.</p>` : ''}
        ${list.length ? `<div class="table-wrap"><table class="t risk-t">
          <thead><tr><th>등급</th><th>규칙</th><th>원본</th><th>내용</th></tr></thead>
          <tbody>${first.map(row).join('')}</tbody>
          <tbody class="risk-more" hidden>${list.slice(12).map(row).join('')}</tbody></table></div>
          ${list.length > 12 ? `<button class="btn sm" type="button" data-risk-more style="margin-top:8px">나머지 ${n(list.length - 12)}건 보기</button>` : ''}`
          : `<p class="cov-p">${icon('check')}걸리는 규칙이 없습니다.</p>`}
      </div></section>`;
  };

  document.addEventListener('click', (e) => {
    const b = e.target.closest('[data-risk-more]');
    if (!b) return;
    const more = b.closest('.risk-card').querySelector('.risk-more');
    b.dataset.label = b.dataset.label || b.textContent;
    more.hidden = !more.hidden;
    b.textContent = more.hidden ? b.dataset.label : '접기';
  });
})();
