import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { test } from 'node:test';
import { PGlite } from '@electric-sql/pglite';
import { databaseOptions, prepareWaitlist, subscribe, waitlistHandler } from './lib/waitlist.js';

function request(save, body, headers = {}) {
  const req = { method: 'POST', headers: { 'content-type': 'application/json', ...headers }, body };
  const res = {
    writeHead(status, headers) { this.status = status; this.headers = headers; },
    end(json) { this.body = JSON.parse(json); }
  };
  return waitlistHandler(save)(req, res).then(() => {
    assert.equal(res.headers['Cache-Control'], 'no-store');
    return { status: res.status, body: res.body };
  });
}

test('bootstrap creates a private table and repeat signups keep a single email', async t => {
  const db = new PGlite();
  t.after(() => db.close());
  const signup = email => request(value => subscribe(value, db), { email });
  const first = await signup("  O'Hara+News@Example.org ");
  assert.deepEqual(first, { status: 200, body: { ok: true, position: 1 } });
  const again = await signup("o'hara+news@example.org");
  assert.deepEqual(again, first);
  const rows = await db.query('SELECT email, joined_at FROM asof_private.waitlist');
  assert.equal(rows.rows.length, 1);
  assert.equal(rows.rows[0].email, "o'hara+news@example.org");
  assert.ok(rows.rows[0].joined_at);
  const security = await db.query("SELECT relrowsecurity FROM pg_class WHERE oid = 'asof_private.waitlist'::regclass");
  assert.equal(security.rows[0].relrowsecurity, true);
});

test('existing signups keep their order, dates and numbers across upgrades and retries', async t => {
  const db = new PGlite();
  t.after(() => db.close());
  await db.exec(`
    CREATE SCHEMA asof_private;
    CREATE TABLE asof_private.waitlist (
      email text PRIMARY KEY, joined_at timestamptz NOT NULL DEFAULT now()
    );
    INSERT INTO asof_private.waitlist VALUES
      ('second@example.org', '2025-08-02T11:00:00Z'),
      ('third@example.org', '2025-08-02T11:00:00Z'),
      ('first@example.org', '2025-08-01T09:00:00Z');
  `);
  const signup = name => subscribe(name + '@example.org', db);
  assert.equal(await signup('third'), 3);
  await prepareWaitlist(db);
  assert.equal(await signup('first'), 1);
  assert.equal(await signup('second'), 2);
  const first = await db.query('SELECT joined_at FROM asof_private.waitlist WHERE signup_number = 1');
  assert.equal(first.rows[0].joined_at.toISOString(), '2025-08-01T09:00:00.000Z');
  // An older version can still submit a row with just the email.
  await db.query("INSERT INTO asof_private.waitlist (email) VALUES ('fourth@example.org')");
  const results = await Promise.all(['fifth', 'fifth', 'sixth', 'fourth', 'first'].map(signup));
  assert.deepEqual(results, [5, 5, 6, 4, 1]);
  await db.exec("BEGIN; INSERT INTO asof_private.waitlist (email) VALUES ('abort@example.org'); ROLLBACK");
  assert.equal(await signup('seventh'), 7);
  await db.exec('DELETE FROM asof_private.waitlist WHERE signup_number = 2');
  assert.equal(await signup('fourth'), 4);
  assert.equal(await signup('eighth'), 8);
});

test('a waitlist under an earlier schema name is adopted with its numbers', async t => {
  const db = new PGlite();
  t.after(() => db.close());
  assert.equal(await subscribe('first@example.org', db), 1);
  // Recreate what an earlier release left behind, including a trigger body naming its schema.
  await db.exec(`
    ALTER SCHEMA asof_private RENAME TO earlier_private;
    CREATE OR REPLACE FUNCTION earlier_private.assign_waitlist_number() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog AS $assign$
    BEGIN
      SELECT coalesce(max(signup_number), 0) + 1 INTO NEW.signup_number FROM earlier_private.waitlist;
      RETURN NEW;
    END;
    $assign$;
  `);
  assert.equal(await subscribe('second@example.org', db), 2);
  assert.equal(await subscribe('first@example.org', db), 1);
  const left = await db.query("SELECT to_regnamespace('earlier_private') AS schema");
  assert.equal(left.rows[0].schema, null);
});

test('bad mailboxes, oversized payloads, cross-site posts and bots never reach storage', async () => {
  let calls = 0;
  const save = () => calls++;
  for (const email of ['', null, {}, 'hello', 'a@localhost', 'a..b@example.org', 'a@-demo.org',
    'a b@example.org', 'a@b@example.org', 'a'.repeat(65) + '@example.org']) {
    assert.equal((await request(save, { email })).status, 400);
  }
  const valid = { email: 'test@example.org' };
  assert.equal((await request(save, valid, { 'content-length': '2048' })).status, 413);
  assert.equal((await request(save, valid, { 'sec-fetch-site': 'cross-site' })).status, 403);
  assert.equal((await request(save, valid, { 'content-type': 'text/plain' })).status, 415);
  assert.deepEqual(await request(save, { ...valid, website: 'bot' }), { status: 200, body: { ok: true } });
  assert.equal(calls, 0);
});

test('raw HTTP requests accept JSON only, without a read endpoint', async t => {
  const saved = [];
  const server = createServer(waitlistHandler(email => saved.push(email)));
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => server.close());
  const url = 'http://127.0.0.1:' + server.address().port + '/api/waitlist';
  const post = body => fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body });
  assert.equal((await fetch(url)).status, 405);
  assert.equal((await post('{')).status, 400);
  const result = await post('{"email":"New@Example.org"}');
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { ok: true, position: 1 });
  assert.deepEqual(saved, ['new@example.org']);
});

test('database errors return a retryable response without personal data', async t => {
  const logs = [];
  t.mock.method(console, 'error', (...args) => logs.push(args));
  const result = await request(() => { throw new Error('sensitive account data'); }, { email: 'a@example.org' });
  assert.deepEqual(result, { status: 503, body: { ok: false } });
  assert.doesNotMatch(JSON.stringify(logs), /sensitive|example.org/);
});

test('connection uses the transaction pooler, verifies TLS and accepts raw passwords', () => {
  assert.throws(() => databaseOptions({}));
  assert.throws(() => databaseOptions({ SUPABASE_DB_PASSWORD: '[YOUR-DATABASE-PASSWORD]' }));
  const password = '@:/% !?#';
  const options = databaseOptions({ SUPABASE_DB_PASSWORD: password });
  assert.equal(options.port, 6543);
  assert.match(options.host, /\.pooler\.supabase\.com$/);
  assert.equal(options.ssl.rejectUnauthorized, true);
  assert.equal(options.password, password);
});
