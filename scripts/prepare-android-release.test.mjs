import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { chmodSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const hook = fileURLToPath(new URL('./prepare-android-release.mjs', import.meta.url));
const signer = readFileSync(new URL('./ping-release-cert.sha256', import.meta.url), 'utf8').trim();
const sha = 'ab'.repeat(20);
const version = '0.1.2';
const bytes = Buffer.from('fixture APK bytes');
const digest = createHash('sha256').update(bytes).digest('hex');

function run(t, { metadata = {}, apk = bytes, certificate = signer, packageId = 'com.everyonesoftware.ping',
  code = '2', signExit = 0, extra = false, tag = `v${version}` } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'ping-release-test-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const input = join(dir, 'input'), stage = join(dir, 'stage'), tools = join(dir, 'build-tools', '36.0.0');
  for (const path of [input, stage, tools]) mkdirSync(path, { recursive: true });
  const tool = (name, data, exit = 0) => {
    const path = join(tools, name);
    writeFileSync(path, `#!${process.execPath}\nprocess.stdout.write(${JSON.stringify(data)});process.exit(${exit});\n`);
    chmodSync(path, 0o700);
  };
  tool('aapt', `package: name='${packageId}' versionCode='${code}' versionName='${version}' compileSdkVersion='36'\n`);
  tool('apksigner', `Signer #1 certificate SHA-256 digest: ${certificate}\n`, signExit);
  writeFileSync(join(input, 'ping.apk'), apk);
  writeFileSync(join(input, 'build.json'), JSON.stringify({ version, sourceSha: sha, sha256: digest, ...metadata }));
  if (extra) writeFileSync(join(input, 'unexpected.txt'), 'not a publication asset');
  const result = spawnSync(process.execPath, [hook, input, stage, version, sha, tag], {
    env: { ...process.env, ANDROID_HOME: dir }, encoding: 'utf8', timeout: 10000,
  });
  assert.ifError(result.error);
  return { result, stage };
}

test('stages the exact verified APK and its checksum only', t => {
  const { result, stage } = run(t);
  assert.equal(result.status, 0, result.stderr);
  const download = 'ping-android-0.1.2.apk', checksum = `${download}.sha256`;
  assert.deepEqual(JSON.parse(result.stdout), { download, checksum });
  assert.deepEqual(readdirSync(stage).sort(), [download, checksum]);
  assert.deepEqual(readFileSync(join(stage, download)), bytes);
  assert.equal(readFileSync(join(stage, checksum), 'utf8'), `${digest}  ${download}\n`);
});

for (const [name, options, expected] of [
  ['incorrect source', { metadata: { sourceSha: 'cf'.repeat(20) } }, /provenance/],
  ['modified APK', { apk: Buffer.from('changed bytes') }, /checksum/],
  ['wrong signer', { certificate: '0'.repeat(64) }, /signing certificate/],
  ['invalid APK signature', { signExit: 1 }, /apksigner/],
  ['debug ID', { packageId: 'com.everyonesoftware.ping.debug' }, /package or version/],
  ['incorrect build code', { code: '1' }, /package or version/],
  ['extra artifact', { extra: true }, /inventory/],
  ['wrong tag', { tag: 'v0.1.9' }, /identity/],
]) test(`refuses ${name} without staging`, t => {
  const { result, stage } = run(t, options);
  assert.notEqual(result.status, 0);
  assert.match(result.stderr, expected);
  assert.deepEqual(readdirSync(stage), []);
});
