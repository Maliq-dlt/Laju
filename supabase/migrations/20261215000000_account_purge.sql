-- Account deletion stages 4-6 (SECURITY §11, OPERATIONS §13, ADR-0001): operator-only purge and confirmation.
-- PENDING (route marks DELETING) -> DATA_PURGED (business data removed) -> CONFIRMED (Auth identity gone).
-- A minimal tombstone (account UUID + status + deletion_id/timestamps) is kept on purpose: it keeps every
-- still-unexpired token of the deleted subject blocked (ACCOUNT_DELETING) and makes the outcome provable.
begin;

-- The FK to auth.users made deleting the Auth identity impossible once an account existed. Provisioning
-- keeps the same check through a trigger, so an account can still only be created for a real identity.
alter table laju_private.accounts drop constraint accounts_owner_id_fkey;

create function laju_private.guard_account_identity() returns trigger
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if not exists (select 1 from auth.users u where u.id = new.owner_id) then
        raise exception 'Account must map to an existing Auth identity' using errcode = '23503';
    end if;
    return new;
end $$;
revoke all on function laju_private.guard_account_identity() from public, anon, authenticated, laju_runtime;

create trigger accounts_identity_guard
    before insert on laju_private.accounts
    for each row execute function laju_private.guard_account_identity();

-- RLS is forced and only has policies for laju_runtime: any other non-bypassing role would see and delete
-- zero rows yet report success. Fail closed instead.
create function laju_private.assert_operator() returns void
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if not exists (
        select 1 from pg_roles r where r.rolname = current_user and (r.rolsuper or r.rolbypassrls)
    ) then
        raise exception 'Run as the operator role (superuser or BYPASSRLS)' using errcode = '42501';
    end if;
end $$;
revoke all on function laju_private.assert_operator() from public, anon, authenticated, laju_runtime;

-- Idempotent and resumable: a second call on DATA_PURGED/CONFIRMED changes nothing.
create function laju_private.purge_deleting_account(p_owner uuid)
returns table (deletion_id uuid, status text, purged_vehicles integer)
language plpgsql security invoker set search_path = pg_catalog
as $$
declare
    v_account text;
    v_deletion text;
    v_vehicles integer := 0;
begin
    perform laju_private.assert_operator();
    -- Lock order account -> vehicles, same as the API (ARCHITECTURE §7.2), so a racing request waits.
    select a.status into v_account from laju_private.accounts a where a.owner_id = p_owner for update;
    if v_account is null then
        raise exception 'Unknown account' using errcode = 'P0002';
    end if;
    if v_account <> 'DELETING' then
        raise exception 'Account is not marked for deletion' using errcode = '42501';
    end if;
    select d.status into v_deletion
    from laju_private.account_deletions d where d.owner_id = p_owner for update;
    if v_deletion is null then
        raise exception 'No durable deletion request for this account' using errcode = 'P0002';
    end if;

    if v_deletion = 'PENDING' then
        perform 1 from laju_private.vehicles v where v.owner_id = p_owner order by v.vehicle_id for update;
        -- Cascades to sources, cycles, events, anchors, trips, reminders, services and adjustments.
        delete from laju_private.vehicles v where v.owner_id = p_owner;
        get diagnostics v_vehicles = row_count;
        delete from laju_private.request_receipts r where r.owner_id = p_owner;
        delete from laju_private.quota_buckets q where q.owner_id = p_owner;
        delete from laju_private.reauth_challenges c where c.owner_id = p_owner;
        update laju_private.account_deletions d
        set status = 'DATA_PURGED', updated_at = now()
        where d.owner_id = p_owner;
    end if;

    return query
        select d.deletion_id, d.status, v_vehicles
        from laju_private.account_deletions d where d.owner_id = p_owner;
end $$;
revoke all on function laju_private.purge_deleting_account(uuid)
    from public, anon, authenticated, laju_runtime;

-- Scheduled/batch entry point (e.g. pg_cron on the free plan): oldest requests first, bounded per run.
create function laju_private.purge_pending_account_deletions(p_batch_limit integer default 10)
returns table (deletion_id uuid, status text, purged_vehicles integer)
language plpgsql security invoker set search_path = pg_catalog
as $$
declare
    v_owner uuid;
begin
    perform laju_private.assert_operator();
    for v_owner in
        select d.owner_id from laju_private.account_deletions d
        where d.status = 'PENDING'
        order by d.requested_at asc
        limit greatest(1, least(coalesce(p_batch_limit, 10), 100))
    loop
        return query select * from laju_private.purge_deleting_account(v_owner);
    end loop;
end $$;
revoke all on function laju_private.purge_pending_account_deletions(integer)
    from public, anon, authenticated, laju_runtime;

-- Final step, only after the operator removed the Auth identity (Admin API / dashboard).
create function laju_private.confirm_account_deletion(p_owner uuid)
returns table (deletion_id uuid, status text)
language plpgsql security invoker set search_path = pg_catalog
as $$
declare
    v_deletion text;
begin
    perform laju_private.assert_operator();
    select d.status into v_deletion
    from laju_private.account_deletions d where d.owner_id = p_owner for update;
    if v_deletion is null then
        raise exception 'No durable deletion request for this account' using errcode = 'P0002';
    end if;
    if v_deletion = 'PENDING' then
        raise exception 'Purge business data first' using errcode = '55000';
    end if;
    if exists (select 1 from auth.users u where u.id = p_owner) then
        raise exception 'Auth identity still exists; delete it first' using errcode = '55000';
    end if;
    update laju_private.account_deletions d
    set status = 'CONFIRMED', updated_at = now()
    where d.owner_id = p_owner and d.status = 'DATA_PURGED';
    return query
        select d.deletion_id, d.status from laju_private.account_deletions d where d.owner_id = p_owner;
end $$;
revoke all on function laju_private.confirm_account_deletion(uuid)
    from public, anon, authenticated, laju_runtime;

commit;
