export const size = (bytes: number) => (bytes >= 1e9 ? `${(bytes / 1e9).toFixed(1)} GB` : bytes >= 1e6 ? `${Math.round(bytes / 1e6)} MB` : `${Math.max(1, Math.round(bytes / 1e3))} kB`);

export const day = (iso: string) => new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' });

/** `smart-home` reads as "Smart home". */
export const category = (slug: string) => slug.charAt(0).toUpperCase() + slug.slice(1).replaceAll('-', ' ');

export const platformName: Record<string, string> = { android: 'Android', linux: 'Linux', windows: 'Windows', chrome: 'Chrome' };

/** `Linux, Windows, Web` */
export const runsOn = (app: { web?: string | null; builds: { platform: string }[] }) =>
  [...new Set(app.builds.map((b) => platformName[b.platform])), ...(app.web ? ['Web'] : [])].join(', ');

/** People know the version of Android, not its API level. */
export const ANDROID_VERSION: Record<number, string> = { 23: '6', 24: '7', 25: '7.1', 26: '8', 27: '8.1', 28: '9', 29: '10', 30: '11', 31: '12', 32: '12L', 33: '13', 34: '14', 35: '15', 36: '16', 37: '17' };

const PROCESSOR: Record<string, string> = { universal: 'Every processor', x86_64: '64-bit Intel and AMD', aarch64: '64-bit ARM', 'arm64-v8a': '64-bit ARM', 'armeabi-v7a': '32-bit ARM' };
export const processor = (arch: string) => PROCESSOR[arch] ?? arch;
