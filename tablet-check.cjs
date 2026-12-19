// Run from the repository root after npm run build with Playwright and Chrome installed.
// This isolated origin never connects to a real notebook or sync service.
const { chromium } = require('playwright');
const assert = require('node:assert/strict');

async function checkTextBox(page, button, tab, cdp) {
  await tab('Type');
  await page.keyboard.type('A few notes on the next appointment and the treatment plan.');
  const box = page.locator('[contenteditable=true]');
  const geometry = () => box.evaluate(b => ({
    x: b.offsetLeft, y: b.offsetTop, width: b.offsetWidth, height: b.offsetHeight,
    scale: b.style.scale, focused: b === document.activeElement,
  }));
  const drag = async (name, dx, dy) => {
    const rect = await (name ? button(name) : savedBox).boundingBox();
    const x = rect.x + rect.width / 2, y = rect.y + rect.height / 2;
    const touch = (type, touchPoints) => cdp.send('Input.dispatchTouchEvent', { type, touchPoints });
    await touch('touchStart', [{ x, y }]);
    await touch('touchMove', [{ x: x + dx, y: y + dy }]);
    await touch('touchEnd', []);
  };
  const initial = await geometry();
  await tab('Draw');
  await page.locator('.dock-grip').tap({ trial: true });
  const savedBox = page.locator('[data-note-positioned]').first();
  const start = await savedBox.boundingBox();
  await page.touchscreen.tap(start.x + 50, start.y + 14);
  await button('Scale text box').waitFor();
  assert.equal(await page.locator('.text-box-tools').count(), 0);
  await drag(null, 90, 110);
  const selected = await savedBox.boundingBox();
  await page.touchscreen.tap(selected.x + 50, selected.y + 15);
  await page.touchscreen.tap(selected.x + 50, selected.y + 15);
  const moved = await geometry();
  assert.ok(moved.x > initial.x && moved.y > initial.y && moved.focused);
  await drag('Resize text box width', -100, 0);
  const wrapped = await geometry();
  assert.ok(wrapped.width < moved.width && wrapped.height > moved.height && wrapped.focused);
  await drag('Scale text box', 48, 28);
  const enlarged = await geometry();
  assert.ok(Number(enlarged.scale) > 1 && enlarged.width === wrapped.width && enlarged.focused);
  await tab('Draw');
  await page.getByRole('tab', { name: 'Draw', selected: true }).waitFor();
  await page.locator('.dock-grip').tap({ trial: true });
  const saved = page.locator('[data-note-positioned]').first();
  const rect = await saved.boundingBox();
  await page.touchscreen.tap(rect.x + 34, rect.y + 14);
  await button('Scale text box').waitFor();
  assert.equal(await box.count(), 0);
  assert.equal(await button('Adjust text wrapping').count(), 0);
  await drag('Scale text box', -35, -18);
  assert.ok(await saved.evaluate(el => Number(el.style.scale)) < Number(enlarged.scale));
  await drag(null, 20, 20);
  const next = await saved.boundingBox();
  assert.ok(next.x > rect.x && next.y > rect.y);
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: next.x + 34, y: next.y + 12 }] });
  await page.waitForTimeout(1100);
  assert.equal(await box.count(), 0, 'Holding no longer opens the editor');
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
  assert.equal(await box.count(), 0);
  await page.touchscreen.tap(next.x + 34, next.y + 12);
  assert.equal(await box.count(), 0);
  await page.touchscreen.tap(next.x + 34, next.y + 12);
  assert.ok((await geometry()).focused);
  const offset = await page.evaluate(() => getSelection().anchorOffset);
  assert.ok(offset > 0 && offset < 10);
  const active = await box.boundingBox();
  await page.touchscreen.tap(active.x + 85, active.y + 14);
  const newOffset = await page.evaluate(() => getSelection().anchorOffset);
  assert.ok(newOffset > offset, 'A tap inside moves the caret');
  await page.keyboard.type('X');
  assert.equal((await box.textContent())[newOffset], 'X');
  await page.touchscreen.tap(active.x - 45, active.y + 20);
  assert.equal(await box.count(), 0);
  assert.equal(await page.locator('.text-box-tools').count(), 0);
  const paper = await page.locator('.note-paper').boundingBox();
  const x = paper.x + paper.width * 0.72;
  const y = paper.y + 310;
  const count = await page.locator('[data-note-positioned]').count();
  await page.touchscreen.tap(x, y);
  assert.equal(await box.count(), 0);
  await page.touchscreen.tap(x, y);
  assert.equal(await page.locator('[data-note-positioned]').count(), count + 1);
  assert.ok((await geometry()).focused);
  await page.keyboard.type('New at the tap');
  assert.equal(await box.textContent(), 'New at the tap');
  await tab('Draw');
}
async function checkDrawingMenus(page, button, width, height) {
  for (const edge of ['top', 'bottom', 'left', 'right']) {
    await button('Position toolbar').tap();
    await button(edge).tap();
    await page.keyboard.press('Escape');
    for (const name of ['Ink color', 'More drawing tools', 'Pen size', 'Fountain pen', 'Select', 'Eraser']) {
      const trigger = button(name);
      if (name === 'Select') await trigger.tap();
      await trigger.tap();
      const menu = page.locator('.pen-menu');
      await menu.waitFor();
      await page.waitForTimeout(220);
      const anchor = await trigger.boundingBox();
      const popup = await menu.boundingBox();
      if (name === 'Ink color' || name === 'Pen size') {
        const small = await menu.locator('button').evaluateAll(buttons => buttons.filter(b =>
          b.offsetWidth < 44 || b.offsetHeight < 44).map(b => b.title || b.innerText));
        assert.deepEqual(small, [], name + ' touch targets');
      }
      if (name === 'Pen size' && edge === 'top') {
        for (const label of ['Pen pressure', 'Smooth on lift', 'Snap shapes']) {
          const toggle = menu.getByRole('switch', { name: label });
          const initial = await toggle.getAttribute('aria-checked');
          await toggle.tap();
          assert.notEqual(await toggle.getAttribute('aria-checked'), initial);
          await toggle.tap();
          assert.equal(await toggle.getAttribute('aria-checked'), initial);
        }
      }
      const vertical = edge === 'left' || edge === 'right';
      const axis = vertical ? 'y' : 'x';
      const size = vertical ? 'height' : 'width';
      const center = anchor[axis] + anchor[size] / 2;
      const expected = Math.max(10, Math.min(center - popup[size] / 2, (vertical ? height : width) - popup[size] - 10));
      const detail = JSON.stringify({ width, edge, name, anchor, popup });
      assert.ok(Math.abs(popup[axis] - expected) < 2, detail);
      assert.ok(popup.x >= 0 && popup.x + popup.width <= width && popup.y >= 0 && popup.y + popup.height <= height, detail);
      if (edge === 'top') assert.ok(popup.y >= anchor.y + anchor.height, detail);
      if (edge === 'bottom') assert.ok(popup.y + popup.height <= anchor.y, detail);
      if (edge === 'left') assert.ok(popup.x >= anchor.x + anchor.width, detail);
      if (edge === 'right') assert.ok(popup.x + popup.width <= anchor.x, detail);
      if (name === 'Eraser') {
        assert.equal(await menu.getByRole('button').count(), 2);
        await button('Pixel').tap();
        await menu.waitFor({ state: 'hidden' });
        await trigger.tap();
        assert.equal(await button('Pixel').getAttribute('aria-pressed'), 'true');
        await button('Object').tap();
        await button('Fountain pen').tap();
      } else {
        await page.keyboard.press('Escape');
      }
    }
  }
  await button('Position toolbar').tap();
  await button('top').tap();
  await page.keyboard.press('Escape');
  console.log('Drawing menus passed', width, height);
}

