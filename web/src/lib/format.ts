export const size = (bytes: number) => (bytes >= 1e9 ? `${(bytes / 1e9).toFixed(1)} GB` : `${Math.max(1, Math.round(bytes / 1e6))} MB`);

export const day = (iso: string) => new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' });

/** `smart-home` reads as "Smart home". */
export const category = (slug: string) => slug.charAt(0).toUpperCase() + slug.slice(1).replaceAll('-', ' ');

export const platformName: Record<string, string> = { android: 'Android', linux: 'Linux', windows: 'Windows' };

/** `Linux, Windows, Web` */
export const runsOn = (app: { web?: string | null; builds: { platform: string }[] }) =>
  [...new Set(app.builds.map((b) => platformName[b.platform])), ...(app.web ? ['Web'] : [])].join(', ');
