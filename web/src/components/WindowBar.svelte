<script lang="ts">
  import { store } from '../lib/store.svelte.ts';

  const buttons = [
    { action: 'minimize', name: 'Minimise', path: 'M6 12h12' },
    { action: 'toggleMaximize', name: 'Maximise', path: 'M7 7h10v10H7z' },
    { action: 'close', name: 'Close', path: 'M7 7l10 10M17 7 7 17' },
  ] as const;
</script>

<!-- The desktop window has no frame of its own. The bar moves it, a double click fills the screen. -->
<div class="drag" data-tauri-drag-region></div>
<div class="buttons" role="group" aria-label="Window">
  {#each buttons as { action, name, path } (action)}
    <button class={action} onclick={() => store.native?.window(action)} aria-label={name} title={name}>
      <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d={path} /></svg>
    </button>
  {/each}
</div>

<style>
  .drag { position: fixed; inset: 0 0 auto; height: var(--bar); z-index: 11; }
  .buttons { position: fixed; top: 0; right: 0.6rem; z-index: 13; display: flex; align-items: center; gap: 0.2rem; height: var(--bar); view-transition-name: window; }
  button { display: grid; place-items: center; width: 2.4rem; height: 2.4rem; border: 0; border-radius: 99px; background: none; color: var(--soft); cursor: pointer; transition: background-color 0.2s, color 0.2s, scale 0.5s var(--spring); }
  button:hover { background: var(--raised); color: var(--ink); }
  button:active { scale: 0.88; }
  .close:hover { background: #c4382b; color: #fff; }
</style>
