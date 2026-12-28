<script lang="ts">
  import type { Channel } from '../lib/pick.ts';
  import { link } from '../lib/router.svelte.ts';
  import { SELF, store } from '../lib/store.svelte.ts';
  import Icon from './Icon.svelte';
  import Logo from './Logo.svelte';
  import OwnAction from './OwnAction.svelte';
  import OwnNotes from './OwnNotes.svelte';

  /** The store itself. The apps get their updates in the library. */
  const have = $derived(store.native?.version ?? '');
  const failed = $derived(store.state === 'offline' || store.state === 'failed');
  const channels: [Channel, string][] = [['stable', 'Stable releases'], ['beta', 'Also beta versions'], ['alpha', 'Also alpha versions']];

  $effect(() => void (document.title = 'App update · Aiyu Store'));
</script>

<div class="wrap">
  <a class="back" href="/my" onclick={link}><Icon name="back" />My</a>
  <header>
    <h1 tabindex="-1">App update</h1>
    <button class="button quiet" disabled={store.checking} onclick={() => store.check()}>{store.checking ? 'Checking' : 'Check now'}</button>
  </header>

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
  .back { display: inline-flex; align-items: center; gap: 0.5rem; min-height: 2.75rem; margin-top: 0.75rem; padding-inline: 0.9rem; color: var(--soft); font-weight: 600; text-decoration: none; }
  .back:hover { color: var(--ink); }
  header { display: flex; align-items: center; justify-content: space-between; gap: 1rem; padding: 0.5rem 0.9rem 1.2rem; }
  h1 { font-size: clamp(2rem, 1.4rem + 2vw, 2.9rem); }
  h3 { font-size: 1.4rem; }
  .own { display: flex; flex-wrap: wrap; align-items: center; gap: 1rem 1.25rem; padding: 1.4rem; border-radius: 24px; background: var(--panel); }
  .logo { flex: none; width: 3.5rem; }
  .text { flex: 1 1 14rem; }
  .act { display: flex; flex-wrap: wrap; gap: 0.6rem; }
  .act:has(:global([role='progressbar'])) { flex: 1 1 100%; }
  .more { display: grid; gap: 2rem; margin-top: 2.6rem; padding-inline: 0.9rem; }
  .more h2 { margin-bottom: 0.8rem; }
  fieldset { display: grid; border: 0; margin: 0; padding: 0; }
  legend { padding: 0 0 0.4rem; font-size: 1.4rem; font-weight: 760; font-stretch: 116%; letter-spacing: -0.025em; }
  label { display: flex; align-items: center; gap: 0.6rem; min-height: 2.5rem; cursor: pointer; }
  input { width: 1.15rem; height: 1.15rem; accent-color: var(--ink); }
</style>
