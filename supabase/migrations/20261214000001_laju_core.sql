-- LAJU core cloud relational schema (ARCHITECTURE §7, SECURITY §3.4, §5.4, §6, §11).
-- Applied after 20261214000000_accounts.sql.
begin;

-- Guard immutable state transitions even for authorized laju_runtime updates.
create function laju_private.guard_account_status_transition() returns trigger
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if old.status = 'DELETING' and new.status <> 'DELETING' then
        raise exception 'Cannot reactivate a deleting account' using errcode = '42501';
    end if;
    return new;
end $$;
revoke all on function laju_private.guard_account_status_transition() from public, anon, authenticated;

create trigger accounts_status_guard
    before update of status on laju_private.accounts
    for each row execute function laju_private.guard_account_status_transition();

create table laju_private.vehicles (
    owner_id uuid not null references laju_private.accounts (owner_id) on delete cascade,
    vehicle_id uuid not null,
    type text not null check (type in ('MOTOR', 'CAR')),
    alias text not null check (char_length(alias) between 1 and 80),
    brand text check (brand is null or char_length(brand) between 1 and 80),
    model text check (model is null or char_length(model) between 1 and 80),
    year smallint check (year is null or year between 1900 and 2100),
    anchor_id uuid not null,
    anchor_panel_m bigint not null check (anchor_panel_m between 0 and 10000000000),
    anchor_seq bigint not null default 1 check (anchor_seq >= 1),
    anchor_effective_at timestamptz not null,
    estimate_m bigint not null check (estimate_m between 0 and 10000000000),
    version bigint not null default 1 check (version >= 1),
    event_seq bigint not null default 1 check (event_seq >= 1),
    created_at timestamptz not null default now(),
    archived_at timestamptz,
    primary key (owner_id, vehicle_id),
    check (anchor_seq <= event_seq)
);
create index vehicles_owner_created_idx on laju_private.vehicles (owner_id, created_at desc, vehicle_id desc);

create table laju_private.sources (
    owner_id uuid not null,
    vehicle_id uuid not null,
    source_id uuid not null,
    label text check (label is null or char_length(label) between 1 and 80),
    activated_at timestamptz not null,
    created_at timestamptz not null default now(),
    revoked_at timestamptz,
    primary key (owner_id, vehicle_id, source_id),
    foreign key (owner_id, vehicle_id)
        references laju_private.vehicles (owner_id, vehicle_id) on delete cascade,
    check (revoked_at is null or revoked_at >= activated_at)
);
create unique index sources_one_active_per_vehicle
    on laju_private.sources (owner_id, vehicle_id)
    where revoked_at is null;

create function laju_private.guard_source_revocation() returns trigger
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if old.revoked_at is not null then
        raise exception 'Cannot unrevoke or alter a revoked source' using errcode = '42501';
    end if;
    return new;
end $$;
revoke all on function laju_private.guard_source_revocation() from public, anon, authenticated;

create trigger sources_revocation_guard
    before update of revoked_at on laju_private.sources
    for each row execute function laju_private.guard_source_revocation();

