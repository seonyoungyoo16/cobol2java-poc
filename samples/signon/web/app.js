'use strict';

const $ = (id) => document.getElementById(id);
const state = { config: null, me: null, auditRows: [], auditFilter: 'all', unlockTarget: null };

const FUNC = { L: '로그인', C: '비밀번호 변경', U: '잠금 해제' };
const EVENT = {
  'SIGNON-OK': ['로그인 성공', 'ok'],
  'PW-EXPIRED': ['비밀번호 만료', 'warn'],
  'BAD-PASSWORD': ['비밀번호 오류', 'err'],
  'NO-SUCH-USER': ['없는 아이디', 'err'],
  'LOCKED-NOW': ['계정 잠김(5회 실패)', 'err'],
  'LOCKED': ['잠긴 계정 접근', 'err'],
  'DISABLED': ['사용 중지 계정', 'muted'],
  'PW-CHANGED': ['비밀번호 변경', 'ok'],
  'PW-POLICY': ['비밀번호 규칙 미충족', 'warn'],
  'UNLOCKED': ['잠금 해제', 'info'],
  'NOT-ADMIN': ['권한 없음', 'err'],
  'NO-TARGET': ['대상 아이디 없음', 'warn'],
  'BAD-REQUEST': ['잘못된 요청', 'err'],
  'FILE-ERROR': ['인증 파일 오류', 'err'],
};
const STATUS = { A: ['정상', 'ok'], L: ['잠김', 'err'], D: ['사용 중지', 'muted'] };
const SYMBOLS = '!#$%&()*+,-./:;<=>?@[]^_{|}~';

// ---------------------------------------------------------------- 공통

async function api(path, body) {
  const opt = body === undefined ? {} : {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  };
  const res = await fetch(path, { credentials: 'same-origin', ...opt });
  let data = null;
  try { data = await res.json(); } catch (e) { data = null; }
  return { status: res.status, data };
}

function el(tag, attrs, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') e.className = v; else if (k === 'text') e.textContent = v; else e.setAttribute(k, v);
  }
  for (const c of children) e.append(c);
  return e;
}

function badge(text, tone) { return el('span', { class: `badge badge-${tone}`, text }); }

function ts(s) {
  if (!s || s.length < 8) return '—';
  const d = `${s.slice(0, 4)}.${s.slice(4, 6)}.${s.slice(6, 8)}`;
  return s.length >= 14 ? `${d} ${s.slice(8, 10)}:${s.slice(10, 12)}:${s.slice(12, 14)}` : d;
}

function showAlert(box, tone, title, detail) {
  box.className = `alert alert-${tone}`;
  box.replaceChildren(el('div', {}, el('strong', { text: title }), ...(detail ? [document.createTextNode(detail)] : [])));
  box.hidden = false;
}

function hideAlert(box) { box.hidden = true; }

let toastTimer;
function toast(msg) {
  const t = $('toast');
  t.textContent = msg;
  t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.hidden = true; }, 4000);
}

function busy(btn, on, label) {
  btn.disabled = on;
  if (on) { btn.dataset.label = btn.textContent; btn.textContent = label; } else if (btn.dataset.label) btn.textContent = btn.dataset.label;
}

