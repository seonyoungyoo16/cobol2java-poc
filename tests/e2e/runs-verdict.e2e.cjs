// 동등성 검증 판정: 통과·의도한 차이·불일치를 목록 카드·배지와 실행 상세에서 따로 보여 주는지 실제 브라우저로 확인한다.
// 실행: scripts/e2e.sh. 판정 개수는 /api/runs 와 맞춰 보고, 의도한 차이 실행이 있으면 그 상세의 규칙 카드까지 본다.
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
  const noOverflow = () => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);

  console.log('동등성 검증 판정');
  await page.goto(`${BASE}/#/`);
  await page.locator('form button[type="submit"]').click();
  await page.locator('#progTable tbody tr').first().waitFor();
  const runs = await page.evaluate(() => fetch('/api/runs').then((r) => r.json()));
  const v = (r) => r.verdict || (r.allSame ? 'SAME' : 'DIFF');
  const count = (x) => runs.filter((r) => v(r) === x).length;
  const intended = runs.find((r) => v(r) === 'INTENDED');

  await page.goto(`${BASE}/#/runs`);
  await page.locator('.queue .q').first().waitFor();

  await step('요약 카드: 통과·의도한 차이·불일치를 따로 센다', async () => {
    const value = async (label) => (await page.locator('.queue .q', { hasText: label }).locator('.q-value').innerText()).split('/')[0].replace(/\D/g, '');
    assert.equal(Number(await value('통과')), count('SAME'));
    assert.equal(Number(await value('의도한 차이')), count('INTENDED'));
    assert.equal(Number(await value('불일치')), count('DIFF'));
  });

  await step('목록 배지: 판정마다 한 개, 표 셀 하나에 배지·링크는 하나까지', async () => {
    assert.equal(await page.locator('#main tbody .badge.intended').count(), count('INTENDED'));
    assert.equal(await page.locator('#main tbody .badge.err').count(), count('DIFF'));
    // 링크 안의 배지(승인 상태 링크)는 한 항목으로 센다
    const multi = await page.locator('#main td').evaluateAll((tds) => tds.filter((td) =>
      [...td.querySelectorAll('a, button, .badge')].filter((x) => !x.parentElement.closest('a, button')).length > 1).length);
    assert.equal(multi, 0);
  });

  if (intended) {
    await step('의도한 차이 상세: 판정 카드와 규칙 설명, 다른 줄 수', async () => {
      await page.goto(`${BASE}/#/runs/${intended.program}/${intended.dataset}`);
      await page.locator('.proof').waitFor();
      assert.match(await page.locator('.proof').getAttribute('class'), /\bintended\b/);
      assert.match(await page.locator('.gate-state').innerText(), /의도한 차이/);
      const card = page.locator('.alert.intended').first();
      assert.match(await card.innerText(), /규칙으로 설명됩니다/);
      assert.match(await card.innerText(), /ID-01/);
      assert.equal(await page.locator('.alert.err').count(), 0, '설명된 차이는 불일치 경고로 보이지 않는다');
    });

    await step('해당 레코드 보기: 다른 줄로 이동한다', async () => {
      await page.locator('.alert.intended [data-jump]').first().click();
      await page.waitForTimeout(300);
      assert.ok(await page.locator('#main').innerText().then((t) => /SYSOUT/.test(t)));
    });

    for (const w of [1920, 1440, 768, 390]) {
      await step(`${w}px: 상세 화면 가로 넘침 없음`, async () => {
        await page.setViewportSize({ width: w, height: 900 });
        await page.waitForTimeout(150);
        assert.ok(await noOverflow());
      });
    }
  }

  await step('페이지 스크립트 오류 없음', async () => {
    assert.deepEqual(errors, []);
  });

  await browser.close();
  console.log(failed ? `${failed}건 실패` : '모두 통과');
  process.exit(failed ? 1 : 0);
})();
