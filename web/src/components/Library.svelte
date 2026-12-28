<script lang="ts">
  import { flip } from 'svelte/animate';
  import { link, stillness } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import AppRow from './AppRow.svelte';

  // Work in progress and updates on top. An app that is done moves down to the others.
  const waiting = $derived(store.apps.filter((app) => store.jobs[app.id] || store.updates.includes(app)));
  const current = $derived(store.apps.filter((app) => store.installed[app.id] && !waiting.includes(app)));
  const rows = $derived([...waiting, ...current]);
  const summary = $derived(
    waiting.length === 0 ? 'Everything is up to date' : store.updates.length === 1 ? '1 update ready' : store.updates.length ? `${store.updates.length} updates ready` : 'Installing',
  );

  $effect(() => void (document.title = 'Library · Aiyu Store'));
</script>

<div class="wrap">
  <header>
    <div>
      <h1 tabindex="-1">Library</h1>
      {#if rows.length}{#key summary}<p class="soft" role="status">{summary}</p>{/key}{/if}
    </div>
    {#if store.updates.length > 1}<button class="button" onclick={() => store.updateAll()} disabled={Object.keys(store.jobs).length > 0}>Update all</button>{/if}
  </header>

  {#each rows as app, i (app.id)}
    <div animate:flip={{ duration: () => (stillness() ? 0 : 520) }}><AppRow {app} index={i} removable /></div>
  {:else}
    <div class="empty">
      <p>Apps that you install from the store appear here.</p>
      <a class="button" href="/" onclick={link}>Find an app</a>
    </div>
  {/each}
</div>

<style>
  .wrap { max-width: 52rem; }
  header { display: flex; align-items: end; justify-content: space-between; gap: 1rem; padding: 2rem 0.9rem 1.2rem; }
  h1 { font-size: clamp(2rem, 1.4rem + 2vw, 2.9rem); }
  header p { margin-top: 0.4rem; animation: rise 0.45s var(--arrive); }
  .empty { display: grid; justify-items: start; gap: 1.2rem; padding: 1rem 0.9rem; }
</style>