function failure(r) {
  const m = r.message || '';
  switch (r.code) {
    case 'INVALID':
      return ['아이디 또는 비밀번호가 맞지 않습니다.', r.remaining > 0 ? `5회 연속 틀리면 계정이 잠깁니다. 남은 횟수 ${r.remaining}회` : ''];
    case 'LOCKED':
      return m.includes('TOO MANY')
        ? ['비밀번호를 5회 연속 잘못 입력해 계정이 잠겼습니다.', '소속 부서 포털 관리자에게 잠금 해제를 요청하세요.']
        : ['잠긴 계정입니다.', '소속 부서 포털 관리자에게 잠금 해제를 요청하세요.'];
    case 'DISABLED': return ['사용이 중지된 계정입니다.', '소속 부서 포털 관리자에게 문의하세요.'];
    case 'POLICY':
      if (m.includes('TOO SHORT')) return ['새 비밀번호는 8자 이상이어야 합니다.', ''];
      if (m.includes('INVALID CHARACTERS')) return ['새 비밀번호에 쓸 수 없는 문자가 있습니다.', '공백, 따옴표, 역슬래시 등은 쓸 수 없습니다.'];
      if (m.includes('NEEDS')) return ['영문, 숫자, 기호를 각각 1자 이상 넣어 주세요.', ''];
      if (m.includes('DIFFER')) return ['현재 비밀번호와 다른 비밀번호를 입력하세요.', ''];
      return ['새 비밀번호가 규칙에 맞지 않습니다.', ''];
    case 'NO_TARGET': return ['해당 아이디의 사용자가 없습니다.', ''];
    case 'FORBIDDEN': return ['관리자만 잠금을 해제할 수 있습니다.', ''];
    case 'BAD_REQUEST': return ['요청을 처리할 수 없습니다.', ''];
    default: return ['인증 서버에 연결할 수 없습니다.', '잠시 후 다시 시도하세요. 계속되면 IT 서비스데스크(내선 2400)로 문의하세요.'];
  }
}

function networkError(box) {
  showAlert(box, 'error', '서버와 통신하지 못했습니다.', '네트워크 연결을 확인한 뒤 다시 시도하세요.');
}

// ---------------------------------------------------------------- 로그인

function showGate(view) {
  $('app').hidden = true;
  $('gate').hidden = false;
  $('view-signon').hidden = view !== 'signon';
  $('view-change').hidden = view !== 'change';
  (view === 'signon' ? $('signon-id') : ($('change-id').value ? $('change-pw') : $('change-id'))).focus();
}

$('signon-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const id = $('signon-id').value.trim();
  const pw = $('signon-pw').value;
  const box = $('signon-alert');
  $('signon-id').removeAttribute('aria-invalid');
  $('signon-pw').removeAttribute('aria-invalid');
  if (!id || !pw) {
    showAlert(box, 'error', !id ? '아이디를 입력하세요.' : '비밀번호를 입력하세요.');
    (!id ? $('signon-id') : $('signon-pw')).setAttribute('aria-invalid', 'true');
    (!id ? $('signon-id') : $('signon-pw')).focus();
    return;
  }
  const btn = $('signon-submit');
  busy(btn, true, '확인 중…');
  try {
    const { status, data } = await api('/api/signon', { userId: id, password: pw });
    if (status !== 200 || !data) { networkError(box); return; }
    if (data.code === 'OK') { hideAlert(box); $('signon-pw').value = ''; await enterApp(); return; }
    if (data.code === 'EXPIRED') {
      hideAlert(box);
      $('change-id').value = data.userId;
      $('change-pw').value = pw;
      $('signon-pw').value = '';
      openChange(true, data.daysLeft);
      return;
    }
    const [title, detail] = failure(data);
    showAlert(box, data.code === 'INVALID' ? 'error' : 'warn', title, detail);
    $('signon-pw').value = '';
    $('signon-pw').focus();
  } catch (err) {
    networkError(box);
  } finally {
    busy(btn, false);
  }
});

// ---------------------------------------------------------------- 비밀번호 변경

function openChange(forced, daysLeft) {
  hideAlert($('change-alert'));
  $('change-new').value = '';
  $('change-confirm').value = '';
  $('confirm-error').hidden = true;
  updateRules();
  if (forced) {
    $('change-lead').textContent = '비밀번호를 바꾼 뒤 로그인됩니다.';
    showAlert($('change-alert'), 'warn', '비밀번호 사용 기간(90일)이 지났습니다.',
      `${Math.abs(daysLeft)}일 전에 만료되었습니다. 새 비밀번호를 정해 주세요.`);
  } else {
    $('change-lead').textContent = '현재 비밀번호를 확인한 뒤 새 비밀번호로 바꿉니다.';
  }
  $('change-back').textContent = state.me ? '← 내 계정으로' : '← 로그인으로';
  showGate('change');
  if (forced) $('change-new').focus();
}

