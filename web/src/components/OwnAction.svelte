<script lang="ts">
  import { media } from '../lib/api.ts';
  import { SELF, store } from '../lib/store.svelte.ts';

  /** Updates the store itself, with the progress in place of the button. */
  const job = $derived(store.jobs[SELF]);
  const percent = $derived(Math.round((job?.phase === 'install' ? 1 : (job?.done ?? 0)) * 100));
</script>

{#if job}
  <div class="load">
    <div class="track" role="progressbar" aria-label="Downloading the update" aria-valuenow={percent} aria-valuemin="0" aria-valuemax="100"><div style:scale={`${percent / 100} 1`}></div></div>
    <span>{percent} %</span>
  </div>
{:else if store.own}
  {#if store.native?.selfInstall}
    <button class="button" onclick={() => store.updateSelf()}>Update and restart</button>
  {:else}
    <a class="button" href={media(store.own.artifact.url)} target="_blank" rel="noreferrer">Download</a>
  {/if}
{/if}
{#if store.errors[SELF]}<p role="alert">{store.errors[SELF]}</p>{/if}

<style>
  .load { display: flex; flex: 1 1 100%; align-items: center; gap: 0.9rem; min-height: 2.75rem; font-variant-numeric: tabular-nums; }
  .track { flex: 1; height: 0.5rem; border-radius: 99px; background: var(--raised); overflow: hidden; }
  .track div { height: 100%; background: var(--good); transform-origin: left; transition: scale 0.25s linear; }
  p { flex: 1 1 100%; color: var(--bad); }
</style>
