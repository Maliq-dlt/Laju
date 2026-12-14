import assert from "node:assert/strict";
import { decodeJwt } from "jose";
import postgres, { type TransactionSql } from "postgres";
import { localStack } from "./local.ts";
import { ownerTransactions } from "../functions/_shared/owner.ts";

Deno.test("R0.5–6 • Supabase Auth, PostgreSQL and PostgREST", async (t) => {
  await using stack = await localStack();
  const { admin, sign, issuer, rest } = stack;
  const now = Math.floor(Date.now() / 1000);
  const operator = await sign({
    role: "service_role",
    aud: "authenticated",
    iss: issuer,
    iat: now,
    exp: now + 180,
  });
  async function auth(path: string, body: object, token?: string, method = "POST") {
    const res = await fetch(issuer + path, {
      method,
      headers: {
        "Content-Type": "application/json",
        ...(token && { Authorization: "Bearer " + token }),
      },
      body: JSON.stringify(body),
      redirect: "error",
      signal: AbortSignal.timeout(5000),
    });
    const doc = res.status === 204 ? {} : await res.json();
    if (!res.ok) throw Error(`${path} ${res.status} ${doc.error_code ?? ""}`);
    return doc;
  }
  function credentials() {
    return { email: crypto.randomUUID() + "@example.com", password: crypto.randomUUID() };
  }
  await t.step("ST01 • closed signup", async () => {
    await assert.rejects(auth("/signup", credentials()), /signup_disabled/);
    assert.equal((await admin`select id from auth.users`).length, 0);
  });
  async function login() {
    const user = credentials();
    const { id } = await auth("/admin/users", {
      ...user,
      email_confirm: true,
      role: "authenticated",
    }, operator);
    const { access_token } = await auth("/token?grant_type=password", user);
    assert.equal(decodeJwt(access_token).sub, id);
    return { user, id, token: access_token as string, bearer: "Bearer " + access_token };
  }
  const a = await login(), b = await login();
  const password = crypto.randomUUID();
  const migration = await Deno.readTextFile(
    new URL("../migrations/20261214000000_accounts.sql", import.meta.url),
  );
  await t.step("ST14 • refuse an unsafe runtime before creating the schema", async () => {
    await admin.unsafe(`create role laju_runtime login noinherit password '${password}'`);
    await admin`grant authenticated to laju_runtime`;
    await assert.rejects(admin.unsafe(migration), /dedicated unprivileged/);
    await admin`rollback`;
    const [row] = await admin`select to_regnamespace('laju_private') is null as absent`;
    assert.equal(row.absent, true);
    await admin`revoke authenticated from laju_runtime`;
  });
  await admin.unsafe(migration);
  await admin`insert into laju_private.accounts(owner_id) values (${a.id}), (${b.id})`;

  // A write target confined to this disposable database, never shipped to the app.
  await admin`create table laju_private.probe (owner_id uuid not null references laju_private.accounts, n int not null)`;
  await admin`alter table laju_private.probe enable row level security`;
  await admin`alter table laju_private.probe force row level security`;
  await admin`create policy own_probe on laju_private.probe to laju_runtime
    using (owner_id = laju_private.owner_id()) with check (owner_id = laju_private.owner_id())`;
  await admin`grant select,insert on laju_private.probe to laju_runtime`;
  const sql = postgres({ ...stack.options, user: "laju_runtime", password });
  await using _close = { [Symbol.asyncDispose]: () => sql.end({ timeout: 1 }) };
  const scope = ownerTransactions(sql, issuer);
  const read = (tx: TransactionSql) =>
    tx`select owner_id,pg_backend_pid() as pid from laju_private.accounts`;
  let [{ pid }] = await sql`select pg_backend_pid() as pid`;
  const empty = async () => {
    const [row] = await sql`select pg_backend_pid() as pid, laju_private.owner_id() as owner,
      (select count(*)::int from laju_private.accounts) as total`;
    assert.deepEqual(row, { pid, owner: null, total: 0 });
  };

  await t.step("ST14 • an admin connection cannot be used for account operations", async () => {
    await assert.rejects(
      ownerTransactions(admin, issuer)(a.bearer, read),
      /Unprivileged runtime required/,
    );
    assert.throws(() => ownerTransactions(sql, "http://example.org"), /Invalid Auth issuer/);
  });

  await t.step("U03 ST12–13 • A → B → no context on one pooled connection", async () => {
    for (const u of [a, b]) {
      const rows = await scope(u.bearer, read);
      assert.equal(rows.length, 1);
      assert.deepEqual(rows[0], { owner_id: u.id, pid });
    }
    await empty();
  });
  await t.step("ST09 • cross-owner writes denied and rollback leaves no state", async () => {
    await scope(a.bearer, (tx) => tx`insert into laju_private.probe values(${a.id},1)`);
    await assert.rejects(
      scope(b.bearer, async (tx) => {
        assert.equal((await tx`select * from laju_private.probe`).length, 0);
        await tx`insert into laju_private.probe values(${b.id},2)`;
        await tx`insert into laju_private.probe values(${a.id},3)`;
      }),
      { code: "42501" },
    );
    await empty();
    const rows = await admin`select * from laju_private.probe`;
    assert.equal(rows.length, 1);
    assert.deepEqual(rows[0], { owner_id: a.id, n: 1 });
  });
  await t.step("ST12–13 • malformed context, timeout, then reconnect", async () => {
    await assert.rejects(
      sql.begin(async (tx) => {
        await tx`select set_config('laju.owner_id','invalid',true)`;
        await read(tx);
      }),
      { code: "22P02" },
    );
    await assert.rejects(
      scope(b.bearer, async (tx) => {
        const [limits] =
          await tx`select current_setting('statement_timeout') as statement, current_setting('lock_timeout') as lock`;
        assert.deepEqual(limits, { statement: "5s", lock: "2s" });
        await tx`insert into laju_private.probe values(${b.id},4)`;
        await tx`set local statement_timeout = '40ms'`;
        await tx`select pg_sleep(0.3)`;
      }),
      { code: "57014" },
    );
    await empty();
    assert.equal((await admin`select * from laju_private.probe where owner_id=${b.id}`).length, 0);
    // Terminate only the connection of this test's runtime in the disposable DB.
    const stopped = await admin`select pg_terminate_backend(pid,2000) as ok from pg_stat_activity
      where pid=${pid} and usename='laju_runtime' and datname=current_database()`;
    assert.equal(stopped[0]?.ok, true);
    const [fresh] = await scope(b.bearer, read);
    assert.notEqual(fresh.pid, pid);
    assert.equal(fresh.owner_id, b.id);
    pid = fresh.pid;
    await empty();
  });
  await t.step("ST14 • no elevation, no direct Auth or Data API access", async () => {
    const [row] = await sql`select current_user as name,
      rolsuper or rolbypassrls or rolcreaterole or rolcreatedb or rolreplication as privileged,
      exists(select from pg_auth_members where member = r.oid) as memberships
      from pg_roles r where rolname=current_user`;
    assert.deepEqual(row, { name: "laju_runtime", privileged: false, memberships: false });
    await assert.rejects(sql`select created_at from laju_private.accounts`, { code: "42501" });
    await assert.rejects(sql`select id from auth.sessions`, { code: "42501" });
    await assert.rejects(sql`update laju_private.accounts set status='ACTIVE'`, { code: "42501" });
    await assert.rejects(sql`delete from laju_private.accounts`, { code: "42501" });
    await assert.rejects(sql`create table laju_private.forbidden(x int)`, { code: "42501" });
    for (
      const [role, headers] of [["anon", {}], ["authenticated", {
        Authorization: a.bearer,
      }]] as const
    ) {
      const [priv] =
        await admin`select has_schema_privilege(${role},'laju_private','USAGE') as usage,
        has_function_privilege(${role},'laju_private.owner_id()','EXECUTE') as execute`;
      assert.deepEqual(priv, { usage: false, execute: false });
      const normal = await fetch(rest + "/accounts", { headers });
      assert.equal((await normal.json()).code, "PGRST205");
      assert.equal(normal.status, 404);
      const res = await fetch(rest + "/accounts", {
        headers: { ...headers, "Accept-Profile": "laju_private" },
      });
      const body = await res.json();
      assert.equal(res.status, 406);
      assert.equal(body.code, "PGRST106");
    }
  });
  await t.step(
    "ST04–05 • reject invalid signatures, claims, roles and credentials before business SQL",
    async () => {
      const claims = decodeJwt(a.token);
      const tokens = [null, a.token, a.bearer.slice(0, -8) + "AAAAAAAA", "Bearer " + operator];
      for (
        const patch of [
          { aud: "anon" },
          { iss: "https://example.invalid" },
          { exp: now - 1 },
          { iat: now + 120 },
          { nbf: now + 120 },
          { session_id: crypto.randomUUID() },
          { is_anonymous: true },
          { is_anonymous: undefined },
          { is_anonymous: "false" },
          { role: "" },
          { role: "anon" },
          { role: "service_role" },
          { sub: [a.id] },
          { sub: "invalid" },
          { session_id: undefined },
          { aal: "bad" },
        ]
      ) {
        tokens.push("Bearer " + await sign({ ...claims, ...patch }));
      }
      for (const value of tokens) {
        await assert.rejects(
          scope(value, () => assert.fail("Business callback ran")),
          /Unauthorized/,
        );
      }
    },
  );
  await t.step(
    "ST06 • sign-out invalidates a still-signed token, inactive account denied",
    async () => {
      await auth("/logout", {}, a.token);
      await assert.rejects(scope(a.bearer, read), /Unauthorized/);
      await admin`update laju_private.accounts set status='DELETING' where owner_id=${b.id}`;
      await assert.rejects(scope(b.bearer, read), /Inactive/);
      await empty();
    },
  );
  await t.step("ST03 U54 • private recovery without SMTP, single-use token", async () => {
    const request = { email: a.user.email, type: "recovery" };
    await assert.rejects(auth("/admin/generate_link", request, b.token), /not_admin/);
    const link = await auth("/admin/generate_link", request, operator);
    const proof = { type: "recovery", token_hash: link.hashed_token };
    const session = await auth("/verify", proof);
    assert.equal(session.user.id, a.id);
    await assert.rejects(auth("/verify", proof), /otp_expired/);
    const replacement = crypto.randomUUID();
    await auth("/user", { password: replacement }, session.access_token, "PUT");
    await auth("/logout", {}, session.access_token);
    await assert.rejects(auth("/token?grant_type=password", a.user), /invalid_credentials/);
    const recovered = await auth("/token?grant_type=password", {
      email: a.user.email,
      password: replacement,
    });
    const [account] = await scope("Bearer " + recovered.access_token, read);
    assert.equal(account.owner_id, a.id);
    await empty();
  });
});
