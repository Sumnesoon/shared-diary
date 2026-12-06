-- ============================================================================
-- 管理端（admin）数据库层
--
-- 为什么需要它：普通客户端的 RLS 只放行「你参与的日记本」，管理员要看到并删除
-- **所有**日记本，必须走 SECURITY DEFINER 函数，并在一张白名单表里核对身份。
--
-- 幂等：可重复执行。
-- 执行：Supabase Dashboard → SQL Editor → 整段粘贴 → Run
-- ============================================================================

-- [1] 管理员白名单
CREATE TABLE IF NOT EXISTS public.admins (
  uid        uuid PRIMARY KEY,
  note       text,
  created_at timestamptz NOT NULL DEFAULT now()
);
COMMENT ON TABLE public.admins IS '管理端白名单：只有这里列出的 uid 能调用 admin_* 函数';

-- 任何人不能直接读写，只能通过下面的函数间接判断
ALTER TABLE public.admins ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.admins FROM anon, authenticated;

-- [2] 判断当前登录者是不是管理员
CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (SELECT 1 FROM public.admins a WHERE a.uid = auth.uid());
$$;

-- [3] 列出全部日记本（含统计）
CREATE OR REPLACE FUNCTION public.admin_list_rooms()
RETURNS TABLE(
  room_id      bigint,
  title        text,
  invite_code  text,
  creator_id   text,
  created_at   timestamptz,
  member_count int,
  entry_count  int,
  block_count  int,
  char_count   bigint
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
  IF NOT public.is_admin() THEN RAISE EXCEPTION 'NOT_ADMIN'; END IF;

  RETURN QUERY
  SELECT r.id,
         r.title,
         r.invite_code,
         r.creator_id,
         r.created_at,
         (SELECT count(*)::int FROM public.members m WHERE m.room_id = r.id),
         (SELECT count(*)::int FROM public.entries e WHERE e.room_id = r.id),
         (SELECT count(*)::int FROM public.blocks  b WHERE b.room_id = r.id),
         (SELECT coalesce(sum(length(b.content)), 0)::bigint FROM public.blocks b WHERE b.room_id = r.id)
  FROM public.rooms r
  ORDER BY r.created_at DESC, r.id DESC;
END;
$$;

-- [4] 导出某个日记本（管理员可读任何房间）
CREATE OR REPLACE FUNCTION public.admin_export_room(p_room bigint)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_room    jsonb;
  v_entries jsonb;
  v_blocks  jsonb;
  v_members jsonb;
BEGIN
  IF NOT public.is_admin() THEN RAISE EXCEPTION 'NOT_ADMIN'; END IF;

  SELECT to_jsonb(t) INTO v_room FROM (
    SELECT r.id, r.title, r.invite_code, r.creator_id, r.created_at FROM public.rooms r WHERE r.id = p_room
  ) t;
  IF v_room IS NULL THEN RAISE EXCEPTION 'ROOM_NOT_FOUND'; END IF;

  SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY t.id), '[]'::jsonb) INTO v_entries FROM (
    SELECT e.* FROM public.entries e WHERE e.room_id = p_room
  ) t;
  SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY t.entry_id, t.position, t.id), '[]'::jsonb) INTO v_blocks FROM (
    SELECT b.* FROM public.blocks b WHERE b.room_id = p_room
  ) t;
  SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY t.id), '[]'::jsonb) INTO v_members FROM (
    SELECT m.id, m.owner_id, m.nickname, m.role, m.joined_at FROM public.members m WHERE m.room_id = p_room
  ) t;

  RETURN jsonb_build_object(
    'room', v_room, 'entries', v_entries, 'blocks', v_blocks, 'members', v_members
  );
END;
$$;

-- [5] 删除任意日记本（管理员）
--     先清没有外键约束的表，再删 entries（blocks 由 ON DELETE CASCADE 跟着走），
--     最后删 room；members 由 rooms 的级联回收。
CREATE OR REPLACE FUNCTION public.admin_delete_room(p_room bigint)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
  IF NOT public.is_admin() THEN RAISE EXCEPTION 'NOT_ADMIN'; END IF;
  IF NOT EXISTS (SELECT 1 FROM public.rooms r WHERE r.id = p_room) THEN
    RAISE EXCEPTION 'ROOM_NOT_FOUND';
  END IF;

  DELETE FROM public.annotations WHERE room_id = p_room;
  DELETE FROM public.history     WHERE room_id = p_room;
  DELETE FROM public.entries     WHERE room_id = p_room;   -- blocks 级联删除
  DELETE FROM public.rooms       WHERE id = p_room;        -- members 级联删除
  RETURN true;
END;
$$;

-- [6] 授权：只给登录用户；anon 一律收回
REVOKE EXECUTE ON FUNCTION public.is_admin()                  FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.admin_list_rooms()          FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.admin_export_room(bigint)   FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.admin_delete_room(bigint)   FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.is_admin()                   TO authenticated;
GRANT EXECUTE ON FUNCTION public.admin_list_rooms()           TO authenticated;
GRANT EXECUTE ON FUNCTION public.admin_export_room(bigint)    TO authenticated;
GRANT EXECUTE ON FUNCTION public.admin_delete_room(bigint)    TO authenticated;

-- [7] 把某个人加进管理员（把下面的 uid 换成要授权的账号）
--     当前项目唯一的真实账号 uid：
-- INSERT INTO public.admins (uid, note)
-- VALUES ('YOUR_ADMIN_USER_ID', '默认管理员')
-- ON CONFLICT (uid) DO NOTHING;

-- 查看现有管理员：
-- SELECT uid, note, created_at FROM public.admins;