function rulesOf(pw) {
  const allowed = [...pw].every((c) => /[A-Za-z0-9]/.test(c) || SYMBOLS.includes(c));
  return {
    len: pw.length >= 8 && pw.length <= 16,
    letter: /[A-Za-z]/.test(pw),
    digit: /[0-9]/.test(pw),
    symbol: [...pw].some((c) => SYMBOLS.includes(c)),
    chars: allowed,
  };
}

function updateRules() {
  const pw = $('change-new').value;
  const r = rulesOf(pw);
  for (const li of $('rules').children) {
    const ok = r[li.dataset.rule];
    li.classList.toggle('met', pw.length > 0 && ok);
    li.classList.toggle('bad', pw.length > 0 && !ok && li.dataset.rule === 'chars');
  }
}

$('change-new').addEventListener('input', updateRules);
$('change-confirm').addEventListener('input', () => { $('confirm-error').hidden = true; $('change-confirm').removeAttribute('aria-invalid'); });

$('change-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const box = $('change-alert');
  const id = $('change-id').value.trim();
  const pw = $('change-pw').value;
  const nw = $('change-new').value;
  if (!id || !pw || !nw) {
    showAlert(box, 'error', '아이디, 현재 비밀번호, 새 비밀번호를 모두 입력하세요.');
    return;
  }
  if (nw !== $('change-confirm').value) {
    $('confirm-error').hidden = false;
    $('change-confirm').setAttribute('aria-invalid', 'true');
    $('change-confirm').focus();
    return;
  }
  const btn = $('change-submit');
  busy(btn, true, '변경 중…');
  try {
    const { status, data } = await api('/api/password', { userId: id, password: pw, newPassword: nw });
    if (status !== 200 || !data) { networkError(box); return; }
    if (data.code === 'OK') {
      $('change-pw').value = ''; $('change-new').value = ''; $('change-confirm').value = '';
      await enterApp();
      toast('비밀번호를 변경했습니다. 다음 변경 예정일까지 90일 남았습니다.');
      return;
    }
    const [title, detail] = failure(data);
    showAlert(box, data.code === 'POLICY' ? 'warn' : 'error', data.code === 'INVALID' ? '현재 비밀번호가 맞지 않습니다.' : title,
      data.code === 'INVALID' ? detail : detail);
    if (data.code === 'LOCKED' || data.code === 'DISABLED') return;
    (data.code === 'INVALID' ? $('change-pw') : $('change-new')).focus();
  } catch (err) {
    networkError(box);
  } finally {
    busy(btn, false);
  }
});

$('go-change').addEventListener('click', () => {
  $('change-id').value = $('signon-id').value.trim();
  $('change-pw').value = '';
  openChange(false);
});
$('change-back').addEventListener('click', () => { if (state.me) enterApp(); else showGate('signon'); });
$('go-help').addEventListener('click', () => { $('help-text').hidden = !$('help-text').hidden; });

for (const b of document.querySelectorAll('.pw-toggle')) {
  b.addEventListener('click', () => {
    const input = $(b.dataset.target);
    const show = input.type === 'password';
    input.type = show ? 'text' : 'password';
    b.textContent = show ? '숨기기' : '보기';
    b.setAttribute('aria-label', show ? '비밀번호 숨기기' : '비밀번호 보기');
  });
}
document.addEventListener('keyup', (e) => {
  if (e.target.type !== 'password' && !e.target.closest?.('.pw-wrap')) return;
  const caps = e.getModifierState && e.getModifierState('CapsLock');
  const hint = e.target.closest('.field')?.querySelector('.caps');
  if (hint) hint.hidden = !caps;
});

// ---------------------------------------------------------------- 로그인 후

