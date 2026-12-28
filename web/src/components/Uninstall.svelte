<script lang="ts">
  import type { App } from '../lib/api.ts';
  import { store } from '../lib/store.svelte.ts';

  let { app }: { app: App } = $props();
  let asking = $state(false);
  const have = $derived(store.installed[app.id]);
</script>

{#if have && !store.jobs[app.id]}
  {#if asking}
    <div class="ask" role="group" aria-label={`Remove ${app.name}?`}>
      <span>{have.outside ? 'To the trash?' : 'Remove it?'}</span>
      <button class="button" onclick={() => ((asking = false), store.uninstall(app))}>Remove<span class="sr"> {app.name}</span></button>
      <button class="button quiet" onclick={() => (asking = false)}>Keep</button>
    </div>
  {:else}
    <button class="button quiet" onclick={() => (asking = true)}>Uninstall<span class="sr"> {app.name}</span></button>
  {/if}
{/if}

<style>
  .ask { display: flex; flex-wrap: wrap; align-items: center; gap: 0.5rem; animation: rise 0.35s var(--arrive); }
</style>
