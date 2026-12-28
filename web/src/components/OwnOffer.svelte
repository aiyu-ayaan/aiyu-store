<script lang="ts">
  import { onMount } from 'svelte';
  import { SELF, store } from '../lib/store.svelte.ts';
  import OwnAction from './OwnAction.svelte';
  import OwnNotes from './OwnNotes.svelte';

  /** Offers a new version of the store once at the start, as Domus does. Not a modal dialog of the browser: that would also block the buttons of the window. */
  let { update }: { update: { version: string } } = $props();
  let dialog: HTMLDialogElement;
  const busy = $derived(!!store.jobs[SELF]);
  const close = () => { if (!busy) store.offer = false; };
  onMount(() => {
    dialog.show();
    dialog.querySelector<HTMLElement>('.act .button')?.focus();
  });
</script>

<svelte:window onkeydown={(event) => event.key === 'Escape' && close()} />
<div class="veil"></div>
<dialog bind:this={dialog} aria-modal="true" aria-labelledby="offer">
  <h2 id="offer">Aiyu Store {update.version} is ready</h2>
  <p class="soft">You have {store.native?.version}. {store.native?.selfInstall ? 'The store starts again when it is done.' : 'Open the file when it is downloaded.'}</p>
  <!-- svelte-ignore a11y_no_noninteractive_tabindex (a scroll area must be reachable with the keyboard) -->
  <div class="notes" tabindex="0" role="region" aria-label="What’s new"><OwnNotes version={update.version} /></div>
  <div class="act">
    <OwnAction />
    {#if !busy}<button class="button quiet" onclick={() => store.skip()}>Later</button>{/if}
  </div>
</dialog>

<style>
  dialog { position: fixed; inset: var(--bar) 0 0; z-index: 10; width: min(100% - 2rem, 32rem); max-height: calc(100dvh - var(--bar) - 1rem); overflow-y: auto; margin: auto; padding: 1.75rem; border: 0; border-radius: 28px; background: var(--panel); color: var(--ink); animation: rise 0.45s var(--arrive); }
  .veil { position: fixed; inset: 0; z-index: 10; background: rgb(12 12 14 / 0.6); }
  p { margin-top: 0.5rem; }
  .notes { max-height: 16rem; margin-top: 1.1rem; overflow-y: auto; }
  .act { display: flex; flex-wrap: wrap; gap: 0.6rem; margin-top: 1.4rem; }
</style>
