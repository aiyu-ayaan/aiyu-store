<script lang="ts">
  import { onMount } from 'svelte';
  import { Spring } from 'svelte/motion';
  import type { App } from '../lib/api.ts';
  import { link, stillness } from '../lib/router.svelte.ts';
  import { store } from '../lib/store.svelte.ts';
  import AppIcon from './AppIcon.svelte';

  let { apps }: { apps: App[] } = $props();
  let row: HTMLElement;
  let current = $state<number | null>(null);
  let tour: ReturnType<typeof setInterval> | undefined;

  /** How far each icon is raised, 0 to 1. The neighbours follow, so the dock moves like a wave. */
  // svelte-ignore state_referenced_locally
  const lift = new Spring(apps.map(() => 0), { stiffness: 0.16, damping: 0.52 });
  const GROW = 0.55;
  // Grown icons push the others aside instead of covering them. In icon widths.
  const shifts = $derived.by(() => {
    const total = lift.current.reduce((a, b) => a + b, 0);
    let before = 0;
    return lift.current.map((l) => {
      const shift = (before + l / 2 - total / 2) * GROW;
      before += l;
      return shift;
    });
  });

  function raise(at: number | null) {
    const near = at === null ? null : Math.round(at);
    current = near !== null && apps[near] ? near : null;
    store.spotlight = current === null ? null : apps[current].color;
    void lift.set(apps.map((_, i) => (at === null ? 0 : Math.max(0, Math.cos((Math.min(Math.abs(i - at), 2.2) / 2.2) * (Math.PI / 2))))), { instant: stillness() });
  }

  function follow(event: PointerEvent) {
    if (event.pointerType === 'touch') return;
    clearInterval(tour);
    const box = row.getBoundingClientRect();
    raise(((event.clientX - box.left) / box.width) * apps.length - 0.5);
  }

  function rest() {
    clearInterval(tour);
    raise(null);
  }

  onMount(() => {
    // Introduces every app once, then rests.
    if (!stillness()) {
      let next = 0;
      tour = setInterval(() => (next < apps.length ? raise(next++) : rest()), 1500);
    }
    return () => {
      clearInterval(tour);
      store.spotlight = null;
    };
  });
</script>

<!-- svelte-ignore a11y_no_static_element_interactions (the pointer only decorates; the links work without it) -->
<div class="dock" style:--n={apps.length} onpointermove={follow} onpointerleave={rest}>
  <div class="row" bind:this={row}>
    {#each apps as app, i (app.id)}
      <a
        href={`/apps/${app.id}`}
        aria-label={app.name}
        onclick={(event) => link(event, 'dock')}
        onfocus={() => (clearInterval(tour), raise(i))}
        onblur={rest}
        style:--i={i}
        style:transform={`translateX(${shifts[i] * 100}%) scale(${1 + lift.current[i] * GROW})`}
      ><AppIcon {app} size="100%" place="dock" /></a>
    {/each}
  </div>
  <p class="says" aria-hidden="true">
    {#if current !== null}{#key current}<span><b>{apps[current].name}</b> {apps[current].tagline}</span>{/key}{/if}
  </p>
</div>

<style>
  .dock { --slot: min(6.2rem, calc((100vw - 2rem) / (var(--n) + 1.7) / 1.12)); padding-top: calc(var(--slot) * 0.6); touch-action: pan-y; }
  .row { display: flex; width: fit-content; margin-inline: auto; }
  a { width: calc(var(--slot) * 1.12); padding-inline: calc(var(--slot) * 0.06); transform-origin: bottom center; border-radius: 23%; animation: drop 0.9s calc(0.15s + var(--i) * 60ms) var(--spring) backwards; }
  .says { display: grid; min-height: 3.2rem; margin: 1.1rem auto 0; max-width: none; text-align: center; color: var(--soft); }
  .says span { animation: rise 0.45s var(--arrive); }
  .says b { color: var(--ink); font-weight: 680; margin-right: 0.35rem; }
  @keyframes drop { from { opacity: 0; translate: 0 -5rem; } }
</style>
