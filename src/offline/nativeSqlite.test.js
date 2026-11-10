import { beforeEach, describe, expect, it, vi } from 'vitest'

// A stand-in for @capacitor-community/sqlite: records the calls nativeSqlite.js makes.
const plugin = vi.hoisted(() => ({ state: null }))

vi.mock('@capacitor-community/sqlite', () => {
  const calls = () => plugin.state.calls
  class SQLiteConnection {
    async isSecretStored() { return { result: plugin.state.secretStored } }
    async setEncryptionSecret(passphrase) { calls().push(['setEncryptionSecret', passphrase]); plugin.state.secretStored = true }
    async checkConnectionsConsistency() { calls().push(['checkConnectionsConsistency']); return { result: plugin.state.consistent } }
    async isConnection(name) { return { result: plugin.state.known.has(name) } }
    async retrieveConnection(name) { calls().push(['retrieveConnection', name]); return plugin.state.connection }
    async createConnection(name, encrypted, mode) {
      calls().push(['createConnection', name, encrypted, mode])
      plugin.state.known.add(name)
      return plugin.state.connection
    }
    async closeConnection(name) { calls().push(['closeConnection', name]) }
    async isDatabaseEncrypted() { return { result: true } }
  }
  const CapacitorSQLite = {
    getDatabaseList: async () => ({ values: plugin.state.files }),
    rollbackTransaction: async (options) => { calls().push(['rollbackTransaction', options.database]) },
  }
  return { SQLiteConnection, CapacitorSQLite }
})

function connection({ open = false, isDBOpen } = {}) {
  let isOpen = open
  return {
    isDBOpen: isDBOpen ?? (async () => ({ result: isOpen })),
    open: async () => { plugin.state.calls.push(['open']); isOpen = true },
    query: async () => ({ values: [{ user_version: 1 }] }),
    run: async (sql, values, transaction) => { plugin.state.calls.push(['run', transaction]); return { changes: { changes: 2, lastId: 7 } } },
    execute: async (sql, transaction) => { plugin.state.calls.push(['execute', transaction]); return { changes: { changes: 0 } } },
  }
}

async function load() {
  vi.resetModules()
  return import('./nativeSqlite.js')
}

beforeEach(() => {
  plugin.state = { calls: [], secretStored: false, consistent: true, known: new Set(), files: [], connection: connection() }
})

describe('Android database driver (plugin calls)', () => {
  it('makes a random passphrase the first time only, and opens an encrypted database', async () => {
    const { openNativeSqlite } = await load()
    await openNativeSqlite()
    const [[, passphrase]] = plugin.state.calls.filter(([call]) => call === 'setEncryptionSecret')
    expect(passphrase).toMatch(/^[0-9a-f]{64}$/)
    expect(plugin.state.calls).toContainEqual(['createConnection', 'devflow', true, 'secret'])
    expect(plugin.state.calls).toContainEqual(['open'])

    const again = await load()
    plugin.state.calls = []
    await again.openNativeSqlite()
    expect(plugin.state.calls.some(([call]) => call === 'setEncryptionSecret')).toBe(false) // already stored
  })

  it('a new page first undoes transactions left open by the page before, in every database', async () => {
    plugin.state.secretStored = true
    plugin.state.files = ['devflowSQLite.db', 'devflow_selftestSQLite.db']
    const { openNativeSqlite } = await load()
    await openNativeSqlite()
    expect(plugin.state.calls.filter(([call]) => call === 'rollbackTransaction')).toEqual([
      ['rollbackTransaction', 'devflow'], ['rollbackTransaction', 'devflow_selftest'],
    ])
    const order = plugin.state.calls.map(([call]) => call)
    expect(order.lastIndexOf('rollbackTransaction')).toBeLessThan(order.indexOf('checkConnectionsConsistency'))
    expect(order).toContain('createConnection')
  })

  it('later opens on the same page reuse its connection and never undo its own transactions', async () => {
    plugin.state.secretStored = true
    plugin.state.files = ['devflowSQLite.db']
    const { openNativeSqlite } = await load()
    await openNativeSqlite()
    plugin.state.calls = []
    await openNativeSqlite()
    const order = plugin.state.calls.map(([call]) => call)
    expect(order).toContain('retrieveConnection')
    expect(order).not.toContain('rollbackTransaction')
    expect(order).not.toContain('createConnection')
    expect(order).not.toContain('open')
  })

  it('makes a new connection when the plugin\'s connections were out of step', async () => {
    plugin.state.secretStored = true
    plugin.state.known.add('devflow')
    plugin.state.consistent = false
    const { openNativeSqlite } = await load()
    await openNativeSqlite()
    expect(plugin.state.calls.map(([call]) => call)).toContain('createConnection')
  })

  it('answers in the shapes database.js expects; statements never start their own transaction', async () => {
    plugin.state.secretStored = true
    const { openNativeSqlite } = await load()
    const driver = await openNativeSqlite()
    expect(await driver.query('PRAGMA user_version', [])).toEqual([{ user_version: 1 }])
    expect(await driver.run('DELETE FROM tasks', [])).toEqual({ changes: 2 })
    await driver.execute('CREATE TABLE x (id TEXT)')
    expect(plugin.state.calls.filter(([call]) => call === 'run' || call === 'execute')).toEqual([['run', false], ['execute', false]])
  })

  it('reports a vanished connection as closed (so it gets reopened) instead of failing', async () => {
    plugin.state.secretStored = true
    let gone = false
    plugin.state.connection = connection({
      isDBOpen: async () => {
        if (gone) throw new Error('No available connection')
        return { result: true }
      },
    })
    const { openNativeSqlite } = await load()
    const driver = await openNativeSqlite()
    expect(await driver.isOpen()).toBe(true)
    gone = true // the native side lost it
    expect(await driver.isOpen()).toBe(false)
  })
})
