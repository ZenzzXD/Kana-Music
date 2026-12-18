-- RLS setup untuk fitur "Dengarkan Bersama" di Supabase.
-- Jalankan di Supabase Dashboard -> SQL Editor.
--
-- LEVEL 1: aktifkan RLS dengan policy permisif agar app tetap jalan
-- (cocok untuk sekarang karena app belum memakai Supabase Auth).

alter table public.rooms enable row level security;
alter table public.room_members enable row level security;
alter table public.queue_items enable row level security;
alter table public.song_requests enable row level security;

create policy "anon rooms" on public.rooms
  for all to anon using (true) with check (true);
create policy "anon members" on public.room_members
  for all to anon using (true) with check (true);
create policy "anon queue" on public.queue_items
  for all to anon using (true) with check (true);
create policy "anon requests" on public.song_requests
  for all to anon using (true) with check (true);

-- LEVEL 2 (opsional, keamanan sesungguhnya):
-- Aktifkan Authentication -> Providers -> Anonymous sign-ins di dashboard,
-- lalu app harus login anonim dan memakai auth.uid() sebagai device id.
-- Setelah itu hapus policy anon di atas dan jalankan policy berikut:
--
-- drop policy "anon rooms" on public.rooms;
-- drop policy "anon members" on public.room_members;
-- drop policy "anon queue" on public.queue_items;
-- drop policy "anon requests" on public.song_requests;
--
-- create policy "rooms readable" on public.rooms
--   for select to authenticated using (true);
-- create policy "rooms insert" on public.rooms
--   for insert to authenticated with check (owner_device = auth.uid()::text);
-- create policy "rooms owned update" on public.rooms
--   for update to authenticated using (owner_device = auth.uid()::text);
-- create policy "rooms owned delete" on public.rooms
--   for delete to authenticated using (owner_device = auth.uid()::text);
--
-- create policy "members read" on public.room_members
--   for select to authenticated using (true);
-- create policy "members self write" on public.room_members
--   for all to authenticated
--   using (device_id = auth.uid()::text)
--   with check (device_id = auth.uid()::text);
--
-- create policy "queue read" on public.queue_items
--   for select to authenticated using (true);
-- create policy "queue owner write" on public.queue_items
--   for insert to authenticated with check (exists (
--     select 1 from public.rooms r
--     where r.id = room_id and r.owner_device = auth.uid()::text
--   ));
-- create policy "queue owner delete" on public.queue_items
--   for delete to authenticated using (exists (
--     select 1 from public.rooms r
--     where r.id = room_id and r.owner_device = auth.uid()::text
--   ));
--
-- create policy "requests read" on public.song_requests
--   for select to authenticated using (true);
-- create policy "requests insert" on public.song_requests
--   for insert to authenticated with check (true);
-- create policy "requests owner update" on public.song_requests
--   for update to authenticated using (exists (
--     select 1 from public.rooms r
--     where r.id = room_id and r.owner_device = auth.uid()::text
--   ));
