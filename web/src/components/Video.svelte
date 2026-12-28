<script lang="ts">
  import { tick } from 'svelte';
  import { media, type AppPage } from '../lib/api.ts';
  import { morph } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import AppIcon from './AppIcon.svelte';
  import Icon from './Icon.svelte';
  import WindowBar from './WindowBar.svelte';

  /** Nothing is loaded before somebody presses play. */
  let { page }: { page: AppPage } = $props();
  let open = $state(false);
  let failed = $state(false);
  let dialog = $state<HTMLDialogElement>();

  const play = () =>
    morph(async () => {
      failed = false;
      open = true;
      await tick();
      dialog?.showModal();
    });
  const close = () => morph(() => void (open = false));
</script>

<button class={['tile', { away: open }]} style:--app={page.color} onclick={play}>
  <AppIcon app={page} size="5rem" place="video" />
  <span class="play"><Icon name="play" /></span>
  <span class="name">Watch the video<span class="sr"> of {page.name}</span></span>
</button>

{#if open}
  <!-- Escape closes it with the same movement as the button. -->
  <dialog bind:this={dialog} aria-label={`Video of ${page.name}`} oncancel={(event) => (event.preventDefault(), close())} onclick={(event) => event.target === dialog && close()}>
    {#if failed}
      <div class="failed"><p role="alert">The video does not play here.</p><a class="button" href={media(page.video ?? '').replace('/raw/', '/blob/')} target="_blank" rel="noreferrer">Watch it in the browser<Icon name="out" /></a></div>
    {:else}
      <!-- Somebody pressed play, so it starts with sound. Launch videos show their text in the picture. -->
      <!-- svelte-ignore a11y_media_has_caption, a11y_autoplay -->
      <video src={media(page.video ?? '')} controls autoplay playsinline onerror={() => (failed = true)}></video>
    {/if}
    <button class="close" onclick={close}><Icon name="close" /><span class="sr">Close the video</span></button>
    <!-- A modal dialog blocks everything outside it, the buttons of the window too. -->
    {#if store.native}<WindowBar />{/if}
  </dialog>
{/if}

<style>
  .tile { position: relative; flex: none; display: grid; place-content: center; justify-items: center; gap: 1.1rem; height: clamp(15rem, 46vh, 27rem); aspect-ratio: 9 / 16; border: 0; border-radius: 14px; color: var(--ink); background: linear-gradient(160deg, color-mix(in oklab, var(--app, var(--line)) 62%, var(--page)), color-mix(in oklab, var(--app, var(--line)) 18%, var(--page))); cursor: pointer; view-transition-name: video; animation: rise 0.6s var(--arrive) backwards; }
  .away { view-transition-name: none; visibility: hidden; }
  .play { display: grid; place-items: center; width: 4rem; height: 4rem; border-radius: 99px; background: var(--ink); color: var(--page); transition: scale 0.5s var(--spring); }
  .play :global(path) { fill: currentColor; }
  .tile:hover .play { scale: 1.14; }
  .tile:active .play { scale: 0.94; }
  .name { font-weight: 640; }
  dialog { padding: 0; border: 0; max-width: none; max-height: none; width: 100dvw; height: 100dvh; display: grid; place-items: center; background: none; color: var(--ink); }
  dialog::backdrop { background: rgb(12 12 14 / 0.88); }
  video, .failed { view-transition-name: video; border-radius: 16px; background: #000; }
  video { max-width: min(94vw, 80rem); height: min(88dvh, 60rem); }
  .failed { display: grid; justify-items: center; gap: 1.2rem; padding: 3rem; background: var(--panel); }
  /* A transition name can be on the page only once. */
  dialog :global(.buttons) { view-transition-name: none; }
  .close { position: fixed; top: calc(var(--bar) + 0.5rem); right: 1.2rem; display: grid; place-items: center; width: 3rem; height: 3rem; border: 0; border-radius: 99px; background: var(--raised); color: var(--ink); cursor: pointer; }
</style>