async function checkPictureLayers(page) {
  const button = name => page.getByRole('button', { name, exact: true });
  await button('Notes list').tap();
  await button('Create new note').tap();
  await page.getByRole('tab', { name: 'Draw', exact: true }).tap();
  const paper = page.locator('.note-paper');
  const rect = await paper.boundingBox();
  await page.touchscreen.tap(rect.x + 220, rect.y + 250);
  assert.equal(await page.locator('.note-insertion-point').count(), 0);
  const cdp = await page.context().newCDPSession(page);
  for (const [type, dx] of [['mousePressed', 165], ['mouseMoved', 200], ['mouseReleased', 230]]) {
    await cdp.send('Input.dispatchMouseEvent', { type, x: rect.x + dx, y: rect.y + 210,
      pointerType: 'pen', button: 'left', buttons: type === 'mouseReleased' ? 0 : 1, force: 0.6 });
  }
  const images = page.locator('[data-note-editor] img');
  for (let i = 0; i < 3; i++) {
    await page.locator('.note-paper').evaluate(async (paper, index) => {
      const rect = paper.getBoundingClientRect();
      const canvas = document.createElement('canvas');
      canvas.width = 180;
      canvas.height = 110;
      const ctx = canvas.getContext('2d');
      ctx.fillStyle = ['purple', 'red', 'blue'][index];
      ctx.fillRect(0, 0, 180, 110);
      const dataTransfer = new DataTransfer();
      const blob = await new Promise(resolve => canvas.toBlob(resolve));
      dataTransfer.items.add(new File([blob], 'test.png', { type: 'image/png' }));
      paper.dispatchEvent(new DragEvent('drop', { bubbles: true, dataTransfer,
        clientX: rect.left + 160, clientY: rect.top + 190 }));
    }, i);
    await images.nth(i).waitFor();
  }
  const stack = () => images.evaluateAll(pictures => {
    const canvas = document.querySelector('.note-paper .contents canvas');
    const objects = [...pictures, canvas];
    const rect = pictures[0].getBoundingClientRect();
    for (const el of objects) el.style.pointerEvents = 'auto';
    const hits = document.elementsFromPoint(rect.x + 20, rect.y + 20);
    for (const el of objects) el.style.pointerEvents = '';
    return hits.filter(el => objects.includes(el)).map(el => objects.indexOf(el)).join('');
  });
  const actions = page.locator('[data-ink-ui="selection"]:not([data-ink-hover])');
  for (const [direction, expected] of [
    ['backward', '3120'], ['backward', '3102'], ['backward', '3102'],
    ['forward', '3120'], ['forward', '3210'], ['forward', '2310'], ['forward', '2310'],
  ]) {
    await actions.getByRole('button', { name: 'Move ' + direction + ' one layer' }).tap();
    await page.locator('.note-paper .contents canvas').waitFor();
    assert.equal(await stack(), expected);
  }
  await page.waitForTimeout(400);
  await page.reload();
  await images.nth(2).waitFor();
  await page.locator('.note-paper .contents canvas').waitFor();
  assert.equal(await stack(), '2310');
}

