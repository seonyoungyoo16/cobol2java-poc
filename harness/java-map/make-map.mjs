// 변환기가 아는 사실로 Floorplan 지도 파일을 만든다 (LLM 없이, 같은 입력이면 같은 출력).
//   node harness/java-map/make-map.mjs <app> <meta> <labels.json>
// 읽는 것: <meta>/programs.tsv (이름, 원본, 변환본 경로, 패키지), <meta>/<이름>.files.tsv (변환기 files 출력),
//          <meta>/runs.tsv (verify 실행 기록), test-data/golden/<이름>/ (정답 기록), 변환본 Java 의 문단 주석
// 쓰는 것: <app>/floorplan/architecture.json, <app>/floorplan/descriptions/c2j.json
import fs from 'node:fs';
import path from 'node:path';

const [appDir, metaDir, labelsPath] = process.argv.slice(2);
if (!appDir || !metaDir || !labelsPath) {
  console.error('사용법: make-map.mjs <app> <meta> <labels.json>');
  process.exit(2);
}
const L = JSON.parse(fs.readFileSync(labelsPath, 'utf8'));
const tsv = (p) => fs.existsSync(p)
  ? fs.readFileSync(p, 'utf8').split(/\r?\n/).filter((l) => l && !l.startsWith('#')).map((l) => l.split('\t'))
  : [];
const fail = (msg) => { console.error('make-map: ' + msg); process.exit(1); };

// CBACT04C 의 정답은 역사적으로 test-data/golden/{carddemo,edge} 에 있다 (test-data/golden/README.md)
const LEGACY_GOLDEN = { CBACT04C: ['carddemo', 'edge'] };
const OPEN = { INPUT: '읽기', OUTPUT: '쓰기', 'I-O': '읽고 고침', EXTEND: '덧붙여 쓰기' };

