'use strict';
// Redis cache-aside. Redis is optional: any failure or timeout is logged and the primary source is used instead.
const PREFIX = 'pinotes:v1:';
const KEYS = { latestRelease: `${PREFIX}release:latest`, releaseList: `${PREFIX}release:list` };
const TTL = { latestRelease: 60, releaseList: 30 };

function redisFromEnv(env = process.env, log = console) {
  if (!env.REDIS_URL) return null;
  const Redis = require('ioredis');
  // rediss:// URLs use TLS. Short timeouts keep a slow or dead Redis from slowing requests.
  const client = new Redis(env.REDIS_URL, {
    connectTimeout: 1000, commandTimeout: 800, maxRetriesPerRequest: 1,
    retryStrategy: (times) => Math.min(times * 200, 5000),
  });
  client.on('error', (e) => log.warn('[cache] redis error:', e.message));
  return client;
}

function createCache(client, log = console) {
  async function attempt(label, fn) {
    if (!client) return undefined;
    try { return await fn(); } catch (e) { log.warn(`[cache] ${label} failed:`, e.message); return undefined; }
  }
  return {
    /** Returns { value, hit }. A loader that throws is never cached. */
    async cached(key, ttlSeconds, loader) {
      const raw = await attempt('get', () => client.get(key));
      if (typeof raw === 'string') {
        try { return { value: JSON.parse(raw), hit: true }; } catch { log.warn('[cache] bad entry', key); }
      }
      const value = await loader();
      await attempt('set', () => client.set(key, JSON.stringify(value), 'EX', ttlSeconds));
      return { value, hit: false };
    },
    async invalidate(...keys) {
      await attempt('del', () => client.del(...keys));
    },
    /** Fixed-window limit. Fails open (allows) when Redis is unavailable. */
    async allow(id, limit, windowSeconds) {
      const key = `${PREFIX}rate:${id}`;
      const n = await attempt('incr', () => client.incr(key));
      if (n === 1) await attempt('expire', () => client.expire(key, windowSeconds));
      return n === undefined || n <= limit;
    },
  };
}

module.exports = { createCache, redisFromEnv, KEYS, TTL, PREFIX };
