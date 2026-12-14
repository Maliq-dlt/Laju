-- A06. Provision the dedicated, unprivileged laju_runtime login separately.
begin;
do $$
begin
    if not exists (
        select from pg_roles r
        where rolname = 'laju_runtime' and rolcanlogin
          and not (rolsuper or rolbypassrls or rolcreaterole or rolcreatedb or rolreplication)
          and not exists (select from pg_auth_members where member = r.oid)
          and rolname <> current_user
    ) then
        raise exception 'Provision a dedicated unprivileged laju_runtime login first';
    end if;
end $$;

create schema laju_private;
revoke all on schema laju_private from public, anon, authenticated;
alter default privileges in schema laju_private revoke all on tables from public, anon, authenticated;
alter default privileges in schema laju_private revoke all on functions from anon, authenticated;

create function laju_private.owner_id() returns uuid
language sql stable security invoker set search_path = pg_catalog
as $$ select nullif(current_setting('laju.owner_id', true), '')::uuid $$;
revoke all on function laju_private.owner_id() from public, anon, authenticated;

create table laju_private.accounts (
    owner_id uuid primary key references auth.users (id),
    status text not null default 'ACTIVE' check (status in ('ACTIVE', 'DELETING')),
    created_at timestamptz not null default now()
);

alter table laju_private.accounts enable row level security;
alter table laju_private.accounts force row level security;
create policy own_account on laju_private.accounts to laju_runtime
    using (owner_id = laju_private.owner_id())
    with check (owner_id = laju_private.owner_id());

revoke all on laju_private.accounts from public, anon, authenticated;
grant usage on schema laju_private to laju_runtime;
grant execute on function laju_private.owner_id() to laju_runtime;
grant select (owner_id, status) on laju_private.accounts to laju_runtime;
commit;
