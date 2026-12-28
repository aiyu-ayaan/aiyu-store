<script lang="ts">
  import type { App } from '../lib/api.ts';
  import { ANDROID_VERSION, platformName, processor, size } from '../lib/format.ts';
  import { pickBuild } from '../lib/pick.ts';
  import { store } from '../lib/store.svelte.ts';
  import Icon from './Icon.svelte';

  /** Every platform the app exists for, with what one gets there. */
  let { app }: { app: App } = $props();
  const places = $derived(
    (['android', 'linux', 'windows'] as const).flatMap((platform) => {
      const build = pickBuild(app.builds, platform);
      return build ? [{ platform, build }] : [];
    }),
  );
</script>

<section class="available">
  <h2>Available on</h2>
  <ul>
    {#each places as { platform, build }, i (platform)}
      <li class={{ here: store.native?.platform === platform }} style:--i={i}>
        <Icon name={platform === 'android' ? 'phone' : 'computer'} />
        <h3>{platformName[platform]}{#if store.native?.platform === platform}<span class="label">This device</span>{/if}</h3>
        <p>{build.version}{#if build.channel !== 'stable'}<span class="label">{build.channel}</span>{/if}</p>
        {#each build.artifacts as file (file.url)}
          <p class="soft">{processor(file.arch)}, {file.kind === 'appimage' ? 'AppImage' : file.kind}, {size(file.size)}{#if file.min_sdk && ANDROID_VERSION[file.min_sdk]}, Android {ANDROID_VERSION[file.min_sdk]} or newer{/if}</p>
        {/each}
      </li>
    {/each}
    {#if app.web}
      <li style:--i={places.length}>
        <Icon name="globe" />
        <h3>Web</h3>
        <p class="soft">Runs in the browser, nothing to install</p>
        <a href={app.web} target="_blank" rel="noreferrer">Open<Icon name="out" /></a>
      </li>
    {/if}
  </ul>
</section>

<style>
  .available { margin-top: 3rem; }
  ul { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 15rem), 1fr)); gap: 1rem; margin: 1rem 0 0; padding: 0; list-style: none; }
  li { display: grid; align-content: start; justify-items: start; gap: 0.35rem; padding: 1.3rem; border-radius: 18px; background: var(--panel); animation: rise 0.6s calc(var(--i) * 60ms) var(--arrive) backwards; }
  .here { background: var(--raised); }
  h3 { display: flex; align-items: center; gap: 0.6rem; margin-top: 0.4rem; font-size: 1.15rem; }
  p { margin: 0; }
  p .label { margin-left: 0.5rem; }
  a { display: inline-flex; align-items: center; gap: 0.4rem; min-height: 2.75rem; font-weight: 600; }
</style>
