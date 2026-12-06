-- ============================================================================
-- Android 邮箱认领预览（只读，不改任何数据）
--
-- 执行位置：Supabase Dashboard → SQL Editor → 整段粘贴 → Run
-- 作用：App 登录后先查“当前邮箱是否有未认领的旧身份”，把旧昵称和涉及数量
--       展示给用户确认；用户点“确认认领”后才调用 auto_claim_by_email()。
-- 依赖：AUTO-CLAIM.sql 已执行（legacy_emails 表已存在）。
-- 幂等：CREATE OR REPLACE，可以重复执行。
-- ============================================================================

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
  IF v_email = '' THEN
    RETURN QUERY SELECT false, NULL::text, NULL::text, 0, 0, 0;
    RETURN;
  END IF;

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
