import type { Build, Channel } from './pick.ts';

export interface App {
  id: string;
  name: string;
  tagline: string;
  category: string;
  icon: string | null;
  /** The strongest colour of the icon; the window takes it on. */
  color: string | null;
  /** Where the app runs in a browser. */
  web: string | null;
  updated_at: string;
  builds: Build[];
}

export interface Screenshot {
  platform: 'android' | 'desktop';
  url: string;
  width: number;
  height: number;
}

export interface AppPage extends App {
  website: string | null;
  /** The launch video, a file on GitHub or, with a path only, on the store. */
  video: string | null;
  /** Missing when the app is not open source. */
  repository: string | null;
  /** Cleaned by the server. */
  description_html: string;
  screenshots: Screenshot[];
  releases: { version: string; channel: Channel; published_at: string; notes_html: string }[];
}

/** The desktop app is not served by the store, so it needs the full address. */
const BASE = import.meta.env.PUBLIC_STORE_URL ?? '';
export const media = (path: string) => (path.startsWith('/') ? BASE + path : path);

const KEPT = 'catalog';

async function read<T>(path: string): Promise<T> {
  const response = await fetch(`${BASE}/api/v1/${path}`);
  if (!response.ok) throw new Error(response.status === 404 ? 'This app is not in the store.' : `The store answered ${response.status}.`);
  return response.json();
}

export async function catalog(): Promise<App[]> {
  const { apps } = await read<{ apps: App[] }>('catalog');
  try {
    localStorage.setItem(KEPT, JSON.stringify(apps));
  } catch {
    // No room or no permission: then it does not open offline.
  }
  return apps;
}

/** What the store showed last time, for the first moment and for being offline. */
export function keptCatalog(): App[] | null {
  try {
    return JSON.parse(localStorage.getItem(KEPT) ?? 'null');
  } catch {
    return null;
  }
}

export const appPage = (id: string) => read<AppPage>(`apps/${encodeURIComponent(id)}`);
