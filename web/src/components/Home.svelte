<script lang="ts">
  import { flip } from 'svelte/animate';
  import { category as categoryName } from '../lib/format.ts';
  import { stillness } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import AppRow from './AppRow.svelte';
  import Icon from './Icon.svelte';
  import Landing from './Landing.svelte';

  /** With fewer apps than this, one list shows everything at a glance. */
  const MANY = 12;
  const categories = $derived([...new Set(store.apps.map((app) => app.category))].sort());
  const words = $derived(store.query.toLowerCase().split(/\s+/).filter(Boolean));
  const found = $derived(
    store.apps.filter((app) => {
      const text = `${app.name} ${app.tagline} ${app.category}`.toLowerCase();
      return (!store.category || app.category === store.category) && words.every((word) => text.includes(word));
    }),
  );
  const here = $derived(found.filter((app) => store.fits(app)));
  const elsewhere = $derived(found.filter((app) => !store.fits(app)));
  const recent = $derived(store.apps.length >= MANY && !words.length && !store.category ? store.apps.toSorted((a, b) => b.updated_at.localeCompare(a.updated_at)).slice(0, 4) : []);
  // Rows change places in a short list. In a long one the browser would measure every row on each key.
  const duration = () => (stillness() || store.apps.length > 60 ? 0 : 380);

  $effect(() => void (document.title = 'Aiyu Store'));

  function keys(event: KeyboardEvent) {
    if (event.key !== '/' || event.ctrlKey || event.metaKey || event.target instanceof HTMLInputElement) return;
    event.preventDefault();
    document.querySelector<HTMLInputElement>('#search')?.focus();
  }
</script>

<svelte:window onkeydown={keys} />

{#if !store.native || store.welcome}<Landing />{/if}

{#if !store.welcome}
  <div class={['wrap', { top: store.native }]}>
    {#if store.native}<h1 class="sr" tabindex="-1">Apps</h1>{/if}
    {#if store.state === 'offline'}<p class="note" role="status">No connection. This is the catalog from last time.</p>{/if}

    {#if store.state === 'failed'}
      <div class="empty">
        <h2>The catalog did not load</h2>
        <p class="soft">Check the connection, then try again.</p>
        <button class="button" onclick={() => store.load()}>Try again</button>
      </div>
    {:else if store.state === 'loading' && !store.apps.length}
      <div class="grid" aria-busy="true">{#each { length: 6 }}<div class="bone"></div>{/each}</div>
    {:else}
      <div class="tools">
        <label class="search"><Icon name="search" /><span class="sr">Search apps</span><input id="search" type="search" placeholder="Search apps" autocomplete="off" bind:value={store.query} /></label>
        {#if categories.length > 1}
          <div class="chips" role="group" aria-label="Category">
            {#each ['', ...categories] as slug (slug)}
              <button aria-pressed={store.category === slug} onclick={() => (store.category = slug)}>{slug ? categoryName(slug) : 'All'}</button>
            {/each}
          </div>
        {/if}
      </div>

      {#if recent.length}
        <h2>Recently updated</h2>
        <div class="grid">{#each recent as app, i (app.id)}<AppRow {app} index={i} place="recent" />{/each}</div>
        <h2>All apps</h2>
      {/if}
      <div class="grid">
        {#each here as app, i (app.id)}<div animate:flip={{ duration }}><AppRow {app} index={i} /></div>{/each}
      </div>
      {#if elsewhere.length}
        <h2>Also by Aiyu</h2>
        <p class="soft lead">Apps for other devices and for the browser.</p>
        <div class="grid">
          {#each elsewhere as app, i (app.id)}<div animate:flip={{ duration }}><AppRow {app} index={i} /></div>{/each}
        </div>
      {/if}
      <p class="sr" role="status">{words.length || store.category ? `${found.length} apps found` : ''}</p>
      {#if !found.length}
        <div class="empty">
          <h2>{store.apps.length ? 'No app matches' : 'No apps yet'}</h2>
          {#if store.apps.length}<button class="button quiet" onclick={() => ((store.query = ''), (store.category = ''))}>Show all apps</button>{/if}
        </div>
      {/if}
    {/if}
  </div>
{/if}

<style>
  .top { padding-top: 1.5rem; }
  h2 { margin: 2rem 0 0.6rem 0.9rem; }
  .lead { margin: -0.3rem 0 0.8rem 0.9rem; }
  .note { margin: 0 0 1rem 0.9rem; color: var(--soft); }
  .tools { display: flex; flex-wrap: wrap; align-items: center; gap: 0.9rem 1.25rem; margin: 0 0.9rem 1.2rem; }
  .search { display: flex; align-items: center; gap: 0.6rem; flex: 1 1 16rem; max-width: 24rem; min-height: 2.9rem; padding-inline: 1rem; border-radius: 99px; background: var(--panel); color: var(--soft); }
  .search:focus-within { outline: 3px solid var(--focus); }
  .search input { flex: 1; min-width: 0; border: 0; background: none; color: var(--ink); outline: none; }
  .search input::placeholder { color: var(--soft); }
  .chips { display: flex; flex-wrap: wrap; gap: 0.35rem; }
  .chips button { min-height: 2.75rem; padding-inline: 1rem; border: 0; border-radius: 99px; background: none; color: var(--soft); font-weight: 600; cursor: pointer; transition: background-color 0.25s, color 0.25s, scale 0.5s var(--spring); }
  .chips button:hover { color: var(--ink); background: var(--panel); }
  .chips button:active { scale: 0.94; }
  .chips button[aria-pressed='true'] { background: var(--ink); color: var(--page); }
  @media (max-width: 640px) { .chips { flex-wrap: nowrap; overflow-x: auto; scrollbar-width: none; margin-inline: -1.9rem; padding-inline: 1.9rem; max-width: 100vw; } .chips button { flex: none; } }
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(100%, 27rem), 1fr)); gap: 0.25rem 1rem; }
  .bone { height: 5.8rem; border-radius: var(--radius); background: var(--panel); animation: breathe 1.6s ease-in-out infinite alternate; }
  .empty { display: grid; justify-items: center; gap: 1rem; padding-block: 3rem; text-align: center; }
  .empty h2 { margin: 0; }
  @keyframes breathe { to { opacity: 0.45; } }
</style>
