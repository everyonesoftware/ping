import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { copyFileSync, constants, lstatSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const [input, stage, version, sourceSha, tag] = process.argv.slice(2);
const build = /^0\.1\.([1-9][0-9]{0,4})$/.exec(version)?.[1];
const hex = /^[0-9a-f]{64}$/;
function requireThat(ok, message) { if (!ok) throw new Error(message); }
requireThat(process.argv.length === 7 && build && tag === `v${version}` && /^[0-9a-f]{40}$/.test(sourceSha), 'Invalid release identity');
requireThat(lstatSync(input).isDirectory() && readdirSync(input).sort().join(',') === 'build.json,ping.apk', 'Unexpected Android artifact inventory');
requireThat(lstatSync(stage).isDirectory() && readdirSync(stage).length === 0, 'Release stage must be empty');
const apk = join(input, 'ping.apk'), metadata = join(input, 'build.json');
const info = lstatSync(metadata);
requireThat(info.isFile() && info.size <= 4096, 'Invalid Android build provenance file');
requireThat(lstatSync(apk).isFile(), 'APK must be a regular file');
const buildInfo = JSON.parse(readFileSync(metadata, 'utf8'));
requireThat(buildInfo && buildInfo.version === version && buildInfo.sourceSha === sourceSha &&
  typeof buildInfo.sha256 === 'string' && hex.test(buildInfo.sha256), 'APK provenance does not match the release plan');
const digest = createHash('sha256').update(readFileSync(apk)).digest('hex');
requireThat(digest === buildInfo.sha256, 'APK checksum does not match its build metadata');
requireThat(process.env.ANDROID_HOME, 'ANDROID_HOME is required');
const tools = join(process.env.ANDROID_HOME, 'build-tools', '36.0.0');
function sdkTool(name, args) {
  return execFileSync(join(tools, name), args, { encoding: 'utf8', timeout: 45_000, stdio: ['ignore', 'pipe', 'pipe'] });
}
const pkg = sdkTool('aapt', ['dump', 'badging', apk]);
const identity = /^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'(?:\s|$)/.exec(pkg);
requireThat(identity?.[1] === 'com.everyonesoftware.ping' && identity[2] === build && identity[3] === version, 'Unexpected APK package or version');
const expected = readFileSync(new URL('./ping-release-cert.sha256', import.meta.url), 'utf8').trim();
requireThat(hex.test(expected), 'Invalid trusted signing certificate fingerprint');
const signerReport = sdkTool('apksigner', ['verify', '--print-certs', apk]);
const signerRows = signerReport.split(/\r?\n/).filter(line => /^Signer #\d+ certificate SHA-256 digest:/.test(line));
requireThat(signerRows.length === 1 && signerRows[0] === `Signer #1 certificate SHA-256 digest: ${expected}`, 'Unexpected APK signing certificate');
const copied = `ping-android-${version}.apk`, checksum = `${copied}.sha256`;
copyFileSync(apk, join(stage, copied), constants.COPYFILE_EXCL);
writeFileSync(join(stage, checksum), `${digest}  ${copied}\n`, { flag: 'wx' });
console.log(JSON.stringify({ download: copied, checksum }));
