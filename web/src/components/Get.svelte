<script lang="ts">
  import { media } from '../lib/api.ts';
  import { platformName, size } from '../lib/format.ts';
  import { pickBuild } from '../lib/pick.ts';
  import { store } from '../lib/store.svelte.ts';
  import Logo from './Logo.svelte';

  const agent = navigator.userAgent;
  const mine = /Android/.test(agent) ? 'android' : /Windows/.test(agent) ? 'windows' : /Linux/.test(agent) ? 'linux' : '';
  const files = $derived(
    ['android', 'linux', 'windows']
      .sort((a, b) => Number(b === mine) - Number(a === mine))
      .flatMap((platform) => {
        const build = store.self && pickBuild(store.self.builds, platform);
        return build ? build.artifacts.map((file) => ({ ...file, version: build.version })) : [];
      }),
  );

  $effect(() => void (document.title = 'Get Aiyu Store'));
</script>

<div class="wrap">
  <div class="logo"><Logo /></div>
  <h1 tabindex="-1">Get Aiyu Store</h1>
  {#if files.length}
    <p class="soft">This is the one file you download by hand. The store installs and updates the apps.</p>
    <ul>
      {#each files as file, i (file.url)}
        <li>
          <a class={['button big', { quiet: i > 0 }]} href={media(file.url)}>{platformName[file.platform]}</a>
          <span class="soft">{file.version}, {file.arch}, {size(file.size)}</span>
        </li>
      {/each}
    </ul>
  {:else}
    <p class="soft">The first version for Android, Linux and Windows is still being built. Until then every app is on <a href="https://github.com/aiyu-ayaan">GitHub</a>.</p>
  {/if}
</div>

<style>
  .wrap { display: grid; justify-items: center; gap: 1.2rem; padding-block: clamp(3rem, 12vh, 7rem); text-align: center; }
  .logo { width: 112px; animation: land 0.9s var(--spring); }
  h1 { font-size: clamp(2.2rem, 1.4rem + 3.2vw, 3.9rem); }
  p { font-size: 1.15rem; max-width: 46ch; }
  ul { display: flex; flex-wrap: wrap; justify-content: center; gap: 1.5rem; margin: 1rem 0 0; padding: 0; list-style: none; }
  li { display: grid; justify-items: center; gap: 0.5rem; }
  @keyframes land { from { opacity: 0; translate: 0 -4rem; } }
</style>
