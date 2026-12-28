/** Which release of an app a device gets. Free of the DOM, so it is tested on its own. */

export type Channel = 'stable' | 'beta' | 'alpha';

export interface Artifact {
  platform: string;
  arch: string;
  kind: 'apk' | 'appimage' | 'deb' | 'exe' | 'zip';
  url: string;
  size: number;
  sha256: string;
  /** Only for Android. */
  min_sdk?: number | null;
}

export interface Build {
  platform: string;
  channel: Channel;
  version: string;
  published_at: string;
  artifacts: Artifact[];
}

const RANK: Record<Channel, number> = { stable: 0, beta: 1, alpha: 2 };

/** SemVer order: negative when `a` is older. */
export function compareVersions(a: string, b: string): number {
  const split = (v: string): [string[], string[]] => {
    const [core, ...pre] = v.split('+')[0].split('-');
    return [core.split('.'), pre.length ? pre.join('-').split('.') : []];
  };
  const [coreA, preA] = split(a);
  const [coreB, preB] = split(b);
  for (let i = 0; i < 3; i++) {
    const d = Number(coreA[i] ?? 0) - Number(coreB[i] ?? 0);
    if (d) return d;
  }
  if (!preA.length || !preB.length) return preB.length - preA.length; // a pre-release comes before its release
  for (let i = 0; i < Math.max(preA.length, preB.length); i++) {
    if (preA[i] === undefined) return -1;
    if (preB[i] === undefined) return 1;
    const [numA, numB] = [/^\d+$/.test(preA[i]), /^\d+$/.test(preB[i])];
    if (numA && numB && Number(preA[i]) !== Number(preB[i])) return Number(preA[i]) - Number(preB[i]);
    if (numA !== numB) return numA ? -1 : 1;
    if (!numA && preA[i] !== preB[i]) return preA[i] < preB[i] ? -1 : 1;
  }
  return 0;
}

const newest = (builds: Build[]) => builds.reduce<Build | undefined>((best, b) => (!best || compareVersions(b.version, best.version) > 0 ? b : best), undefined);

/**
 * The newest build for `platform` in the followed channel. An app that has nothing there yet is offered from the next
 * less stable channel, so an app in alpha is not missing from the store.
 */
export function pickBuild(builds: Build[], platform: string, channel: Channel = 'stable'): Build | undefined {
  const here = builds.filter((b) => b.platform === platform);
  for (let rank = RANK[channel]; rank <= RANK.alpha; rank++) {
    const found = newest(here.filter((b) => RANK[b.channel] <= rank));
    if (found) return found;
  }
}

/** The file for this processor. An AppImage goes before a deb: it needs no admin rights. */
export function pickArtifact(build: Build, arch: string): Artifact | undefined {
  const fits = build.artifacts.filter((a) => a.arch === arch);
  return fits.find((a) => a.kind !== 'deb') ?? fits[0];
}

/** The channel a version belongs to, as the server decides it. Whoever installed an alpha wants alphas. */
export const channelOf = (version: string): Channel => (!version.includes('-') ? 'stable' : /-(beta|rc)\b/.test(version) ? 'beta' : 'alpha');

/**
 * What the store itself can update to: the newest build of the channel, or of a steadier one, that is newer than
 * `have` and has a file for this computer. Unlike with apps there is no way down to a less stable channel.
 */
export function ownUpdate(builds: Build[], platform: string, arch: string, have: string, channel: Channel, kind?: Artifact['kind']) {
  const offers = builds
    .filter((b) => b.platform === platform && RANK[b.channel] <= RANK[channel] && compareVersions(b.version, have) > 0)
    .map((b) => ({ ...b, artifacts: b.artifacts.filter((a) => a.arch === arch && (!kind || a.kind === kind)) }));
  const build = newest(offers.filter((b) => b.artifacts.length));
  return build && { version: build.version, artifact: build.artifacts[0] };
}

/** For the showcase, which has no device of its own. */
export const latest = (builds: Build[]) => newest(builds);
