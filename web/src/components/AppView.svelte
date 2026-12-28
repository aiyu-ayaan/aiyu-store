<script lang="ts">
  import { appPage, media, type AppPage } from '../lib/api.ts';
  import { category, day, runsOn, size } from '../lib/format.ts';
  import type { Channel } from '../lib/pick.ts';
  import { link } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import ActionButton from './ActionButton.svelte';
  import AppIcon from './AppIcon.svelte';
  import Icon from './Icon.svelte';

  /** Notes with more HTML than this are cut until somebody asks for them. */
  const LONG = 1500;
  let { id }: { id: string } = $props();
  let page = $state<AppPage | null>(null);
  let failed = $state('');
  let removing = $state(false);
  let whole = $state(false);

  // The catalog knows the head of the page already, so the icon has a place to travel to at once.
  const app = $derived(store.apps.find((a) => a.id === id) ?? page);
  const build = $derived(app && store.build(app));
  const file = $derived(app && store.artifact(app));
  const channels = $derived(['stable', 'beta', 'alpha'].filter((c) => app?.builds.some((b) => b.channel === c && b.platform === store.native?.platform)) as Channel[]);
  // The kind of screen this device has comes first.
  const shots = $derived(page?.screenshots.toSorted((a, b) => Number(b.platform === 'desktop') - Number(a.platform === 'desktop')) ?? []);

  async function load() {
    failed = '';
    try {
      page = await appPage(id);
    } catch (error) {
      failed = error instanceof Error ? error.message : String(error);
    }
  }
  // svelte-ignore state_referenced_locally
  void load();

  $effect(() => void (document.title = app ? `${app.name} · Aiyu Store` : 'Aiyu Store'));
</script>