const programs = tsv(path.join(metaDir, 'programs.tsv')).map(([name, src, file, pkg]) => {
  if (!L.programs[name]) fail(`labels.json 의 programs 에 ${name} 이 없습니다`);
  const java = fs.readFileSync(path.join(appDir, file), 'utf8');
  const paragraphs = [...java.matchAll(/\/\*\* (\S+) \(([^:()]+):(\d+)\) \*\/\s*\n\s*private void (\w+)\(/g)]
    .map((m) => ({ cobol: m[1], line: Number(m[3]), method: m[4] }));
  const calls = [...new Set([...java.matchAll(/callProgram(?:IfAvailable)?\("([A-Z0-9-]+)"/g)].map((m) => m[1]))]
    .filter((c) => c !== 'CEE3ABD'); // LE 비정상 종료는 런타임이 처리
  const files = tsv(path.join(metaDir, `${name}.files.tsv`))
    .map(([fd, dd, org, access, reclen, , , open]) => ({ fd, dd, org, access, reclen: Number(reclen) || 0, open }));
  const golden = path.join('test-data', 'golden', name);
  const goldenSets = (fs.existsSync(golden) ? fs.readdirSync(golden).filter((d) => fs.statSync(path.join(golden, d)).isDirectory()) : [])
    .concat(LEGACY_GOLDEN[name] || []);
  // 같은 데이터셋 기록이 여러 폴더에 있으면 가장 최근 것을 쓴다
  const latest = new Map();
  for (const [, ds, report] of tsv(path.join(metaDir, 'runs.tsv')).filter(([p]) => p === name)) {
    const r = JSON.parse(fs.readFileSync(report, 'utf8'));
    // 의도한 차이(Compare 판정 INTENDED: 다른 곳이 모두 문서화된 규칙으로 설명됨)는 대조됨으로 세고 규칙을 따로 남긴다
    const intended = r.allSame !== true && r.verdict === 'INTENDED';
    const run = { dataset: ds, same: r.allSame === true || intended, at: String(r.generatedAt || '').slice(0, 10) };
    if (intended) {
      const a = (r.artifacts || []).find((x) => !x.same && x.intended) || {};
      const i = a.intended || {};
      run.intended = { rule: i.rule || '', title: i.title || '', file: a.file || '', lines: i.lines || 0, cobol: i.cobol || '', java: i.java || '' };
    }
    // 다르면 처음 다른 파일·줄과 원본/변환본 값 (콘솔 목록이 보여 준다)
    const bad = run.same ? null : (r.artifacts || []).find((x) => !x.same);
    if (bad) {
      const [, cob = '', jav = ''] = String(bad.detail || '').split('\n');
      run.diff = { file: bad.file, record: bad.diffRecord, cobol: cob.replace(/^cobol: /, ''), java: jav.replace(/^java : /, '') };
    }
    if (!latest.has(ds) || latest.get(ds).at < run.at) latest.set(ds, run);
  }
  const runs = [...latest.values()].sort((a, b) => a.dataset.localeCompare(b.dataset));
  return { name, src, file, pkg, paragraphs, calls, files, goldenSets: [...new Set(goldenSets)].sort(), runs };
});
const byName = Object.fromEntries(programs.map((p) => [p.name, p]));

const nodes = [];
for (const [id, g] of Object.entries(L.groups)) {
  nodes.push({ id, ...(g.parent ? { parent: g.parent } : {}), label: g.label, kind: g.kind, summary: g.summary, paths: g.paths });
}

// 데이터셋: 변환기 files 출력의 DD 이름마다 하나. 이름표가 없으면 실패시켜 지도에 빈 이름이 생기지 않게 한다
const dds = [...new Set(programs.flatMap((p) => p.files.map((f) => f.dd)))].sort();
nodes.push({ id: 'datasets', label: '데이터셋', kind: 'external', summary: '변환본이 원본과 같은 레코드 배치로 읽고 쓰는 메인프레임 데이터셋입니다. 이름은 JCL DD 이름입니다.' });
for (const dd of dds) {
  const d = L.datasets[dd];
  if (!d) fail(`labels.json 의 datasets 에 ${dd} 가 없습니다`);
  const users = programs.flatMap((p) => p.files.filter((f) => f.dd === dd).map((f) => `${p.name} ${OPEN[f.open] || f.open}`));
  const f0 = programs.flatMap((p) => p.files).find((f) => f.dd === dd);
  nodes.push({
    id: `ds.${dd}`, parent: 'datasets', label: `${d.label} (${dd})`, kind: 'external', summary: d.summary,
    details: `조직: ${f0.org}, 레코드 ${f0.reclen || '가변'}바이트\n\n쓰는 프로그램: ${users.join(', ')}`,
    tags: [f0.org === 'INDEXED' ? 'VSAM' : '순차']
  });
}
const callTargets = [...new Set(programs.flatMap((p) => p.calls))].filter((c) => !byName[c]);
for (const c of callTargets) {
  const e = L.externals[c];
  if (!e) fail(`labels.json 의 externals 에 ${c} 가 없습니다 (변환되지 않은 CALL 대상)`);
  nodes.push({ id: `ext.${c}`, label: `${e.label} (${c})`, kind: 'external', summary: e.summary, tags: ['변환 안 됨'] });
}

const edges = [];
for (const p of programs) {
  for (const f of p.files) {
    edges.push({ from: p.file, to: `ds.${f.dd}`, kind: 'data', label: OPEN[f.open] || f.open, description: `${p.name}이(가) ${f.dd}(${f.fd})를 ${OPEN[f.open] || f.open}` });
  }
  for (const c of p.calls) {
    edges.push({ from: p.file, to: byName[c] ? byName[c].file : `ext.${c}`, kind: 'call', label: `CALL ${c}` });
  }
}
const server = 'signon/server/src/signon/web/SignOnService.java';
if (byName.AUTHSVC && fs.existsSync(path.join(appDir, server))) {
  edges.push({ from: server, to: byName.AUTHSVC.file, kind: 'call', label: 'CALL AUTHSVC', description: '런타임의 프로그램 찾기로 변환된 AUTHSVC 를 이름으로 불러 160바이트 호출 영역을 넘깁니다.' });
}
if (fs.existsSync(path.join(appDir, 'signon/web/app.js'))) {
  edges.push({ from: 'signon/web/app.js', to: 'signon/server/src/signon/web/SignOnServer.java', kind: 'http', label: '/api/* 9종', description: '로그인·비밀번호 변경·내 정보·관리자 조회·잠금 해제 요청.' });
}

const runText = (runs) => {
  const ok = runs.filter((r) => r.same && !r.intended).length;
  const intended = runs.filter((r) => r.intended);
  const bad = runs.filter((r) => !r.same).map((r) => r.dataset);
  const at = runs.map((r) => r.at).sort().pop();
  const note = intended.length ? `, 의도한 차이 ${intended.length}건 (${intended.map((r) => `${r.dataset}: 규칙 ${r.intended.rule}`).join(', ')})` : '';
  return `${runs.length}건 중 ${ok}건 일치${note}${bad.length ? ` (불일치: ${bad.join(', ')})` : ''}, 최근 ${at} [${runs.map((r) => r.dataset).join(', ')}]`;
};
const callers = (p) => programs.filter((q) => q.calls.includes(p.name) && q.runs.length);
const verdict = (p) => {
  const lines = [];
  if (p.runs.length) lines.push(`원본 대조 실행: ${runText(p.runs)}`);
  if (p.goldenSets.length) lines.push(`원본 결과 기록과 자동 테스트로 대조: ${p.goldenSets.join(', ')}`);
  if (!lines.length) for (const c of callers(p)) lines.push(`부르는 ${c.name}의 원본 대조 실행으로 함께 확인: ${runText(c.runs)}`);
  return lines.length ? lines.join('\n\n') : '원본과 대조한 기록이 아직 없습니다';
};
const status = (p) => {
  const runs = p.runs.length ? p.runs : callers(p).flatMap((c) => c.runs);
  if (runs.some((r) => !r.same)) return '불일치 기록 있음';
  return runs.length || p.goldenSets.length ? '원본 대조됨' : '대조 전';
};
const annotations = programs.map((p) => ({
  path: p.file,
  note: [
    `원본 ${p.src.split('/').pop()} → ${p.pkg}.${path.basename(p.file, '.java')}`,
    verdict(p),
    `문단 ${p.paragraphs.length}개 → 메서드 ${p.paragraphs.length}개 (예: ${p.paragraphs.slice(0, 2).map((q) => `${q.cobol} ${q.line}행 → ${q.method}`).join(', ')})`
  ].join('\n\n'),
  tags: [status(p)]
}));

const descFiles = {};
for (const p of programs) {
  const l = L.programs[p.name];
  descFiles[p.file] = { name: `${l.label} (${p.name})`, description: l.description };
}
for (const [f, d] of Object.entries(L.files)) {
  if (fs.existsSync(path.join(appDir, f))) descFiles[f] = d;
}

const P = (name) => byName[name] && byName[name].file;
const flows = [];
if (P('AUTHSVC')) {
  flows.push({ id: 'signon', title: '포털 로그인', description: '직원이 로그인할 때 변환된 COBOL 인증 서비스까지 가는 길입니다.', steps: [
    { node: 'signon/web/app.js', note: '아이디·비밀번호를 받아 로그인 요청을 보냅니다.' },
    { node: 'signon/server/src/signon/web/SignOnServer.java', note: '요청을 받아 인증 서비스 호출을 맡깁니다.' },
    { node: 'signon/server/src/signon/web/SignOnService.java', note: '160바이트 호출 영역을 채워 변환된 AUTHSVC 를 부릅니다.' },
    { node: P('AUTHSVC'), note: '원본 COBOL 규칙대로 비밀번호·실패 횟수·만료를 판단합니다.' },
    { node: 'ds.USRSEC', note: '사용자 보안 레코드를 읽고 실패 횟수·잠금을 고칩니다.' },
    { node: 'ds.AUDITLOG', note: '요청 결과를 감사 기록에 한 줄 덧붙입니다.' }
  ] });
}
if (P('INTCALC')) {
  flows.push({ id: 'interest', title: '이자 일괄 계산', description: '계좌 원장에서 이자 결과 파일까지.', steps: [
    { node: 'ds.ACCTMAST', note: 'EBCDIC 원장을 카피북 배치대로 변환한 68바이트 레코드.' },
    { node: P('INTCALC'), note: '세 가지 반올림 방식으로 이자를 내고 세금을 10원 단위로 절사합니다.' },
    { node: 'runtime.data', note: 'COMP-3 저장과 반올림·자릿수 넘침 판단은 런타임이 원본 규칙대로 합니다.' },
    { node: 'ds.INTRSLT', note: '계좌별 결과 64바이트. 원본 결과와 바이트 단위로 대조합니다.' }
  ] });
}
if (P('CBTRN02C')) {
  flows.push({ id: 'posting', title: '일일 거래 반영', description: '하루치 카드 거래를 계좌에 반영하는 배치.', steps: [
    { node: 'ds.DALYTRAN', note: '하루 동안 들어온 카드 거래.' },
    { node: P('CBTRN02C'), note: '카드·계좌를 찾아 한도·유효기간을 검사합니다.' },
    { node: 'ds.TRANFILE', note: '통과한 거래를 거래 파일에 넣습니다.' },
    { node: 'ds.ACCTFILE', note: '계좌 잔액을 고칩니다.' },
    { node: 'ds.DALYREJS', note: '통과 못 한 거래와 사유를 씁니다.' }
  ] });
}

const architecture = {
  $schema: 'floorplan/architecture@1',
  project: { name: L.project.name, summary: L.project.summary, entrypoints: programs.map((p) => p.file) },
  audience: 'developers',
  nodes,
  edges,
  annotations,
  flows,
  tour: [
    { node: 'card', title: '변환된 배치', note: '원본 COBOL 한 본이 Java 클래스 하나가 됩니다. 문단은 메서드가 되고, 카드의 메모에 원본 대조 결과가 붙어 있습니다.' },
    { node: 'datasets', title: '데이터셋', note: '변환본은 원본과 같은 레코드 배치로 데이터셋을 읽고 씁니다. 선은 어느 프로그램이 무엇을 읽고 쓰는지 보여 줍니다.' },
    { node: 'runtime', title: 'c2j 런타임', note: '숫자 저장·반올림·파일 상태 코드 같은 COBOL 동작은 모든 변환본이 이 라이브러리를 함께 씁니다.' },
    { node: 'server', title: '변환본을 부르는 서버', note: '포털 서버는 로그인 판단을 변환된 인증 서비스에 맡깁니다. 화면과 서버만 새로 만든 부분입니다.' }
  ]
};

const outDir = path.join(appDir, 'floorplan');
fs.mkdirSync(path.join(outDir, 'descriptions'), { recursive: true });
fs.writeFileSync(path.join(outDir, 'architecture.json'), JSON.stringify(architecture, null, 2) + '\n');
fs.writeFileSync(path.join(outDir, 'descriptions', 'c2j.json'), JSON.stringify({ files: descFiles, routes: {} }, null, 2) + '\n');
// 콘솔 "Java 지도" 화면이 읽는 요약 (지도 메모와 같은 판정)
const groupOf = (file) => Object.entries(L.groups).find(([, g]) => !g.parent && g.paths.some((p) => file.startsWith(p + '/')))?.[0] || '';
const summary = programs.map((p) => ({
  prog: p.name,
  cls: `${p.pkg}.${path.basename(p.file, '.java')}`,
  file: p.file,
  node: groupOf(p.file),
  group: L.groups[groupOf(p.file)]?.label || '',
  name: L.programs[p.name].label,
  desc: L.programs[p.name].description,
  status: status(p),
  runs: p.runs,
  via: p.runs.length ? '' : (callers(p)[0]?.name || ''),
  viaRuns: p.runs.length ? [] : (callers(p)[0]?.runs || []),
  golden: p.goldenSets,
  paragraphs: p.paragraphs.length
}));
const count = (st) => summary.filter((x) => x.status === st).length;
fs.writeFileSync(path.join(outDir, 'c2j-programs.json'), JSON.stringify({
  project: L.project.name,
  programs: summary,
  counts: {
    programs: summary.length, ok: count('원본 대조됨'), bad: count('불일치 기록 있음'), none: count('대조 전'),
    datasets: dds.length, dataEdges: edges.filter((e) => e.kind === 'data').length, callEdges: edges.filter((e) => e.kind === 'call').length
  }
}, null, 2) + '\n');
console.log(`make-map: 프로그램 ${programs.length}, 데이터셋 ${dds.length}, 선 ${edges.length}, 설명 ${Object.keys(descFiles).length}`);
