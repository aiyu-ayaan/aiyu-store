<script lang="ts">
  import type { App } from '../lib/api.ts';
  import { runsOn } from '../lib/format.ts';
  import { link } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import ActionButton from './ActionButton.svelte';
  import AppIcon from './AppIcon.svelte';
  import Uninstall from './Uninstall.svelte';

  let { app, index = 0, place = 'list', removable = false, step = false }: { app: App; index?: number; place?: string; removable?: boolean; step?: boolean } = $props();
  const build = $derived(store.build(app));
  // Rows rise at the start only. Coming back to the list must not look like loading it again.
  const rises = !document.documentElement.dataset.direction;
</script>

<article class={['row', { rises, far: index > 40 }]} style:--app={app.color} style:--i={Math.min(index, 12)}>
  <AppIcon {app} {place} />
  <div class="text">
    <h3><a href={`/apps/${app.id}`} onclick={(event) => link(event, place)}>{app.name}</a>{#if build && build.channel !== 'stable'}<span class="label">{build.channel}</span>{/if}</h3>
    <p class="soft">{step && build ? `${store.installed[app.id]?.version} to ${build.version}` : app.tagline}</p>
    {#if !store.native || !store.fits(app)}<p class="platforms">{runsOn(app)}</p>{/if}
  </div>
  {#if store.native}<div class="act">{#if removable}<Uninstall {app} />{/if}<ActionButton {app} /></div>{/if}
</article>

<style>
  .row { position: relative; display: flex; align-items: center; gap: 1.1rem; padding: 0.9rem; border-radius: var(--radius); transition: background-color 0.25s; }
  .rises { animation: rise 0.6s calc(var(--i) * 40ms) var(--arrive) backwards; }
  /* Only the end of a long list: WebKit empties such rows for a moment and lets no icon travel to them. */
  .far { content-visibility: auto; contain-intrinsic-size: auto 6rem; animation: none; }
  .row:hover { background: color-mix(in oklab, var(--app, var(--line)) 14%, var(--panel)); }
  .row :global(.icon) { transition: scale 0.5s var(--spring); }
  .row:hover :global(.icon) { scale: 1.07; }
  .text { flex: 1; min-width: 0; }
  h3 { display: flex; flex-wrap: wrap; align-items: center; gap: 0.5rem; }
  h3 a { text-decoration: none; }
  /* The whole row leads to the app; the button lies above. */
  h3 a::after { content: ''; position: absolute; inset: 0; border-radius: var(--radius); }
  p { font-size: 0.97rem; line-height: 1.4; margin-top: 0.2rem; }
  .platforms { font-size: 0.88rem; color: var(--soft); }
  .act { position: relative; z-index: 1; display: flex; flex-wrap: wrap; justify-content: end; gap: 0.5rem; }
</style>
