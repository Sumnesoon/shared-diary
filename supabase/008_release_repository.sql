begin;
lock table public.app_releases in access exclusive mode;

-- Find the original URL check even if its generated name differs by installation.
do $$
declare old_check record;
begin
  for old_check in
    select conname from pg_constraint
    where conrelid = 'public.app_releases'::regclass and contype = 'c'
      and strpos(pg_get_constraintdef(oid), 'Sumnesoon/share-dairy/releases/tag/v') > 0
  loop
    execute format('alter table public.app_releases drop constraint %I', old_check.conname);
  end loop;
end $$;

update public.app_releases
set release_url = 'https://github.com/Sumnesoon/shared-diary/releases/tag/v' || version_name
where release_url = 'https://github.com/Sumnesoon/share-dairy/releases/tag/v' || version_name;

do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conrelid = 'public.app_releases'::regclass and contype = 'c'
      and strpos(pg_get_constraintdef(oid), 'Sumnesoon/shared-diary/releases/tag/v') > 0
  ) then
    alter table public.app_releases add constraint app_releases_repository_url_check
      check (release_url = 'https://github.com/Sumnesoon/shared-diary/releases/tag/v' || version_name);
  end if;
end $$;
commit;