async function enterApp() {
  const { status, data } = await api('/api/me');
  if (status !== 200) { state.me = null; showGate('signon'); return; }
  state.me = data;
  const admin = data.userType === 'A';
  $('gate').hidden = true;
  $('app').hidden = false;
  $('who-name').textContent = `${data.userName} 님`;
  $('who-role').textContent = admin ? '관리자' : '일반 사용자';
  $('avatar').textContent = (data.userName || data.userId).slice(0, 1);
  $('acc-name').textContent = data.userName;
  $('acc-id').textContent = data.userId;
  $('acc-role').textContent = admin ? '포털 관리자' : '일반 사용자';
  $('acc-last').textContent = ts(data.lastLogin);
  renderExpiry(data.pwChanged);
  $('workspace').classList.toggle('is-admin', admin);
  for (const id of ['admin-users', 'admin-audit', 'nav-admin', 'nav-audit']) $(id).hidden = !admin;
  await Promise.all([loadActivity(), admin ? loadUsers() : null, admin ? loadAudit() : null]);
}

function renderExpiry(changed) {
  if (!changed) return;
  const d = new Date(+changed.slice(0, 4), +changed.slice(4, 6) - 1, +changed.slice(6, 8));
  const today = new Date(); today.setHours(0, 0, 0, 0);
  const age = Math.round((today - d) / 86400000);
  const left = 90 - age;
  $('exp-left').textContent = left >= 0 ? `${left}일 남음` : `${-left}일 지남`;
  $('exp-bar').style.width = `${Math.max(0, Math.min(100, (left / 90) * 100))}%`;
  $('exp-meter').setAttribute('aria-valuenow', String(Math.max(0, left)));
  $('exp-changed').textContent = `마지막 변경 ${ts(changed)}`;
  $('expiry').classList.toggle('is-soon', left <= 14);
}

async function guard(promise) {
  const r = await promise;
  if (r.status === 401) {
    state.me = null;
    showGate('signon');
    showAlert($('signon-alert'), 'warn', '로그인이 만료되었습니다.', '30분 동안 사용하지 않으면 자동으로 로그아웃됩니다. 다시 로그인하세요.');
    throw new Error('signed out');
  }
  return r;
}

function eventCell(ev, rc) {
  const [label, tone] = EVENT[ev] || [`결과 ${rc}`, 'muted'];
  return badge(label, tone);
}

async function loadActivity() {
  const { data } = await guard(api('/api/me/activity'));
  const body = $('activity-table').tBodies[0];
  body.replaceChildren(...data.audit.map((a) => el('tr', {},
    el('td', { class: 'when', text: ts(a.at) }),
    el('td', { text: FUNC[a.function] || a.function }),
    el('td', {}, eventCell(a.event, a.rc)))));
  $('activity-empty').hidden = data.audit.length > 0;
}

async function loadUsers() {
  const { data } = await guard(api('/api/admin/users'));
  const body = $('users-table').tBodies[0];
  const n = { all: data.users.length, L: 0, D: 0 };
  body.replaceChildren(...data.users.map((u) => {
    if (u.status in n) n[u.status]++;
    const [label, tone] = STATUS[u.status] || [u.status, 'muted'];
    const action = el('td', { class: 'num' });
    if (u.status === 'L') {
      const b = el('button', { class: 'btn btn-secondary btn-sm', type: 'button', text: '잠금 해제' });
      b.addEventListener('click', () => openUnlock(u));
      action.append(b);
    }
    return el('tr', { class: u.status === 'L' ? 'is-locked' : '' },
      el('td', { class: 'mono', text: u.id }),
      el('td', { text: u.name }),
      el('td', { text: u.type === 'A' ? '관리자' : '일반' }),
      el('td', {}, badge(label, tone)),
      el('td', { class: 'num', text: String(u.failCount) }),
      el('td', { class: 'when', text: ts(u.pwChanged) }),
      el('td', { class: 'when', text: ts(u.lastLogin) }),
      action);
  }));
  $('user-counts').replaceChildren(
    el('span', {}, '전체 ', el('b', { text: String(n.all) })),
    el('span', {}, '잠김 ', el('b', { text: String(n.L) })),
    el('span', {}, '사용 중지 ', el('b', { text: String(n.D) })));
}

async function loadAudit() {
  const { data } = await guard(api('/api/admin/audit'));
  state.auditRows = data.audit;
  renderAudit();
}

