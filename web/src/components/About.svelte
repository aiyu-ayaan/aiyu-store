<script lang="ts">
  import { onMount } from 'svelte';
  import { stillness } from '../lib/router.svelte.ts';
  import Icon from './Icon.svelte';
  import Maker from './Maker.svelte';

  let { onclose }: { onclose: () => void } = $props();
  let sheet: HTMLDialogElement;
  onMount(() => sheet.showModal());

  async function close() {
    if (!stillness()) await sheet.animate({ translate: '0 100%' }, { duration: 220, easing: 'cubic-bezier(0.5, 0, 0.9, 0.4)', fill: 'forwards' }).finished;
    sheet.close();
  }
</script>

<dialog bind:this={sheet} aria-labelledby="about" {onclose} oncancel={(event) => (event.preventDefault(), void close())} onclick={(event) => event.target === sheet && close()}>
  <div class="body">
    <Maker />
    <button class="close" onclick={close}><Icon name="close" /><span class="sr">Close</span></button>
  </div>
</dialog>

<style>
  dialog { width: min(100%, 38rem); max-width: none; max-height: 88dvh; margin: auto auto 0; padding: 0; border: 0; border-radius: 28px 28px 0 0; background: var(--panel); color: var(--ink); animation: up 0.5s var(--arrive); }
  dialog::backdrop { background: rgb(12 12 14 / 0.6); animation: dim 0.3s; }
  .body { position: relative; padding: 2rem clamp(1.25rem, 5vw, 2.25rem) 2.25rem; }
  .close { position: absolute; top: 1.25rem; right: 1.25rem; display: grid; place-items: center; width: 2.75rem; height: 2.75rem; border: 0; border-radius: 99px; background: var(--raised); cursor: pointer; }
  .close:hover { background: var(--line); }
  @keyframes up { from { translate: 0 100%; } }
  @keyframes dim { from { opacity: 0; } }
</style>
