import { tick } from 'svelte';

/**
 * The current view, and which app travels between the views. An app can be on a page twice, and a transition name only
 * once, so `place` says which of the two was followed. `everyIcon` lets all icons travel, from the landing to the list.
 */
export const route = $state({ path: '/', hero: null as string | null, place: 'list', everyIcon: false });

export const stillness = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

const scrolls = new Map<number, number>();
let index = 0;
let running: ViewTransition | null = null;

/** Changes the view so that what is in both views moves from its old place to its new one. */
async function change(back: boolean, update: () => void | Promise<void>) {
  // The browser engine that the AppImage brings along stops drawing for good in a transition, so the desktop app has none.
  if (!document.startViewTransition || '__TAURI_INTERNALS__' in window || stillness()) {
    await update();
    await tick();
    return;
  }
  // A second click does not wait for the first to finish.
  running?.skipTransition();
  document.documentElement.dataset.direction = back ? 'back' : 'forward';
  await tick(); // the names must be on the old view before it is captured
  const transition = (running = document.startViewTransition(async () => {
    await update();
    await tick();
  }));
  // Skipped or refused transitions reject; the view has changed all the same.
  transition.ready.catch(() => {});
  await transition.finished.catch(() => {});
  if (running === transition) running = null;
}

/** Something on the page opens or closes; what has a transition name moves. */
export async function morph(update: () => void | Promise<void>) {
  route.hero = null;
  await change(false, update);
}

/** From the landing to the list: the page stays, and every icon goes to its row. */
export async function swap(update: () => void) {
  route.hero = null;
  route.everyIcon = true;
  await change(false, () => {
    update();
    scrollTo({ top: 0, behavior: 'instant' });
  });
  route.everyIcon = false;
}

/** The transition name of an app's icon, if it is the one that travels. */
export function iconName(id: string, place: string) {
  if (route.hero === id && (place === 'page' || place === route.place)) return 'app-icon';
  // A recent app is in the list as well, and only one of the two can have the name.
  return route.everyIcon && place !== 'recent' ? `icon-${id.replace(/[^a-z0-9]/gi, '-')}` : undefined;
}

const shown = (path: string) => decodeURIComponent(path.match(/^\/apps\/([^/]+)$/)?.[1] ?? '') || null;

export const appId = () => shown(route.path);

export function go(path: string, place = route.place) {
  if (path === route.path) return;
  scrolls.set(index, scrollY);
  route.hero = shown(path) ?? shown(route.path);
  route.place = place;
  void change(false, () => {
    history.pushState({ index: ++index }, '', path + location.search);
    route.path = path;
    scrollTo({ top: 0, behavior: 'instant' });
  });
}

/** For links: a plain click stays in the app, anything else is the browser's. */
export function link(event: MouseEvent, place?: string) {
  const anchor = event.currentTarget as HTMLAnchorElement;
  if (event.button || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
  event.preventDefault();
  go(anchor.pathname, place);
}

export function start() {
  history.scrollRestoration = 'manual';
  index = history.state?.index ?? 0;
  history.replaceState({ index }, '');
  route.path = location.pathname;
  addEventListener('popstate', (event) => {
    scrolls.set(index, scrollY);
    const next = event.state?.index ?? 0;
    const back = next < index;
    const path = location.pathname;
    index = next;
    route.hero = shown(route.path) ?? shown(path);
    void change(back, () => {
      route.path = path;
      void tick().then(() => scrollTo({ top: scrolls.get(next) ?? 0, behavior: 'instant' }));
    });
  });
}
