-- VENDRA: secure self-service account deletion for Supabase Auth.
-- The Android client calls POST /rest/v1/rpc/delete_own_account with its user JWT.
-- Only the current authenticated user can be deleted; no user ID or service key is accepted.

create schema if not exists private;

revoke all on schema private from public, anon;
grant usage on schema private to authenticated;

-- Privileged implementation stays in a non-exposed schema.
create or replace function private.delete_own_account()
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  caller_id uuid;
  deleted_count integer;
begin
  caller_id := auth.uid();

  if caller_id is null then
    raise exception 'Authentication required'
      using errcode = '28000';
  end if;

  delete from auth.users
  where id = caller_id;

  get diagnostics deleted_count = row_count;

  if deleted_count <> 1 then
    raise exception 'Account could not be deleted'
      using errcode = 'P0002';
  end if;
end;
$function$;

revoke all on function private.delete_own_account() from public, anon;
grant execute on function private.delete_own_account() to authenticated;

-- Public, PostgREST-exposed entry point is SECURITY INVOKER and delegates to
-- the private function. This matches the Android client's /rpc/delete_own_account URL.
create or replace function public.delete_own_account()
returns void
language sql
security invoker
set search_path = ''
as $function$
  select private.delete_own_account();
$function$;

revoke all on function public.delete_own_account() from public, anon;
grant execute on function public.delete_own_account() to authenticated;

notify pgrst, 'reload schema';
