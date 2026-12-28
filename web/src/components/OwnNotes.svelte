<script lang="ts">
  import { appPage } from '../lib/api.ts';
  import { SELF } from '../lib/store.svelte.ts';

  /** What a version of the store itself brings. */
  let { version }: { version: string } = $props();
  const page = appPage(SELF);
  const notes = $derived.by(() => {
    const wanted = version; // Read here: inside `then` a change of it would go unnoticed.
    return page.then(({ releases }) => releases.find((release) => release.version === wanted)?.notes_html);
  });
</script>

{#await notes}
  <p class="soft">Loading the notes</p>
{:then text}
  <!-- eslint-disable-next-line svelte/no-at-html-tags -- cleaned by the server -->
  {#if text}<div class="prose">{@html text}</div>{:else}<p class="soft">No notes for this version.</p>{/if}
{:catch}
  <p class="soft">The notes did not load.</p>
{/await}
