-- ============================================================================
-- 旧身份认领（workbuddy 迁移专用）
--
-- 背景：旧库的身份列是 TEXT，存的是 wb 的 uid；Supabase 的 auth.uid() 是 uuid。
--       迁移后这些行读得到（RLS 按房间成员判权），但「删除自己写的篇」「字数排行」
--       这类按身份判定的功能会认不出人。
--
-- 做法：不预先收集 uid。成员用邀请码证明自己进过这个房间，然后在候选列表里
--       选中自己的旧昵称；服务端把该旧 uid 的 5 处身份列批量改写成他的新 uuid。
--
-- 幂等：可重复执行。认领过的行 is_legacy=false，不会再出现在候选里。
-- 执行：Supabase Dashboard → SQL Editor → 整段粘贴 → Run
-- ============================================================================

-- [C1] 标记列：区分「迁移过来的旧身份」与「新加入的成员」
ALTER TABLE public.members ADD COLUMN IF NOT EXISTS is_legacy boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN public.members.is_legacy IS
  '迁移自 workbuddy 的旧身份行；被认领后置 false，owner_id 同时换成新的 uuid';

-- 迁移时导入的 members 行要带上这个标记（导入脚本负责 SET is_legacy = true）

-- [C1b] 放行认领对 entries.created_by 的改写
--
-- 原触发器把「设立者」锁死，任何 UPDATE 改 created_by 都会抛 ENTRY_AUTHOR_LOCKED —
-- 认领是唯一合法的改写场景，所以不删触发器，而是加一个**事务级开关**：
-- claim_identity 在同一事务里置 app.claiming=on 才放行，其它任何路径（包括直接 UPDATE）
-- 仍然被拦死。日期 / 设立者名 / 创建时间在开关打开时也一样不许改。
CREATE OR REPLACE FUNCTION public.entries_lock_origin()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
  IF NEW.diary_date IS DISTINCT FROM OLD.diary_date THEN
    RAISE EXCEPTION 'ENTRY_DATE_LOCKED';
  END IF;
  IF NEW.created_name IS DISTINCT FROM OLD.created_name
     OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
    RAISE EXCEPTION 'ENTRY_AUTHOR_LOCKED';
  END IF;

  IF NEW.created_by IS DISTINCT FROM OLD.created_by THEN
    IF coalesce(current_setting('app.claiming', true), '') <> 'on' THEN
      RAISE EXCEPTION 'ENTRY_AUTHOR_LOCKED';
    END IF;
  END IF;

  RETURN NEW;
END $$;

-- [C2] 列出候选：凭邀请码查看这个房间里还有哪些未认领的旧身份
CREATE OR REPLACE FUNCTION public.list_claimable(p_code text)
RETURNS TABLE(uid_out text, nickname_out text, role_out text, joined_at_out timestamptz)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_room bigint;
BEGIN
  IF auth.uid() IS NULL THEN RAISE EXCEPTION 'NOT_AUTHED'; END IF;

  SELECT r.id INTO v_room FROM public.rooms r WHERE r.invite_code = btrim(coalesce(p_code, ''));
  -- 邀请码无效时返回空集，不区分「码不存在」和「没有可认领的身份」，避免探测
  IF v_room IS NULL THEN RETURN; END IF;

  RETURN QUERY
    SELECT m.owner_id, m.nickname, m.role, m.joined_at
    FROM public.members m
    WHERE m.room_id = v_room AND m.is_legacy
    ORDER BY m.joined_at, m.id;
END;
$$;

