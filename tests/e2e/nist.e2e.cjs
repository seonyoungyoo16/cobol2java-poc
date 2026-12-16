// NIST 회귀 화면: 메뉴 → 모듈별 결과·거부 사유 → 모듈을 고르면 그 모듈의 거부 목록, 표 셀 한 항목, 폭별 가로 넘침.
// out/nist/nist.json 이 없으면(scripts/nist.sh 를 돌리기 전) 실행 명령이 있는 빈 상태를 확인한다.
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
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.message));

  console.log('NIST 회귀');
  await page.goto(`${BASE}/#/`);
  await page.locator('form button[type="submit"]').click();
  await page.locator('#nav a[data-nav="nist"]').waitFor();
  await page.locator('#nav a[data-nav="nist"]').click();
  await page.locator('h1', { hasText: 'NIST 회귀' }).waitFor();
  const available = await page.evaluate(async () => (await (await fetch('/api/nist')).json()).available);

  if (!available) {
    await step('실행 전: 반입 안내와 실행 명령', async () => {
      assert.match(await page.locator('#main').innerText(), /scripts\/nist\.sh/);
    });
  } else {
    await step('메뉴로 열고 네 가지 수와 모듈 표', async () => {
      assert.equal(await page.locator('#nav a[data-nav="nist"]').getAttribute('aria-current'), 'page');
      assert.equal(await page.locator('.queue .q').count(), 4);
      assert.ok(await page.locator('.nist-grid table').first().locator('tbody tr').count() >= 1);
    });
    await step('표 셀 하나에 버튼·배지·링크는 하나까지', async () => {
      const multi = await page.locator('#main td').evaluateAll((tds) => tds.filter((td) => td.querySelectorAll('a, button, .badge').length > 1).length);
      assert.equal(multi, 0);
    });
    await step('모듈을 누르면 그 모듈의 거부·다름 프로그램만, 칩으로 해제', async () => {
      const first = page.locator('.nist-grid table').first().locator('tbody tr a.prog').first();
      const mod = (await first.innerText()).trim();
      await first.click();
      await page.locator('h2', { hasText: '거부·다름 프로그램' }).waitFor();
      const mods = await page.locator('#main section.card').last().locator('tbody tr td:nth-child(2)').allInnerTexts();
      assert.ok(mods.every((m) => m.trim() === mod), `${mod} 만 보여야 함`);
      await page.locator('a[aria-label="모듈 필터 해제"]').click();
      await page.locator('h2', { hasText: '결과 다름·컴파일 실패 프로그램' }).waitFor();
    });
  }
  for (const w of [1920, 1440, 768, 390]) {
    await step(`${w}px: 가로 넘침 없음`, async () => {
      await page.setViewportSize({ width: w, height: 900 });
      await page.goto(`${BASE}/#/nist?module=NC`);
      await page.locator('h1', { hasText: 'NIST 회귀' }).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true);
    });
  }
  await step('페이지 스크립트 오류 없음', async () => assert.deepEqual(errors, []));
  await browser.close();
  console.log(failed ? `${failed}건 실패` : '모두 통과');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
