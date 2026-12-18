// Apple iPad & iPhone viewport/a11y audit helper for Aura Notes Phase 5 polish.
// Modeled on tablet-check.cjs: serves dist/ on an isolated origin and aborts external requests.
// Run from the repository root after `npm run build` with Chrome and Node `playwright` available.
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const VIEWPORTS = {
  'iphone-portrait': { width: 390, height: 844, dockEdges: [] },
  'ipad-portrait': { width: 820, height: 1180, dockEdges: ['left', 'right'] },
  'ipad-landscape': { width: 1180, height: 820, dockEdges: ['left', 'right'] },
  'ipad-split': { width: 640, height: 820, dockEdges: ['left', 'right'] },
};

const ALL_VIEWPORT_NAMES = Object.keys(VIEWPORTS);

function printUsage() {
  console.log(`Usage: node apple-viewport-audit.cjs [options]

Options:
  --out <dir>          Output directory for screenshots and audit-<label>.json
                       (default: ${path.join(os.tmpdir(), 'aura-apple-audit')})
  --label <name>       Run label prefix, e.g. "before" or "after" (default: "audit")
  --viewports <csv>    Comma-separated subset of:
                       ${ALL_VIEWPORT_NAMES.join(', ')}
  --no-screenshots     Skip PNG screenshot capture; emit JSON/console summary only
  -h, --help           Show this help message and exit
`);
}

function parseArgs(argv) {
  const options = {
    out: path.join(os.tmpdir(), 'aura-apple-audit'),
    label: 'audit',
    viewports: [...ALL_VIEWPORT_NAMES],
    screenshots: true,
    help: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--help' || arg === '-h') {
      options.help = true;
      return options;
    }
    if (arg === '--no-screenshots') {
      options.screenshots = false;
    } else if (arg === '--out' && argv[i + 1]) {
      options.out = argv[++i];
    } else if (arg === '--label' && argv[i + 1]) {
      options.label = argv[++i].replace(/[^a-zA-Z0-9._-]/g, '-');
    } else if (arg === '--viewports' && argv[i + 1]) {
      const requested = argv[++i]
        .split(',')
        .map((v) => v.trim())
        .filter(Boolean);
      const invalid = requested.filter((v) => !VIEWPORTS[v]);
      if (invalid.length > 0 || requested.length === 0) {
        throw new Error(
          `Invalid --viewports value (${invalid.join(', ') || 'empty'}). Valid: ${ALL_VIEWPORT_NAMES.join(', ')}`,
        );
      }
      options.viewports = requested;
    } else {
      throw new Error(`Unknown or incomplete option: ${arg}`);
    }
  }
  return options;
}

async function auditCurrentState(page) {
  return page.evaluate(() => {
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    const selector = 'button, [role="tab"], [role="button"], a[href]';
    const elements = Array.from(document.querySelectorAll(selector));

    const smallTargets = [];
    const clippedControls = [];
    const missingNames = [];
    const activeStates = [];

    for (const el of elements) {
      if (el.closest('[inert], [hidden], [aria-hidden="true"]')) {
        continue;
      }
      const style = window.getComputedStyle(el);
      if (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') {
        continue;
      }
      const rect = el.getBoundingClientRect();
      if (rect.width === 0 || rect.height === 0) continue;

      const ariaLabel = (el.getAttribute('aria-label') || '').trim();
      const labelledBy = (el.getAttribute('aria-labelledby') || '').trim();
      let labelledText = '';
      if (labelledBy) {
        labelledText = labelledBy
          .split(/\s+/)
          .map((id) => document.getElementById(id)?.textContent || '')
          .join(' ')
          .trim();
      }
      const title = (el.getAttribute('title') || '').trim();
      const text = (el.textContent || '').replace(/\s+/g, ' ').trim();
      const name = ariaLabel || labelledText || text || title;

      const describe = {
        tag: el.tagName.toLowerCase(),
        role: el.getAttribute('role') || undefined,
        name: name || '(unnamed)',
        width: Math.round(rect.width * 10) / 10,
        height: Math.round(rect.height * 10) / 10,
        x: Math.round(rect.left * 10) / 10,
        y: Math.round(rect.top * 10) / 10,
      };

      if (!name) missingNames.push(describe);

      if (rect.width < 43.5 || rect.height < 43.5) {
        smallTargets.push(describe);
      }

      const outOfBounds =
        rect.left < -1 || rect.top < -1 || rect.right > vw + 1 || rect.bottom > vh + 1;
      if (outOfBounds) {
        clippedControls.push({
          ...describe,
          viewport: { width: vw, height: vh },
        });
      }

      const ariaSelected = el.getAttribute('aria-selected');
      const ariaPressed = el.getAttribute('aria-pressed');
      const ariaCurrent = el.getAttribute('aria-current');
      if (ariaSelected === 'true' || ariaPressed === 'true' || ariaCurrent) {
        activeStates.push({
          name: describe.name,
          ariaSelected,
          ariaPressed,
          ariaCurrent,
        });
      }
    }

    return {
      viewport: { width: vw, height: vh },
      counts: {
        smallTargets: smallTargets.length,
        clippedControls: clippedControls.length,
        missingNames: missingNames.length,
        activeStates: activeStates.length,
      },
      smallTargets,
      clippedControls,
      missingNames,
      activeStates,
    };
  });
}

