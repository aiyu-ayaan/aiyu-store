<script lang="ts">
  import { link, swap } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import Dock from './Dock.svelte';

  // The newest ones, as many as fit side by side.
  const apps = $derived(store.apps.toSorted((a, b) => b.updated_at.localeCompare(a.updated_at)).slice(0, innerWidth < 640 ? 5 : 9));
</script>

<section class={['landing wrap', { full: store.welcome }]}>
  <h1 tabindex="-1">One dock for every Aiyu app</h1>
  <p class="lead">Install an app once, and the store tells you when there is a new version.</p>
  {#if apps.length}<Dock {apps} />{/if}
  {#if store.welcome}
    <button class="button big" onclick={() => swap(() => store.enter())}>Open the store</button>
  {:else}
    <a class="button big" href="/get" onclick={link}>Get Aiyu Store</a>
  {/if}
</section>

<style>
  .landing { display: grid; justify-items: center; align-content: center; padding-block: clamp(2.5rem, 9vh, 6rem) 4rem; text-align: center; overflow-x: clip; }
  .full { min-height: 100dvh; padding-block: 2rem; }
  h1 { font-size: clamp(2.3rem, 1.2rem + 4.6vw, 4.9rem); max-width: 13ch; animation: rise 0.8s var(--arrive) backwards; }
  .lead { margin-top: 1.2rem; font-size: 1.2rem; color: var(--soft); max-width: 40ch; animation: rise 0.8s 0.08s var(--arrive) backwards; }
  .landing :global(.dock) { margin-top: 1.5rem; }
  .button { margin-top: 0.8rem; animation: rise 0.8s 0.5s var(--arrive) backwards; }
</style>
