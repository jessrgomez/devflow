import { describe, expect, it } from 'vitest'
import { checkServerUrl } from './serverUrl.js'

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