async function main() {
  let options;
  try {
    options = parseArgs(process.argv.slice(2));
  } catch (err) {
    console.error(`Error: ${err.message}\n`);
    printUsage();
    process.exit(1);
  }

  if (options.help) {
    printUsage();
    process.exit(0);
  }

  let playwright;
  try {
    playwright = require('playwright');
  } catch {
    console.error(
      'Playwright for Node is not installed or not resolvable.\n' +
        'Install or expose the `playwright` package to Node (e.g. `npm install --no-save playwright`),\n' +
        'then re-run this script after `npm run build`.',
    );
    process.exit(2);
  }

  const distIndex = path.resolve(process.cwd(), 'dist', 'index.html');
  if (!fs.existsSync(distIndex)) {
    console.error(`Missing ${distIndex}. Run \`npm run build\` from the repository root first.`);
    process.exit(1);
  }

  fs.mkdirSync(options.out, { recursive: true });

  const { chromium } = playwright;
  let browser;
  try {
    browser = await chromium.launch({ channel: 'chrome' });
  } catch {
    browser = await chromium.launch();
  }

  const results = [];
  try {
    for (const vpName of options.viewports) {
      const vp = VIEWPORTS[vpName];
      const page = await browser.newPage({
        hasTouch: true,
        isMobile: vp.width < 640,
        viewport: { width: vp.width, height: vp.height },
      });
      page.setDefaultTimeout(5000);

      await page.route('**/*', (route) => {
        const pathname = new URL(route.request().url()).pathname;
        if (pathname === '/') return route.fulfill({ path: distIndex });
        if (pathname.startsWith('/assets/')) {
          return route.fulfill({ path: path.resolve(process.cwd(), 'dist' + pathname) });
        }
        return route.abort();
      });

      await page.goto('https://audit.test/');
      await page.waitForLoadState('domcontentloaded');

      const modes = [];
      for (const theme of ['light', 'dark']) {
        if (vp.dockEdges.length > 0) {
          for (const edge of vp.dockEdges) {
            modes.push({ theme, edge });
          }
        } else {
          modes.push({ theme, edge: 'phone-bottom' });
        }
      }

      for (const { theme, edge } of modes) {
        await page.evaluate(
          (isDark) => document.documentElement.classList.toggle('dark', isDark),
          theme === 'dark',
        );

        if (edge === 'left' || edge === 'right') {
          const trigger = page.getByRole('button', { name: 'Position toolbar', exact: true });
          if (await trigger.isVisible().catch(() => false)) {
            await trigger.tap();
            await page.getByRole('button', { name: edge, exact: true }).tap();
            await page.keyboard.press('Escape');
          }
        }

        await page.waitForTimeout(120);
        const audit = await auditCurrentState(page);
        let screenshotPath = null;
        if (options.screenshots) {
          const fileName = `${options.label}-${vpName}-${theme}-${edge}.png`;
          screenshotPath = path.join(options.out, fileName);
          await page.screenshot({ path: screenshotPath });
        }

        results.push({
          viewportName: vpName,
          theme,
          edge,
          screenshotPath,
          ...audit,
        });

        if (vpName === 'iphone-portrait' && theme === 'light' && edge === 'phone-bottom') {
          const firstNote = page.locator('button.phone-note-open').first();
          if (await firstNote.isVisible().catch(() => false)) {
            await firstNote.tap();
            await page.waitForTimeout(150);
            const editorAudit = await auditCurrentState(page);
            let editorShot = null;
            if (options.screenshots) {
              editorShot = path.join(options.out, `${options.label}-${vpName}-${theme}-phone-editor.png`);
              await page.screenshot({ path: editorShot });
            }
            results.push({
              viewportName: vpName,
              theme,
              edge: 'phone-editor',
              screenshotPath: editorShot,
              ...editorAudit,
            });
          }
        }

        if (vpName === 'ipad-portrait' && theme === 'light' && edge === 'left') {
          const notesTrigger = page.getByRole('button', { name: 'Notes list', exact: true });
          if (await notesTrigger.isVisible().catch(() => false)) {
            await notesTrigger.tap();
            await page.waitForTimeout(250);
            const drawerAudit = await auditCurrentState(page);
            let drawerShot = null;
            if (options.screenshots) {
              drawerShot = path.join(options.out, `${options.label}-${vpName}-${theme}-notes-drawer.png`);
              await page.screenshot({ path: drawerShot });
            }
            results.push({
              viewportName: vpName,
              theme,
              edge: 'notes-drawer',
              screenshotPath: drawerShot,
              ...drawerAudit,
            });
            await page.keyboard.press('Escape');
            await page.waitForTimeout(250);
          }
        }
      }

      await page.close();
    }
  } finally {
    await browser.close();
  }

  const reportPath = path.join(options.out, `audit-${options.label}.json`);
  const payload = {
    label: options.label,
    generatedAt: new Date().toISOString(),
    results,
  };
  fs.writeFileSync(reportPath, JSON.stringify(payload, null, 2));

  console.log(`\nAura Notes Apple Viewport Audit (${options.label})`);
  console.log('Viewport         Theme  Edge          <44px  Clipped  Unnamed  ActiveStates');
  console.log('---------------  -----  ------------  -----  -------  -------  ------------');
  for (const r of results) {
    console.log(
      [
        r.viewportName.padEnd(15),
        r.theme.padEnd(5),
        r.edge.padEnd(12),
        String(r.counts.smallTargets).padStart(5),
        String(r.counts.clippedControls).padStart(7),
        String(r.counts.missingNames).padStart(7),
        String(r.counts.activeStates).padStart(12),
      ].join('  '),
    );
  }
  console.log(`\nReport written to: ${reportPath}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
