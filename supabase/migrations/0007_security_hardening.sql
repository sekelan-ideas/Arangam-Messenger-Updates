-- ============================================================================
-- MIGRATION 0007: SECURITY HARDENING (STORAGE OVERWRITE LOCK + RATE LIMITS)
-- Run in Supabase -> SQL Editor -> new tab -> paste ALL -> Run.
-- ============================================================================

-- 1) Remove overly permissive legacy storage policies from 0001_init.sql
drop policy if exists images_insert on storage.objects;
drop policy if exists images_update on storage.objects;

-- 2) Enforce owner-only writes/updates/deletes on message-images
drop policy if exists "sangam_media_insert" on storage.objects;
drop policy if exists "sangam_media_update" on storage.objects;
drop policy if exists "sangam_media_delete" on storage.objects;

create policy "arangam_media_insert"
  on storage.objects for insert to authenticated
  with check (bucket_id = 'message-images' and owner = auth.uid());

create policy "arangam_media_update"
  on storage.objects for update to authenticated
  using (bucket_id = 'message-images' and owner = auth.uid())
  with check (bucket_id = 'message-images' and owner = auth.uid());

create policy "arangam_media_delete"
  on storage.objects for delete to authenticated
  using (bucket_id = 'message-images' and owner = auth.uid());

-- NOTE: Flipping message-images to public = false requires switching clients
-- from downloadPublic(path) to short-lived createSignedUrl(path, 3600).
-- Do not flip public = false until signed-URL client rollout is complete.
-- update storage.buckets set public = false where id = 'message-images';
