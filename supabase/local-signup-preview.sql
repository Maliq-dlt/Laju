-- LOCAL-ONLY and opt-in. Never apply this file to a hosted or production project.
-- It adds account provisioning for the owner-approved disposable signup preview
-- without changing the canonical migrations or the closed production policy.
begin;

create or replace function laju_private.preview_provision_account()
returns trigger
language plpgsql
security definer
set search_path = pg_catalog, laju_private
as $$
begin
    insert into laju_private.accounts(owner_id, status)
    values (new.id, 'ACTIVE')
    on conflict (owner_id) do nothing;
    return new;
end;
$$;

revoke all on function laju_private.preview_provision_account() from public, anon, authenticated, laju_runtime;

drop trigger if exists preview_provision_account on auth.users;
create trigger preview_provision_account
    after insert on auth.users
    for each row execute function laju_private.preview_provision_account();

commit;
