<script lang="ts">
  import { media, type App } from '../lib/api.ts';
  import { link } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import Icon from './Icon.svelte';

  let { app, big = false }: { app: App; big?: boolean } = $props();
  const status = $derived(store.status(app));
  const job = $derived(store.jobs[app.id]);
  const installing = $derived(job?.phase === 'install');
</script>

<div class="action" style:--app={app.color}>
  {#if status === 'busy' && job}
    <button class={['button quiet', { big }]} disabled={installing} onclick={() => store.cancel(app)} aria-label={installing ? `Installing ${app.name}` : `Cancel ${app.name}`}>
      <span class="fill" style:scale={`${installing ? 1 : job.done} 1`}></span>
      <span class="text">
        {#if installing}Installing{:else if job.phase === 'waiting'}Starting{:else}{Math.round(job.done * 100)} %<Icon name="close" />{/if}
      </span>
    </button>
  {:else if status === 'install' || status === 'update'}
    <button class={['button', { big }]} onclick={() => store.install(app)}>{status === 'install' ? 'Install' : 'Update'}<span class="sr"> {app.name}</span></button>
  {:else if status === 'open'}
    <button class={['button quiet', { big }]} onclick={() => store.launch(app)}>Open<span class="sr"> {app.name}</span></button>
  {:else if status === 'web'}
    <a class={['button quiet', { big }]} href={app.web} target="_blank" rel="noreferrer">Open<span class="sr"> {app.name}</span><span class="sr"> in the browser</span><Icon name="out" /></a>
  {:else if status === 'extension'}
    <a class={['button', { big }]} href={media(store.extension(app)?.url ?? '')} target="_blank" rel="noreferrer">Download<span class="sr"> {app.name} for Chrome</span></a>
  {:else if status === 'unavailable'}
    {#if big || store.fits(app)}<span class="soft">Not for this device</span>{/if}
  {:else}
    <a class={['button', { big }]} href="/get" onclick={link}>Get Aiyu Store</a>
  {/if}
  {#if store.errors[app.id]}<p class="error" role="alert">{store.errors[app.id]}</p>{/if}
</div>

<style>
  .action { display: grid; justify-items: start; gap: 0.5rem; }
  .button { overflow: hidden; font-variant-numeric: tabular-nums; }
  .button:disabled { opacity: 1; }
  .fill { position: absolute; inset: 0; background: color-mix(in oklab, var(--app, var(--good)) 45%, var(--raised)); transform-origin: left; transition: scale 0.25s linear; }
  .text { position: relative; display: flex; align-items: center; gap: 0.4rem; text-shadow: 0 1px 3px rgb(0 0 0 / 0.5); }
  .error { color: var(--bad); font-size: 0.95rem; max-width: 34ch; }
</style>