create table laju_private.cycles (
    owner_id uuid not null,
    vehicle_id uuid not null,
    cycle_id uuid not null,
    ordinal integer not null check (ordinal >= 1),
    mode text not null check (mode in ('DISTANCE', 'TIME', 'COMBINED')),
    service_panel_m bigint check (service_panel_m is null or service_panel_m between 0 and 10000000000),
    service_date date,
    interval_m bigint check (interval_m is null or interval_m between 1 and 1000000000),
    interval_months integer check (interval_months is null or interval_months between 1 and 120),
    due_m bigint check (due_m is null or due_m between 1 and 10000000000),
    due_date date,
    zone text not null check (char_length(zone) between 1 and 64),
    reference text check (reference is null or char_length(reference) between 1 and 500),
    reference_kind text not null default 'OWNER_INPUT'
        check (reference_kind in ('MANUFACTURER', 'OWNER_INPUT', 'SIMULATION')),
    status text not null default 'ACTIVE' check (status in ('ACTIVE', 'CLOSED')),
    created_at timestamptz not null default now(),
    closed_at timestamptz,
    primary key (owner_id, vehicle_id, cycle_id),
    unique (owner_id, vehicle_id, ordinal),
    foreign key (owner_id, vehicle_id)
        references laju_private.vehicles (owner_id, vehicle_id) on delete cascade,
    check (
        (mode = 'DISTANCE'
            and service_panel_m is not null
            and interval_m is not null
            and due_m = service_panel_m + interval_m
            and interval_months is null
            and due_date is null)
        or (mode = 'TIME'
            and service_date is not null
            and interval_months is not null
            and due_date is not null
            and interval_m is null
            and due_m is null)
        or (mode = 'COMBINED'
            and service_panel_m is not null
            and interval_m is not null
            and due_m = service_panel_m + interval_m
            and service_date is not null
            and interval_months is not null
            and due_date is not null)
    ),
    check (
        (status = 'ACTIVE' and closed_at is null)
        or (status = 'CLOSED' and closed_at is not null)
    )
);
create unique index cycles_one_active_per_vehicle
    on laju_private.cycles (owner_id, vehicle_id)
    where status = 'ACTIVE';

create function laju_private.guard_cycle_closure() returns trigger
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if old.status = 'CLOSED' then
        raise exception 'Cannot reopen a closed cycle' using errcode = '42501';
    end if;
    return new;
end $$;
revoke all on function laju_private.guard_cycle_closure() from public, anon, authenticated;

create trigger cycles_closure_guard
    before update of status, closed_at on laju_private.cycles
    for each row execute function laju_private.guard_cycle_closure();

create table laju_private.events (
    owner_id uuid not null,
    event_id uuid not null,
    vehicle_id uuid not null,
    event_seq bigint not null check (event_seq >= 1),
    kind text not null check (
        kind in (
            'VEHICLE_CREATED',
            'SOURCE_TRANSFERRED',
            'SCHEDULE_CREATED',
            'TRIP',
            'SERVICE',
            'ADJUSTMENT'
        )
    ),
    payload_hash text not null check (payload_hash ~ '^[0-9a-f]{64}$'),
    response_status integer not null check (response_status between 200 and 299),
    result_summary jsonb not null,
    recorded_at timestamptz not null default now(),
    primary key (owner_id, event_id),
    unique (owner_id, vehicle_id, event_seq),
    unique (owner_id, vehicle_id, event_id),
    foreign key (owner_id, vehicle_id)
        references laju_private.vehicles (owner_id, vehicle_id) on delete cascade
);
create index events_owner_vehicle_seq_idx on laju_private.events (owner_id, vehicle_id, event_seq desc);

create table laju_private.anchors (
    owner_id uuid not null,
    vehicle_id uuid not null,
    anchor_id uuid not null,
    panel_m bigint not null check (panel_m between 0 and 10000000000),
    covers_event_seq bigint not null check (covers_event_seq >= 1),
    effective_at timestamptz not null,
    kind text not null check (kind in ('REGISTRATION', 'SERVICE', 'ADJUSTMENT')),
    event_id uuid not null,
    created_at timestamptz not null default now(),
    primary key (owner_id, vehicle_id, anchor_id),
    unique (owner_id, vehicle_id, covers_event_seq),
    foreign key (owner_id, vehicle_id, event_id)
        references laju_private.events (owner_id, vehicle_id, event_id) on delete cascade
);

