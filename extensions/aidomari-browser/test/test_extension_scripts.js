/**
 * Unit tests for Aidomari WebExtension script injection paths and content script idempotency.
 * Run with Node.js: node test/test_extension_scripts.js
 */
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

const extRoot = path.resolve(__dirname, '..');

function extractExecuteScriptFileArrays(jsSource) {
  const regex = /scripting\.executeScript\([\s\S]*?files:\s*\[([^\]]+)\]/g;
  const results = [];
  let match;
  while ((match = regex.exec(jsSource)) !== null) {
    const items = match[1]
      .split(',')
      .map((s) => s.trim().replace(/^['"]|['"]$/g, ''))
      .filter(Boolean);
    results.push(items);
  }
  return results;
}

console.log('--- Aidomari Extension Script Tests ---');

// Test 1: All executeScript files use extension-root-leading paths and exist on disk
{
  const targets = ['popup/popup.js', 'background.js'];
  for (const relPath of targets) {
    const src = fs.readFileSync(path.join(extRoot, relPath), 'utf8');
    const fileArrays = extractExecuteScriptFileArrays(src);
    assert(fileArrays.length > 0, `${relPath} に executeScript の files 指定があること`);
    for (const files of fileArrays) {
      for (const f of files) {
        assert(
          f.startsWith('/'),
          `${relPath} の files パス "${f}" は Firefox 対策として先頭 "/" から始まること`,
        );
        const resolved = path.join(extRoot, f.slice(1));
        assert(fs.existsSync(resolved), `注入対象ファイルが存在すること: ${resolved}`);
      }
    }
  }
  console.log('✓ Test 1: executeScript files use root-relative paths ("/...") and resolve cleanly');
}

// Test 2: content_script.js avoids duplicate onMessage listener registration on re-injection
{
  const contentScriptSrc = fs.readFileSync(path.join(extRoot, 'content_script.js'), 'utf8');
  const listeners = [];
  const sandbox = {
    globalThis: {},
    chrome: {
      runtime: {
        onMessage: {
          addListener: (fn) => listeners.push(fn),
        },
      },
    },
    window: {
      location: { href: 'https://example.com/article' },
      getSelection: () => ({ toString: () => '' }),
    },
    document: {},
    AidomariExtractor: {
      extractArticle: () => ({ title: 'Sample', content: 'Body text', url: 'https://example.com/article' }),
    },
    console,
  };
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);

  vm.runInContext(contentScriptSrc, sandbox);
  vm.runInContext(contentScriptSrc, sandbox);

  assert.strictEqual(listeners.length, 1, '再注入時もリスナーは1回だけ登録されること');

  let received = null;
  listeners[0]({ action: 'extract' }, {}, (resp) => {
    received = resp;
  });
  assert(received && received.success === true, 'extract アクションが成功レスポンスを返すこと');
  assert.strictEqual(received.article.title, 'Sample');
  console.log('✓ Test 2: content_script.js guards against duplicate listener registration');
}

// Test 3: popup.css prevents desktop popup collapse (no max-width/100vw override on 340px popup)
{
  const popupCss = fs.readFileSync(path.join(extRoot, 'popup/popup.css'), 'utf8');
  assert(
    !/width:\s*100vw/i.test(popupCss),
    'popup.css に Firefox デスクトップで幅崩壊を起こす width: 100vw が含まれないこと',
  );
  assert(
    !/@media\s*\(\s*max-width:\s*400px\s*\)/i.test(popupCss),
    'popup.css に 340px ポップアップで誤発動する max-width: 400px が含まれないこと',
  );
  assert(
    /width:\s*340px/.test(popupCss) && /min-width:\s*340px/.test(popupCss),
    'popup.css にデスクトップ用の固定幅/最小幅 340px が指定されていること',
  );
  assert(
    /@media\s*\(hover:\s*none\)\s*and\s*\(pointer:\s*coarse\)/.test(popupCss),
    'popup.css がモバイル端末向けに (hover: none) and (pointer: coarse) を使用していること',
  );
  console.log('✓ Test 3: popup.css enforces desktop 340px width without max-width collapse');
}

// Test 4: manifest.json loads extractor.js before background.js, and popup/background wire allFrames merge
{
  const manifest = JSON.parse(fs.readFileSync(path.join(extRoot, 'manifest.json'), 'utf8'));
  const scripts = manifest.background?.scripts || [];
  assert(
    scripts.indexOf('extractor.js') !== -1 && scripts.indexOf('extractor.js') < scripts.indexOf('background.js'),
    'manifest.json の background.scripts で extractor.js が background.js より先に読み込まれること',
  );

  for (const relPath of ['popup/popup.js', 'background.js']) {
    const src = fs.readFileSync(path.join(extRoot, relPath), 'utf8');
    assert(src.includes('allFrames: true'), `${relPath} が allFrames: true で全フレーム抽出に対応していること`);
    assert(src.includes('mergeFrameArticles'), `${relPath} が mergeFrameArticles を使用していること`);
  }
  console.log('✓ Test 4: manifest.json background scripts order and allFrames extraction wiring');
}

console.log('\nAll Extension Script Tests Passed Successfully!');