async function check(browser, width, height) {
  const page = await browser.newPage({ hasTouch: true, isMobile: true, viewport: { width, height } });
  page.setDefaultTimeout(4000);
  await page.route('**/*', route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/') return route.fulfill({ path: 'dist/index.html' });
    if (path.startsWith('/assets/')) return route.fulfill({ path: 'dist' + path });
    return route.abort();
  });
  await page.goto('https://tablet.test/');
  const button = name => page.getByRole('button', { name, exact: true });
  const tab = name => page.getByRole('tab', { name, exact: true }).tap();
  await button('Notes list').tap();
  await button('Create new note').tap();
  await checkDrawingMenus(page, button, width, height);
  const cdp = await page.context().newCDPSession(page);
  await tab('Type');
  await page.keyboard.type('AB');
  await page.keyboard.press('ArrowLeft');
  let inserted = '';
  for (const char of '0123456789') {
    await tab('Draw');
    const y = 300 + Number(char) * 16;
    for (const [type, x] of [['mousePressed', 300], ['mouseMoved', 360], ['mouseReleased', 380]]) {
      await cdp.send('Input.dispatchMouseEvent', {
        type, x, y, pointerType: 'pen', button: 'left', buttons: type === 'mouseReleased' ? 0 : 1, force: 0.6,
      });
    }
    // Simulate a browser dropping the native selection during pen input.
    await page.evaluate(() => getSelection().removeAllRanges());
    await tab('Type');
    await page.keyboard.type(char);
    inserted += char;
    assert.equal(await page.locator('[contenteditable=true]:focus').textContent(), 'A' + inserted + 'B');
  }
  await tab('Draw');
  assert.ok(await button('Undo stroke').isEnabled());
  const ink = await page.locator('canvas').evaluateAll(canvases => canvases.map(canvas => {
    const rect = canvas.getBoundingClientRect();
    const ctx = canvas.getContext('2d');
    return Array.from({ length: 10 }, (_, i) => {
      const x = (330 - rect.left) * canvas.width / rect.width;
      const y = (300 + i * 16 - rect.top) * canvas.height / rect.height;
      return ctx.getImageData(x, y - 3, 1, 7).data.some((v, j) => j % 4 === 3 && v > 0);
    });
  }));
  assert.ok(ink.some(rows => rows.every(Boolean)), JSON.stringify(ink));
  for (const edge of ['left', 'right']) {
    await page.evaluate(dark => document.documentElement.classList.toggle('dark', dark), edge === 'right');
    await button('Position toolbar').tap();
    await button(edge).tap();
    await page.keyboard.press('Escape');
    assert.ok(await button('Position toolbar').evaluate(el => el === document.activeElement));
    await button('Undo stroke').tap({ trial: true });
    await button('Ballpoint pen').tap();
    await page.locator('.favorite-inks button').nth(1).tap();
    assert.equal(await button('Ballpoint pen').getAttribute('aria-pressed'), 'true');
    assert.equal(await page.locator('.favorite-inks button').nth(1).getAttribute('aria-pressed'), 'true');
    await button('Pen size').tap();
    await page.keyboard.press('Escape');
  }
  await checkTextBox(page, button, tab, cdp);
  const firstText = await page.locator('[data-note-positioned]').first().textContent();
  await button('Pages, 1 of 1').tap();
  await button('Add page').tap();
  await button('Pages, 2 of 2').waitFor();
  await tab('Type');
  await page.keyboard.type('Second page');
  await tab('Draw');
  await button('Saved on device').waitFor();
  await button('Notes list').tap();
  await page.getByRole('button', { name: /Welcome to Aura Notes Studio/ }).first().tap();
  await button('Notes list').tap();
  await button('Untitled Note').tap();
  await button('Pages, 2 of 2').waitFor();
  await page.reload();
  await button('Pages, 2 of 2').tap();
  assert.ok(await button('Page 2').evaluate(el => el === document.activeElement));
  await button('Page 1').tap();
  assert.equal(await page.locator('[data-note-positioned]').first().textContent(), firstText);
  await button('Pages, 1 of 2').tap();
  await button('Page 2').tap();
  assert.equal(await page.locator('[data-note-positioned]').first().textContent(), 'Second page');
  if (width === 1180) await checkPictureLayers(page);
  console.log(width, height, 'passed');
  await page.close();
}

(async () => {
  const browser = await chromium.launch({ channel: 'chrome' });
  try {
    await Promise.all([[1280, 613], [820, 1180], [1180, 820], [640, 600]].map(size => check(browser, ...size)));
  } finally {
    await browser.close();
  }
})();