create table laju_private.trips (
    owner_id uuid not null,
    vehicle_id uuid not null,
    trip_id uuid not null,
    source_id uuid not null,
    cycle_id uuid,
    anchor_id uuid not null,
    started_at timestamptz not null,
    ended_at timestamptz not null,
    duration_s integer not null check (duration_s between 1 and 86400),
    distance_m integer not null check (distance_m between 1 and 2000000),
    peak_kmh numeric(6, 2) check (peak_kmh is null or (peak_kmh >= 0 and peak_kmh <= 252)),
    accepted_points integer not null check (accepted_points between 2 and 172801),
    gap_s integer not null check (gap_s >= 0 and gap_s <= duration_s),
    quality text not null check (quality in ('GOOD', 'PARTIAL')),
    filter_version text not null check (filter_version in ('gps-1')),
    created_at timestamptz not null default now(),
    primary key (owner_id, vehicle_id, trip_id),
    foreign key (owner_id, vehicle_id, trip_id)
        references laju_private.events (owner_id, vehicle_id, event_id) on delete cascade,
    foreign key (owner_id, vehicle_id, source_id)
        references laju_private.sources (owner_id, vehicle_id, source_id),
    foreign key (owner_id, vehicle_id, cycle_id)
        references laju_private.cycles (owner_id, vehicle_id, cycle_id),
    foreign key (owner_id, vehicle_id, anchor_id)
        references laju_private.anchors (owner_id, vehicle_id, anchor_id),
    check (ended_at > started_at),
    check (distance_m <= 70 * (duration_s + 1) + 1),
    check (quality <> 'GOOD' or gap_s::numeric <= 0.1 * (duration_s + 1) + 1)
);
create index trips_vehicle_started_idx on laju_private.trips (owner_id, vehicle_id, started_at desc, trip_id desc);
create index trips_vehicle_interval_idx on laju_private.trips (owner_id, vehicle_id, started_at, ended_at);

create table laju_private.reminders (
    owner_id uuid not null,
    vehicle_id uuid not null,
    cycle_id uuid not null,
    reason_mask smallint not null check (reason_mask in (1, 2, 3)),
    trigger_m bigint check (trigger_m is null or trigger_m between 0 and 10000000000),
    trigger_date date,
    created_at timestamptz not null default now(),
    read_at timestamptz,
    closed_at timestamptz,
    primary key (owner_id, vehicle_id, cycle_id),
    foreign key (owner_id, vehicle_id, cycle_id)
        references laju_private.cycles (owner_id, vehicle_id, cycle_id) on delete cascade
);
create index reminders_vehicle_created_idx on laju_private.reminders (owner_id, vehicle_id, created_at desc, cycle_id desc);

create function laju_private.guard_reminder_closure() returns trigger
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if old.closed_at is not null and new.closed_at is distinct from old.closed_at then
        raise exception 'Cannot reopen a closed reminder' using errcode = '42501';
    end if;
    return new;
end $$;
revoke all on function laju_private.guard_reminder_closure() from public, anon, authenticated;

create trigger reminders_closure_guard
    before update of closed_at on laju_private.reminders
    for each row execute function laju_private.guard_reminder_closure();

create table laju_private.services (
    owner_id uuid not null,
    vehicle_id uuid not null,
    service_id uuid not null,
    closed_cycle_id uuid not null,
    new_cycle_id uuid not null,
    anchor_id uuid not null,
    service_date date not null,
    observed_at timestamptz not null,
    panel_m bigint not null check (panel_m between 0 and 10000000000),
    before_m bigint not null check (before_m between 0 and 10000000000),
    work_type text not null check (char_length(work_type) between 1 and 120),
    notes text check (notes is null or char_length(notes) <= 1000),
    created_at timestamptz not null default now(),
    primary key (owner_id, vehicle_id, service_id),
    unique (owner_id, vehicle_id, closed_cycle_id),
    unique (owner_id, vehicle_id, new_cycle_id),
    check (closed_cycle_id <> new_cycle_id),
    foreign key (owner_id, vehicle_id, service_id)
        references laju_private.events (owner_id, vehicle_id, event_id) on delete cascade,
    foreign key (owner_id, vehicle_id, closed_cycle_id)
        references laju_private.cycles (owner_id, vehicle_id, cycle_id),
    foreign key (owner_id, vehicle_id, new_cycle_id)
        references laju_private.cycles (owner_id, vehicle_id, cycle_id),
    foreign key (owner_id, vehicle_id, anchor_id)
        references laju_private.anchors (owner_id, vehicle_id, anchor_id)
);
create index services_vehicle_observed_idx
    on laju_private.services (owner_id, vehicle_id, observed_at desc, service_id desc);

