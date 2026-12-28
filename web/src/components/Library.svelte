<script lang="ts">
  import { flip } from 'svelte/animate';
  import { link, stillness } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import AppRow from './AppRow.svelte';

  // What is being installed or has an update is on top. An app that is done moves down to the others.
  const coming = $derived(store.apps.filter((app) => store.jobs[app.id] && !store.installed[app.id]));
  const rows = $derived([...coming, ...store.updates, ...store.apps.filter((app) => store.installed[app.id] && !store.updates.includes(app))]);

  $effect(() => void (document.title = 'Library · Aiyu Store'));
</script>

<div class="wrap">
  <header>
    <h1 tabindex="-1">Library</h1>
    {#if store.updates.length > 1}<button class="button" onclick={() => store.updateAll()} disabled={Object.keys(store.jobs).length > 0}>Update all</button>{/if}
  </header>

  {#each rows as app, i (app.id)}
    <div animate:flip={{ duration: () => (stillness() ? 0 : 520) }}><AppRow {app} index={i} removable step={store.updates.includes(app)} /></div>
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
  .empty { display: grid; justify-items: start; gap: 1.2rem; padding: 1rem 0.9rem; }
</style>
