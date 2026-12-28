import { catalog, keptCatalog, type App } from './api.ts';
import { connect, type Installed, type Native, type Progress } from './native.ts';
import { channelOf, compareVersions, latest, ownUpdate, pickArtifact, pickBuild, type Channel } from './pick.ts';

export type Status = 'showcase' | 'web' | 'extension' | 'unavailable' | 'install' | 'update' | 'open' | 'busy';

export interface Job {
  phase: 'waiting' | Progress['phase'];
  /** 0 to 1. */
  done: number;
}

/** The store's own entry. It is offered on the download page and never listed among the apps. */
export const SELF = 'com.aiyu.store';
const SEEN = 'welcomed';
const SKIPPED = 'skipped';

class Store {
  private all = $state.raw<App[]>([]);
  apps = $derived(this.all.filter((app) => app.id !== SELF));
  self = $derived(this.all.find((app) => app.id === SELF));
  state = $state<'loading' | 'ready' | 'offline' | 'failed'>('loading');
  native = $state.raw<Native | null>(null);
  installed = $state<Record<string, Installed>>({});
  jobs = $state<Record<string, Job>>({});
  errors = $state<Record<string, string>>({});
  /** The app that was finished last, for one small celebration. */
  finished = $state<string | null>(null);
  channels = $state<Record<string, Channel>>({});
  query = $state('');
  category = $state('');
  /** The colour of the app that the landing shows. */
  spotlight = $state<string | null>(null);
  /** Known whether this is the desktop app or a browser. */
  connected = $state(false);
  /** The first start of the desktop app. */
  welcome = $state(false);

  /** The channel of the store itself. */
  ownChannel = $derived(this.channels[SELF] ?? channelOf(this.native?.version ?? ''));
  /** A newer version of the store itself. */
  own = $derived.by(() => {
    const { native, self } = this;
    if (!native?.released || !self) return;
    const find = (kind?: 'appimage' | 'deb') => ownUpdate(self.builds, native.platform, native.arch, native.version, this.ownChannel, kind);
    return native.platform !== 'linux' ? find() : native.selfInstall ? find('appimage') : (find('deb') ?? find());
  });
  /** Offered once at the start. */
  offer = $state(false);
  checking = $state(false);

  updates = $derived(this.apps.filter((app) => this.isOutdated(app)));

  async open() {
    const kept = keptCatalog();
    if (kept) this.all = kept;
    try {
      this.channels = JSON.parse(localStorage.getItem('channels') ?? '{}');
    } catch {
      // A broken entry only loses the choice of channels.
    }
    this.native = await connect();
    this.welcome = !!this.native && !localStorage.getItem(SEEN);
    this.connected = true;
    await this.native?.onProgress(({ id, phase, received, total }) => {
      if (this.jobs[id]) this.jobs[id] = { phase, done: total ? received / total : 0 };
    });
    // An app can come or go while this window is in the background.
    addEventListener('focus', () => void this.refresh());
    await this.refresh();
    await this.check();
    this.offer = !!this.own && this.own.version !== localStorage.getItem(SKIPPED);
  }

  /** Asks the store for new versions. */
  async check() {
    this.checking = true;
    await this.load();
    await this.refresh();
    this.checking = false;
  }

  /** "Later" counts for this version only. */
  skip() {
    if (this.own) localStorage.setItem(SKIPPED, this.own.version);
    this.offer = false;
  }

  async updateSelf() {
    if (!this.native || !this.own || this.jobs[SELF]) return;
    delete this.errors[SELF];
    this.jobs[SELF] = { phase: 'waiting', done: 0 };
    try {
      await this.native.update(SELF, $state.snapshot(this.own.artifact));
    } catch (error) {
      if (error !== 'cancelled') this.errors[SELF] = String(error);
    } finally {
      delete this.jobs[SELF];
    }
  }

  enter() {
    this.welcome = false;
    localStorage.setItem(SEEN, '1');
  }

  async load() {
    if (!this.apps.length) this.state = 'loading';
    try {
      this.all = await catalog();
      this.state = 'ready';
    } catch {
      this.state = this.apps.length ? 'offline' : 'failed';
    }
  }

  private async refresh() {
    if (!this.native) return;
    const { platform } = this.native;
    const known = this.apps.map(({ id, name, builds }) => ({
      id,
      name,
      files: builds.filter((b) => b.platform === platform).flatMap((b) => b.artifacts.map(({ sha256 }) => ({ version: b.version, sha256 }))),
    }));
    this.installed = Object.fromEntries((await this.native.installed(known)).map((a) => [a.id, a]));
  }

  build(app: App) {
    return this.native ? pickBuild(app.builds, this.native.platform, this.channels[app.id]) : latest(app.builds);
  }

  artifact(app: App) {
    const build = this.build(app);
    return this.native && build ? pickArtifact(build, this.native.arch) : undefined;
  }

  /** The zip of a Chrome extension. Chrome itself has to load it, the store cannot. */
  extension(app: App) {
    return pickBuild(app.builds, 'chrome', this.channels[app.id])?.artifacts[0];
  }

  private isOutdated(app: App) {
    const have = this.installed[app.id]?.version;
    const build = this.build(app);
    return !!have && !!build && !!this.artifact(app) && compareVersions(build.version, have) > 0;
  }

  /** Made for this computer. In a browser there is no device, so everything belongs. */
  fits(app: App) {
    return !this.native || !!this.installed[app.id] || app.builds.some((b) => b.platform === this.native?.platform || b.platform === 'chrome');
  }

  status(app: App): Status {
    if (!this.native) {
      if (app.builds.length) return app.builds.every((b) => b.platform === 'chrome') ? 'extension' : 'showcase';
      return app.web ? 'web' : 'showcase';
    }
    if (this.jobs[app.id]) return 'busy';
    if (this.isOutdated(app)) return 'update';
    if (this.installed[app.id]) return 'open';
    return this.artifact(app) ? 'install' : app.web ? 'web' : this.extension(app) ? 'extension' : 'unavailable';
  }

  follow(id: string, channel: Channel) {
    this.channels[id] = channel;
    localStorage.setItem('channels', JSON.stringify(this.channels));
  }

  async install(app: App) {
    const [build, artifact] = [this.build(app), this.artifact(app)];
    if (!this.native || !build || !artifact || this.jobs[app.id]) return;
    delete this.errors[app.id];
    this.jobs[app.id] = { phase: 'waiting', done: 0 };
    try {
      await this.native.install({ id: app.id, name: app.name, version: build.version, icon: app.icon, artifact: $state.snapshot(artifact) });
      this.finished = app.id;
      setTimeout(() => this.finished === app.id && (this.finished = null), 1500);
    } catch (error) {
      if (error !== 'cancelled') this.errors[app.id] = String(error);
    } finally {
      delete this.jobs[app.id];
      await this.refresh();
    }
  }

  async updateAll() {
    for (const app of this.updates) await this.install(app);
  }

  cancel(app: App) {
    return this.native?.cancel(app.id);
  }

  async launch(app: App) {
    delete this.errors[app.id];
    await this.native?.open(app.id, app.name).catch((error) => (this.errors[app.id] = String(error)));
  }

  async uninstall(app: App) {
    delete this.errors[app.id];
    await this.native?.uninstall(app.id, app.name).catch((error) => (this.errors[app.id] = String(error)));
    await this.refresh();
  }
}

export const store = new Store();
