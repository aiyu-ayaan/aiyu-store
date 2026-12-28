import { defineConfig } from 'astro/config';
import svelte from '@astrojs/svelte';

const server = 'http://127.0.0.1:8090';

/** In development, does what the server does: every view is the one page. */
const views = {
  name: 'views',
  hooks: {
    'astro:server:setup': ({ server }) => {
      server.middlewares.use((request, _, next) => {
        if (/^\/(apps\/|library|my|update|get)/.test(request.url)) request.url = '/';
        next();
      });
    },
  },
};

/**
 * On NTFS a name such as `astro:toolbar:internal` opens the folder `astro` as if it were a file of that name, and the
 * bundler takes it for a package. These ids belong to Astro, so they never go to the disk.
 */
const astroIds = { name: 'astro-ids', resolveId: (id) => (id.startsWith('astro:') ? { id, external: true } : null) };

export default defineConfig({
  // One page with one Svelte app: downloads go on and icons travel while the view changes. The Rust server answers
  // /apps/<id> with this page and fills in its title and description.
  integrations: [svelte(), views],
  devToolbar: { enabled: false },
  vite: {
    optimizeDeps: { rolldownOptions: { plugins: [astroIds] } },
    server: { proxy: { '/api': server, '/media': server, '/files': server } },
  },
});