function renderAudit() {
  const f = state.auditFilter;
  const rows = state.auditRows.filter((a) => f === 'all'
    || (f === 'fail' && a.rc !== 0)
    || (f === 'lock' && ['LOCKED-NOW', 'LOCKED', 'UNLOCKED'].includes(a.event)));
  $('audit-table').tBodies[0].replaceChildren(...rows.map((a) => el('tr', {},
    el('td', { class: 'when', text: ts(a.at) }),
    el('td', { class: 'mono', text: a.user || '—' }),
    el('td', { text: FUNC[a.function] || a.function }),
    el('td', { class: 'mono', text: a.target || '' }),
    el('td', {}, eventCell(a.event, a.rc)),
    el('td', { class: 'num', text: String(a.fails) }))));
  $('audit-empty').hidden = rows.length > 0;
}

for (const chip of document.querySelectorAll('.chip')) {
  chip.addEventListener('click', () => {
    state.auditFilter = chip.dataset.filter;
    for (const c of document.querySelectorAll('.chip')) c.classList.toggle('active', c === chip);
    renderAudit();
  });
}

function openUnlock(u) {
  state.unlockTarget = u;
  $('unlock-desc').textContent = `${u.name}(${u.id}) 계정의 잠금을 해제하고 연속 실패 횟수를 0으로 되돌립니다.`;
  hideAlert($('unlock-alert'));
  const p = state.config && state.config.prefill;
  $('unlock-pw').value = p && state.me && p.userId === state.me.userId ? p.password : '';
  $('unlock-dialog').showModal();
  $('unlock-pw').focus();
}

$('unlock-cancel').addEventListener('click', () => $('unlock-dialog').close());
$('unlock-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const box = $('unlock-alert');
  const pw = $('unlock-pw').value;
  if (!pw) { showAlert(box, 'error', '관리자 비밀번호를 입력하세요.'); return; }
  const btn = $('unlock-submit');
  busy(btn, true, '처리 중…');
  try {
    const { status, data } = await guard(api('/api/admin/unlock', { password: pw, targetId: state.unlockTarget.id }));
    if (status !== 200 || !data) { networkError(box); return; }
    if (data.code === 'OK') {
      $('unlock-dialog').close();
      toast(`${state.unlockTarget.name}(${state.unlockTarget.id}) 계정의 잠금을 해제했습니다.`);
      await Promise.all([loadUsers(), loadAudit(), loadActivity()]);
      return;
    }
    const [title, detail] = data.code === 'INVALID' ? ['관리자 비밀번호가 맞지 않습니다.', failure(data)[1]] : failure(data);
    showAlert(box, 'error', title, detail);
    $('unlock-pw').value = '';
    $('unlock-pw').focus();
    if (data.code === 'LOCKED') { $('unlock-dialog').close(); await api('/api/signout', {}); state.me = null; showGate('signon'); showAlert($('signon-alert'), 'warn', title, detail); }
  } catch (err) {
    if (err.message !== 'signed out') networkError(box);
  } finally {
    busy(btn, false);
  }
});

$('acc-change').addEventListener('click', () => {
  $('change-id').value = state.me.userId;
  $('change-pw').value = '';
  openChange(false);
  $('change-pw').focus();
});

$('signout').addEventListener('click', async () => {
  await api('/api/signout', {});
  state.me = null;
  $('signon-pw').value = '';
  showGate('signon');
  showAlert($('signon-alert'), 'ok', '로그아웃했습니다.');
});

for (const a of document.querySelectorAll('.topnav a')) {
  a.addEventListener('click', () => {
    for (const x of document.querySelectorAll('.topnav a')) x.classList.toggle('active', x === a);
  });
}

// ---------------------------------------------------------------- 시작

(async function init() {
  try {
    const c = await api('/api/config');
    state.config = c.data;
    const p = state.config && state.config.prefill;
    if (p) { $('signon-id').value = p.userId; $('signon-pw').value = p.password; }
  } catch (e) { /* 설정 없이도 로그인은 된다 */ }
  const me = await api('/api/me').catch(() => ({ status: 0 }));
  if (me.status === 200) await enterApp(); else showGate('signon');
}());
