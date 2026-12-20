// 변환 화면만 남긴 콘솔: 메뉴는 인벤토리·코드 비교 두 개, 숨긴 화면 주소는 열리지 않고, 변환 흐름(목록 → 코드 비교 → Java)은 그대로 동작한다.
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

  console.log('변환 화면만 남긴 콘솔');
  await page.goto(`${BASE}/#/`);
  await page.locator('form button[type="submit"]').click();
  await page.locator('#progTable tbody tr').first().waitFor();

  await step('메뉴는 인벤토리·코드 비교 두 개', async () => {
    assert.deepEqual(await page.locator('#nav a span:not(.nav-cnt)').allInnerTexts(), ['인벤토리', '코드 비교']);
  });
  await step('인벤토리에 승인·위험·검증 열과 승인 현황이 없음', async () => {
    const heads = (await page.locator('#progTable thead th').allInnerTexts()).map((t) => t.replace(/[▲▼↕]/g, '').trim());
    for (const h of ['승인 상태', '처리 차례', '위험', '검증', '승인']) assert.ok(!heads.includes(h), heads.join(','));
    assert.equal(await page.locator('.queue').count(), 0);
    assert.equal(await page.locator('#progTable tbody tr:first-child td').count(), heads.length);
  });
  await step('숨긴 화면 주소는 열리지 않음', async () => {
    for (const h of ['#/graph', '#/runs', '#/approvals', '#/javamap', '#/nist', '#/rules', '#/audit']) {
      await page.goto(`${BASE}/${h}`);
      await page.locator('#main .alert').waitFor();
      assert.match(await page.locator('#main').innerText(), /없는 화면/, h);
    }
  });
  await step('목록 → 코드 비교 → Java 변환본', async () => {
    await page.goto(`${BASE}/#/`);
    await page.locator('#progTable tbody tr').first().waitFor();
    await page.locator('#progTable .prog', { hasText: 'CBACT04C' }).click();
    await page.locator('#cobol .ln').first().waitFor();
    assert.ok((await page.locator('#java .ln').count()) > 100);
    assert.equal(await page.locator('#dl').count(), 1);
    for (const t of ['의존성 지도', '검증 결과', '승인 상태', 'AI 검토']) {
      assert.equal(await page.locator('.prog-bar').getByText(t, { exact: true }).filter({ visible: true }).count(), 0, t);
    }
  });
  await step('페이지 스크립트 오류 없음', async () => assert.deepEqual(errors, []));
  await browser.close();
  console.log(failed ? `\n${failed}건 실패` : '\n모두 통과');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
