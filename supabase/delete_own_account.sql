-- VENDRA: Self-service account deletion RPC for Supabase Auth
-- Run this once in the Supabase Dashboard -> SQL Editor for your project.
-- Security:
--   - Uses auth.uid() from the caller's verified JWT (never accepts an arbitrary user_id parameter).
--   - Revokes execution from anon/public so only authenticated users can delete their own account.
--   - No service_role key is ever placed inside the Android application.

create or replace function public.delete_own_account()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  current_uid uuid := auth.uid();
begin
  if current_uid is null then
    raise exception 'Authentication required';
  end if;

  delete from auth.users where id = current_uid;
end;
$$;

revoke all on function public.delete_own_account() from public, anon;
grant execute on function public.delete_own_account() to authenticated;
