// 인벤토리 프로그램 표: 열 구분선·필터 바·열 필터·주소 유지·빈 상태·모바일 시트를 실제 브라우저로 확인한다.
// 실행: scripts/e2e.sh  (서버를 따로 띄우고, 빈 통제 폴더와 시드 계정으로 시작한다)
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
  const rows = () => page.locator('#progTable tbody tr').count();
  const firstCell = () => page.locator('#progTable tbody tr td:first-child .prog').allInnerTexts();
  const query = () => page.evaluate(() => Object.fromEntries(new URLSearchParams(location.hash.split('?')[1] || '')));

  console.log('인벤토리 프로그램 표');
  await page.goto(`${BASE}/#/`);
  // 시드 계정 모드: 로그인 칸이 미리 채워져 있다(dy.kim)
  await page.locator('form button[type="submit"]').click();
  await page.locator('#progTable tbody tr').first().waitFor();

  await step('전체 12개 + 열 구분선', async () => {
    assert.equal(await rows(), 12);
    const w = await page.locator('#progTable tbody tr:first-child td').first().evaluate((td) => getComputedStyle(td).borderRightWidth);
    assert.equal(w, '1px');
    const last = await page.locator('#progTable tbody tr:first-child td').last().evaluate((td) => getComputedStyle(td).borderRightStyle);
    assert.equal(last, 'none');
    assert.match(await page.locator('.fbar-count').innerText(), /12개 표시/);
  });

  await step('필터 바 → 막는 구문 검색·전체 선택 → 미리 보기 개수 → 적용', async () => {
    await page.locator('#progFilters [data-filter="feature"]').click();
    await page.locator('.fpop-search input').fill('해석');
    const shown = await page.locator('.fpop-list .fpop-opt:not([hidden])').count();
    assert.equal(shown, 3, '해석 실패 계열 3종 (CBTRN02C 는 배치 보강 뒤 변환 가능)');
    await page.locator('.fpop [data-all]').check();
    assert.equal(await page.locator('.fpop [data-act="ok"]').innerText(), '2개 보기');
    await page.locator('.fpop [data-act="ok"]').click();
    assert.equal(await rows(), 2);
    assert.deepEqual((await firstCell()).sort(), ['CBIMPORT', 'CBSTM03A']);
    assert.match(await page.locator('#progFilters .fbtn.on').innerText(), /구문 해석 실패 외 2/);
    assert.equal((await query()).feature.split(',').length, 3);
  });

  await step('머리글 깔때기 → 규모: 다른 필터를 반영한 항목 개수, 500줄 이상', async () => {
    await page.locator('#progTable [data-filter="size"]').click();
    const counts = await page.locator('.fpop-opt .cnt').allInnerTexts();
    assert.deepEqual(counts, ['0', '1', '1']);
    await page.locator('.fpop-opt', { hasText: '500줄 이상' }).locator('input').check();
    assert.equal(await page.locator('.fpop [data-act="ok"]').innerText(), '1개 보기');
    await page.locator('.fpop [data-act="ok"]').click();
    assert.deepEqual(await firstCell(), ['CBSTM03A']);
    assert.equal(await page.locator('#progTable th.filtered').count(), 2);
  });

  await step('새로 고침해도 조건 유지', async () => {
    await page.reload();
    await page.locator('#progTable tbody tr').first().waitFor();
    assert.equal(await rows(), 1);
    assert.equal(await page.locator('#progFilters .fbtn.on').count(), 2);
  });

  await step('조건에 맞는 결과가 없으면 걸린 조건을 보여 주고 한 번에 지운다', async () => {
    await page.locator('[data-tab="verified"]').click();
    const empty = await page.locator('#progTable .empty').innerText();
    assert.match(empty, /상태 ‘동등성 확인’/);
    assert.match(empty, /규모 ‘500줄 이상’/);
    await page.locator('#resetFilter').click();
    assert.equal(await rows(), 12);
    assert.deepEqual(await query(), {});
  });

  /* [변환만] 승인 상태 필터는 화면에서 숨겼다. 콘솔 승인 화면을 되살리면 이 단계도 되살린다.
  await step('승인 상태: 요청 전 9개, 필터 해제 버튼(×)', async () => {
    await page.locator('#progFilters [data-filter="approval"]').click();
    const labels = await page.locator('.fpop-name').allInnerTexts();
    assert.ok(labels.includes('요청 전') && !labels.includes('승인 기록 없음'), labels.join(','));
    await page.locator('.fpop-opt', { hasText: '요청 전' }).locator('input').check();
    await page.locator('.fpop [data-act="ok"]').click();
    assert.equal(await rows(), 9);
    await page.locator('#progFilters [data-unfilter="approval"]').click();
    assert.equal(await rows(), 12);
  });
  */
  await step('승인 상태 필터는 보이지 않음', async () => {
    assert.equal(await page.locator('#progFilters [data-filter="approval"]').count(), 0);
  });

  await step('키보드: Esc로 닫으면 원래 버튼으로 포커스', async () => {
    await page.locator('#progFilters [data-filter="org"]').click();
    assert.equal(await page.locator('.fpop').count(), 1);
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('.fpop').count(), 0);
    assert.equal(await page.evaluate(() => document.activeElement.dataset.filter), 'org');
  });

  await step('정렬은 그대로 동작하고 주소에 남는다', async () => {
    await page.locator('#progTable [data-sort="lines"]').click();
    assert.equal((await query()).sort, '-lines');
    assert.equal((await firstCell())[0], 'CBSTM03A', '가장 긴 프로그램(773줄)');
    const lines = await page.locator('#progTable tbody tr td[data-col="lines"]').allInnerTexts();
    const nums = lines.map((t) => Number(t.replace(/,/g, '')));
    assert.deepEqual(nums, [...nums].sort((a, b) => b - a));
  });

  await step('390px: 필터는 아래 시트로 열리고 가로 넘침이 없다', async () => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(`${BASE}/#/`);
    await page.locator('#progTable tbody tr').first().waitFor();
    await page.locator('#progFilters [data-filter="feature"]').click();
    assert.equal(await page.locator('.fpop.sheet').count(), 1);
    assert.equal(await page.locator('.fsheet-bd').count(), 1);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    await page.locator('.fsheet-bd').click({ position: { x: 20, y: 20 } });
    assert.equal(await page.locator('.fpop').count(), 0);
  });

  await step('페이지 스크립트 오류 없음', async () => assert.deepEqual(errors, []));
  await browser.close();
  console.log(failed ? `\n${failed}건 실패` : '\n모두 통과');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
