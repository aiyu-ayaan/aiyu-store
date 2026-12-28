/** What only the desktop app can do. In a browser there is none of it, and the store is a showcase. */

import type { Artifact } from './pick.ts';

export interface Installed {
  id: string;
  /** Unknown for a copy that is no published file. */
  version: string | null;
  /** Installed in another way: it goes to the trash when it is removed. */
  outside: boolean;
}

/** An app of the catalog, to look for on this computer. */
export interface Known {
  id: string;
  name: string;
  files: { version: string; sha256: string }[];
}

export interface InstallRequest {
  id: string;
  name: string;
  version: string;
  icon: string | null;
  artifact: Artifact;
}

export interface Progress {
  id: string;
  phase: 'download' | 'install';
  received: number;
  total: number;
}

export type WindowAction = 'minimize' | 'toggleMaximize' | 'close';

export interface Native {
  platform: 'linux' | 'windows';
  arch: string;
  installed(known: Known[]): Promise<Installed[]>;
  install(request: InstallRequest): Promise<void>;
  cancel(id: string): Promise<void>;
  open(id: string, name: string): Promise<void>;
  uninstall(id: string, name: string): Promise<void>;
  onProgress(tell: (progress: Progress) => void): Promise<unknown>;
  window(action: WindowAction): Promise<void>;
}

async function tauri(): Promise<Native> {
  const [{ invoke }, { listen }, { getCurrentWindow }] = await Promise.all([import('@tauri-apps/api/core'), import('@tauri-apps/api/event'), import('@tauri-apps/api/window')]);
  const { platform, arch } = await invoke<{ platform: Native['platform']; arch: string }>('device');
  return {
    platform,
    arch,
    installed: (known) => invoke('installed', { known }),
    install: (request) => invoke('install', { request }),
    cancel: (id) => invoke('cancel', { id }),
    open: (id, name) => invoke('open', { id, name }),
    uninstall: (id, name) => invoke('uninstall', { id, name }),
    onProgress: (tell) => listen<Progress>('progress', (event) => tell(event.payload)),
    window: (action) => getCurrentWindow()[action](),
  };
}

/** Plays the desktop app in a browser during development: open the page with ?desktop. */
function demo(): Native {
  const have = new Map([['com.aiyu.tasker', '0.0.1-alpha.4']]);
  const stopped = new Set<string>();
  let tell: (progress: Progress) => void = () => {};
  const pause = (ms: number) => new Promise((done) => setTimeout(done, ms));
  return {
    platform: 'linux',
    arch: 'x86_64',
    installed: async () => [...have].map(([id, version]) => ({ id, version, outside: false })),
    async install({ id, version, artifact }) {
      for (let i = 0; i <= 40; i++) {
        if (stopped.delete(id)) throw 'cancelled';
        tell({ id, phase: 'download', received: (artifact.size * i) / 40, total: artifact.size });
        await pause(90);
      }
      tell({ id, phase: 'install', received: 1, total: 1 });
      await pause(900);
      have.set(id, version);
    },
    cancel: async (id) => void stopped.add(id),
    open: async () => {},
    uninstall: async (id) => void have.delete(id),
    onProgress: async (listener) => (tell = listener),
    window: async () => {},
  };
}

export async function connect(): Promise<Native | null> {
  if ('__TAURI_INTERNALS__' in window) return tauri();
  if (import.meta.env.DEV && new URLSearchParams(location.search).has('desktop')) return demo();
  return null;
}
