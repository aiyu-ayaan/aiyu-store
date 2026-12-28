<script lang="ts">
  import picture from '../assets/ayaan.jpg?url';
  import Icon from './Icon.svelte';

  /** Who makes the apps. The same texts are in the Android app. */
  let { big = false }: { big?: boolean } = $props();
  const links = [
    ['Portfolio', 'https://me.aiyu.co.in/'],
    ['GitHub', 'https://github.com/aiyu-ayaan'],
    ['LinkedIn', 'https://www.linkedin.com/in/aiyu'],
    ['Instagram', 'https://instagram.com/aiyu.dev_'],
    ['Write to me', 'https://me.aiyu.co.in/contact-us'],
  ];
</script>

<div class={['maker', { big }]}>
  <img src={picture} alt="" width="88" height="88" />
  <h2 id="about">Hi, I’m Ayaan</h2>
  <p>I’m a software engineer in Pune, India. In my own time I design and build complete systems, mostly in TypeScript and Kotlin. Every app in this store is one of them.</p>
  <ul>
    {#each links as [name, address] (name)}<li><a class="button quiet" href={address} target="_blank" rel="noreferrer">{name}<Icon name="out" /></a></li>{/each}
  </ul>
</div>

<style>
  .maker { display: grid; justify-items: start; gap: 0.9rem; }
  img { border-radius: 26px; object-fit: cover; }
  h2 { font-size: 1.8rem; margin-top: 0.4rem; }
  p { color: var(--soft); max-width: 48ch; }
  ul { display: flex; flex-wrap: wrap; gap: 0.6rem; margin: 0.6rem 0 0; padding: 0; list-style: none; }
  .big img { width: 8.5rem; height: 8.5rem; border-radius: 38px; }
  .big p { font-size: 1.12rem; }
</style>
