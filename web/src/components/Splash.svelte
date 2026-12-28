<script lang="ts">
  import Logo from './Logo.svelte';

  let { onbuilt }: { onbuilt: () => void } = $props();

  /** The nudge is the last part. */
  function ended(event: AnimationEvent) {
    if (event.animationName.endsWith('nudge')) onbuilt();
  }
</script>

<!-- The arrow rises, the app pops into place under it and nudges it up. The times are those of splash_mark.xml in the Android app. -->
<div class="splash" role="status" aria-label="Aiyu Store is starting" onanimationend={ended}>
  <div class="mark"><Logo /></div>
</div>

<style>
  .splash { position: fixed; inset: 0; z-index: 10; display: grid; place-items: center; background: var(--page); }
  .mark { width: 8rem; view-transition-name: logo; }
  .mark :global(path) { transform-box: view-box; transform-origin: 128px 220px; }
  .mark :global(.arrow) { animation: arrow-rise 380ms cubic-bezier(0.2, 0, 0, 1) backwards, nudge 360ms 400ms ease-in-out; }
  .mark :global(.tile) { animation: tile-pop 320ms 320ms cubic-bezier(0.34, 1.56, 0.64, 1) backwards; }
  @keyframes arrow-rise { from { opacity: 0; transform: translateY(70px) scaleY(0.6); } 32% { opacity: 1; } }
  @keyframes nudge { 36% { transform: translateY(-24px); } }
  @keyframes tile-pop { from { transform: scale(0); } }
</style>
