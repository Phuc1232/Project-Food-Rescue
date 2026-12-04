import { readFileSync, existsSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';

const root = resolve('dist');
function checkPage(relativePath) {
  const file = resolve(root, relativePath);
  const html = readFileSync(file, 'utf8');
  assert(html.includes('<html lang="vi">'), 'Declare Vietnamese document language');
  const ids = [...html.matchAll(/\bid="([^"]+)"/g)].map(match => match[1]);
  assert.equal(ids.length, new Set(ids).size, 'HTML IDs must be unique');
  let references = 0;
  for (const [, value] of html.matchAll(/(?:src|href)="([^"]+)"/g)) {
    if (value.startsWith('./') || value.startsWith('../')) {
      const [path, fragment] = value.split('#');
      const target = resolve(dirname(file), path);
      assert(existsSync(target), `Missing local asset: ${value}`);
      if (fragment) assert(readFileSync(target, 'utf8').includes(`id="${fragment}"`), `Missing anchor: ${value}`);
      references++;
    } else if (value.startsWith('#') && value.length > 1) {
      assert(ids.includes(value.slice(1)), `Missing anchor: ${value}`);
    }
  }
  for (const [, id] of html.matchAll(/data-open-dialog="([^"]+)"/g)) {
    assert(ids.includes(id), `Missing dialog: ${id}`);
  }
  console.log(`PASS: ${relativePath}: ${references} local references and ${ids.length} IDs.`);
}
checkPage('index.html');
checkPage('khu-vuc/index.html');
for (const file of ['app-discover.png', 'app-detail.png', 'app-store.png']) assert(existsSync(resolve(root, 'assets', file)), `Missing demo screen: ${file}`);
const release = JSON.parse(readFileSync(resolve(root, 'release.json'), 'utf8'));
assert.equal(typeof release.available, 'boolean');
if (release.available) {
  assert(typeof release.version === 'string' && release.version.trim(), 'An available release needs a version');
  assert(typeof release.apkUrl === 'string' && release.apkUrl.trim(), 'An available release needs an APK URL');
  assert(release.apkUrl.startsWith('https://') || /^\.\/downloads\/.+\.apk$/.test(release.apkUrl), 'Use HTTPS or a local downloads/*.apk path');
  if (release.apkUrl.startsWith('./')) assert(existsSync(resolve(root, release.apkUrl)), 'APK file does not exist');
} else {
  assert.equal(release.apkUrl, null, 'Do not advertise a download until the APK is available');
}
for (const script of ['dist/app.js', 'dist/khu-vuc/directory.js', 'dist/khu-vuc/wards.js']) {
  execFileSync(process.execPath, ['--check', script], { stdio: 'inherit' });
}
console.log('PASS: demo assets, release metadata and JavaScript syntax.');
console.log('Static output is ready in dist/; no dependency installation is required.');
