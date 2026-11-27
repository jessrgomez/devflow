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

  it('refuses unknown environments, production, plain http to the internet, and the demo with an environment', () => {
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'staging' })).toThrow(/must be dev or uat/)
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'prod' })).toThrow(/production builds are not made yet/)
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'uat', DEVFLOW_ANDROID_API_URL: 'http://uat.example.com' })).toThrow(
      /must be https/,
    )
    expect(() => androidBuildSettings({ DEVFLOW_ENV: 'dev', DEVFLOW_DEMO: '1' })).toThrow(/can’t be used together/)
  })
})
