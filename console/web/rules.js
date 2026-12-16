/* 비교 규칙: 동등성 판정에서 받아들일 차이(예외)와 화면·보고서에서 가릴 필드(마스킹). 제안 → 다른 담당자 승인 */
(function () {
  'use strict';
  const { esc, n, icon } = App;

  App.RULE_TYPES = {
    ignore: { label: '무시', help: '이 필드의 차이를 판정에서 빼고 봅니다.' },
    tolerance: { label: '허용 오차', help: '두 값의 차이가 이 값 이하면 받아들입니다. 숫자 필드에만 씁니다.' },
    trim: { label: '뒤 공백 무시', help: '끝 공백만 다르면 받아들입니다.' },
    pattern: { label: '패턴 일치', help: '원본·변환본 값이 모두 이 정규식에 맞으면 받아들입니다. 예) 처리 시각.' },
    mask: { label: '마스킹', help: '판정은 그대로 두고 화면·증적·AI 전송에서 값을 **** 로 가립니다. 보안관리자가 승인합니다.' },
  };
  const STATE = {
    proposed: ['info', '승인 대기'], approved: ['ok', '적용 중'], rejected: ['err', '반려'], retired: ['mute', '폐기'],
  };
  App.ruleBadge = (st) => { const s = STATE[st] || ['mute', st]; return `<span class="badge ${s[0]}">${esc(s[1])}</span>`; };
  App.ruleType = (r) => `${esc((App.RULE_TYPES[r.type] || { label: r.type }).label)}${r.value ? ` <span class="mono">${esc(r.value)}</span>` : ''}`;
  App.ACTIONS.COMPARE_RULE_PROPOSED = '비교 규칙 제안';
  App.ACTIONS.COMPARE_RULE_APPROVED = '비교 규칙 승인';
  App.ACTIONS.COMPARE_RULE_REJECTED = '비교 규칙 반려';
  App.ACTIONS.COMPARE_RULE_RETIRED = '비교 규칙 폐기';
  App.ACTION_GROUPS.splice(4, 0, ['비교 규칙', ['COMPARE_RULE_PROPOSED', 'COMPARE_RULE_APPROVED', 'COMPARE_RULE_REJECTED', 'COMPARE_RULE_RETIRED']]);
  App.canProposeRule = () => ['dev', 'qa'].includes(App.role());

  /** 필드 하나에 대한 규칙 제안 (동등성 검증 상세의 필드 차이에서 연다). */
  App.proposeRule = ({ program, file, field, numeric, onDone }) => {
    const types = Object.entries(App.RULE_TYPES).filter(([k]) => k !== 'tolerance' || numeric);
    App.modal({
      title: '비교 규칙 제안',
      submit: '제안하기',
      body: `<dl class="kv" style="margin-bottom:14px"><dt>프로그램</dt><dd class="mono">${esc(program)}</dd><dt>산출물</dt><dd class="mono">${esc(file)}</dd><dt>필드</dt><dd class="mono">${esc(field)}</dd></dl>
        <fieldset class="field rule-types"><legend>규칙 종류</legend>${types.map(([k, t], i) => `
          <label class="radio"><input type="radio" name="type" value="${k}" ${i === 0 ? 'checked' : ''}><span><b>${esc(t.label)}</b><small>${esc(t.help)}</small></span></label>`).join('')}</fieldset>
        <label class="field" id="valWrap" hidden><span id="valLabel">값</span><input class="input-plain" name="value" autocomplete="off"></label>
        <label class="field" style="margin-top:12px"><span>이 차이를 받아들이는 이유 <small>10자 이상 · 승인자와 감사 기록에 남습니다</small></span><textarea name="reason" rows="3" required></textarea></label>
        <p class="sub" style="margin:10px 0 0">기본 판정은 계속 바이트 비교입니다. 승인된 규칙은 "승인된 비교 예외로 통과"로 따로 표시됩니다.</p>`,
      onSubmit: async (f) => {
        const type = f.type.value;
        await App.api('/api/rules', { method: 'POST', json: { program, file, field, type, value: f.value.value, reason: f.reason.value } });
        App.toast('비교 규칙을 제안했습니다. 승인되면 판정에 반영됩니다.');
        if (onDone) onDone();
      },
    });
    const f = document.querySelector('#modal form');
    const sync = () => {
      const t = f.type.value;
      const wrap = f.querySelector('#valWrap');
      wrap.hidden = !(t === 'tolerance' || t === 'pattern');
      f.querySelector('#valLabel').textContent = t === 'tolerance' ? '허용 오차 (절댓값)' : '정규식';
      f.value.placeholder = t === 'tolerance' ? '예) 0.01' : '예) ^\\d{2}:\\d{2}:\\d{2}$';
    };
    f.querySelectorAll('[name=type]').forEach((r) => r.addEventListener('change', sync));
    sync();
  };

  App.views.rules = async (main, params, q, alive) => {
    main.innerHTML = App.skeleton(6);
    const d = await App.api('/api/rules');
    if (!alive()) return;
    const tabs = [['open', '승인 대기', (r) => r.state === 'proposed'], ['active', '적용 중', (r) => r.state === 'approved'], ['all', '전체', () => true], ['closed', '반려·폐기', (r) => r.state === 'rejected' || r.state === 'retired']];
    const mine = d.rules.filter((r) => r.actions.length);
    const tab = q.tab || (d.rules.some((r) => r.state === 'proposed') ? 'open' : 'active');
    const cur = tabs.find((t) => t[0] === tab) || tabs[0];
    const list = d.rules.filter(cur[2]);
    main.innerHTML = `${App.head([['비교 규칙']], '비교 규칙', '바이트 비교에서 받아들일 차이와 가릴 필드를 정합니다. 제안한 사람이 아닌 승인자(마스킹은 보안관리자)가 승인해야 적용됩니다.')}
      <div class="queue" style="grid-template-columns:repeat(3,minmax(0,1fr))">
        <div class="q ${d.rules.some((r) => r.state === 'proposed') ? 'warn' : ''}" style="cursor:default"><span class="q-label">${icon('clock')}승인 대기</span><span class="q-value">${n(d.rules.filter((r) => r.state === 'proposed').length)}<small>건</small></span><span class="q-foot">내가 처리할 수 있는 건 ${n(mine.filter((r) => r.state === 'proposed').length)}건</span></div>
        <div class="q" style="cursor:default"><span class="q-label">${icon('filter')}적용 중인 예외</span><span class="q-value">${n(d.rules.filter((r) => r.state === 'approved' && r.type !== 'mask').length)}<small>건</small></span><span class="q-foot">판정에 "승인된 비교 예외"로 반영</span></div>
        <div class="q" style="cursor:default"><span class="q-label">${icon('lock')}마스킹</span><span class="q-value">${n(d.rules.filter((r) => r.state === 'approved' && r.type === 'mask').length)}<small>건</small></span><span class="q-foot">화면·증적·AI 전송에서 가림</span></div>
      </div>
      <section class="card">
        <div class="toolbar"><div class="tabs" role="tablist" aria-label="규칙 상태">${tabs.map(([k, label, fn]) => `<a class="tab" role="tab" href="#/rules?tab=${k}" aria-selected="${k === cur[0]}">${label}<span class="cnt">${d.rules.filter(fn).length}</span></a>`).join('')}</div></div>
        ${list.length ? `<div class="table-wrap"><table class="t rules-t">
          <thead><tr><th>규칙</th><th>프로그램</th><th class="hide-sm">산출물</th><th>필드</th><th>종류</th><th class="hide-lg">사유</th><th>상태</th><th class="hide-sm">제안자</th><th class="hide-sm">결정자</th><th class="hide-sm">일시</th><th><span class="vh">처리</span></th></tr></thead>
          <tbody>${list.map((r) => `<tr>
            <td class="mono nowrap">${esc(r.id)}</td>
            <td class="nowrap"><a class="prog" href="#/runs?program=${esc(r.program)}">${esc(r.program)}</a></td>
            <td class="hide-sm mono nowrap">${esc(r.file)}</td>
            <td class="mono ell" title="${esc(r.field)}">${esc(r.field === '*' ? '전체 필드' : r.field)}</td>
            <td class="nowrap">${App.ruleType(r)}</td>
            <td class="hide-lg ell" title="${esc(r.reason)}">${esc(r.reason)}</td>
            <td class="nowrap">${App.ruleBadge(r.state)}</td>
            <td class="hide-sm nowrap">${esc(r.proposedByName)}</td>
            <td class="hide-sm nowrap">${r.decidedByName ? esc(r.decidedByName) : '<span class="sub">—</span>'}</td>
            <td class="hide-sm nowrap num">${App.fmt(r.decidedAt || r.proposedAt)}</td>
            <td class="nowrap">${r.actions.length ? `<button class="btn sm ${r.state === 'proposed' ? 'primary' : ''}" type="button" data-act="${esc(r.id)}">${r.state === 'proposed' ? '처리' : '폐기'}</button>` : `<button class="btn sm" type="button" data-view="${esc(r.id)}">보기</button>`}</td>
          </tr>`).join('')}</tbody></table></div>`
        : `<div class="empty">${icon('filter')}<h3>${cur[0] === 'open' ? '승인을 기다리는 규칙이 없습니다' : '해당하는 규칙이 없습니다'}</h3>
            <p>${App.canProposeRule() ? '동등성 검증 상세에서 다른 필드의 "규칙 제안"을 누르면 여기에 올라옵니다.' : '전환 개발자·검토자가 동등성 검증 상세에서 규칙을 제안하면 여기에 올라옵니다.'}</p><a class="btn" href="#/runs">동등성 검증으로</a></div>`}
      </section>`;
    const byId = Object.fromEntries(d.rules.map((r) => [r.id, r]));
    const reload = () => App.views.rules(main, params, q, alive);
    main.querySelectorAll('[data-view]').forEach((b) => b.addEventListener('click', () => showRule(byId[b.dataset.view])));
    main.querySelectorAll('[data-act]').forEach((b) => b.addEventListener('click', () => act(byId[b.dataset.act], reload)));
  };

  function summary(r) {
    return `<dl class="kv rule-kv"><dt>프로그램</dt><dd class="mono">${esc(r.program)}</dd><dt>산출물·필드</dt><dd class="mono">${esc(r.file)} · ${esc(r.field === '*' ? '전체 필드' : r.field)}</dd>
      <dt>종류</dt><dd>${App.ruleType(r)}</dd><dt>사유</dt><dd>${esc(r.reason)}</dd><dt>제안</dt><dd>${esc(r.proposedByName)} · ${App.fmt(r.proposedAt)}</dd>
      ${r.decidedByName ? `<dt>결정</dt><dd>${esc(r.decidedByName)} · ${App.fmt(r.decidedAt)} · ${App.ruleBadge(r.state)}</dd>` : ''}</dl>`;
  }
  function showRule(r) {
    App.modal({ title: `비교 규칙 ${esc(r.id)}`, body: summary(r) });
  }
  function act(r, reload) {
    const proposed = r.state === 'proposed';
    App.modal({
      title: proposed ? `비교 규칙 ${esc(r.id)} 처리` : `비교 규칙 ${esc(r.id)} 폐기`,
      submit: proposed ? '처리하기' : '폐기하기',
      danger: !proposed,
      body: `${summary(r)}
        ${proposed ? `<fieldset class="field" style="margin-top:14px"><legend>결정</legend>
          <label class="radio"><input type="radio" name="decision" value="approve" checked><span><b>승인</b><small>${r.type === 'mask' ? '이 필드를 화면·증적·AI 전송에서 가립니다.' : '이 차이를 "승인된 비교 예외"로 받아들입니다.'}</small></span></label>
          <label class="radio"><input type="radio" name="decision" value="reject"><span><b>반려</b><small>사유를 10자 이상 적어 주세요.</small></span></label></fieldset>`
        : `<div class="alert" style="margin-top:12px">${icon('alert')}<div><b>폐기하면 ${esc(r.program)}의 진행 중·확정 승인이 무효가 됩니다</b><p>이 규칙 없이 다시 검토·승인을 받아야 합니다.</p></div></div>`}
        <label class="field" style="margin-top:12px"><span>의견 <small>${proposed ? '반려할 때는 10자 이상' : '폐기 사유 10자 이상'}</small></span><textarea name="comment" rows="2"></textarea></label>
        <div style="margin-top:12px">${App.reauthField()}</div>`,
      onSubmit: async (f) => {
        const action = proposed ? f.decision.value : 'retire';
        await App.api(`/api/rules/${encodeURIComponent(r.id)}/${action}`, { method: 'POST', json: { comment: f.comment.value, password: f.pw.value } });
        App.toast({ approve: '규칙을 승인했습니다.', reject: '규칙을 반려했습니다.', retire: '규칙을 폐기했습니다.' }[action]);
        reload();
      },
    });
  }
})();
