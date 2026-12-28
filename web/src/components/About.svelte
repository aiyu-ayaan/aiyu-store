<script lang="ts">
  import { onMount } from 'svelte';
  import picture from '../assets/ayaan.jpg?url';
  import { stillness } from '../lib/router.svelte.ts';
  import Icon from './Icon.svelte';

  /** Who makes the apps. The same texts are in the Android app. */
  let { onclose }: { onclose: () => void } = $props();
  let sheet: HTMLDialogElement;
  const links = [
    ['Portfolio', 'https://me.aiyu.co.in/'],
    ['GitHub', 'https://github.com/aiyu-ayaan'],
    ['LinkedIn', 'https://www.linkedin.com/in/aiyu'],
    ['Instagram', 'https://instagram.com/aiyu.dev_'],
    ['Write to me', 'https://me.aiyu.co.in/contact-us'],
  ];

  onMount(() => sheet.showModal());

  async function close() {
    if (!stillness()) await sheet.animate({ translate: '0 100%' }, { duration: 220, easing: 'cubic-bezier(0.5, 0, 0.9, 0.4)', fill: 'forwards' }).finished;
    sheet.close();
  }
</script>

<dialog bind:this={sheet} aria-labelledby="about" {onclose} oncancel={(event) => (event.preventDefault(), void close())} onclick={(event) => event.target === sheet && close()}>
  <div class="body">
    <img src={picture} alt="" width="88" height="88" />
    <h2 id="about">Hi, I’m Ayaan</h2>
    <p>I’m a software engineer in Pune, India. In my own time I design and build complete systems, mostly in TypeScript and Kotlin. Every app in this store is one of them.</p>
    <ul>
      {#each links as [name, address] (name)}<li><a class="button quiet" href={address} target="_blank" rel="noreferrer">{name}<Icon name="out" /></a></li>{/each}
    </ul>
    <button class="close" onclick={close}><Icon name="close" /><span class="sr">Close</span></button>
  </div>
</dialog>

<style>
  dialog { width: min(100%, 38rem); max-width: none; max-height: 88dvh; margin: auto auto 0; padding: 0; border: 0; border-radius: 28px 28px 0 0; background: var(--panel); color: var(--ink); animation: up 0.5s var(--arrive); }
  dialog::backdrop { background: rgb(12 12 14 / 0.6); animation: dim 0.3s; }
  .body { position: relative; display: grid; justify-items: start; gap: 0.9rem; padding: 2rem clamp(1.25rem, 5vw, 2.25rem) 2.25rem; }
  img { border-radius: 26px; object-fit: cover; }
  h2 { font-size: 1.8rem; margin-top: 0.4rem; }
  p { color: var(--soft); max-width: 48ch; }
  ul { display: flex; flex-wrap: wrap; gap: 0.6rem; margin: 0.6rem 0 0; padding: 0; list-style: none; }
  .close { position: absolute; top: 1.25rem; right: 1.25rem; display: grid; place-items: center; width: 2.75rem; height: 2.75rem; border: 0; border-radius: 99px; background: var(--raised); cursor: pointer; }
  .close:hover { background: var(--line); }
  @keyframes up { from { translate: 0 100%; } }
  @keyframes dim { from { opacity: 0; } }
</style>
