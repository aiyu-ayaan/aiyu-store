<script lang="ts">
  const paths = {
    grid: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
    shelf: 'M5 4v13M10 4v13M14.5 4.5 18 17M3 20.5h18',
    search: 'M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13ZM15.5 15.5 21 21',
    back: 'M10 5l-7 7 7 7M3.5 12H21',
    close: 'M6 6l12 12M18 6 6 18',
    out: 'M8 5h11v11M19 5 5 19',
  };
  let { name }: { name: keyof typeof paths } = $props();
</script>

<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d={paths[name]} /></svg>