create table laju_private.adjustments (
    owner_id uuid not null,
    vehicle_id uuid not null,
    adjustment_id uuid not null,
    anchor_id uuid not null,
    before_m bigint not null check (before_m between 0 and 10000000000),
    after_m bigint not null check (after_m between 0 and 10000000000),
    observed_at timestamptz not null,
    reason text not null check (char_length(reason) between 1 and 500),
    created_at timestamptz not null default now(),
    primary key (owner_id, vehicle_id, adjustment_id),
    foreign key (owner_id, vehicle_id, adjustment_id)
        references laju_private.events (owner_id, vehicle_id, event_id) on delete cascade,
    foreign key (owner_id, vehicle_id, anchor_id)
        references laju_private.anchors (owner_id, vehicle_id, anchor_id)
);
create index adjustments_vehicle_observed_idx
    on laju_private.adjustments (owner_id, vehicle_id, observed_at desc, adjustment_id desc);

create table laju_private.request_receipts (
    owner_id uuid not null references laju_private.accounts (owner_id) on delete cascade,
    idempotency_key uuid not null,
    method text not null check (method in ('POST')),
    route text not null check (char_length(route) between 1 and 200),
    request_hash text not null check (request_hash ~ '^[0-9a-f]{64}$'),
    event_id uuid,
    status_code integer not null check (status_code between 200 and 299),
    response_body jsonb not null,
    created_at timestamptz not null default now(),
    primary key (owner_id, idempotency_key)
);
create index request_receipts_created_idx on laju_private.request_receipts (created_at);

create table laju_private.quota_buckets (
    owner_id uuid not null references laju_private.accounts (owner_id) on delete cascade,
    endpoint_class text not null check (
        endpoint_class in (
            'read',
            'write',
            'trip',
            'reconcile',
            'source_transfer',
            'account_deletion',
            'reauth'
        )
    ),
    window_start timestamptz not null,
    hit_count integer not null default 1 check (hit_count >= 1),
    primary key (owner_id, endpoint_class, window_start)
);
create index quota_buckets_window_idx on laju_private.quota_buckets (window_start);

-- Single-use, action-bound, session-bound fresh reauthentication proof store (SECURITY §3.4).
create table laju_private.reauth_challenges (
    owner_id uuid not null references laju_private.accounts (owner_id) on delete cascade,
    challenge_id uuid not null,
    session_id uuid not null,
    action text not null check (action in ('SOURCE_TRANSFER', 'ACCOUNT_DELETION')),
    proof_hash text not null check (proof_hash ~ '^[0-9a-f]{64}$'),
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    consumed_at timestamptz,
    primary key (owner_id, challenge_id),
    unique (owner_id, proof_hash),
    check (expires_at > created_at)
);
create index reauth_challenges_expires_idx on laju_private.reauth_challenges (expires_at);

create function laju_private.guard_reauth_consume() returns trigger
language plpgsql security invoker set search_path = pg_catalog
as $$
begin
    if old.consumed_at is not null then
        raise exception 'Cannot reuse or modify a consumed reauth challenge' using errcode = '42501';
    end if;
    return new;
end $$;
revoke all on function laju_private.guard_reauth_consume() from public, anon, authenticated;

create trigger reauth_challenges_consume_guard
    before update of consumed_at on laju_private.reauth_challenges
    for each row execute function laju_private.guard_reauth_consume();

