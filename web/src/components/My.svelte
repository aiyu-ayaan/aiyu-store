<script lang="ts">
  import { flip } from 'svelte/animate';
  import type { Channel } from '../lib/pick.ts';
  import { stillness } from '../lib/router.svelte.ts';
  import { SELF, store } from '../lib/store.svelte.ts';
  import picture from '../assets/ayaan.jpg?url';
  import About from './About.svelte';
  import AppRow from './AppRow.svelte';
  import Icon from './Icon.svelte';
  import Logo from './Logo.svelte';
  import OwnAction from './OwnAction.svelte';
  import OwnNotes from './OwnNotes.svelte';

  const have = $derived(store.native?.version ?? '');
  const failed = $derived(store.state === 'offline' || store.state === 'failed');
  const channels: [Channel, string][] = [['stable', 'Stable releases'], ['beta', 'Also beta versions'], ['alpha', 'Also alpha versions']];

  let about = $state(false);

  $effect(() => void (document.title = 'My · Aiyu Store'));
</script>

<div class="wrap">
  <h1 tabindex="-1">My</h1>
  <button class="maker" onclick={() => (about = true)} aria-haspopup="dialog"><img src={picture} alt="" width="56" height="56" /><span>About the maker</span><Icon name="person" /></button>
  {#if about}<About onclose={() => (about = false)} />{/if}

  <div class="head">
    <h2>Updates</h2>
    <button class="button quiet" disabled={store.checking} onclick={() => store.check()}>{store.checking ? 'Checking' : 'Check now'}</button>
  </div>

  <section class="own" aria-label="Aiyu Store">
    <div class="logo"><Logo /></div>
    <div class="text" role="status">
      <h3>
        {#if store.own}Aiyu Store {store.own.version} is ready
        {:else if !store.native?.released}Development build
        {:else if store.checking}Checking for updates
        {:else if failed}The store did not answer
        {:else}Aiyu Store is up to date{/if}
      </h3>
      <p class="soft">You have {have}.</p>
    </div>
    {#if store.own || store.errors[SELF]}<div class="act"><OwnAction /></div>{/if}
  </section>

  <div class="head">
    <h2>Your apps</h2>
    {#if store.updates.length > 1}<button class="button" onclick={() => store.updateAll()} disabled={Object.keys(store.jobs).length > 0}>Update all</button>{/if}
  </div>
  {#each store.updates as app, i (app.id)}
    <div animate:flip={{ duration: () => (stillness() ? 0 : 520) }}><AppRow {app} index={i} step /></div>
  {:else}
    <p class="soft none">{Object.keys(store.installed).length ? 'Every app is up to date.' : 'Apps that you install get their updates here.'}</p>
  {/each}

  {#if store.native?.released}
    <div class="more">
      <fieldset>
        <legend>Versions of Aiyu Store</legend>
        {#each channels as [channel, name] (channel)}
          <label><input type="radio" name="own-channel" value={channel} checked={store.ownChannel === channel} disabled={!!store.jobs[SELF]} onchange={() => store.follow(SELF, channel)} />{name}</label>
        {/each}
      </fieldset>
      <section>
        <h2>{store.own ? `What’s new in ${store.own.version}` : 'In this version'}</h2>
        <OwnNotes version={store.own?.version ?? have} />
      </section>
    </div>
  {/if}
</div>

<style>
  .wrap { max-width: 52rem; }
  .head { display: flex; align-items: center; justify-content: space-between; gap: 1rem; padding-inline: 0.9rem; }
  .maker { display: flex; align-items: center; gap: 1.25rem; width: 100%; padding: 1rem 1.4rem; border: 0; border-radius: 24px; background: var(--panel); font-size: 1.2rem; font-weight: 660; text-align: left; cursor: pointer; transition: background-color 0.25s; }
  .maker:hover { background: var(--raised); }
  .maker img { border-radius: 18px; }
  .maker span { flex: 1; }
  h3 { font-size: 1.4rem; }
  h1 { padding: 2rem 0.9rem 1.2rem; font-size: clamp(2rem, 1.4rem + 2vw, 2.9rem); }
  .own { display: flex; flex-wrap: wrap; align-items: center; gap: 1rem 1.25rem; padding: 1.4rem; border-radius: 24px; background: var(--panel); }
  .logo { flex: none; width: 3.5rem; }
  .text { flex: 1 1 14rem; }
  .act { display: flex; flex-wrap: wrap; gap: 0.6rem; }
  .act:has(:global([role='progressbar'])) { flex: 1 1 100%; }
  .head { min-height: 2.75rem; margin: 2.2rem 0 0.5rem; }
  .none { padding-inline: 0.9rem; }
  .more { display: grid; gap: 2rem; margin-top: 2.6rem; padding-inline: 0.9rem; }
  .more h2 { margin-bottom: 0.8rem; }
  fieldset { display: grid; border: 0; margin: 0; padding: 0; }
  legend { padding: 0 0 0.4rem; font-size: 1.4rem; font-weight: 760; font-stretch: 116%; letter-spacing: -0.025em; }
  label { display: flex; align-items: center; gap: 0.6rem; min-height: 2.5rem; cursor: pointer; }
  input { width: 1.15rem; height: 1.15rem; accent-color: var(--ink); }
</style>
