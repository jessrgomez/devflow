/*
 * Which DevFlow environment this build is for (docs/environments/environment-architecture.md). Set
 * at build time by vite.config.js from DEVFLOW_ENV, never at run time:
 *
 *   ''     web builds (they always use the server that serves them) and the local Android build
 *          (npm run android:sync): no label, no server check
 *   'dev'  the "DevFlow DEV" app (npm run android:dev)
 *   'uat'  the "DevFlow UAT" app (npm run android:uat, and its release candidate)
 *   'prod' the production app "DevFlow" (npm run android:release): no label, but the server check
 *          (it only talks to a server that says it is production)
 *
 * The DevFlow Demo is IS_DEMO (src/demo/demoMode.js), not one of these. The label is information
 * only: what keeps environments apart is each one's own server, database and app ID, and the
 * server check in serverIdentity.js.
 */

const ENVIRONMENTS = {
  '': { label: '', appName: 'DevFlow' },
  dev: { label: 'DEV', appName: 'DevFlow DEV' },
  uat: { label: 'UAT', appName: 'DevFlow UAT' },
  prod: { label: '', appName: 'DevFlow' },
}

/**
 * The environment's name, label and app name, with the build's version. An unknown name (a build
 * made some other way) throws: no guessing which server is meant.
 */
export function environmentInfo(name, { version = '', commit = '' } = {}) {
  const key = name ?? ''
  if (!Object.hasOwn(ENVIRONMENTS, key)) throw new Error(`Unknown DevFlow environment: ${key}`)
  return { name: key, ...ENVIRONMENTS[key], version, commit }
}

export const ENVIRONMENT = environmentInfo(import.meta.env.VITE_APP_ENV, {
  version: import.meta.env.VITE_APP_VERSION ?? '',
  commit: import.meta.env.VITE_BUILD_COMMIT ?? '',
})
