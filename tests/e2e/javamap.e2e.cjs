// Java 지도: 메뉴, 요약 카드와 필터, 프로그램을 누르면 지도가 그 파일로 이동, Floorplan 질문 칸 숨김, 바깥 요청 없음,
// 검토자는 다시 만들기 불가, 화면 폭별 가로 넘침 (먼저 scripts/java-map.sh 로 out/java-map 을 만든다)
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
  const ctx = await browser.newContext({ viewport: { width: 1920, height: 1080 } });
  const page = await ctx.newPage();
  const errors = [];
  const outside = [];
  page.on('pageerror', (e) => errors.push(e.message));
  ctx.on('request', (r) => { if (!r.url().startsWith(BASE) && !r.url().startsWith('data:')) outside.push(r.url()); });

  console.log('Java 지도');
  await page.goto(`${BASE}/#/javamap`);
  await page.locator('form button[type="submit"]').click();
  await page.locator('.jm-row').first().waitFor();

  await step('메뉴에 Java 지도가 있고 현재 화면으로 표시된다', async () => {
    assert.equal(await page.locator('#nav a[data-nav="javamap"]').getAttribute('aria-current'), 'page');
  });

  await step('요약 카드와 목록 수가 같고, 불일치 카드를 누르면 불일치만 남는다', async () => {
    const total = Number((await page.locator('.q[data-q="all"] .q-value').innerText()).replace(/\D/g, ''));
    assert.equal(await page.locator('.jm-row').count(), total);
    const bad = Number((await page.locator('.q[data-q="bad"] .q-value').innerText()).replace(/\D/g, ''));
    await page.locator('.q[data-q="bad"]').click();
    assert.equal(await page.locator('.jm-row').count(), bad || 1, '없으면 빈 안내 1줄');
    if (bad) assert.equal(await page.locator('.jm-row .badge.err').count(), bad);
    assert.equal(await page.locator('[data-filter="bad"]').getAttribute('aria-selected'), 'true');
    await page.locator('[data-filter="all"]').click();
    assert.equal(await page.locator('.jm-row').count(), total);
  });

  await step('지도 안의 질문 칸은 숨기고 지도는 보인다', async () => {
    const fr = page.frameLocator('#jmFrame');
    await fr.locator('#ask-form').waitFor({ state: 'attached' });
    await page.waitForFunction(() => document.getElementById('jmFrame').contentDocument.getElementById('c2j-hide-ask'));
    assert.equal(await fr.locator('#ask').isVisible(), false);
    assert.ok(await fr.getByText('전환된 Java 시스템').first().isVisible());
  });

  const row = (file) => page.locator(`.jm-row[data-file="${file}"]`);
  await step('CBACT04C 를 누르면 지도가 그 파일을 고르고 코드 비교 버튼이 나온다', async () => {
    const r = row('batch/carddemo/src/carddemo/batch/Cbact04c.java');
    await r.click();
    assert.equal(await r.getAttribute('aria-current'), 'true');
    const src = await page.locator('#jmFrame').getAttribute('src');
    assert.equal(src, '/javamap/#v=n%3Acard&s=f%3Abatch%2Fcarddemo%2Fsrc%2Fcarddemo%2Fbatch%2FCbact04c.java');
    assert.match(await page.locator('#jmTitle').innerText(), /카드 이자 계산/);
    assert.equal(await r.locator('a[href="#/programs/CBACT04C"]').count(), 1);
    assert.equal(await page.locator('#jmOpen').getAttribute('href'), src);
  });

  await step('콘솔 프로젝트에 없는 INTCALC 는 코드 비교 대신 안내를 보인다', async () => {
    const r = row('batch/bank/src/bank/batch/Intcalc.java');
    await r.click();
    assert.equal(await r.locator('a').count(), 0);
    assert.match(await r.locator('.jm-actions').innerText(), /다른 프로젝트/);
  });

  await step('키보드로도 고를 수 있다', async () => {
    const r = row('signon/cobol/src/signon/cobol/Signbat.java');
    await r.focus();
    await page.keyboard.press('Enter');
    assert.equal(await r.getAttribute('aria-current'), 'true');
  });

  await step('바깥 주소로 나간 요청이 없다', async () => assert.deepEqual(outside, []));

  for (const w of [1440, 768, 390]) {
    await step(`${w}px: 가로 넘침 없음, 지도와 목록이 모두 보인다`, async () => {
      await page.setViewportSize({ width: w, height: 900 });
      await page.goto(`${BASE}/#/javamap`);
      await page.locator('.jm-row').first().waitFor();
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1));
      assert.ok((await page.locator('#jmFrame').boundingBox()).height >= 300);
    });
  }

  await step('로그인 화면 계정 목록으로 검토자 로그인 → 다시 만들기 버튼을 누를 수 없다', async () => {
    const qa = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
    await qa.goto(`${BASE}/#/javamap`);
    await qa.locator('.acct').first().waitFor();
    assert.equal(await qa.locator('.acct').count(), 6, '로그인 화면에 계정 6개');
    await qa.locator('.acct[data-id="jh.park"]').click();
    assert.equal(await qa.locator('#loginForm [name=id]').inputValue(), 'jh.park', '계정을 누르면 아이디가 채워진다');
    assert.ok((await qa.locator('#loginForm [name=pw]').inputValue()).length > 0, '비밀번호도 채워진다');
    assert.equal(await qa.locator('.acct[data-id="jh.park"]').getAttribute('aria-pressed'), 'true');
    assert.match(await qa.locator('.acct-pw').innerText(), /^•+$/, '비밀번호는 가려 둔다');
    await qa.locator('[data-showpw]').click();
    assert.doesNotMatch(await qa.locator('.acct-pw').innerText(), /•/);
    await qa.locator('form button[type="submit"]').click();
    await qa.locator('.jm-row').first().waitFor();
    assert.equal(await qa.locator('#jmRebuild').isDisabled(), true);
    await qa.close();
  });

  await step('페이지 스크립트 오류 없음', async () => assert.deepEqual(errors, []));
  await browser.close();
  console.log(failed ? `\n${failed}건 실패` : '\n모두 통과');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
