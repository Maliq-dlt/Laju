import { exportJWK, generateKeyPair, SignJWT } from "jose";
import postgres from "postgres";
import { setTimeout as delay } from "node:timers/promises";

// Only the local daemon. Ignore remote contexts, linked projects and inherited PG settings.
const host = Deno.build.os === "windows"
  ? "npipe:////./pipe/docker_engine"
  : "unix:///var/run/docker.sock";
const images = {
  db: "postgres@sha256:69bacad2d537e24ac7f3e54cf875c3f0c2e8a985a40db3f63d27ab777748cd67",
  auth: "supabase/gotrue@sha256:ba8c0c82c574756c835c696df2a2c698020cc408a42034013d3712e34de7964d",
  rest:
    "postgrest/postgrest@sha256:c7cd7e265a85b05248abf53f4473fcec7e327c282d0bd0cf60f1551996d09fcf",
};

async function docker(args: string[], env: Record<string, string> = {}) {
  const result = await new Deno.Command("docker", {
    args: ["--host", host, ...args],
    env,
  }).output();
  if (!result.success) throw Error(`docker ${args[0]} failed (${result.code})`);
  return new TextDecoder().decode(result.stdout).trim();
}

async function ready(check: () => Promise<boolean>) {
  for (let i = 0; i < 80; i++) {
    if (await check().catch(() => false)) return;
    await delay(250);
  }
  throw Error("Local service did not become ready");
}

export async function localStack() {
  const resources = new AsyncDisposableStack();
  async function start(image: string, args: string[], env: Record<string, string>) {
    const id = await docker([
      "run",
      "--pull=never",
      "--rm",
      "-d",
      "--log-driver=none",
      ...args,
      ...Object.keys(env).flatMap((key) => ["-e", key]),
      image,
    ], env);
    if (!/^[a-f0-9]{64}$/.test(id)) throw Error("Unexpected container ID");
    resources.defer(async () => {
      await docker(["stop", "-t", "3", id]);
    });
    return id;
  }

  try {
    const bridge = await docker(["network", "create", "laju-" + crypto.randomUUID()]);
    resources.defer(async () => {
      await docker(["network", "rm", bridge]);
    });
    const rootPassword = crypto.randomUUID();
    const db = await start(images.db, [
      "--network",
      bridge,
      "--tmpfs",
      "/var/lib/postgresql/data:rw,nosuid,nodev,size=256m",
      ...[5432, 9999, 3000].flatMap((port) => ["-p", `127.0.0.1::${port}`]),
    ], { POSTGRES_PASSWORD: rootPassword, POSTGRES_INITDB_ARGS: "--auth-host=scram-sha-256" });
    const ports = await docker(["port", db]);
    const port = (internal: number) => {
      const value = ports.split("\n").find((s) => s.startsWith(`${internal}/tcp -> 127.0.0.1:`));
      if (!value) throw Error("Expected loopback port");
      return Number(value.split(":")[1]);
    };
    const issuer = `http://127.0.0.1:${port(9999)}`;
    const rest = `http://127.0.0.1:${port(3000)}`;
    const options = {
      host: "127.0.0.1",
      port: port(5432),
      database: "postgres",
      max: 1,
      prepare: false,
      connect_timeout: 2,
      onnotice: () => {},
    };
    const admin = postgres({ ...options, user: "postgres", password: rootPassword });
    resources.defer(() => admin.end({ timeout: 1 }));
    await ready(async () => (await admin`select 1`).length === 1);

    const authPassword = crypto.randomUUID();
    const restPassword = crypto.randomUUID();
    // Only freshly generated UUIDs enter this disposable cluster's DDL.
    await admin.unsafe(`
      create role supabase_auth_admin login noinherit password '${authPassword}';
      create schema auth authorization supabase_auth_admin;
      alter role supabase_auth_admin set search_path = auth;
      create role anon nologin;
      create role authenticated nologin;
      create role authenticator login noinherit password '${restPassword}';
      grant anon, authenticated to authenticator;`);
    const { publicKey, privateKey } = await generateKeyPair("ES256", { extractable: true });
    const header = { alg: "ES256", kid: crypto.randomUUID() };
    const network = [
      "--network",
      `container:${db}`,
      "--security-opt=no-new-privileges",
      "--cap-drop=ALL",
    ];
    await start(images.auth, network, {
      GOTRUE_API_HOST: "0.0.0.0",
      GOTRUE_API_PORT: "9999",
      API_EXTERNAL_URL: issuer,
      GOTRUE_SITE_URL: issuer,
      GOTRUE_DB_DRIVER: "postgres",
      GOTRUE_DB_DATABASE_URL:
        `postgres://supabase_auth_admin:${authPassword}@127.0.0.1:5432/postgres?sslmode=disable`,
      GOTRUE_DISABLE_SIGNUP: "true",
      GOTRUE_EXTERNAL_EMAIL_ENABLED: "true",
      GOTRUE_JWT_AUD: "authenticated",
      GOTRUE_JWT_ISSUER: issuer,
      GOTRUE_JWT_EXP: "1800",
      GOTRUE_JWT_SECRET: crypto.randomUUID(),
      GOTRUE_JWT_KEYS: JSON.stringify([
        { ...await exportJWK(privateKey), ...header, use: "sig", key_ops: ["sign", "verify"] },
      ]),
    });
    const jwk = { ...await exportJWK(publicKey), ...header, use: "sig" };
    await start(images.rest, network, {
      PGRST_DB_URI: `postgres://authenticator:${restPassword}@127.0.0.1:5432/postgres`,
      PGRST_DB_SCHEMAS: "public",
      PGRST_DB_ANON_ROLE: "anon",
      PGRST_JWT_SECRET: JSON.stringify(jwk),
    });
    for (const endpoint of [issuer + "/health", rest + "/"]) {
      await ready(async () => {
        const r = await fetch(endpoint, { signal: AbortSignal.timeout(1500) });
        await r.body?.cancel();
        return r.ok;
      });
    }
    const sign = (claims: Record<string, unknown>) =>
      new SignJWT(claims).setProtectedHeader(header).sign(privateKey);
    return {
      issuer,
      rest,
      admin,
      options,
      sign,
      [Symbol.asyncDispose]: () => resources.disposeAsync(),
    };
  } catch (e) {
    await resources.disposeAsync();
    throw e;
  }
}
