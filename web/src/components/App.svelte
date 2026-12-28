<script lang="ts">
  import { onMount } from 'svelte';
  import { appId, link, morph, route, start } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import AppView from './AppView.svelte';
  import Get from './Get.svelte';
  import Home from './Home.svelte';
  import Icon from './Icon.svelte';
  import Library from './Library.svelte';
  import Logo from './Logo.svelte';
  import Splash from './Splash.svelte';
  import WindowBar from './WindowBar.svelte';

  const id = $derived(appId());
  const running = $derived(Object.values(store.jobs));
  const progress = $derived(running.reduce((sum, job) => sum + (job.phase === 'install' ? 1 : job.done), 0) / (running.length || 1));

  // The desktop app opens with the mark, which then travels into the bar. In a browser the page comes at once.
  let splash = $state(true);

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

{#snippet tab(path: string, name: string, icon: 'grid' | 'shelf')}
  <a class="tab" href={path} onclick={link} aria-current={route.path === path ? 'page' : undefined}>
    <Icon name={icon} />{name}
    {#if path === '/library'}
      {#if running.length}
        <svg class="ring" viewBox="0 0 24 24" role="img" aria-label={`${running.length} in progress`}>
          <circle cx="12" cy="12" r="9" /><circle class="done" cx="12" cy="12" r="9" pathLength="1" stroke-dasharray={`${progress} 1`} />
        </svg>
      {:else if store.updates.length}
        {#key store.updates.length}<span class="count">{store.updates.length}<span class="sr"> updates</span></span>{/key}
      {/if}
    {/if}
  </a>
{/snippet}

{#if store.native}<WindowBar />{/if}
{#if store.native && splash}
  <Splash onbuilt={() => morph(() => void (splash = false))} />
{:else if store.connected}
  {#if !store.welcome}
    <header class={['bar', { framed: store.native }]}>
      <div class="wrap">
        <a class="brand" href="/" onclick={link} aria-label="Aiyu Store"><span class="logo"><Logo /></span><span class="name">Aiyu Store</span></a>
        <nav aria-label="Main">
          {#if store.native}
            {@render tab('/', 'Apps', 'grid')}
            {@render tab('/library', 'Library', 'shelf')}
          {:else}
            <a class="button" href="/get" onclick={link}><span>Get <span class="wide">Aiyu Store</span></span></a>
          {/if}
        </nav>
      </div>
    </header>
  {/if}

  <main>
    {#if id}
      {#key id}<AppView {id} />{/key}
    {:else if route.path === '/library' && store.native}
      <Library />
    {:else if route.path === '/get'}
      <Get />
    {:else}
      <Home />
    {/if}
  </main>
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
  .framed :is(a) { pointer-events: auto; }
  .framed .wrap { max-width: none; padding-right: 9.5rem; }
  .brand { display: flex; align-items: center; gap: 0.6rem; min-height: 2.75rem; font-weight: 720; font-stretch: 112%; text-decoration: none; }
  .logo { width: 2rem; view-transition-name: logo; transition: rotate 0.6s var(--spring); }
  .brand:hover .logo { rotate: -10deg; }
  nav { display: flex; gap: 0.25rem; }
  .tab { display: flex; align-items: center; gap: 0.5rem; min-height: 2.75rem; padding-inline: 1rem; border-radius: 99px; color: var(--soft); font-weight: 600; text-decoration: none; transition: background-color 0.25s, color 0.25s; }
  .tab:hover { color: var(--ink); }
  .tab[aria-current] { background: var(--raised); color: var(--ink); }
  .count { display: grid; place-items: center; min-width: 1.4rem; height: 1.4rem; padding-inline: 0.35rem; border-radius: 99px; background: var(--good); color: #10291b; font-size: 0.8rem; font-weight: 740; animation: pop 0.5s var(--spring); }
  .ring { width: 1.4rem; rotate: -90deg; fill: none; stroke: var(--line); stroke-width: 3.5; }
  .ring .done { stroke: var(--good); transition: stroke-dasharray 0.25s linear; }
  main { padding-bottom: 5rem; }
  @media (max-width: 480px) { .wide { display: none; } .brand { font-size: 0.98rem; } .tab { padding-inline: 0.75rem; } }
  /* The buttons of the window need the space. */
  @media (max-width: 600px) { .framed :is(.name, .tab > :global(svg:not(.ring))) { display: none; } }
</style>
