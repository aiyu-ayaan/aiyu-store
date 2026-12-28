<script lang="ts">
  import { media, type App } from '../lib/api.ts';
  import { iconName } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';

  let { app, size = '4rem', place = 'list' }: { app: Pick<App, 'id' | 'name' | 'icon' | 'color'>; size?: string; place?: string } = $props();
  const job = $derived(store.jobs[app.id]);
  const fresh = $derived(store.finished === app.id);
</script>

<!-- The icon steps back while its app is on the way, and the ring around it is the progress. -->
<span class={['icon', { busy: job, fresh }]} style:--size={size} style:--app={app.color} style:view-transition-name={iconName(app.id, place)}>
  {#if app.icon}
    <img src={media(app.icon)} alt="" width="512" height="512" decoding="async" />
  {:else}
    <span class="letter" aria-hidden="true">{app.name[0]}</span>
  {/if}
  {#if job}
    <svg viewBox="0 0 100 100" class={{ waiting: job.phase !== "download" }} aria-hidden="true">
      <rect x="3" y="3" width="94" height="94" rx="25" />
      <rect class="done" x="3" y="3" width="94" height="94" rx="25" pathLength="1" stroke-dasharray={job.phase === 'download' ? `${job.done} 1` : '0.22 0.78'} />
    </svg>
  {/if}
</span>

<style>
  .icon { position: relative; display: block; flex: none; width: var(--size); aspect-ratio: 1; }
  img, .letter { display: block; width: 100%; height: 100%; border-radius: 23%; transition: scale 0.6s var(--spring); }
  /* An edge for icons as dark as the page. */
  img { outline: 1px solid rgb(255 255 255 / 0.13); outline-offset: -1px; }
  .letter { display: grid; place-items: center; background: var(--raised); font-size: calc(var(--size) / 2); font-weight: 760; }
  .busy :is(img, .letter) { scale: 0.74; }
  svg { position: absolute; inset: 0; fill: none; stroke: var(--raised); stroke-width: 5; animation: ring-in 0.4s var(--arrive); }
  .done { stroke: color-mix(in oklab, var(--app, var(--good)) 60%, #fff); stroke-linecap: round; transition: stroke-dasharray 0.25s linear; }
  .waiting .done { animation: run 1.1s linear infinite; }
  .fresh :is(img, .letter) { animation: land 0.8s var(--spring); }
  .fresh::after { content: ''; position: absolute; inset: 0; border-radius: 23%; border: 3px solid var(--app, var(--good)); animation: wave 0.9s var(--arrive) both; }
  @keyframes run { to { stroke-dashoffset: -1; } }
  @keyframes ring-in { from { opacity: 0; scale: 0.8; } }
  @keyframes land { from { scale: 0.74; } }
  @keyframes wave { from { opacity: 1; } to { opacity: 0; scale: 1.7; } }
</style>