<div class="wrap">
  <a class="back" href="/" onclick={link}><Icon name="back" />All apps</a>

  {#if app}
    <header class="head" style:--app={app.color}>
      <AppIcon {app} size="clamp(6rem, 14vw, 9.5rem)" place="page" />
      <div>
        <h1 tabindex="-1">{app.name}</h1>
        <p class="soft tagline">{app.tagline}</p>
        <div class="act"><ActionButton {app} big /></div>
      </div>
    </header>

    <dl class="facts">
      {#if build}
        <div><dt>Version</dt><dd>{build.version}</dd></div>
        <div><dt>Released</dt><dd>{day(build.published_at)}</dd></div>
      {/if}
      {#if store.installed[id] && store.installed[id] !== build?.version}<div><dt>Installed</dt><dd>{store.installed[id]}</dd></div>{/if}
      {#if file}<div><dt>Download</dt><dd>{size(file.size)}</dd></div>{/if}
      <div><dt>Runs on</dt><dd>{runsOn(app)}</dd></div>
      <div><dt>Category</dt><dd>{category(app.category)}</dd></div>
    </dl>
  {/if}

  {#if failed && !page}
    <div class="failed">
      <p role="alert">{failed}</p>
      <button class="button quiet" onclick={load}>Try again</button>
    </div>
  {:else if page}
    {#if shots.length}
      <!-- svelte-ignore a11y_no_noninteractive_tabindex (a scroll area must be reachable with the keyboard) -->
      <div class="shots" tabindex="0" role="region" aria-label="Screenshots">
        {#each shots as shot, i (shot.url)}
          <img src={media(shot.url)} alt={`${page.name} on ${shot.platform === 'android' ? 'Android' : 'a computer'}, screenshot ${i + 1}`} width={shot.width} height={shot.height} style:--i={i} loading={i < 4 ? 'eager' : 'lazy'} />
        {/each}
      </div>
    {/if}

    <div class="columns">
      <!-- eslint-disable-next-line svelte/no-at-html-tags -- cleaned by the server -->
      <section class="prose" aria-label="About">{@html page.description_html}</section>

      <aside>
        {#if store.native && channels.length > 1}
          <fieldset>
            <legend>Updates</legend>
            {#each channels as channel (channel)}
              <label><input type="radio" name="channel" value={channel} checked={(store.channels[id] ?? 'stable') === channel} onchange={() => store.follow(id, channel)} />{channel === 'stable' ? 'Stable releases' : `Also ${channel} versions`}</label>
            {/each}
          </fieldset>
        {/if}
        {#if app?.web && store.status(app) !== 'web'}<a class="source" href={app.web} target="_blank" rel="noreferrer">Open in the browser<Icon name="out" /></a>{/if}
        <a class="source" href={`https://github.com/${page.repository}`} target="_blank" rel="noreferrer">Source on GitHub<Icon name="out" /></a>
        {#if app && store.installed[id] && !store.jobs[id]}
          {#if removing}
            <p>Remove {app.name} from this computer?</p>
            <div class="choice">
              <button class="button" onclick={() => ((removing = false), store.uninstall(app))}>Remove</button>
              <button class="button quiet" onclick={() => (removing = false)}>Keep</button>
            </div>
          {:else}
            <button class="button quiet" onclick={() => (removing = true)}>Uninstall</button>
          {/if}
        {/if}
      </aside>
    </div>

    <section class="history">
      <h2>Versions</h2>
      {#each page.releases as release, i (release.version)}
        <details open={i === 0}>
          <summary><b>{release.version}</b>{#if release.channel !== 'stable'}<span class="label">{release.channel}</span>{/if}<time class="soft" datetime={release.published_at}>{day(release.published_at)}</time></summary>
          <div class={['prose', { cut: i === 0 && !whole && release.notes_html.length > LONG }]}>
            <!-- eslint-disable-next-line svelte/no-at-html-tags -- cleaned by the server -->
            {#if release.notes_html}{@html release.notes_html}{:else}<p class="soft">No notes for this version.</p>{/if}
          </div>
          {#if i === 0 && !whole && release.notes_html.length > LONG}<button class="button quiet more" onclick={() => (whole = true)}>Show all notes</button>{/if}
        </details>
      {/each}
    </section>
  {/if}
</div>

<style>
  .back { display: inline-flex; align-items: center; gap: 0.5rem; min-height: 2.75rem; margin-top: 0.75rem; color: var(--soft); font-weight: 600; text-decoration: none; }
  .back :global(svg) { transition: translate 0.5s var(--spring); }
  .back:hover { color: var(--ink); }
  .back:hover :global(svg) { translate: -5px; }
  .head { display: flex; flex-wrap: wrap; align-items: center; gap: 1.25rem clamp(1.25rem, 4vw, 2.5rem); padding-block: 1.5rem 2rem; }
  .head > div { flex: 1 1 16rem; }
  h1 { font-size: clamp(2.2rem, 1.4rem + 3.2vw, 3.9rem); }
  .tagline { font-size: 1.2rem; margin-top: 0.4rem; }
  .act { margin-top: 1.2rem; }
  .facts { display: flex; flex-wrap: wrap; gap: 1rem 2.5rem; margin: 0 0 2.2rem; }
  .facts div { animation: rise 0.6s 0.12s var(--arrive) backwards; }
  dt { color: var(--soft); font-size: 0.9rem; }
  dd { margin: 0; font-weight: 640; font-variant-numeric: tabular-nums; }
  .shots { display: flex; gap: 1rem; margin-inline: calc(50% - 50vw); padding: 0 max(1rem, calc(50vw - 34.5rem)) 1rem; overflow-x: auto; scroll-snap-type: x proximity; scrollbar-color: var(--line) transparent; }
  .shots img { height: clamp(15rem, 46vh, 27rem); width: auto; border-radius: 14px; background: var(--panel); scroll-snap-align: center; animation: slide-in 0.7s calc(0.1s + min(var(--i), 5) * 60ms) var(--arrive) backwards; }
  .columns { display: grid; grid-template-columns: minmax(0, 1fr) 16rem; gap: 2rem 3rem; margin-top: 2.5rem; }
  .columns .prose { align-content: start; font-size: 1.12rem; }
  aside { display: grid; justify-items: start; align-content: start; gap: 1.2rem; }
  .source { display: inline-flex; align-items: center; gap: 0.4rem; min-height: 2.75rem; font-weight: 600; }
  fieldset { display: grid; border: 0; margin: 0; padding: 0; }
  legend { padding: 0; color: var(--soft); font-size: 0.9rem; }
  fieldset label { display: flex; align-items: center; gap: 0.6rem; min-height: 2.5rem; cursor: pointer; }
  fieldset input { width: 1.15rem; height: 1.15rem; accent-color: var(--ink); }
  .choice { display: flex; gap: 0.5rem; }
  .history { margin-top: 3rem; }
  details { border-top: 1px solid var(--raised); interpolate-size: allow-keywords; }
  .history h2 { margin-bottom: 0.8rem; }
  details::details-content { height: 0; overflow: clip; transition: height 0.4s var(--arrive), content-visibility 0.4s allow-discrete; }
  details[open]::details-content { height: auto; }
  details .prose { padding-block: 0.25rem 1.5rem; }
  .cut { max-height: 17rem; overflow: hidden; mask-image: linear-gradient(#000 60%, transparent); }
  .more { margin-bottom: 1.5rem; }
  summary { display: flex; flex-wrap: wrap; align-items: center; gap: 0.35rem 0.75rem; min-height: 3.4rem; cursor: pointer; list-style: none; }
  summary time { margin-left: auto; }
  summary:hover b { text-decoration: underline; text-underline-offset: 0.2em; }
  .failed { display: grid; justify-items: start; gap: 1rem; padding-block: 2rem; }
  @keyframes slide-in { from { opacity: 0; translate: 60px 0; } }
  @media (max-width: 760px) { .columns { grid-template-columns: minmax(0, 1fr); } }
</style>
