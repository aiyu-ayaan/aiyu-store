<script lang="ts">
  import { onMount } from 'svelte';
  import { appId, link, morph, route, start } from '../lib/router.svelte.ts';
  import { SELF, store, type Job } from '../lib/store.svelte.ts';
  import About from './About.svelte';
  import AppView from './AppView.svelte';
  import Get from './Get.svelte';
  import Home from './Home.svelte';
  import Icon from './Icon.svelte';
  import Library from './Library.svelte';
  import Logo from './Logo.svelte';
  import OwnOffer from './OwnOffer.svelte';
  import Splash from './Splash.svelte';
  import My from './My.svelte';
  import Update from './Update.svelte';
  import WindowBar from './WindowBar.svelte';

  const id = $derived(appId());
  // The apps show at the library, the store itself at My.
  const running = $derived({
    '/library': Object.entries(store.jobs).filter(([job]) => job !== SELF),
    '/my': Object.entries(store.jobs).filter(([job]) => job === SELF),
  });
  const share = (jobs: [string, Job][]) => jobs.reduce((sum, [, job]) => sum + (job.phase === 'install' ? 1 : job.done), 0) / jobs.length;
  const count = $derived({ '/library': store.updates.length, '/my': store.own ? 1 : 0 });
  let about = $state(false);

  // The desktop app opens with the mark, which then travels into the bar. In a browser the page comes at once.
  let splash = $state(true);
  // Where nothing is drawn, as in a hidden window, the animation and the transition never end.
  onMount(() => void setTimeout(() => (splash = false), 4000));
  const offer = $derived(!splash && !store.welcome && store.offer ? store.own : undefined);

  start();
  onMount(() => void store.open());

  // The light behind the page belongs to the app in view, or to the one the landing shows.
  $effect(() => {
    const color = (id ? store.apps.find((app) => app.id === id)?.color : route.path === '/' ? store.spotlight : null) ?? '';
    document.documentElement.style.setProperty('--tint', color);
  });

  // A new view starts at its heading, also for a screen reader.
  let first = true;
  $effect(() => {
    void route.path;
    if (first) first = false;
    else document.querySelector<HTMLElement>('main h1')?.focus({ preventScroll: true });
  });
</script>

{#snippet tab(path: '/' | '/library' | '/my', name: string, icon: 'grid' | 'shelf' | 'person')}
  <a class="tab" href={path} onclick={link} aria-current={route.path === path || (path === '/my' && route.path === '/update') ? 'page' : undefined}>
    <Icon name={icon} /><span class="text">{name}</span>
    {#if path !== '/' && running[path].length}
      <svg class="ring" viewBox="0 0 24 24" role="img" aria-label={`${running[path].length} in progress`}>
        <circle cx="12" cy="12" r="9" /><circle class="done" cx="12" cy="12" r="9" pathLength="1" stroke-dasharray={`${share(running[path])} 1`} />
      </svg>
    {:else if path !== '/' && count[path]}
      {#key count[path]}<span class="count">{count[path]}<span class="sr"> ready</span></span>{/key}
    {/if}
  </a>
{/snippet}

{#if store.native}<WindowBar />{/if}
{#if store.native && splash}
  <Splash onbuilt={() => morph(() => void (splash = false))} />
{:else if store.connected}
  {#if !store.welcome}
    <header class={['bar', { framed: store.native }]} inert={!!offer}>
      <div class="wrap">
        <a class="brand" href="/" onclick={link} aria-label="Aiyu Store"><span class="logo"><Logo /></span><span class="name">Aiyu Store</span></a>
        <nav aria-label="Main">
          {#if store.native}
            {@render tab('/', 'Apps', 'grid')}
            {@render tab('/library', 'Library', 'shelf')}
            {@render tab('/my', 'My', 'person')}
          {:else}
            <button class="tab" onclick={() => (about = true)} aria-haspopup="dialog"><Icon name="person" /><span class="text">About</span></button>
            <a class="button" href="/get" onclick={link}><span>Get <span class="wide">Aiyu Store</span></span></a>
          {/if}
        </nav>
      </div>
    </header>
  {/if}

  <main inert={!!offer}>
    {#if id}
      {#key id}<AppView {id} />{/key}
    {:else if route.path === '/library' && store.native}
      <Library />
    {:else if route.path === '/my' && store.native}
      <My />
    {:else if route.path === '/update' && store.native}
      <Update />
    {:else if route.path === '/get'}
      <Get />
    {:else}
      <Home />
    {/if}
  </main>
  {#if about}<About onclose={() => (about = false)} />{/if}
  {#if offer}<OwnOffer update={offer} />{/if}
{/if}

<style>
  .bar { position: sticky; top: 0; z-index: 10; background: color-mix(in srgb, var(--page) 82%, transparent); backdrop-filter: blur(18px); }
  /* At the top the light shines through. The background arrives with the first scrolling. */
  @supports (animation-timeline: scroll()) {
    .bar { background: transparent; backdrop-filter: none; animation: cover 1s linear both; animation-timeline: scroll(); animation-range: 0 5rem; }
    @keyframes cover { to { background: color-mix(in srgb, var(--page) 82%, transparent); backdrop-filter: blur(18px); } }
  }
  .bar .wrap { display: flex; align-items: center; justify-content: space-between; min-height: var(--bar); }
  /* Links and tabs lie above the area that moves the window; the space between them does not. */
  .framed { z-index: 12; pointer-events: none; }
  .framed :is(a, button) { pointer-events: auto; }
  .framed .wrap { max-width: none; padding-right: 9.5rem; }
  .brand { display: flex; align-items: center; gap: 0.6rem; min-height: 2.75rem; font-weight: 720; font-stretch: 112%; text-decoration: none; }
  .logo { width: 2rem; view-transition-name: logo; transition: rotate 0.6s var(--spring); }
  .brand:hover .logo { rotate: -10deg; }
  nav { display: flex; gap: 0.25rem; }
  .tab { border: 0; background: none; cursor: pointer; display: flex; align-items: center; gap: 0.5rem; min-height: 2.75rem; padding-inline: 1rem; border-radius: 99px; color: var(--soft); font-weight: 600; text-decoration: none; transition: background-color 0.25s, color 0.25s; }
  .tab:hover { color: var(--ink); }
  .tab[aria-current] { background: var(--raised); color: var(--ink); }
  .count { display: grid; place-items: center; min-width: 1.4rem; height: 1.4rem; padding-inline: 0.35rem; border-radius: 99px; background: var(--good); color: #10291b; font-size: 0.8rem; font-weight: 740; animation: pop 0.5s var(--spring); }
  .ring { width: 1.4rem; rotate: -90deg; fill: none; stroke: var(--line); stroke-width: 3.5; }
  .ring .done { stroke: var(--good); transition: stroke-dasharray 0.25s linear; }
  main { padding-bottom: 5rem; }
  /* The words stay for screen readers. */
  @media (max-width: 480px) { .wide { display: none; } .brand { font-size: 0.98rem; } .tab { padding-inline: 0.75rem; } .text { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); } }
  /* The buttons of the window need the space. */
  @media (max-width: 820px) { .framed .text { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); } }
  @media (max-width: 600px) { .framed .name { display: none; } .framed .tab { padding-inline: 0.6rem; } .framed nav { gap: 0; } }
</style>