-- [C3] 认领：把某个旧身份的全部行改写成当前登录用户
CREATE OR REPLACE FUNCTION public.claim_identity(p_code text, p_old_uid text, p_nickname text DEFAULT NULL)
RETURNS TABLE(room_id_out bigint, room_title_out text, n_members int, n_entries int,
              n_blocks int, n_history int, n_annotations int, n_rooms int)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_uid   text := (auth.uid())::text;
  v_room  bigint;
  v_title text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'NOT_AUTHED'; END IF;

  IF btrim(coalesce(p_old_uid, '')) = '' THEN
    RAISE EXCEPTION 'CLAIM_TARGET_REQUIRED';
  END IF;
  IF btrim(coalesce(p_old_uid, '')) = v_uid THEN
    RAISE EXCEPTION 'CLAIM_SELF';
  END IF;

  SELECT r.id, r.title INTO v_room, v_title
  FROM public.rooms r
  WHERE r.invite_code = btrim(coalesce(p_code, ''));
  IF v_room IS NULL THEN RAISE EXCEPTION 'INVALID_INVITE_CODE'; END IF;

  -- 目标必须存在且仍未认领（认领过的会被置 is_legacy=false，此处自然拦掉）
  IF NOT EXISTS (
    SELECT 1 FROM public.members m
    WHERE m.room_id = v_room AND m.owner_id = p_old_uid AND m.is_legacy
  ) THEN
    RAISE EXCEPTION 'CLAIM_TARGET_NOT_FOUND';
  END IF;

  -- 先清掉自己可能已存在的成员行（之前用邀请码加入过），避免 UNIQUE(room_id, owner_id) 冲突
  DELETE FROM public.members m
  WHERE m.room_id = v_room AND m.owner_id = v_uid AND NOT m.is_legacy;

  UPDATE public.members m
     SET owner_id  = v_uid,
         is_legacy = false,
         last_seen = now(),
         nickname  = coalesce(nullif(btrim(coalesce(p_nickname, '')), ''), m.nickname),
         joined_at = coalesce(m.joined_at, now())
   WHERE m.room_id = v_room AND m.owner_id = p_old_uid AND m.is_legacy;

  -- 打开认领开关：只有这一段允许改 entries.created_by（见 [C1b]）
  PERFORM set_config('app.claiming', 'on', true);

  UPDATE public.entries
     SET created_by = v_uid
   WHERE room_id = v_room AND created_by = p_old_uid;

  PERFORM set_config('app.claiming', 'off', true);

  UPDATE public.blocks
     SET author_id = v_uid
   WHERE room_id = v_room AND author_id = p_old_uid;

  UPDATE public.history
     SET actor_id = v_uid
   WHERE room_id = v_room AND actor_id = p_old_uid;

  UPDATE public.annotations
     SET actor_id = v_uid
   WHERE room_id = v_room AND actor_id = p_old_uid;

  -- 旧身份若是这本日记的创建者，创建者也要跟着换，否则「删除整本」权限丢失
  UPDATE public.rooms
     SET creator_id = v_uid
   WHERE id = v_room AND creator_id = p_old_uid;

  RETURN QUERY
  SELECT v_room, v_title,
    (SELECT count(*)::int FROM public.members     WHERE room_id = v_room AND owner_id = v_uid),
    (SELECT count(*)::int FROM public.entries     WHERE room_id = v_room AND created_by = v_uid),
    (SELECT count(*)::int FROM public.blocks      WHERE room_id = v_room AND author_id = v_uid),
    (SELECT count(*)::int FROM public.history     WHERE room_id = v_room AND actor_id = v_uid),
    (SELECT count(*)::int FROM public.annotations WHERE room_id = v_room AND actor_id = v_uid),
    (SELECT count(*)::int FROM public.rooms       WHERE id = v_room AND creator_id = v_uid);
END;
$$;

-- [C4] 授权：只给登录用户，显式收回 anon（平台会自动给新函数授予 anon 执行权）
REVOKE EXECUTE ON FUNCTION public.list_claimable(text) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.list_claimable(text) FROM anon;
GRANT  EXECUTE ON FUNCTION public.list_claimable(text) TO authenticated;

REVOKE EXECUTE ON FUNCTION public.claim_identity(text, text, text) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.claim_identity(text, text, text) FROM anon;
GRANT  EXECUTE ON FUNCTION public.claim_identity(text, text, text) TO authenticated;

-- 说明：reminders 是账号级（无 room_id），同一人可能在多个房间认领，无法安全自动归属，
-- 因此不参与认领。提醒设置在新 App 里重新勾一次即可。
