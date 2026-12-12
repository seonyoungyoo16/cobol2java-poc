// node --test harness/java-map/make-map.test.mjs   (먼저 scripts/java-map.sh 로 out/java-map 을 만든다, 다른 폴더는 JAVA_MAP_DIR)
// 지도가 변환기 사실과 맞는지, 이름표가 빠지면 실패하는지, 외부 주소를 부르지 않는지 확인한다.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';

const DIR = process.env.JAVA_MAP_DIR || 'out/java-map';
const APP = path.join(DIR, 'app');
const META = path.join(DIR, 'meta');
const LABELS = 'harness/java-map/labels.json';
const ready = fs.existsSync(path.join(META, 'build.json'));
const read = (p) => JSON.parse(fs.readFileSync(p, 'utf8'));

test('지도 빌드가 성공하고 모든 파일이 파트에 배정되고 설명된다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const b = read(path.join(META, 'build.json'));
  assert.equal(b.ok, true, (b.errors || []).join('\n'));
  assert.equal(b.files.unassigned, 0);
  assert.equal(b.descriptions.files.described, b.descriptions.files.total);
});

test('변환본마다 원본 위치·문단·대조 결과가 붙는다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const a = read(path.join(APP, 'floorplan/architecture.json'));
  const programs = fs.readFileSync(path.join(META, 'programs.tsv'), 'utf8').trim().split('\n').map((l) => l.split('\t'));
  assert.equal(programs.length, 12);
  for (const [name, , file] of programs) {
    const n = a.annotations.find((x) => x.path === file);
    assert.ok(n, `${name} 메모 없음`);
    assert.match(n.note, new RegExp(`원본 ${name}\\.`, 'i'));
    const java = fs.readFileSync(path.join(APP, file), 'utf8');
    const paras = (java.match(/\/\*\* \S+ \([^:()]+:\d+\) \*\/\s*\n\s*private void /g) || []).length;
    assert.ok(paras > 0);
    assert.match(n.note, new RegExp(`문단 ${paras}개`));
  }
  const intcalc = a.annotations.find((x) => x.path.endsWith('Intcalc.java'));
  assert.match(intcalc.note, /원본 대조 실행: \d+건 중 \d+건 일치/);
  assert.match(intcalc.note, /korean/);
});

test('데이터셋 선은 변환기 files 출력의 OPEN 모드와 같다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const a = read(path.join(APP, 'floorplan/architecture.json'));
  const rows = fs.readFileSync(path.join(META, 'CBTRN02C.files.tsv'), 'utf8').trim().split('\n').map((l) => l.split('\t'));
  const mode = { INPUT: '읽기', OUTPUT: '쓰기', 'I-O': '읽고 고침', EXTEND: '덧붙여 쓰기' };
  for (const r of rows) {
    const e = a.edges.find((x) => x.from.endsWith('Cbtrn02c.java') && x.to === `ds.${r[1]}`);
    assert.ok(e, `CBTRN02C → ${r[1]} 선 없음`);
    assert.equal(e.label, mode[r[7]]);
  }
});

test('지도 페이지는 바깥 주소를 불러오지 않는다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const html = fs.readFileSync(path.join(APP, 'floorplan/index.html'), 'utf8');
  const loads = [...html.matchAll(/<(?:script|link|img)[^>]+(?:src|href)=["'](https?:)?\/\/[^"']+/gi)].map((m) => m[0]);
  assert.deepEqual(loads, []);
});

test('이름표가 없는 데이터셋이 있으면 지도를 만들지 않는다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'jmap-'));
  const labels = read(LABELS);
  delete labels.datasets.USRSEC;
  fs.writeFileSync(path.join(tmp, 'labels.json'), JSON.stringify(labels));
  const app = path.join(tmp, 'app');
  fs.cpSync(APP, app, { recursive: true, filter: (s) => !s.includes(`${path.sep}floorplan`) && !s.includes(`${path.sep}.git`) });
  const r = spawnSync(process.execPath, ['harness/java-map/make-map.mjs', app, META, path.join(tmp, 'labels.json')], { encoding: 'utf8' });
  assert.equal(r.status, 1);
  assert.match(r.stderr, /USRSEC/);
  assert.equal(fs.existsSync(path.join(app, 'floorplan/architecture.json')), false);
});

test('콘솔용 프로그램 요약이 지도 메모와 같다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const a = read(path.join(APP, 'floorplan/architecture.json'));
  const s = read(path.join(APP, 'floorplan/c2j-programs.json'));
  assert.equal(s.programs.length, a.annotations.length);
  for (const p of s.programs) {
    const n = a.annotations.find((x) => x.path === p.file);
    assert.equal(n.tags[0], p.status, p.prog);
    for (const r of p.runs) assert.match(n.note, new RegExp(r.dataset));
  }
  assert.equal(s.counts.datasets, a.nodes.filter((x) => x.id.startsWith('ds.')).length);
  assert.equal(s.counts.dataEdges, a.edges.filter((e) => e.kind === 'data').length);
  assert.equal(s.counts.ok + s.counts.bad + s.counts.none, s.programs.length);
});

test('같은 입력이면 같은 지도 파일이 나온다', { skip: !ready && 'scripts/java-map.sh 먼저' }, () => {
  const before = fs.readFileSync(path.join(APP, 'floorplan/architecture.json'), 'utf8');
  execFileSync(process.execPath, ['harness/java-map/make-map.mjs', APP, META, LABELS]);
  assert.equal(fs.readFileSync(path.join(APP, 'floorplan/architecture.json'), 'utf8'), before);
});
