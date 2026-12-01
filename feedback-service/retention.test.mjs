import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DatabaseSync } from 'node:sqlite';
import { purgeExpired } from './retention.mjs';

test('deletes expired rows only, retains the exact cutoff, and can run again', async () => {
  const now = Date.UTC(2026, 10, 28);
  const cutoff = now - 30 * 86400000;
  const db = new DatabaseSync(':memory:');
  db.exec('CREATE TABLE reports (id INTEGER PRIMARY KEY, created INTEGER)');
  const insert = db.prepare('INSERT INTO reports(created) VALUES (?)');
  for (let i = 0; i < 203; i++) insert.run(cutoff - 1);
  insert.run(cutoff);
  insert.run(now);
  const binding = { prepare(sql) {
    return { bind(...args) { return { run: () => ({meta: db.prepare(sql).run(...args)}) }; } };
  } };
  assert.equal(await purgeExpired(binding, now), 203);
  assert.equal(await purgeExpired(binding, now), 0);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM reports').get().n, 2);
  db.close();
});
