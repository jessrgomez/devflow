/*
 * DevFlow Demo (the "DevFlow Demo" APK, `npm run android:demo`): the app with mock data and no
 * server. Set at build time (`vite build --mode demo`, .env.demo), so in every other build IS_DEMO is
 * the constant false and the demo code (src/demo/) isn't in the bundle at all.
 */
export const IS_DEMO = import.meta.env.VITE_APP_MODE === 'demo'

/** The demo's sign-in. Only the demo build knows it; it never reaches a server. */
export const DEMO_EMAIL = 'demo@devflow.test'
export const DEMO_PASSWORD = 'Demo123!'

const TEMPORARY = 'Changes are temporary and are not saved to the server.'

export const DEMO_MESSAGES = {
  banner: `Demo Mode — ${TEMPORARY}`,
  /** Next to a "Demo Mode" badge or heading. */
  temporary: TEMPORARY,
  reset: 'Demo data has been restored.',
}
