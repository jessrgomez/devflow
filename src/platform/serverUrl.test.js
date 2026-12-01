import { describe, expect, it } from 'vitest'
import { androidBuildSettings, checkServerUrl } from './serverUrl.js'

describe('server addresses built into the Android app', () => {
  it('accepts https, and plain http for development addresses only', () => {
    expect(checkServerUrl('X', 'https://devflow.example.com/')).toBe('https://devflow.example.com')
    expect(checkServerUrl('X', ' http://10.0.2.2:8080 ')).toBe('http://10.0.2.2:8080')
    expect(checkServerUrl('X', 'http://192.168.1.20:8080')).toBe('http://192.168.1.20:8080')
    expect(checkServerUrl('X', 'http://localhost:8080')).toBe('http://localhost:8080')
  })

  it('refuses plain http elsewhere, other schemes, paths and nonsense', () => {
    expect(() => checkServerUrl('X', 'http://devflow.example.com')).toThrow(/must be https/)
    expect(() => checkServerUrl('X', 'http://172.32.0.1')).toThrow(/must be https/)
    expect(() => checkServerUrl('X', 'ftp://10.0.2.2')).toThrow(/must be https/)
    expect(() => checkServerUrl('X', 'https://devflow.example.com/api')).toThrow(/just the server/)
    expect(() => checkServerUrl('X', 'https://user:pw@devflow.example.com')).toThrow(/just the server/)
    expect(() => checkServerUrl('X', 'not a url')).toThrow(/valid address/)
  })
})

describe('Android builds by environment', () => {
  it('the local build is as before: its own folder, the emulator’s view of this computer by default', () => {
    expect(androidBuildSettings({})).toEqual({ environment: '', webDir: 'dist-android', apiUrl: 'http://10.0.2.2:8080' })
  })

  it('DEV and UAT build into their own folders', () => {
    expect(androidBuildSettings({ DEVFLOW_ENV: 'dev' })).toEqual({
      environment: 'dev',
      webDir: 'dist-android-dev',
      apiUrl: 'http://10.0.2.2:8080',
    })
    expect(androidBuildSettings({ DEVFLOW_ENV: 'uat', DEVFLOW_ANDROID_API_URL: 'http://192.168.1.20:8081/' })).toEqual({
      environment: 'uat',
      webDir: 'dist-android-uat',
      apiUrl: 'http://192.168.1.20:8081',
    })
  })

  it('the UAT app never falls back to another server', () => {
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'uat' })).toThrow(/needs DEVFLOW_ANDROID_API_URL/)
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'uat', DEVFLOW_ANDROID_API_URL: '  ' })).toThrow(/needs/)
  })

  it('the production app: its own folder, a public https:// server it must be given', () => {
    expect(androidBuildSettings({ DEVFLOW_ENV: 'prod', DEVFLOW_ANDROID_API_URL: 'https://devflow.example.com/' })).toEqual({
      environment: 'prod',
      webDir: 'dist-android-prod',
      apiUrl: 'https://devflow.example.com',
    })
    for (const url of ['https://api.devflow.co.uk:8443', 'https://203.0.113.10', 'https://devflow.invalid']) {
      expect(androidBuildSettings({ DEVFLOW_ENV: 'prod', DEVFLOW_ANDROID_API_URL: url }).apiUrl).toBe(url)
    }
  })

  it('the production app never gets a default, a development address, plain http or a dev server', () => {
    const prod = (url, more = {}) => () => androidBuildSettings({ DEVFLOW_ENV: 'prod', DEVFLOW_ANDROID_API_URL: url, ...more })
    expect(prod('')).toThrow(/production app needs DEVFLOW_ANDROID_API_URL/)
    for (const url of ['http://10.0.2.2:8080', 'https://10.0.2.2', 'https://192.168.1.20', 'https://localhost', 'https://127.0.0.1:8443']) {
      expect(prod(url)).toThrow(/public https:\/\/ address/)
    }
    for (const url of [
      'https://[::1]', 'https://[fd00::1]', 'https://[::ffff:127.0.0.1]', 'https://0.0.0.0', 'https://169.254.10.1',
      'https://100.64.0.1', 'https://172.20.0.5', 'https://localhost.', 'https://api.localhost', 'https://devflow',
      'https://devflow.local', 'https://host.docker.internal', 'https://devflow.lan', 'https://devflow.home.arpa',
      'https://224.0.0.1', 'https://devflow.test',
    ]) {
      expect(prod(url), url).toThrow(/public https:\/\/ address/)
    }
    expect(prod('http://devflow.example.com')).toThrow(/must be https/)
    expect(prod('https://devflow.example.com', { DEVFLOW_APP_URL: 'http://10.0.2.2:5173' })).toThrow(/unset DEVFLOW_APP_URL/)
    expect(prod('https://devflow.example.com', { DEVFLOW_DEMO: '1' })).toThrow(/can’t be used together/)
  })

  it('refuses unknown environments, plain http to the internet, and the demo with an environment', () => {
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'staging' })).toThrow(/must be dev, uat or prod/)
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'production' })).toThrow(/must be dev, uat or prod/)
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'uat', DEVFLOW_ANDROID_API_URL: 'http://uat.example.com' })).toThrow(
      /must be https/,
    )
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'dev', DEVFLOW_DEMO: '1' })).toThrow(/can’t be used together/)
  })
})
