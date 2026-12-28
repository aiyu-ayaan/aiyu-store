/** What only the desktop app can do. In a browser there is none of it, and the store is a showcase. */

import type { Artifact } from './pick.ts';

export interface Installed {
  id: string;
  version: string;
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

export interface Native {
  platform: 'linux' | 'windows';
  arch: string;
  installed(): Promise<Installed[]>;
  install(request: InstallRequest): Promise<void>;
  cancel(id: string): Promise<void>;
  open(id: string): Promise<void>;
  uninstall(id: string): Promise<void>;
  onProgress(tell: (progress: Progress) => void): Promise<unknown>;
}

async function tauri(): Promise<Native> {
  const [{ invoke }, { listen }] = await Promise.all([import('@tauri-apps/api/core'), import('@tauri-apps/api/event')]);
  const { platform, arch } = await invoke<{ platform: Native['platform']; arch: string }>('device');
  return {
    platform,
    arch,
    installed: () => invoke('installed'),
    install: (request) => invoke('install', { request }),
    cancel: (id) => invoke('cancel', { id }),
    open: (id) => invoke('open', { id }),
    uninstall: (id) => invoke('uninstall', { id }),
    onProgress: (tell) => listen<Progress>('progress', (event) => tell(event.payload)),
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
    installed: async () => [...have].map(([id, version]) => ({ id, version })),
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
  };
}

export async function connect(): Promise<Native | null> {
  if ('__TAURI_INTERNALS__' in window) return tauri();
  if (import.meta.env.DEV && new URLSearchParams(location.search).has('desktop')) return demo();
  return null;
}
