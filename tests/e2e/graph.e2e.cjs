// 의존성 지도: 배치 흐름 기본 보기, 노드 선택과 영향 범위, 다른 보기 전환, 분석 표에서 지도로 이동, 인벤토리 한글 설명, 가로 넘침
// 실행: scripts/e2e.sh
'use strict';
const assert = require('node:assert/strict');
const { chromium } = require(process.env.PW_PATH || 'playwright-core');

const BASE = process.env.C2J_BASE || 'http://127.0.0.1:18795';
let failed = 0;
const step = async (name, fn) => {
  try { await fn(); console.log(`  ✔ ${name}`); } catch (e) { failed++; console.log(`  ✘ ${name}\n    ${e.message.split('\n').join('\n    ')}`); }
};

(async () => {
  const browser = await chromium.launch({ executablePath: process.env.CHROME || undefined });
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.message));
  const query = () => page.evaluate(() => Object.fromEntries(new URLSearchParams(location.hash.split('?')[1] || '')));
  const node = (id) => page.locator(`#gsvg [data-id="${id}"]`);

  console.log('의존성 지도');
  await page.goto(`${BASE}/#/graph`);
  await page.locator('form button[type="submit"]').click();
  await page.locator('#gsvg .gn').first().waitFor();

  await step('배치 흐름: INTCALC Job → 단계 → CBACT04C → 계좌 파일이 보인다', async () => {
    for (const id of ['job:INTCALC', 'step:INTCALC.STEP15', 'pgm:CBACT04C', 'ds:AWS.M2.CARDDEMO.ACCTDATA.VSAM.KSDS']) {
      assert.equal(await node(id).count(), 1, id);
    }
    assert.equal(await node('pgm:COSGN00C').count(), 0, '온라인 화면은 배치 보기에 없다');
    assert.equal(await node('pgm:IDCAMS').count(), 0, '유틸리티 단계는 기본으로 숨긴다');
  });

  await step('연결선은 채우지 않은 가는 선이고 화살촉은 8px로 고정', async () => {
    const s = await page.evaluate(() => {
      const edges = [...document.querySelectorAll('#gsvg path.edge')];
      const cs = edges.map((p) => getComputedStyle(p));
      const m = document.querySelector('#gsvg marker');
      return {
        n: edges.length,
        filled: cs.filter((c) => c.fill !== 'none').length,
        maxStroke: Math.max(...cs.map((c) => parseFloat(c.strokeWidth))),
        units: m.getAttribute('markerUnits'), w: m.getAttribute('markerWidth'),
      };
    });
    assert.ok(s.n > 0, 'edges drawn');
    assert.equal(s.filled, 0, 'no edge is filled (filled curves look like thick bands)');
    assert.ok(s.maxStroke <= 2, `stroke ${s.maxStroke}px`);
    assert.equal(s.units, 'userSpaceOnUse');
    assert.equal(s.w, '8');
  });

  await step('노드를 누르면 영향 범위만 진하게, 옆 패널에 한글 설명과 관계', async () => {
    await node('pgm:CBSTM03B').click();
    assert.equal((await query()).focus, 'pgm:CBSTM03B');
    assert.match(await node('pgm:CBSTM03B').getAttribute('class'), /\bsel\b/);
    assert.doesNotMatch(await node('pgm:CBSTM03A').getAttribute('class'), /\bdim\b/, '부르는 프로그램은 영향 범위');
    assert.doesNotMatch(await node('job:CREASTMT').getAttribute('class'), /\bdim\b/);
    assert.match(await node('pgm:CBACT04C').getAttribute('class'), /\bdim\b/, '관계없는 프로그램은 흐리게');
    const side = await page.locator('#gside').innerText();
    assert.match(side, /명세서 파일 처리 서브루틴/);
    assert.match(side, /이 프로그램을 부르는 곳/);
    await page.keyboard.press('Escape');
    assert.equal((await query()).focus, undefined);
  });

  await step('온라인 화면 보기: 사인온 → 메뉴(XCTL)와 CICS 파일', async () => {
    await page.locator('[data-view="online"]').click();
    assert.equal((await query()).view, 'online');
    assert.equal(await node('pgm:COSGN00C').count(), 1);
    assert.equal(await node('file:USRSEC').count(), 1);
    assert.equal(await node('job:INTCALC').count(), 0);
  });

  await step('검색으로 찾으면 그 노드를 고르고, 다른 보기에만 있으면 전체 보기로 바꾼다', async () => {
    await page.locator('#gq').fill('COBTUPDT');
    await page.locator('#gq').press('Enter');
    assert.equal((await query()).focus, 'pgm:COBTUPDT');
    assert.equal(await node('tbl:CARDDEMO.TRANSACTION_TYPE').count(), 1);
  });

  await step('전환 순서 표: 셀 하나에 값 하나, 프로그램을 누르면 지도에서 선택', async () => {
    const head = await page.locator('#waveTable thead th').allInnerTexts();
    assert.deepEqual(head.slice(0, 4), ['웨이브', '프로그램', '업무 기능', '유형']);
    const cellsWithTwoButtons = await page.locator('#waveTable td').evaluateAll((tds) => tds.filter((td) => td.querySelectorAll('button, a, .badge').length > 1).length);
    assert.equal(cellsWithTwoButtons, 0);
    await page.locator('#waveTable [data-go="pgm:CBSTM03A"]').click();
    assert.equal((await query()).focus, 'pgm:CBSTM03A');
  });

  await step('확인 필요: 동적 호출 탭에 변수와 후보', async () => {
    await page.locator('[data-ctab="dynamic"]').click();
    assert.match(await page.locator('#chkTable').innerText(), /CDEMO-TO-PROGRAM/);
  });

  await step('인벤토리: 업무 기능·설명 열, 승인 상태와 내 차례는 다른 칸', async () => {
    await page.goto(`${BASE}/#/`);
    await page.locator('#progTable tbody tr').first().waitFor();
    const row = page.locator('#progTable tbody tr').filter({ has: page.locator('a.prog', { hasText: 'CBACT04C' }) });
    assert.equal(await row.locator('td[data-col="title"]').innerText(), '월 이자 계산');
    assert.match(await row.locator('td[data-col="summary"]').innerText(), /이자/);
    const multi = await page.locator('#progTable tbody td').evaluateAll((tds) => tds.filter((td) => td.querySelectorAll('a, button, .badge').length > 1).length);
    assert.equal(multi, 0, '표 셀 하나에 버튼·배지·링크는 하나까지');
    await page.locator('#q').fill('이자');
    await page.waitForTimeout(200);
    assert.equal(await page.locator('#progTable tbody tr').count(), 1, '한글 설명으로 검색');
  });

  for (const w of [1920, 768, 390]) {
    await step(`${w}px: 지도 화면 가로 넘침 없음`, async () => {
      await page.setViewportSize({ width: w, height: 900 });
      await page.goto(`${BASE}/#/graph`);
      await page.locator('#gsvg .gn').first().waitFor();
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1));
    });
  }

  await step('페이지 스크립트 오류 없음', async () => assert.deepEqual(errors, []));
  await browser.close();
  console.log(failed ? `\n${failed}건 실패` : '\n모두 통과');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
