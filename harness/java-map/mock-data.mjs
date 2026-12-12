// 화면 시안(docs/mockups/console-java-map-v2)용 데이터: 실제 지도(out/java-map)에서 프로그램별 읽기·쓰기·호출·대조·문단을 뽑는다
// node harness/java-map/mock-data.mjs > docs/mockups/console-java-map-v2/data.js
import fs from 'node:fs';
const dir = process.argv[2] || 'out/java-map/app/floorplan';
const A = JSON.parse(fs.readFileSync(`${dir}/architecture.json`, 'utf8'));
const S = JSON.parse(fs.readFileSync(`${dir}/c2j-programs.json`, 'utf8'));
const node = Object.fromEntries(A.nodes.map((n) => [n.id, n]));
const byFile = Object.fromEntries(S.programs.map((p) => [p.file, p.prog]));
const GROUP = { card: '카드 배치', bank: '이자 배치', signon: '인증' };
const ds = {};
for (const n of A.nodes.filter((x) => x.id.startsWith('ds.'))) {
  const m = n.label.match(/^(.*) \((\S+)\)$/);
  ds[n.id.slice(3)] = { dd: n.id.slice(3), name: m ? m[1] : n.label, summary: n.summary, org: n.tags[0], users: [] };
}
const programs = S.programs.map((p) => {
  const out = { prog: p.prog, name: p.name, desc: p.desc, cls: p.cls, file: p.file, node: p.node, group: GROUP[p.node], status: p.status,
    runs: p.runs, via: p.via, viaRuns: p.viaRuns, golden: p.golden, io: [], calls: [], callers: [], paras: [] };
  const note = A.annotations.find((a) => a.path === p.file).note;
  const pm = note.match(/메서드: (.*)$/m);
  if (pm) out.paras = pm[1].split(', ').map((x) => { const m = x.match(/^(.+)\((\d+)행\)→(\w+)$/); return m ? { para: m[1], line: +m[2], method: m[3] } : null; }).filter(Boolean);
  return out;
});
const P = Object.fromEntries(programs.map((p) => [p.prog, p]));
for (const e of A.edges) {
  const from = byFile[e.from];
  if (e.kind === 'data' && from) {
    const d = e.to.slice(3);
    P[from].io.push({ dd: d, mode: e.label });
    ds[d].users.push({ prog: from, mode: e.label });
  } else if (e.kind === 'call' && from) {
    const to = byFile[e.to] || (node[e.to] ? node[e.to].label : e.to);
    P[from].calls.push(to);
    if (P[to]) P[to].callers.push(from);
  } else if (e.kind === 'call' && byFile[e.to]) {
    P[byFile[e.to]].callers.push(node[e.from] ? node[e.from].label : e.from.split('/').pop());
  }
}
// 불일치 기록에는 처음 다른 곳(파일·레코드·원본/변환본 값)을 붙인다
for (const v of (process.env.VERIFY_DIRS || 'out/verify').split(/[\s;]+/).filter(Boolean)) {
  for (const p of programs) for (const r of p.runs) {
    const f = `${v}/${p.prog}/${r.dataset}/report.json`;
    if (r.same || r.diff || !fs.existsSync(f)) continue;
    const rep = JSON.parse(fs.readFileSync(f, 'utf8'));
    const bad = rep.artifacts.find((x) => !x.same);
    if (bad) {
      const [, cob = '', jav = ''] = bad.detail.split('\n');
      r.diff = { file: bad.file, record: bad.diffRecord, cobol: cob.replace(/^cobol: /, ''), java: jav.replace(/^java : /, ''), same: rep.artifacts.filter((x) => x.same).map((x) => x.file) };
    }
  }
}
const data = { project: S.project, counts: S.counts, builtAt: fs.statSync(`${dir}/index.html`).mtime.toISOString(), programs, datasets: ds };
process.stdout.write(`window.JM = ${JSON.stringify(data, null, 1)};\n`);
