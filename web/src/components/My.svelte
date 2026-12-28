<script lang="ts">
  import { link } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import Logo from './Logo.svelte';
  import Maker from './Maker.svelte';

  $effect(() => void (document.title = 'My · Aiyu Store'));
</script>

<div class="wrap">
  <h1 tabindex="-1">My</h1>
  <Maker big />
  <a class={['update', { ready: store.own }]} href="/update" onclick={link}>
    <span class="logo"><Logo /></span>
    <span class="text"><b>App update</b><span class="soft">{store.own ? `Aiyu Store ${store.own.version} is ready` : `You have ${store.native?.version}.`}</span></span>
  </a>
</div>

<style>
  .wrap { max-width: 52rem; }
  h1 { padding-block: 2rem 1.4rem; font-size: clamp(2rem, 1.4rem + 2vw, 2.9rem); }
  .update { display: flex; align-items: center; gap: 1.25rem; margin-top: 2.6rem; padding: 1.1rem 1.4rem; border-radius: 24px; background: var(--panel); text-decoration: none; transition: background-color 0.25s; }
  .update:hover { background: var(--raised); }
  .ready { box-shadow: inset 0 0 0 2px var(--good); }
  .logo { flex: none; width: 2.6rem; }
  .text { display: grid; }
</style>
