const THIRTY_DAYS = 30 * 24 * 60 * 60 * 1000;
const BATCH = 200;

// Kept outside the read-only Pages handler. Only a scheduled Worker receives this capability.
export async function purgeExpired(db, now = Date.now()) {
  if (!Number.isFinite(now) || now <= THIRTY_DAYS) throw new Error('Invalid retention clock');
  let deleted = 0;
  for (let batch = 0; batch < 20; batch++) {
    const result = await db.prepare(
      'DELETE FROM reports WHERE id IN (SELECT id FROM reports WHERE created < ? ORDER BY created LIMIT ?)'
    ).bind(now - THIRTY_DAYS, BATCH).run();
    const count = result.meta.changes;
    deleted += count;
    if (count < BATCH) break;
  }
  return deleted;
}

export default {
  async scheduled(event, env, ctx) {
    ctx.waitUntil(purgeExpired(env.FEEDBACK_DB, event.scheduledTime));
  }
};
