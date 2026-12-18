-- Chat di dalam room "Dengarkan Bersama".
-- Jalankan di Supabase Dashboard -> SQL Editor.

create table if not exists public.room_messages (
  id uuid primary key default gen_random_uuid(),
  room_id uuid references public.rooms(id) on delete cascade,
  sender_id text not null,
  sender_name text not null,
  body text not null,
  created_at timestamptz default now()
);

alter table public.room_messages enable row level security;

drop policy if exists messages_select on public.room_messages;
create policy messages_select on public.room_messages
  for select to authenticated using (true);

drop policy if exists messages_insert on public.room_messages;
create policy messages_insert on public.room_messages
  for insert to authenticated with check (sender_id = auth.uid()::text);

drop policy if exists messages_delete on public.room_messages;
create policy messages_delete on public.room_messages
  for delete to authenticated using (sender_id = auth.uid()::text);

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and tablename = 'room_messages'
  ) then
    alter publication supabase_realtime add table public.room_messages;
  end if;
end $$;
