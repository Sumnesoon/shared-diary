-- ============================================================================
-- 邮箱自动匹配身份（替代手动认领）
--
-- 思路：登录用的就是邮箱，而邮箱已被 OTP 验证过 —— 只要有一张
--       「邮箱 → 旧 wb uid」的对照表，就能找到旧身份。网页端登录后直接自动认领；
--       Android 端先调用 preview_claim_by_email 预览，让用户确认后再调用
--       auto_claim_by_email，避免未经同意直接改写。
--
-- 对照表从哪来（三条路，按推荐顺序）：
--   1) 导出时自动带出：/v1/verification/verify 拿到的 access_token 里同时有
--      email 和 sub(=旧 uid)。wb-export.mjs 会把它写进 dump 的 users 字段，
--      build-restore.mjs 再生成 legacy_emails 的 INSERT。哪个成员导过，哪个就能自动匹配。
--   2) wb 控制台的用户列表（若能看到「邮箱 + uid」），管理员一次性贴进本表。
--   3) 人数很少时管理员手填，一次性成本。
--
-- 安全性：邮箱由 GoTrue 的 OTP 验证，伪造不了；legacy_emails 只允许 SECURITY DEFINER
-- 函数读取，任何登录用户都读不到别人的邮箱。
--
-- 幂等：可重复执行。
-- ============================================================================

-- [A1] 对照表
CREATE TABLE IF NOT EXISTS public.legacy_emails (
  email      text PRIMARY KEY,                 -- 一律小写存储
  old_uid    text NOT NULL,                    -- wb 的 uid（旧库身份列里的值）
  note       text,                             -- 备注，比如来源
  claimed_by uuid,                             -- 已被哪个 Supabase 用户认领
  claimed_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);
COMMENT ON TABLE public.legacy_emails IS
  '邮箱 → 旧 wb uid 对照表；登录后按邮箱自动认领历史内容，认领后写 claimed_by';

CREATE INDEX IF NOT EXISTS idx_legacy_emails_old_uid ON public.legacy_emails (old_uid);

-- 任何人都不能直接读写（只有下面的 SECURITY DEFINER 函数能碰）
ALTER TABLE public.legacy_emails ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.legacy_emails FROM anon, authenticated;

-- [A2] 先预览：当前邮箱有没有可自动认领的旧身份（不改数据，App 用来先让用户确认）
CREATE OR REPLACE FUNCTION public.preview_claim_by_email()
RETURNS TABLE(matched boolean, old_uid text, old_nickname text, rooms int, entries int, blocks int)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_uid   text := (auth.uid())::text;
  v_email text := lower(btrim(coalesce(auth.jwt() ->> 'email', '')));
  v_old   text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'NOT_AUTHED'; END IF;
  IF v_email = '' THEN RETURN QUERY SELECT false, NULL::text, NULL::text, 0, 0, 0; RETURN; END IF;

  SELECT le.old_uid INTO v_old
  FROM public.legacy_emails le
  WHERE le.email = v_email AND le.claimed_by IS NULL;

  IF v_old IS NULL OR v_old = v_uid THEN
    RETURN QUERY SELECT false, NULL::text, NULL::text, 0, 0, 0;
    RETURN;
  END IF;

  RETURN QUERY
    SELECT true, v_old,
      (SELECT m.nickname FROM public.members m
        WHERE m.owner_id = v_old AND m.is_legacy
        ORDER BY m.joined_at, m.id LIMIT 1),
      (SELECT count(DISTINCT m.room_id)::int FROM public.members m
        WHERE m.owner_id = v_old AND m.is_legacy),
      (SELECT count(*)::int FROM public.entries e WHERE e.created_by = v_old),
      (SELECT count(*)::int FROM public.blocks b WHERE b.author_id = v_old);
END;
$$;

REVOKE EXECUTE ON FUNCTION public.preview_claim_by_email() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.preview_claim_by_email() FROM anon;
GRANT  EXECUTE ON FUNCTION public.preview_claim_by_email() TO authenticated;

-- [A2b] 登录后自动认领：按当前会话的邮箱把 old_uid 的全部历史内容改写成本人
CREATE OR REPLACE FUNCTION public.auto_claim_by_email()
RETURNS TABLE(claimed boolean, rooms int, entries int, blocks int)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_uid    text := (auth.uid())::text;
  v_email  text := lower(btrim(coalesce(auth.jwt() ->> 'email', '')));
  v_old    text;
  v_rooms  int := 0;
  v_entries int := 0;
  v_blocks  int := 0;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'NOT_AUTHED'; END IF;
  IF v_email = '' THEN RETURN QUERY SELECT false, 0, 0, 0; RETURN; END IF;

  SELECT le.old_uid INTO v_old
  FROM public.legacy_emails le
  WHERE le.email = v_email AND le.claimed_by IS NULL;

  IF v_old IS NULL THEN RETURN QUERY SELECT false, 0, 0, 0; RETURN; END IF;
  IF v_old = v_uid THEN RETURN QUERY SELECT false, 0, 0, 0; RETURN; END IF;

  -- 旧身份可能出现在多个日记本里，一次全部认领
  DELETE FROM public.members m
  WHERE m.owner_id = v_uid AND NOT m.is_legacy
    AND m.room_id IN (SELECT lm.room_id FROM public.members lm
                      WHERE lm.owner_id = v_old AND lm.is_legacy);

  UPDATE public.members SET owner_id = v_uid, is_legacy = false, last_seen = now()
  WHERE owner_id = v_old AND is_legacy;
  GET DIAGNOSTICS v_rooms = ROW_COUNT;

  -- 只有认领流程能改 entries.created_by（见 CLAIM-LEGACY.sql 的触发器开关）
  PERFORM set_config('app.claiming', 'on', true);
  UPDATE public.entries SET created_by = v_uid WHERE created_by = v_old;
  GET DIAGNOSTICS v_entries = ROW_COUNT;
  PERFORM set_config('app.claiming', 'off', true);

  UPDATE public.blocks      SET author_id = v_uid WHERE author_id = v_old;
  GET DIAGNOSTICS v_blocks = ROW_COUNT;
  UPDATE public.history     SET actor_id  = v_uid WHERE actor_id  = v_old;
  UPDATE public.annotations SET actor_id  = v_uid WHERE actor_id  = v_old;
  UPDATE public.rooms       SET creator_id = v_uid WHERE creator_id = v_old;

  UPDATE public.legacy_emails
     SET claimed_by = auth.uid(), claimed_at = now()
   WHERE email = v_email;

  RETURN QUERY SELECT true, v_rooms, v_entries, v_blocks;
END;
$$;

REVOKE EXECUTE ON FUNCTION public.auto_claim_by_email() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.auto_claim_by_email() FROM anon;
GRANT  EXECUTE ON FUNCTION public.auto_claim_by_email() TO authenticated;

-- [A3] 管理用：看对照表和认领状态（只在 SQL Editor 里查，不对外暴露）
-- SELECT email, old_uid, claimed_by, claimed_at FROM public.legacy_emails ORDER BY created_at;
--
-- 手工补录示例：
-- INSERT INTO public.legacy_emails (email, old_uid, note) VALUES
--   ('person@example.invalid', 'wb_uid_xxxxxxxx', 'wb 控制台导出')
-- ON CONFLICT (email) DO UPDATE SET old_uid = EXCLUDED.old_uid;