create table laju_private.account_deletions (
    owner_id uuid primary key references laju_private.accounts (owner_id) on delete cascade,
    deletion_id uuid not null unique,
    status text not null default 'PENDING' check (status in ('PENDING', 'DATA_PURGED', 'CONFIRMED')),
    requested_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- Operator-only bounded retention cleanup (SECURITY §5.4, OPERATIONS). Never granted to laju_runtime.
-- Preserves events ledger and all immutable business history.
create function laju_private.cleanup_expired_operational_rows(p_batch_limit integer default 500)
returns table (
    deleted_quota_buckets integer,
    deleted_reauth_challenges integer,
    deleted_request_receipts integer
)
language plpgsql security invoker set search_path = pg_catalog
as $$
declare
    v_limit integer := greatest(1, least(coalesce(p_batch_limit, 500), 5000));
    v_quota integer := 0;
    v_reauth integer := 0;
    v_receipts integer := 0;
begin
    with doomed as (
        select ctid from laju_private.quota_buckets
        where window_start < now() - interval '48 hours'
        order by window_start asc
        limit v_limit
    )
    delete from laju_private.quota_buckets q using doomed d where q.ctid = d.ctid;
    get diagnostics v_quota = row_count;

    with doomed as (
        select ctid from laju_private.reauth_challenges
        where expires_at < now() - interval '24 hours'
        order by expires_at asc
        limit v_limit
    )
    delete from laju_private.reauth_challenges r using doomed d where r.ctid = d.ctid;
    get diagnostics v_reauth = row_count;

    with doomed as (
        select ctid from laju_private.request_receipts
        where created_at < now() - interval '30 days'
        order by created_at asc
        limit v_limit
    )
    delete from laju_private.request_receipts r using doomed d where r.ctid = d.ctid;
    get diagnostics v_receipts = row_count;

    return query select v_quota, v_reauth, v_receipts;
end $$;
revoke all on function laju_private.cleanup_expired_operational_rows(integer)
    from public, anon, authenticated, laju_runtime;

-- Enable and force owner-scoped RLS on every table.
do $$
declare
    tbl text;
begin
    foreach tbl in array array[
        'vehicles',
        'sources',
        'cycles',
        'events',
        'anchors',
        'trips',
        'reminders',
        'services',
        'adjustments',
        'request_receipts',
        'quota_buckets',
        'reauth_challenges',
        'account_deletions'
    ] loop
        execute format('alter table laju_private.%I enable row level security', tbl);
        execute format('alter table laju_private.%I force row level security', tbl);
        execute format(
            'create policy owner_isolation on laju_private.%I to laju_runtime ' ||
            'using (owner_id = laju_private.owner_id()) ' ||
            'with check (owner_id = laju_private.owner_id())',
            tbl
        );
        execute format(
            'revoke all on laju_private.%I from public, anon, authenticated',
            tbl
        );
    end loop;
end $$;

-- Least-privilege grants for laju_runtime: NO DELETE anywhere, NO UPDATE on immutable history.
grant update (status) on laju_private.accounts to laju_runtime;
grant select, insert on laju_private.vehicles to laju_runtime;
grant update (
    anchor_id,
    anchor_panel_m,
    anchor_seq,
    anchor_effective_at,
    estimate_m,
    version,
    event_seq,
    archived_at
) on laju_private.vehicles to laju_runtime;

grant select, insert on laju_private.sources to laju_runtime;
grant update (revoked_at) on laju_private.sources to laju_runtime;

grant select, insert on laju_private.cycles to laju_runtime;
grant update (status, closed_at) on laju_private.cycles to laju_runtime;

grant select, insert on laju_private.events to laju_runtime;
grant select, insert on laju_private.anchors to laju_runtime;
grant select, insert on laju_private.trips to laju_runtime;

grant select, insert on laju_private.reminders to laju_runtime;
grant update (reason_mask, trigger_m, trigger_date, read_at, closed_at)
    on laju_private.reminders to laju_runtime;

grant select, insert on laju_private.services to laju_runtime;
grant select, insert on laju_private.adjustments to laju_runtime;
grant select, insert on laju_private.request_receipts to laju_runtime;

grant select, insert on laju_private.quota_buckets to laju_runtime;
grant update (hit_count) on laju_private.quota_buckets to laju_runtime;

grant select, insert on laju_private.reauth_challenges to laju_runtime;
grant update (consumed_at) on laju_private.reauth_challenges to laju_runtime;

grant select, insert on laju_private.account_deletions to laju_runtime;

commit;
