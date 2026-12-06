create table public.app_releases (
 platform text not null check (platform = 'android'),
 version_code integer not null check (version_code > 0),
 version_name text not null check (version_name ~ '^[0-9]+([.][0-9]+){2}$'),
 release_url text not null check (release_url = 'https://github.com/Sumnesoon/shared-diary/releases/tag/v' || version_name),
 changelog text not null,
 published_at timestamptz not null,
 primary key (platform, version_code)
);
alter table public.app_releases enable row level security;
revoke all on public.app_releases from public, anon, authenticated;
grant select on public.app_releases to anon, authenticated;
grant select, insert, update on public.app_releases to service_role;
create policy read_published_app_releases on public.app_releases for select to anon, authenticated using (published_at <= now());