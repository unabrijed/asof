import pg from 'pg';

let pool;

export function databaseOptions(env) {
  const uri = env.WAITLIST_DATABASE_URL ||
    'postgresql://postgres.rmeotfndxtnfyvcqhsob@aws-1-eu-west-1.pooler.supabase.com:6543/postgres';
  const target = new URL(uri);
  const password = env.SUPABASE_DB_PASSWORD;
  if (!['postgres:', 'postgresql:'].includes(target.protocol) || !target.hostname ||
      !target.username || !password || password === '[YOUR-DATABASE-PASSWORD]') {
    throw new Error('Incomplete waitlist configuration');
  }
  return {
    host: target.hostname, port: Number(target.port || 5432),
    user: decodeURIComponent(target.username), password,
    database: decodeURIComponent(target.pathname.slice(1)) || 'postgres',
    ssl: { rejectUnauthorized: true, ca: env.WAITLIST_DB_CA?.replaceAll('\\n', '\n') },
    max: 2, connectionTimeoutMillis: 5000, idleTimeoutMillis: 10000,
    query_timeout: 7000, allowExitOnIdle: true
  };
}

function database() {
  if (!pool) {
    pool = new pg.Pool(databaseOptions(process.env));
    pool.on('error', () => console.error('Waitlist connection interrupted'));
  }
  return pool;
}

// Existing deployments can continue inserting just an email during the rollout.
// Backfill once, then let the database assign a permanent number for each new row.
export async function prepareWaitlist(db = database()) {
  await db.query(`
    DO $init$
    BEGIN
      PERFORM pg_advisory_xact_lock(1739042, 1);
      CREATE SCHEMA IF NOT EXISTS hardbound_private;
      REVOKE ALL ON SCHEMA hardbound_private FROM PUBLIC;
      CREATE TABLE IF NOT EXISTS hardbound_private.waitlist (
        email text PRIMARY KEY,
        joined_at timestamptz NOT NULL DEFAULT now()
      );
      ALTER TABLE hardbound_private.waitlist ENABLE ROW LEVEL SECURITY;
      REVOKE ALL ON TABLE hardbound_private.waitlist FROM PUBLIC;

      IF NOT EXISTS (
        SELECT FROM information_schema.columns
        WHERE table_schema = 'hardbound_private' AND table_name = 'waitlist'
          AND column_name = 'signup_number'
      ) THEN
        ALTER TABLE hardbound_private.waitlist ADD COLUMN signup_number bigint;
        WITH ordered AS (
          SELECT email, row_number() OVER (ORDER BY joined_at, email COLLATE "C") AS n
          FROM hardbound_private.waitlist
        )
        UPDATE hardbound_private.waitlist AS w SET signup_number = ordered.n
        FROM ordered WHERE w.email = ordered.email;
        ALTER TABLE hardbound_private.waitlist
          ALTER COLUMN signup_number SET NOT NULL,
          ADD UNIQUE (signup_number), ADD CHECK (signup_number > 0);

        -- Serialize just the allocation. Duplicates and rollbacks consume no numbers.
        CREATE FUNCTION hardbound_private.assign_waitlist_number() RETURNS trigger
        LANGUAGE plpgsql SET search_path = pg_catalog AS $assign$
        BEGIN
          PERFORM pg_advisory_xact_lock(1739042, 2);
          SELECT coalesce(max(signup_number), 0) + 1 INTO NEW.signup_number
            FROM hardbound_private.waitlist;
          RETURN NEW;
        END;
        $assign$;
        REVOKE ALL ON FUNCTION hardbound_private.assign_waitlist_number() FROM PUBLIC;
        CREATE TRIGGER assign_waitlist_number BEFORE INSERT ON hardbound_private.waitlist
          FOR EACH ROW EXECUTE FUNCTION hardbound_private.assign_waitlist_number();
      END IF;
    END
    $init$;`);
}

export async function subscribe(email, db = database()) {
  const insert = () => db.query(
    `INSERT INTO hardbound_private.waitlist (email) VALUES ($1)
     ON CONFLICT (email) DO NOTHING RETURNING signup_number`, [email]
  );
  let result;
  try {
    result = await insert();
  } catch (error) {
    if (!['42P01', '3F000', '42703'].includes(error.code)) throw error;
    await prepareWaitlist(db);
    result = await insert();
  }
  if (!result.rows.length) {
    // A separate statement sees a simultaneous signup after its insert commits.
    result = await db.query(
      'SELECT signup_number FROM hardbound_private.waitlist WHERE email = $1', [email]
    );
  }
  const position = Number(result.rows[0]?.signup_number);
  if (!Number.isSafeInteger(position) || position < 1) throw new Error('Missing waitlist number');
  return position;
}

function validEmail(value) {
  if (typeof value !== 'string' || value.length > 320) return null;
  const email = value.trim().toLowerCase();
  const [local, domain, extra] = email.split('@');
  if (!local || !domain || extra !== undefined || email.length > 254 || local.length > 64 ||
      !/^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+$/.test(local) ||
      local.startsWith('.') || local.endsWith('.') || local.includes('..')) return null;
  const labels = domain.split('.');
  if (labels.length < 2 || labels.some(label => !/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(label))) return null;
  return email;
}

export function waitlistHandler(save = subscribe) {
  return async (req, res) => {
    const reply = (status, position) => {
      res.writeHead(status, {
        'Content-Type': 'application/json',
        'Cache-Control': 'no-store',
        'X-Robots-Tag': 'noindex'
      });
      res.end(JSON.stringify({ ok: status === 200, position }));
    };
    if (req.method !== 'POST') {
      res.setHeader('Allow', 'POST');
      return reply(405);
    }
    if (req.headers['sec-fetch-site'] === 'cross-site') return reply(403);
    if (req.headers['content-type']?.split(';')[0].trim().toLowerCase() !== 'application/json') {
      return reply(415);
    }
    if (Number(req.headers['content-length']) > 1024) return reply(413);
    let data;
    try {
      // Vercel supplies parsed JSON. Plain Node requests expose a readable stream.
      data = req.body;
      if (data === undefined) {
        let body = '';
        req.setEncoding('utf8');
        for await (const part of req) {
          body += part;
          if (Buffer.byteLength(body) > 1024) return reply(413);
        }
        data = JSON.parse(body);
      }
    } catch {
      return reply(400);
    }
    if (data?.website) return reply(200);
    const email = validEmail(data?.email);
    if (!email) return reply(400);
    try {
      const position = await save(email);
      return reply(200, position);
    } catch (error) {
      // Keep personal data, credentials and provider error messages out of logs.
      console.error('Waitlist write failed', /^[A-Z0-9_]{3,32}$/.test(error?.code) ? error.code : 'unavailable');
      return reply(503);
    }
  };
}
