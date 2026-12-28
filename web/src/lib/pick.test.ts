import assert from 'node:assert/strict';
import { test } from 'node:test';
import { channelOf, compareVersions, ownUpdate, pickArtifact, pickBuild, type Artifact, type Build, type Channel } from './pick.ts';

const file = (kind: Artifact['kind'], arch = 'x86_64'): Artifact => ({ platform: 'linux', arch, kind, url: '', size: 1, sha256: '' });
const build = (version: string, channel: Channel, platform = 'linux'): Build => ({ platform, channel, version, published_at: '', artifacts: [file('appimage')] });

test('versions follow SemVer order', () => {
  const sorted = ['0.0.1-alpha.2', '0.0.1-alpha.10', '0.0.1-beta.1', '0.0.1-beta.1.1', '0.0.1', '0.9.0', '0.10.0', '1.0.0-1', '1.0.0-rc.1', '1.0.0'];
  assert.deepEqual([...sorted].reverse().sort(compareVersions), sorted);
  assert.equal(compareVersions('1.0.0+a', '1.0.0+b'), 0);
});

test('a stable user is not offered a newer beta', () => {
  const builds = [build('1.0.0', 'stable'), build('2.0.0-beta.1', 'beta'), build('3.0.0', 'stable', 'windows')];
  assert.equal(pickBuild(builds, 'linux')?.version, '1.0.0');
  assert.equal(pickBuild(builds, 'linux', 'beta')?.version, '2.0.0-beta.1');
});

test('a beta user gets the stable release once it is newer', () => {
  assert.equal(pickBuild([build('2.0.0', 'stable'), build('2.0.0-beta.4', 'beta')], 'linux', 'beta')?.version, '2.0.0');
});

test('an app without a stable release is still offered', () => {
  assert.equal(pickBuild([build('0.0.1-alpha.6', 'alpha')], 'linux')?.version, '0.0.1-alpha.6');
  assert.equal(pickBuild([build('0.0.1-alpha.6', 'alpha')], 'windows'), undefined);
});

test('the store updates itself within its channel', () => {
  const builds = [build('0.0.2-alpha.1', 'alpha'), build('0.0.1', 'stable'), build('0.0.1-beta.2', 'beta'), build('0.0.3', 'stable', 'android')];
  const offer = (have: string, channel = channelOf(have), kind?: Artifact['kind']) => ownUpdate(builds, 'linux', 'x86_64', have, channel, kind)?.version;
  assert.equal(offer('0.0.1-alpha.1'), '0.0.2-alpha.1');
  assert.equal(offer('0.0.1-beta.2'), '0.0.1');
  assert.equal(offer('0.0.1'), undefined);
  assert.equal(offer('0.0.1', 'alpha'), '0.0.2-alpha.1');
  assert.equal(offer('0.0.1-beta.2', 'beta', 'deb'), undefined);
  assert.deepEqual(['1.0.0', '1.0.0-beta.1', '1.0.0-rc.1', '1.0.0-alpha.1', '1.0.0-dev'].map(channelOf), ['stable', 'beta', 'beta', 'alpha', 'alpha']);
});

test('the file fits the processor, and an AppImage wins', () => {
  const both = { ...build('1.0.0', 'stable'), artifacts: [file('deb'), file('appimage'), file('appimage', 'aarch64')] };
  assert.equal(pickArtifact(both, 'x86_64')?.kind, 'appimage');
  assert.equal(pickArtifact({ ...both, artifacts: [file('deb')] }, 'x86_64')?.kind, 'deb');
  assert.equal(pickArtifact({ ...both, artifacts: [file('deb')] }, 'aarch64'), undefined);
});
