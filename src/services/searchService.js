/*
 * Global search (the search box in the top bar).
 *   search(query, { signal, limit })  -> GET /api/search?q=&limit=
 *     { query, results: [{ type, id, key, title, subtitle, status, projectKey }], total, truncated }
 * type: task | bug | project | person | testCase | release. At most `limit` per type
 * (5 by default); `truncated` lists the types that had more.
 */
import { api } from './http.js'

export function search(query, { signal, limit = 5 } = {}) {
  return api.get(`/search?q=${encodeURIComponent(query)}&limit=${limit}`, { signal })
}
