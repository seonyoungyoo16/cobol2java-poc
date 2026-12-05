/* 은행 통제 화면: 상태·감사 기록(해시 체인)·로그인·세션·셸·공용 부품 */
(function () {
  'use strict';
  const S = window.SEED;
  const KEY = 'c2j.bank.v3';
  const PW = 'C2j#2026!';
  const IDLE_MS = 15 * 60 * 1000;
  const WARN_MS = 2 * 60 * 1000;
  const MAX_FAIL = 5;
  const T = (s) => Date.parse(`2026-${s.slice(0, 5)}T${s.slice(6)}:00+09:00`);
  const BASE_NOW = T('12-07 09:40');
  const loaded = Date.now();
  const now = () => BASE_NOW + (Date.now() - loaded);

  const ROLES = {
    dev: { label: '전환 개발자', short: '개발' },
    qa: { label: '검토자', short: '검토' },
    approver: { label: '승인자', short: '승인' },
    sec: { label: '보안관리자', short: '보안' },
  };
  const ACTIONS = {
    LOGIN_OK: '로그인', LOGIN_FAIL: '로그인 실패', ACCOUNT_LOCKED: '계정 잠김', ACCOUNT_UNLOCKED: '잠금 해제', LOGOUT: '로그아웃',
    SESSION_EXPIRED: '세션 만료', DENIED: '권한 없음', SOURCE_VIEWED: '소스 조회', JAVA_DOWNLOADED: '변환본 내려받기',
    RUN_VIEWED: '검증 결과 조회', APPROVAL_REQUESTED: '승인 요청', APPROVAL_REVIEWED: '검토 완료', APPROVAL_APPROVED: '이관 승인',
    APPROVAL_REJECTED: '반려', APPROVAL_INVALIDATED: '승인 무효', EVIDENCE_EXPORTED: '증적 패키지 내려받기', REPORT_VIEWED: '증적 보고서 조회',
    AI_SENT: 'AI 외부 전송', AI_BLOCKED: 'AI 전송 차단', AI_POLICY_CHANGED: 'AI 정책 변경', USER_CREATED: '사용자 추가',
    ROLE_CHANGED: '역할 변경', AUDIT_VERIFIED: '무결성 점검', AUDIT_EXPORTED: '감사 기록 내보내기',
  };
  const ACTION_GROUPS = [
    ['접속', ['LOGIN_OK', 'LOGIN_FAIL', 'ACCOUNT_LOCKED', 'ACCOUNT_UNLOCKED', 'LOGOUT', 'SESSION_EXPIRED', 'DENIED']],
    ['조회·내려받기', ['SOURCE_VIEWED', 'JAVA_DOWNLOADED', 'RUN_VIEWED', 'REPORT_VIEWED', 'EVIDENCE_EXPORTED']],
    ['승인', ['APPROVAL_REQUESTED', 'APPROVAL_REVIEWED', 'APPROVAL_APPROVED', 'APPROVAL_REJECTED', 'APPROVAL_INVALIDATED']],
    ['AI 외부 전송', ['AI_SENT', 'AI_BLOCKED', 'AI_POLICY_CHANGED']],
    ['관리', ['USER_CREATED', 'ROLE_CHANGED', 'AUDIT_VERIFIED', 'AUDIT_EXPORTED']],
  ];
  const STATES = {
    none: { label: '요청 전', cls: 'mute' },
    requested: { label: '검토 대기', cls: 'info' },
    reviewed: { label: '승인 대기', cls: 'warn' },
    approved: { label: '확정', cls: 'ok' },
    rejected: { label: '반려', cls: 'err' },
    invalid: { label: '무효', cls: 'err' },
    blocked: { label: '대상 아님', cls: 'mute' },
  };

  // ---------- 공용 ----------
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const n = (x) => Number(x).toLocaleString('ko-KR');
  const icon = (id, cls = '') => `<svg class="i ${cls}" aria-hidden="true"><use href="#i-${id}"/></svg>`;
  const dtf = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false });
  const fmt = (ms, sec = false) => { const s = dtf.format(new Date(ms)); return sec ? s : s.slice(0, 16); };
  const bytes = (b) => (b < 1024 ? `${b} B` : b < 1048576 ? `${(b / 1024).toFixed(1)} KB` : `${(b / 1048576).toFixed(1)} MB`);
  const short = (h, k = 10) => (h ? `${h.slice(0, k)}…` : '—');
  async function sha256(text) {
    const buf = await crypto.subtle.digest('SHA-256', typeof text === 'string' ? new TextEncoder().encode(text) : text);
    return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
  }
  const prog = (id) => S.programs.find((p) => p.id === id);
  const runsOf = (id) => S.runs.filter((r) => r.program === id);

  // ---------- 초기 상태 ----------
  const USERS = [
    { id: 'dy.kim', name: '김도윤', role: 'dev', dept: '카드계 전환팀', ip: '10.20.31.42' },
    { id: 'sy.lee', name: '이서연', role: 'dev', dept: '카드계 전환팀', ip: '10.20.31.57' },
    { id: 'jh.park', name: '박지훈', role: 'qa', dept: '품질검증팀', ip: '10.20.34.18' },
    { id: 'jh.oh', name: '오지현', role: 'qa', dept: '품질검증팀', ip: '10.20.34.26' },
    { id: 'yj.choi', name: '최유진', role: 'approver', dept: '카드업무부', ip: '10.20.12.33' },
    { id: 'mh.jung', name: '정민호', role: 'sec', dept: '정보보호부', ip: '10.20.8.11' },
  ];
  const OLD_JAVA = { CBTRN01C: 'b41e07c9d2a86f3015e9c4d7a2b8f60e19c3d5a7b2e4f6081a3c5e7f9b1d3a5c' };

  function seedApprovals() {
    const t = (id, oldJava) => ({ cobolSha: prog(id).cobolSha, javaSha: oldJava || prog(id).javaSha });
    const h = (at, actor, action, id, comment, extra) => ({ at: T(at), actor, action, comment: comment || '', target: t(id, extra && extra.oldJava), runs: extra && extra.runs });
    const a = {};
    a.CBACT02C = { state: 'approved', history: [
      h('12-01 10:12', 'dy.kim', 'request', 'CBACT02C', 'CardDemo 카드 파일 전체(50건) 실행 결과 같음. 검토 부탁드립니다.', { runs: 1 }),
      h('12-01 14:31', 'jh.park', 'review', 'CBACT02C', '읽기 전용 단순 배치로 정상 경로 확인 충분. SYSOUT·종료 코드 해시 대조 완료.'),
      h('12-02 09:20', 'yj.choi', 'approve', 'CBACT02C', '카드 파일 조회 배치 이관 승인합니다.'),
    ] };
    a.CBCUS01C = { state: 'rejected', history: [
      h('12-02 11:05', 'sy.lee', 'request', 'CBCUS01C', '고객 파일 조회 배치 검증 완료했습니다.', { runs: 1 }),
      h('12-03 10:40', 'jh.park', 'reject', 'CBCUS01C', '검증 데이터가 CardDemo 기본 1건뿐입니다. 빈 파일·키 누락 같은 경계 데이터 실행을 추가해 주세요.'),
    ] };
    a.CBACT03C = { state: 'reviewed', history: [
      h('12-03 15:22', 'dy.kim', 'request', 'CBACT03C', '기본 데이터와 경계 데이터 2건 모두 같음.', { runs: 2 }),
      h('12-04 10:05', 'jh.park', 'review', 'CBACT03C', '경계 데이터(교차참조 누락·중복 키) 포함 확인. 승인 요청드립니다.'),
    ] };
    a.CBACT04C = { state: 'requested', history: [
      h('12-04 17:45', 'sy.lee', 'request', 'CBACT04C', '이자 계산 배치입니다. 계좌·거래 출력 파일까지 4개 산출물 바이트 비교 같음.', { runs: 2 }),
    ] };
    a.CBTRN01C = { state: 'requested', history: [
      h('12-04 13:30', 'dy.kim', 'request', 'CBTRN01C', '기본·경계 데이터 2건 같음.', { oldJava: OLD_JAVA.CBTRN01C, runs: 2 }),
      h('12-04 16:10', 'jh.park', 'review', 'CBTRN01C', '정상·경계 경로 확인했습니다.', { oldJava: OLD_JAVA.CBTRN01C }),
      { at: T('12-05 21:52'), actor: 'system', action: 'invalidate', comment: '변환본 해시가 바뀌어 진행 중인 승인을 무효로 했습니다. (숫자 칸의 비숫자 바이트 처리 런타임 수정)', target: { cobolSha: prog('CBTRN01C').cobolSha, javaSha: prog('CBTRN01C').javaSha }, from: OLD_JAVA.CBTRN01C },
      h('12-07 09:12', 'dy.kim', 'request', 'CBTRN01C', '런타임 수정 후 재검증했습니다. 거래 0건·1건·바이트 보존·고객 파일 없음 데이터를 추가해 6건 모두 같습니다.', { runs: 6 }),
    ] };
    return a;
  }

  function seedAudit() {
    const ev = [];
    const add = (at, actor, action, target, result, detail) => ev.push({ at: T(at), actor, action, target: target || '', result: result || 'ok', detail: detail || {} });
    add('12-01 08:51', 'dy.kim', 'LOGIN_OK');
    add('12-01 09:02', 'dy.kim', 'SOURCE_VIEWED', 'CBACT02C');
    add('12-01 09:40', 'dy.kim', 'RUN_VIEWED', 'CBACT02C/carddemo');
    add('12-01 10:12', 'dy.kim', 'APPROVAL_REQUESTED', 'CBACT02C', 'ok', { javaSha: prog('CBACT02C').javaSha });
    add('12-01 14:02', 'jh.park', 'LOGIN_OK');
    add('12-01 14:20', 'jh.park', 'RUN_VIEWED', 'CBACT02C/carddemo');
    add('12-01 14:31', 'jh.park', 'APPROVAL_REVIEWED', 'CBACT02C');
    add('12-02 09:11', 'yj.choi', 'LOGIN_OK');
    add('12-02 09:20', 'yj.choi', 'APPROVAL_APPROVED', 'CBACT02C');
    add('12-02 09:24', 'yj.choi', 'EVIDENCE_EXPORTED', 'CBACT02C', 'ok', { file: 'EVD-20261202-CBACT02C.zip' });
    add('12-02 10:48', 'sy.lee', 'LOGIN_OK');
    add('12-02 11:05', 'sy.lee', 'APPROVAL_REQUESTED', 'CBCUS01C');
    add('12-02 11:30', 'sy.lee', 'JAVA_DOWNLOADED', 'Cbcus01c.java');
    add('12-03 09:14', 'sy.lee', 'LOGIN_OK');
    add('12-03 09:15', 'sy.lee', 'DENIED', '감사 기록', 'denied', { reason: '역할 권한 없음' });
    add('12-03 10:22', 'jh.park', 'LOGIN_OK');
    add('12-03 10:40', 'jh.park', 'APPROVAL_REJECTED', 'CBCUS01C', 'ok', { reason: '경계 데이터 부족' });
    add('12-03 15:01', 'dy.kim', 'LOGIN_OK');
    add('12-03 15:22', 'dy.kim', 'APPROVAL_REQUESTED', 'CBACT03C');
    add('12-04 09:30', 'mh.jung', 'LOGIN_OK');
    add('12-04 09:44', 'mh.jung', 'AUDIT_VERIFIED', '감사 기록 1~20번', 'ok', { broken: 0 });
    add('12-04 10:01', 'jh.park', 'LOGIN_OK');
    add('12-04 10:05', 'jh.park', 'APPROVAL_REVIEWED', 'CBACT03C');
    add('12-04 11:00', 'mh.jung', 'AI_POLICY_CHANGED', 'AI 외부 전송', 'ok', { before: '차단', after: '사내 게이트웨이 허용 (llm-gw.corp.internal)', reason: 'AI 검토 시범 적용 (정보보호부 승인)' });
    add('12-04 13:10', 'dy.kim', 'LOGIN_OK');
    add('12-04 13:30', 'dy.kim', 'APPROVAL_REQUESTED', 'CBTRN01C', 'ok', { javaSha: OLD_JAVA.CBTRN01C });
    add('12-04 16:02', 'jh.park', 'LOGIN_OK');
    add('12-04 16:10', 'jh.park', 'APPROVAL_REVIEWED', 'CBTRN01C');
    add('12-04 17:40', 'sy.lee', 'LOGIN_OK');
    add('12-04 17:45', 'sy.lee', 'APPROVAL_REQUESTED', 'CBACT04C');
    for (const m of ['18:20', '18:20', '18:21', '18:21', '18:22']) add(`12-04 ${m}`, 'jh.oh', 'LOGIN_FAIL', '', 'fail', { reason: '비밀번호 불일치' });
    add('12-04 18:22', 'jh.oh', 'ACCOUNT_LOCKED', 'jh.oh', 'ok', { fails: 5 });
    add('12-05 20:55', 'dy.kim', 'LOGIN_OK');
    add('12-05 21:10', 'dy.kim', 'AI_SENT', 'CBTRN01C', 'ok', { model: 'claude-opus-5-5', host: 'llm-gw.corp.internal', bytes: S.sendFiles.reduce((s, f) => s + f.bytes, 0), files: S.sendFiles.length, sha256: '' });
    add('12-05 21:52', 'system', 'APPROVAL_INVALIDATED', 'CBTRN01C', 'ok', { reason: '변환본 해시 변경', before: OLD_JAVA.CBTRN01C, after: prog('CBTRN01C').javaSha });
    add('12-05 22:30', 'mh.jung', 'LOGIN_OK');
    add('12-05 22:34', 'mh.jung', 'AI_POLICY_CHANGED', 'AI 외부 전송', 'ok', { before: '사내 게이트웨이 허용 (llm-gw.corp.internal)', after: '차단', reason: '정기 보안점검 기간 외부 전송 중지' });
    add('12-07 09:05', 'dy.kim', 'LOGIN_OK');
    add('12-07 09:12', 'dy.kim', 'APPROVAL_REQUESTED', 'CBTRN01C', 'ok', { javaSha: prog('CBTRN01C').javaSha, runs: 6 });
    add('12-07 09:20', 'sy.lee', 'LOGIN_OK');
    add('12-07 09:21', 'sy.lee', 'AI_BLOCKED', 'CBACT04C', 'denied', { reason: '외부 전송 정책: 차단' });
    add('12-07 09:31', 'sy.lee', 'SOURCE_VIEWED', 'CBACT04C');
    return ev;
  }

  const Bank = (window.Bank = {
    S, T, now, esc, n, icon, fmt, bytes, short, sha256, prog, runsOf, ROLES, ACTIONS, ACTION_GROUPS, STATES, PW, IDLE_MS,
    state: null,
  });

  function save() { localStorage.setItem(KEY, JSON.stringify(Bank.state)); }
  Bank.save = save;
  Bank.user = (id) => Bank.state.users.find((u) => u.id === id);
  Bank.me = () => (Bank.state.session ? Bank.user(Bank.state.session.userId) : null);
  Bank.who = (id) => (id === 'system' ? '시스템' : (Bank.user(id) || { name: id }).name);

  // ---------- 감사 기록 (해시 체인) ----------
  const GENESIS = '0'.repeat(64);
  const canonical = (r) => JSON.stringify([r.seq, r.at, r.actor, r.role, r.ip, r.action, r.target, r.result, r.detail, r.prevHash]);
  let chain = Promise.resolve();
  Bank.audit = (action, target, result, detail, actorId) => {
    const actor = actorId || (Bank.me() && Bank.me().id) || 'anonymous';
    const u = Bank.user(actor);
    const rec = { at: now(), actor, role: u ? u.role : actor === 'system' ? 'system' : '', ip: u ? u.ip : actor === 'system' ? '127.0.0.1' : '10.20.31.90', action, target: target || '', result: result || 'ok', detail: detail || {} };
    chain = chain.then(async () => {
      const log = Bank.state.audit;
      rec.seq = log.length + 1;
      rec.prevHash = log.length ? log[log.length - 1].hash : GENESIS;
      rec.hash = await sha256(rec.prevHash + canonical(rec));
      log.push(rec);
      save();
      return rec;
    });
    return chain;
  };
  Bank.verifyChain = async () => {
    let prev = GENESIS;
    for (const r of Bank.state.audit) {
      if (r.prevHash !== prev) return { ok: false, at: r.seq, why: '앞 기록과 연결이 끊김' };
      const h = await sha256(r.prevHash + canonical(r));
      if (h !== r.hash) return { ok: false, at: r.seq, why: '기록 내용이 바뀜' };
      prev = r.hash;
    }
    return { ok: true, count: Bank.state.audit.length, last: prev };
  };
  Bank.ACTION_OF = { request: 'APPROVAL_REQUESTED', review: 'APPROVAL_REVIEWED', approve: 'APPROVAL_APPROVED', reject: 'APPROVAL_REJECTED' };

  async function init() {
    const saved = localStorage.getItem(KEY);
    if (saved) { Bank.state = JSON.parse(saved); return; }
    const users = USERS.map((u) => ({ ...u, password: PW, fails: 0, locked: false, lastLogin: null, mustChange: false }));
    const oh = users.find((u) => u.id === 'jh.oh');
    oh.fails = 5; oh.locked = true;
    Bank.state = {
      users, approvals: seedApprovals(), audit: [], session: null,
      policy: { mode: 'block', host: 'llm-gw.corp.internal', url: 'https://llm-gw.corp.internal/anthropic', hosts: ['llm-gw.corp.internal'], models: ['claude-opus-5-5', 'claude-sonnet-5-5'], daily: 20, confirm: true, changedAt: T('12-05 22:34'), changedBy: 'mh.jung' },
    };
    const sendSha = await sha256(S.sendFiles.map((f) => `${f.name}:${f.bytes}`).join('\n'));
    let prev = GENESIS;
    for (const [i, e] of seedAudit().entries()) {
      const u = USERS.find((x) => x.id === e.actor);
      if (e.action === 'AI_SENT') e.detail.sha256 = sendSha;
      const r = { seq: i + 1, at: e.at, actor: e.actor, role: u ? u.role : 'system', ip: u ? u.ip : '127.0.0.1', action: e.action, target: e.target, result: e.result, detail: e.detail, prevHash: prev };
      r.hash = await sha256(prev + canonical(r));
      prev = r.hash;
      Bank.state.audit.push(r);
    }
    for (const u of users) {
      const last = [...Bank.state.audit].reverse().find((r) => r.actor === u.id && r.action === 'LOGIN_OK');
      u.lastLogin = last ? last.at : null;
    }
    save();
  }

  // ---------- 승인 판정 ----------
  Bank.approval = (id) => {
    const p = prog(id);
    if (!p || p.status === 'blocked') return { state: 'blocked', history: [] };
    return Bank.state.approvals[id] || { state: 'none', history: [] };
  };
  Bank.conditions = (id) => {
    const p = prog(id);
    const runs = runsOf(id);
    return [
      { ok: p.blockers === 0, label: '변환을 막는 구문 없음', sub: p.blockers ? `${p.blockers}건 남음` : '0건' },
      { ok: runs.length > 0, label: '현재 변환본으로 검증 실행 1건 이상', sub: `${runs.length}건` },
      { ok: runs.length > 0 && runs.every((r) => r.allSame), label: '모든 실행의 산출물이 원본과 같음', sub: `${runs.filter((r) => r.allSame).length}/${runs.length}건 같음` },
    ];
  };
  const last = (a, act) => [...a.history].reverse().find((h) => h.action === act);
  Bank.requester = (a) => { const h = last(a, 'request'); return h && h.actor; };
  Bank.reviewer = (a) => { const h = last(a, 'review'); return h && h.actor; };
  /** 지금 사용자가 이 프로그램에서 할 수 있는 일과, 못 하면 그 이유 */
  Bank.can = (id) => {
    const me = Bank.me();
    const a = Bank.approval(id);
    const out = { actions: [], why: '' };
    if (a.state === 'blocked') { out.why = '변환을 막는 구문이 남아 있어 승인 대상이 아닙니다.'; return out; }
    if (me.role === 'sec') { out.why = '보안관리자는 승인 절차에 참여하지 않습니다.'; return out; }
    if (a.state === 'none' || a.state === 'rejected' || a.state === 'invalid') {
      if (me.role !== 'dev') { out.why = '전환 개발자가 승인을 요청하면 검토할 수 있습니다.'; return out; }
      if (!Bank.conditions(id).every((c) => c.ok)) { out.why = '승인 요청 조건을 아직 채우지 못했습니다.'; return out; }
      out.actions = ['request'];
    } else if (a.state === 'requested') {
      if (me.role !== 'qa') { out.why = '검토자의 검토를 기다리고 있습니다.'; return out; }
      if (Bank.requester(a) === me.id) { out.why = '직접 요청한 건은 검토할 수 없습니다.'; return out; }
      out.actions = ['review', 'reject'];
    } else if (a.state === 'reviewed') {
      if (me.role !== 'approver') { out.why = '승인자의 이관 승인을 기다리고 있습니다.'; return out; }
      if ([Bank.requester(a), Bank.reviewer(a)].includes(me.id)) { out.why = '직접 요청하거나 검토한 건은 승인할 수 없습니다.'; return out; }
      out.actions = ['approve', 'reject'];
    } else if (a.state === 'approved') {
      out.why = '이관 승인이 끝난 버전입니다.';
    }
    return out;
  };
  Bank.myTurn = () => S.programs.filter((p) => Bank.can(p.id).actions.length).map((p) => p.id);
  Bank.act = async (id, action, comment) => {
    const me = Bank.me();
    const p = prog(id);
    const a = Bank.state.approvals[id] || (Bank.state.approvals[id] = { state: 'none', history: [] });
    a.history.push({ at: now(), actor: me.id, action, comment, target: { cobolSha: p.cobolSha, javaSha: p.javaSha }, runs: action === 'request' ? runsOf(id).length : undefined });
    a.state = { request: 'requested', review: 'reviewed', approve: 'approved', reject: 'rejected' }[action];
    save();
    await Bank.audit(Bank.ACTION_OF[action], id, 'ok', action === 'reject' ? { reason: comment } : { javaSha: p.javaSha });
  };

  Bank.canSee = (route) => {
    const me = Bank.me();
    if (route === 'audit') return ['sec', 'approver'].includes(me.role);
    if (route === 'admin') return me.role === 'sec';
    return true;
  };

  // ---------- 화면 공용 ----------
  Bank.toast = (msg) => {
    const t = document.createElement('div');
    t.className = 'toast';
    t.textContent = msg;
    document.getElementById('toasts').appendChild(t);
    setTimeout(() => t.remove(), 3200);
  };
  let lastFocus = null;
  Bank.closeModal = () => {
    const m = document.getElementById('modal');
    m.innerHTML = '';
    document.removeEventListener('keydown', escClose);
    if (lastFocus && lastFocus.focus) lastFocus.focus();
  };
  function escClose(e) { if (e.key === 'Escape') Bank.closeModal(); }
  /** 대화상자. onSubmit(form) 이 문자열을 돌려주면 오류로 보여 주고 닫지 않는다. */
  Bank.modal = ({ title, body, submit, danger, onSubmit, wide }) => {
    lastFocus = document.activeElement;
    const m = document.getElementById('modal');
    m.innerHTML = `<div class="modal-scrim"></div>
      <form class="modal ${wide ? 'wide' : ''}" role="dialog" aria-modal="true" aria-labelledby="mTitle" novalidate>
        <div class="modal-head"><h2 id="mTitle">${title}</h2><button class="icon-btn" type="button" data-close aria-label="닫기">${icon('x')}</button></div>
        <div class="modal-body">${body}<div class="form-err" id="mErr" role="alert" hidden></div></div>
        <div class="modal-foot"><button class="btn" type="button" data-close>취소</button>${submit ? `<button class="btn ${danger ? 'danger' : 'primary'}" type="submit">${submit}</button>` : ''}</div>
      </form>`;
    const f = m.querySelector('form');
    m.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', Bank.closeModal));
    m.querySelector('.modal-scrim').addEventListener('click', Bank.closeModal);
    document.addEventListener('keydown', escClose);
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      const btn = f.querySelector('[type=submit]');
      btn.disabled = true;
      const err = await onSubmit(f);
      btn.disabled = false;
      if (typeof err === 'string') { const el = f.querySelector('#mErr'); el.textContent = err; el.hidden = false; } else Bank.closeModal();
    });
    const first = f.querySelector('textarea, input:not([type=hidden]):not([type=checkbox]):not([type=radio]), select, .modal-foot .btn');
    if (first) first.focus();
    return f;
  };
  /** 비밀번호 재확인 칸 */
  Bank.reauthField = () => `<label class="field"><span>비밀번호 확인 <small>본인 확인을 위해 다시 입력합니다</small></span>
      <span class="input">${icon('lock')}<input type="password" name="pw" autocomplete="current-password" value="${esc(Bank.me().password)}" required></span></label>`;
  Bank.checkPw = (f) => f.pw.value === Bank.me().password;
  Bank.badge = (state) => `<span class="badge ${STATES[state].cls}">${STATES[state].label}</span>`;
  Bank.avatar = (id, sm) => { const u = Bank.user(id); return `<span class="avatar ${sm ? 'sm' : ''} r-${u ? u.role : 'system'}" aria-hidden="true">${esc(u ? u.name.slice(1) : '시')}</span>`; };
  Bank.forbidden = () => `<div class="card"><div class="empty">${icon('lock')}<h3>이 화면을 볼 권한이 없습니다</h3><p>필요하면 보안관리자에게 역할 변경을 요청하세요.</p><a class="btn" href="#/">인벤토리로</a></div></div>`;

  // ---------- 세션 ----------
  let tick = null;
  let warned = false;
  Bank.touch = () => { if (Bank.state.session) { Bank.state.session.lastActive = now(); save(); warned = false; } };
  Bank.remaining = () => (Bank.state.session ? IDLE_MS - (now() - Bank.state.session.lastActive) : 0);
  Bank.logout = async (why) => {
    if (!Bank.state.session) return;
    await Bank.audit(why === 'expired' ? 'SESSION_EXPIRED' : 'LOGOUT', '', 'ok', {});
    Bank.state.session = null;
    save();
    Bank.closeModal();
    Bank.loginNotice = why === 'expired' ? '15분 동안 사용이 없어 로그아웃했습니다. 다시 로그인해 주세요.' : '';
    location.hash = '#/login';
  };
  function startClock() {
    clearInterval(tick);
    tick = setInterval(() => {
      if (!Bank.state.session) return;
      const r = Bank.remaining();
      const el = document.getElementById('sessLeft');
      if (el) {
        const m = Math.max(0, Math.floor(r / 60000));
        const s = Math.max(0, Math.floor((r % 60000) / 1000));
        el.textContent = `${m}:${String(s).padStart(2, '0')}`;
        el.closest('.sess').classList.toggle('warn', r < WARN_MS);
      }
      if (r <= 0) { Bank.logout('expired'); return; }
      if (r < WARN_MS && !warned) {
        warned = true;
        Bank.modal({ title: '세션이 곧 만료됩니다', submit: '계속 사용',
          body: `<p>2분 안에 아무 동작이 없으면 자동으로 로그아웃합니다. 작성 중인 의견은 저장되지 않습니다.</p>`,
          onSubmit: () => { Bank.touch(); } });
      }
    }, 1000);
  }
  let lastTouch = 0;
  ['click', 'keydown'].forEach((t) => document.addEventListener(t, () => { if (Date.now() - lastTouch > 5000 && Bank.remaining() > WARN_MS) { lastTouch = Date.now(); Bank.touch(); } }, true));

  // ---------- 셸 ----------
  function shell(active) {
    const me = Bank.me();
    const turn = Bank.myTurn().length;
    const nav = [
      ['inventory', '#/', 'grid', '인벤토리'],
      ['programs', '#/programs/CBTRN01C', 'code', '코드 비교'],
      ['runs', '#/runs', 'shield', '동등성 검증'],
      ['approvals', '#/approvals', 'stamp', '승인', turn],
      Bank.canSee('audit') && ['audit', '#/audit', 'list', '감사 기록'],
    ].filter(Boolean);
    const admin = Bank.canSee('admin') ? [['users', '#/admin/users', 'users', '사용자·권한'], ['ai', '#/admin/ai', 'send', 'AI 외부 전송']] : [];
    const link = ([key, href, ic, label, cnt]) => `<a href="${href}" ${active === key ? 'aria-current="page"' : ''}>${icon(ic)}<span>${label}</span>${cnt ? `<span class="nav-cnt" aria-label="내 차례 ${cnt}건">${cnt}</span>` : ''}</a>`;
    return `<div class="shell">
      <aside class="side" id="side">
        <a class="brand" href="#/"><span class="brand-mark" aria-hidden="true"><svg viewBox="0 0 32 32"><rect width="32" height="32" rx="7"/><path d="M12 10l-5 6 5 6M20 10l5 6-5 6"/></svg></span>
          <span class="brand-text"><b>레거시 전환 콘솔</b><small>COBOL → Java</small></span></a>
        <div class="project"><span class="project-label">프로젝트</span><span class="project-name">${esc(S.project.name || 'CardDemo 배치')}</span></div>
        <nav class="nav" aria-label="주 메뉴">${nav.map(link).join('')}
          ${admin.length ? `<span class="nav-group">관리</span>${admin.map(link).join('')}` : ''}</nav>
        <div class="me">
          <div class="me-row">${Bank.avatar(me.id)}<div class="me-text"><b>${esc(me.name)}</b><small>${ROLES[me.role].label} · ${esc(me.dept)}</small></div></div>
          <div class="me-row me-tools">
            <button class="sess" type="button" id="sessBtn" title="누르면 세션을 연장합니다">${icon('clock')}<span>자동 로그아웃 <b id="sessLeft" class="num">15:00</b></span></button>
            <button class="icon-btn" type="button" id="logoutBtn" aria-label="로그아웃" title="로그아웃">${icon('logout')}</button>
          </div>
        </div>
        <div class="side-foot"><span>변환 엔진 c2j 0.1</span><span>원본 기준 GnuCOBOL 3.1.2</span></div>
      </aside>
      <header class="topbar">
        <button class="icon-btn" id="menuBtn" aria-label="메뉴 열기" aria-expanded="false" aria-controls="side">${icon('menu')}</button>
        <a class="brand brand-sm" href="#/"><span class="brand-mark" aria-hidden="true"><svg viewBox="0 0 32 32"><rect width="32" height="32" rx="7"/><path d="M12 10l-5 6 5 6M20 10l5 6-5 6"/></svg></span><b>레거시 전환 콘솔</b></a>
        <span class="sp"></span>${Bank.avatar(me.id, true)}
      </header>
      <div class="scrim" id="scrim" hidden></div>
      <main id="main" class="main" tabindex="-1"></main>
    </div>`;
  }
  function wireShell() {
    const side = document.getElementById('side');
    const scrim = document.getElementById('scrim');
    const btn = document.getElementById('menuBtn');
    const close = () => { side.classList.remove('open'); scrim.hidden = true; btn.setAttribute('aria-expanded', 'false'); };
    btn.addEventListener('click', () => { side.classList.add('open'); scrim.hidden = false; btn.setAttribute('aria-expanded', 'true'); });
    scrim.addEventListener('click', close);
    side.addEventListener('click', (e) => { if (e.target.closest('a')) close(); });
    document.getElementById('logoutBtn').addEventListener('click', () => Bank.logout());
    document.getElementById('sessBtn').addEventListener('click', () => { Bank.touch(); Bank.toast('세션을 15분 연장했습니다'); });
  }

  // ---------- 라우터 ----------
  Bank.routes = [];
  Bank.route = (re, nav, fn, need, label) => Bank.routes.push({ re, nav, fn, need, label });
  async function render() {
    const hash = location.hash.slice(1) || '/';
    const [path, qs] = hash.split('?');
    const q = Object.fromEntries(new URLSearchParams(qs || ''));
    const root = document.getElementById('root');
    Bank.closeModal();
    if (Bank.state.session && Bank.remaining() <= 0) { await Bank.logout('expired'); return; }
    if (!Bank.state.session || path === '/login') {
      if (Bank.state.session && path === '/login') { location.hash = '#/'; return; }
      if (path !== '/login') Bank.after = hash;
      root.innerHTML = '';
      Bank.loginPage(root);
      return;
    }
    const r = Bank.routes.find((x) => x.re.test(path)) || Bank.routes[0];
    const m = path.match(r.re) || [];
    root.innerHTML = shell(r.nav);
    wireShell();
    const main = document.getElementById('main');
    if (r.need && !Bank.canSee(r.need)) {
      main.innerHTML = Bank.forbidden();
      await Bank.audit('DENIED', r.label || path, 'denied', { reason: '역할 권한 없음' });
    } else await r.fn(main, m, q);
    window.scrollTo(0, 0);
  }
  Bank.go = render;
  Bank.after = '/';

  Bank.start = async () => {
    await init();
    startClock();
    window.addEventListener('hashchange', render);
    render();
  };
})();
