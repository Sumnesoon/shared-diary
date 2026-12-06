-- ============================================================================
-- Supabase 兼容版：由 docs/SCHEMA.sql 自动转换而来
--
-- 唯一差异：所有 auth.uid() 改为 (auth.uid())::text
--   原因：Supabase 的 auth.uid() 返回 uuid，本项目的身份列一律是 TEXT，
--         PostgreSQL 没有 text = uuid 的隐式转换，会报 42883 operator does not exist。
--   为什么不把列改成 uuid：要连带改 7 张表、所有外键、函数返回类型和已有数据；
--         加 cast 只动表达式，风险最低。
--
-- 其他约定与原版一致：public schema、TO authenticated 角色、幂等编号语句。
-- ============================================================================

-- =====================================================================
-- docs/SCHEMA.sql — 多人共同日记 Shared Diary v1.0
-- 事实来源：SPEC.md 第 5 节（数据模型）、第 5.7 节（RLS）、第 11 节（已知坑）
-- 共 132 条编号语句，全部 mode=migrate（v1.0 001-069 / v2.0 070-096 /
-- v3.0 097-104 / v3.2 105-111 / v4.0 112-122 / v4.2 123-132）。
--
-- 执行方式：
--   1. 按编号 001 -> 132 顺序，逐条提交给 workbuddy_cloudservice_db_exec_sql。
--   2. 一次调用只提交一条 SQL 语句；严禁把多条编号合并成一次调用。
--   3. 编号 [001]-[005] 为 CREATE TABLE，仅执行一次；从 [006] 起均为幂等语句
--      （IF NOT EXISTS / COMMENT 覆盖 / GRANT / DROP POLICY IF EXISTS /
--       CREATE OR REPLACE FUNCTION），可重复执行。
--
-- 执行顺序依赖：
--   A 建表(001-005) -> B 索引(006-009) -> C 注释(010-017) -> D 启用 RLS(018-022)
--   -> E 表级授权(023-028) -> F helper 函数(029-031) -> G 行级策略(032-063)
--   -> H 高风险 RPC(064-069)
--   GRANT 必须先于 CREATE POLICY；helper 必须先于引用它的策略。
--
-- 高风险语句：064-069 为 SECURITY DEFINER 函数及其 EXECUTE 授权，执行前需 UI 确认。
--   平台已实测接受 SECURITY DEFINER，主方案已落地（见 DATA-CONTRACT.md 第 6 节）。
--   若另环境拒绝创建，停止执行 064-069，改用第 6 节 Plan B（历史备选保留）。
--
-- 身份列一律 TEXT：(auth.uid())::text 返回 text，不是 uuid。
-- =====================================================================


-- =====================================================================
-- A. 建表（依赖顺序：rooms -> members/entries -> blocks -> history）
-- =====================================================================

-- [001] mode=migrate
CREATE TABLE public.rooms (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  title        TEXT NOT NULL,
  invite_code  TEXT NOT NULL,
  creator_id   TEXT NOT NULL DEFAULT (auth.uid())::text,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT rooms_invite_code_key UNIQUE (invite_code),
  CONSTRAINT rooms_title_len CHECK (length(trim(title)) BETWEEN 1 AND 80)
);

-- [002] mode=migrate
CREATE TABLE public.members (
  id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  room_id    BIGINT NOT NULL REFERENCES public.rooms(id) ON DELETE CASCADE,
  owner_id   TEXT NOT NULL DEFAULT (auth.uid())::text,
  nickname   TEXT NOT NULL,
  role       TEXT NOT NULL DEFAULT 'member',
  joined_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_seen  TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT members_room_owner_key UNIQUE (room_id, owner_id),
  CONSTRAINT members_nickname_len CHECK (length(trim(nickname)) BETWEEN 1 AND 24),
  CONSTRAINT members_role_chk CHECK (role IN ('creator','member'))
);

-- [003] mode=migrate
CREATE TABLE public.entries (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  room_id      BIGINT NOT NULL REFERENCES public.rooms(id),
  diary_date   DATE NOT NULL,
  title        TEXT NOT NULL,
  created_by   TEXT NOT NULL DEFAULT (auth.uid())::text,
  created_name TEXT NOT NULL,
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_name TEXT,
  CONSTRAINT entries_title_len CHECK (length(trim(title)) BETWEEN 1 AND 120)
);

-- [004] mode=migrate
CREATE TABLE public.blocks (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  entry_id     BIGINT NOT NULL REFERENCES public.entries(id) ON DELETE CASCADE,
  room_id      BIGINT NOT NULL,
  position     INT NOT NULL,
  content      TEXT NOT NULL,
  author_id    TEXT NOT NULL DEFAULT (auth.uid())::text,
  author_name  TEXT NOT NULL,
  editor_name  TEXT,
  version      INT NOT NULL DEFAULT 1,
  client_token TEXT NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT blocks_client_token_key UNIQUE (client_token),
  CONSTRAINT blocks_content_nonempty CHECK (length(trim(content)) > 0)
);

-- [005] mode=migrate
CREATE TABLE public.history (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  room_id        BIGINT NOT NULL,
  entry_id       BIGINT NOT NULL,
  block_id       BIGINT,
  op             TEXT NOT NULL,
  before_content TEXT,
  after_content  TEXT,
  actor_id       TEXT NOT NULL DEFAULT (auth.uid())::text,
  actor_name     TEXT NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);


-- =====================================================================
-- B. 索引
-- 三个 UNIQUE 已由 001/002/004 的表级约束建立（PostgreSQL 自动建唯一索引）：
--   rooms(invite_code) / members(room_id, owner_id) / blocks(client_token)
-- 以下 4 条为普通检索索引。
-- =====================================================================

-- [006] mode=migrate
CREATE INDEX IF NOT EXISTS idx_blocks_entry_position ON public.blocks (entry_id, position);

-- [007] mode=migrate
CREATE INDEX IF NOT EXISTS idx_blocks_room_updated ON public.blocks (room_id, updated_at);

-- [008] mode=migrate
CREATE INDEX IF NOT EXISTS idx_entries_room_date ON public.entries (room_id, diary_date DESC);

-- [009] mode=migrate
CREATE INDEX IF NOT EXISTS idx_history_room_entry_created ON public.history (room_id, entry_id, created_at DESC);


-- =====================================================================
-- C. 注释（每条独立成句）
-- =====================================================================

-- [010] mode=migrate
COMMENT ON TABLE public.rooms IS '共享日记本；invite_code 唯一，由 create_room 生成，形如 DIARY-XXXXXX';

-- [011] mode=migrate
COMMENT ON TABLE public.members IS '成员名录与在线心跳；不开放客户端 INSERT，加入只能经 join_room';

-- [012] mode=migrate
COMMENT ON TABLE public.entries IS '日记篇；按 room_id + diary_date DESC 检索';

-- [013] mode=migrate
COMMENT ON TABLE public.blocks IS '条目块；version 为乐观锁，client_token 为幂等键';

-- [014] mode=migrate
COMMENT ON TABLE public.history IS '修改历史；append-only，无 FK、无 UPDATE/DELETE 授权与策略';

-- [015] mode=migrate
COMMENT ON COLUMN public.blocks.version IS '每次成功更新自增 1；UPDATE 必须同时带 eq(version, v) 条件';

-- [016] mode=migrate
COMMENT ON COLUMN public.blocks.client_token IS '客户端生成并固定的 UUID；UNIQUE 使重复保存命中 23505 后按已保存处理';

-- [017] mode=migrate
COMMENT ON COLUMN public.history.op IS '允许值：create_block / edit_block / delete_block / create_entry / rename_entry / restore';


-- =====================================================================
-- D. 启用行级安全（全部 5 张表）
-- =====================================================================

-- [018] mode=migrate
ALTER TABLE public.rooms ENABLE ROW LEVEL SECURITY;

-- [019] mode=migrate
ALTER TABLE public.members ENABLE ROW LEVEL SECURITY;

-- [020] mode=migrate
ALTER TABLE public.entries ENABLE ROW LEVEL SECURITY;

-- [021] mode=migrate
ALTER TABLE public.blocks ENABLE ROW LEVEL SECURITY;

-- [022] mode=migrate
ALTER TABLE public.history ENABLE ROW LEVEL SECURITY;


-- =====================================================================
-- E. 表级授权（第一道门；必须先于 CREATE POLICY）
-- rooms 不给 INSERT（走 create_room）；members 不给 INSERT（走 join_room）；
-- members 的 UPDATE 只授权 nickname / last_seen 两列，防止自提权改 role；
-- history 只授权 SELECT / INSERT，从 ACL 与 POLICY 两道门锁定 append-only。
-- =====================================================================

-- [023] mode=migrate
GRANT SELECT, UPDATE, DELETE ON TABLE public.rooms TO authenticated, anon;

-- [024] mode=migrate
GRANT SELECT, DELETE ON TABLE public.members TO authenticated, anon;

-- [025] mode=migrate
GRANT UPDATE (nickname, last_seen) ON TABLE public.members TO authenticated, anon;

-- [026] mode=migrate
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.entries TO authenticated, anon;

-- [027] mode=migrate
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.blocks TO authenticated, anon;

-- [028] mode=migrate
GRANT SELECT, INSERT ON TABLE public.history TO authenticated, anon;


-- =====================================================================
-- F. helper 函数（SECURITY INVOKER，必须先于引用它的策略）
-- members 的 SELECT 策略用 USING (true)，因此该函数查 members 不会自引用递归。
-- SET search_path = public 防止 search_path 劫持；表引用全部带 public 限定。
-- =====================================================================

-- [029] mode=migrate
CREATE OR REPLACE FUNCTION public.is_room_member(p_room bigint)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.members m
    WHERE m.room_id = p_room
      AND m.owner_id = (auth.uid())::text
  );
$$;

-- [030] mode=migrate
REVOKE EXECUTE ON FUNCTION public.is_room_member(bigint) FROM PUBLIC;

-- [031] mode=migrate
GRANT EXECUTE ON FUNCTION public.is_room_member(bigint) TO authenticated;


-- =====================================================================
-- G. 行级策略（第二道门；每条先 DROP POLICY IF EXISTS 保证幂等）
-- 全部策略仅 TO authenticated；表级 GRANT（023-028）仍给 authenticated 与 anon 两个角色。
-- 未登录会话 role=anon 不命中任何行级策略，AC-01 由 DB 与客户端双保险。
-- PostgreSQL 无 CREATE POLICY IF NOT EXISTS 语法。
-- =====================================================================

-- rooms：SELECT 仅房间成员可见，邀请码不对全体登录用户暴露；UPDATE / DELETE 仅 creator。无 INSERT 策略。
-- [032] mode=migrate
DROP POLICY IF EXISTS rooms_select ON public.rooms;

-- [033] mode=migrate
CREATE POLICY rooms_select ON public.rooms FOR SELECT TO authenticated USING (public.is_room_member(id));

-- [034] mode=migrate
DROP POLICY IF EXISTS rooms_update ON public.rooms;

-- [035] mode=migrate
CREATE POLICY rooms_update ON public.rooms FOR UPDATE TO authenticated USING (creator_id = (auth.uid())::text) WITH CHECK (creator_id = (auth.uid())::text);

-- [036] mode=migrate
DROP POLICY IF EXISTS rooms_delete ON public.rooms;

-- [037] mode=migrate
CREATE POLICY rooms_delete ON public.rooms FOR DELETE TO authenticated USING (creator_id = (auth.uid())::text);

-- members：SELECT 必须 USING (true) 以避免 helper 自引用递归；无 INSERT 策略。
-- [038] mode=migrate
DROP POLICY IF EXISTS members_select ON public.members;

-- [039] mode=migrate
CREATE POLICY members_select ON public.members FOR SELECT TO authenticated USING (true);

-- [040] mode=migrate
DROP POLICY IF EXISTS members_update ON public.members;

-- [041] mode=migrate
CREATE POLICY members_update ON public.members FOR UPDATE TO authenticated USING (owner_id = (auth.uid())::text) WITH CHECK (owner_id = (auth.uid())::text);

-- [042] mode=migrate
DROP POLICY IF EXISTS members_delete ON public.members;

-- [043] mode=migrate
CREATE POLICY members_delete ON public.members FOR DELETE TO authenticated USING (EXISTS (SELECT 1 FROM public.rooms r WHERE r.id = members.room_id AND r.creator_id = (auth.uid())::text));

-- entries：SELECT / INSERT / UPDATE / DELETE 均以成员身份判定。
-- [044] mode=migrate
DROP POLICY IF EXISTS entries_select ON public.entries;

-- [045] mode=migrate
CREATE POLICY entries_select ON public.entries FOR SELECT TO authenticated USING (public.is_room_member(room_id));

-- [046] mode=migrate
DROP POLICY IF EXISTS entries_insert ON public.entries;

-- [047] mode=migrate
CREATE POLICY entries_insert ON public.entries FOR INSERT TO authenticated WITH CHECK (public.is_room_member(room_id));

-- [048] mode=migrate
DROP POLICY IF EXISTS entries_update ON public.entries;

-- [049] mode=migrate
CREATE POLICY entries_update ON public.entries FOR UPDATE TO authenticated USING (public.is_room_member(room_id)) WITH CHECK (public.is_room_member(room_id));

-- [050] mode=migrate
DROP POLICY IF EXISTS entries_delete ON public.entries;

-- [051] mode=migrate
CREATE POLICY entries_delete ON public.entries FOR DELETE TO authenticated USING (public.is_room_member(room_id));

-- blocks：并发控制核心表，四条策略与 entries 同构。
-- [052] mode=migrate
DROP POLICY IF EXISTS blocks_select ON public.blocks;

-- [053] mode=migrate
CREATE POLICY blocks_select ON public.blocks FOR SELECT TO authenticated USING (public.is_room_member(room_id));

-- [054] mode=migrate
DROP POLICY IF EXISTS blocks_insert ON public.blocks;

-- [055] mode=migrate
CREATE POLICY blocks_insert ON public.blocks FOR INSERT TO authenticated WITH CHECK (public.is_room_member(room_id));

-- [056] mode=migrate
DROP POLICY IF EXISTS blocks_update ON public.blocks;

-- [057] mode=migrate
CREATE POLICY blocks_update ON public.blocks FOR UPDATE TO authenticated USING (public.is_room_member(room_id)) WITH CHECK (public.is_room_member(room_id));

-- [058] mode=migrate
DROP POLICY IF EXISTS blocks_delete ON public.blocks;

-- [059] mode=migrate
CREATE POLICY blocks_delete ON public.blocks FOR DELETE TO authenticated USING (public.is_room_member(room_id));

-- history：仅 SELECT / INSERT；不开放 UPDATE / DELETE（追加只读）。
-- [060] mode=migrate
DROP POLICY IF EXISTS history_select ON public.history;

-- [061] mode=migrate
CREATE POLICY history_select ON public.history FOR SELECT TO authenticated USING (public.is_room_member(room_id));

-- [062] mode=migrate
DROP POLICY IF EXISTS history_insert ON public.history;

-- [063] mode=migrate
CREATE POLICY history_insert ON public.history FOR INSERT TO authenticated WITH CHECK (public.is_room_member(room_id));


-- =====================================================================
-- H. 高风险段：SECURITY DEFINER 函数及其 EXECUTE 授权
-- 本段 064-069 共 6 条，执行前需 UI 确认。
-- 原因：SECURITY DEFINER 以函数 owner 身份运行，绕过 RLS 与表级 GRANT；
--       这是「建房间 + 插 creator 成员原子化」「加入必须持邀请码」的唯一实现方式。
-- 收紧措施：SET search_path = public、表引用全限定、REVOKE FROM PUBLIC 后
--           仅 GRANT EXECUTE TO authenticated。
-- 若平台拒绝，停止执行本段，改用 docs/DATA-CONTRACT.md 第 6 节 Plan B。
-- =====================================================================

-- 高风险需 UI 确认：SECURITY DEFINER
-- [064] mode=migrate
CREATE OR REPLACE FUNCTION public.create_room(p_title text, p_nickname text)
RETURNS TABLE(room_id bigint, invite_code text)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
#variable_conflict use_column
DECLARE
  v_uid     text;
  v_code    text;
  v_room_id bigint;
BEGIN
  v_uid  := (auth.uid())::text;
  v_code := 'DIARY-' || upper(substr(md5(random()::text || clock_timestamp()::text || v_uid), 1, 6));
  INSERT INTO public.rooms (title, invite_code, creator_id)
  VALUES (trim(p_title), v_code, v_uid)
  RETURNING id INTO v_room_id;
  INSERT INTO public.members (room_id, owner_id, nickname, role)
  VALUES (v_room_id, v_uid, trim(p_nickname), 'creator');
  RETURN QUERY SELECT v_room_id, v_code;
END;
$$;

-- 高风险需 UI 确认：EXECUTE 收紧
-- [065] mode=migrate
REVOKE EXECUTE ON FUNCTION public.create_room(text, text) FROM PUBLIC;

-- 高风险需 UI 确认：EXECUTE 收紧
-- [066] mode=migrate
GRANT EXECUTE ON FUNCTION public.create_room(text, text) TO authenticated;

-- 高风险需 UI 确认：SECURITY DEFINER
-- [067] mode=migrate
CREATE OR REPLACE FUNCTION public.join_room(p_code text, p_nickname text)
RETURNS TABLE(room_id bigint, room_title text)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
#variable_conflict use_column
DECLARE
  v_uid     text;
  v_room_id bigint;
  v_title   text;
BEGIN
  v_uid := (auth.uid())::text;
  SELECT r.id, r.title
    INTO v_room_id, v_title
    FROM public.rooms r
   WHERE r.invite_code = upper(trim(p_code));
  IF v_room_id IS NULL THEN
    RAISE EXCEPTION 'INVALID_INVITE_CODE';
  END IF;
  INSERT INTO public.members (room_id, owner_id, nickname, role)
  VALUES (v_room_id, v_uid, trim(p_nickname), 'member')
  ON CONFLICT (room_id, owner_id) DO UPDATE
    SET nickname  = EXCLUDED.nickname,
        last_seen = now();
  RETURN QUERY SELECT v_room_id, v_title;
END;
$$;

-- 高风险需 UI 确认：EXECUTE 收紧
-- [068] mode=migrate
REVOKE EXECUTE ON FUNCTION public.join_room(text, text) FROM PUBLIC;

-- 高风险需 UI 确认：EXECUTE 收紧
-- [069] mode=migrate
GRANT EXECUTE ON FUNCTION public.join_room(text, text) TO authenticated;

-- =====================================================================
-- v2.0 增量（阅读模式 / 批注 / 日期锁定）—— 编号 070-092
-- 本节按实况执行；001-069 为 v1.0 基线。
-- =====================================================================

-- [070] mode=migrate
ALTER TABLE public.entries ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- [071] mode=migrate
ALTER TABLE public.entries ADD COLUMN IF NOT EXISTS is_backfill BOOLEAN NOT NULL DEFAULT false;

-- [072] mode=migrate
CREATE TABLE IF NOT EXISTS public.annotations (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  room_id BIGINT NOT NULL, entry_id BIGINT NOT NULL, block_id BIGINT NOT NULL,
  start_offset INT NOT NULL CHECK (start_offset >= 0),
  end_offset INT NOT NULL CHECK (end_offset > start_offset),
  quote TEXT NOT NULL CHECK (length(trim(quote)) > 0),
  kind TEXT NOT NULL CHECK (kind IN ('comment','emoji','highlight')),
  content TEXT,
  color TEXT CHECK (color IN ('yellow','green','red')),
  actor_id TEXT NOT NULL DEFAULT (auth.uid())::text,
  actor_name TEXT NOT NULL,
  client_token TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT annotations_client_token_key UNIQUE (client_token),
  CONSTRAINT annotations_payload_chk CHECK (
    (kind = 'highlight' AND color IS NOT NULL) OR
    (kind IN ('comment','emoji') AND length(trim(coalesce(content,''))) > 0)
  )
);

-- [073] mode=migrate
CREATE INDEX IF NOT EXISTS idx_annotations_entry_block ON public.annotations (entry_id, block_id, start_offset);

-- [074] mode=migrate
CREATE INDEX IF NOT EXISTS idx_annotations_room_created ON public.annotations (room_id, created_at DESC);

-- [075] mode=migrate
ALTER TABLE public.annotations ENABLE ROW LEVEL SECURITY;

-- [076] mode=migrate
GRANT SELECT, INSERT, DELETE ON TABLE public.annotations TO authenticated, anon;

-- [077] mode=migrate
DROP POLICY IF EXISTS annotations_select ON public.annotations;

-- [078] mode=migrate
CREATE POLICY annotations_select ON public.annotations FOR SELECT TO authenticated USING (public.is_room_member(room_id));

-- [079] mode=migrate
CREATE POLICY annotations_insert ON public.annotations FOR INSERT TO authenticated WITH CHECK (public.is_room_member(room_id) AND actor_id = (auth.uid())::text);

-- [080] mode=migrate
CREATE POLICY annotations_delete ON public.annotations FOR DELETE TO authenticated USING (actor_id = (auth.uid())::text AND public.is_room_member(room_id));

-- [081] mode=migrate
CREATE OR REPLACE FUNCTION public.is_entry_author(p_entry bigint) RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$ SELECT EXISTS (SELECT 1 FROM public.entries e WHERE e.id = p_entry AND e.created_by = (auth.uid())::text) $$;

-- [082] mode=migrate
REVOKE EXECUTE ON FUNCTION public.is_entry_author(bigint) FROM PUBLIC;

-- [083] mode=migrate
GRANT EXECUTE ON FUNCTION public.is_entry_author(bigint) TO authenticated;

-- [084] mode=migrate 高风险需 UI 确认：SECURITY DEFINER 触发器函数
CREATE OR REPLACE FUNCTION public.entries_lock_origin() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$ BEGIN IF NEW.diary_date IS DISTINCT FROM OLD.diary_date THEN RAISE EXCEPTION 'ENTRY_DATE_LOCKED'; END IF; IF NEW.created_by IS DISTINCT FROM OLD.created_by OR NEW.created_name IS DISTINCT FROM OLD.created_name OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN RAISE EXCEPTION 'ENTRY_AUTHOR_LOCKED'; END IF; RETURN NEW; END $$;

-- [085] mode=migrate
DROP TRIGGER IF EXISTS trg_entries_lock_origin ON public.entries;

-- [086] mode=migrate
CREATE TRIGGER trg_entries_lock_origin BEFORE UPDATE ON public.entries FOR EACH ROW EXECUTE FUNCTION public.entries_lock_origin();

-- 收紧写权限：只有篇的最初设立者可改正文（前端隐藏只是体验层，服务端为准）
-- [087] mode=migrate
DROP POLICY IF EXISTS entries_update ON public.entries;

-- [088] mode=migrate
CREATE POLICY entries_update ON public.entries FOR UPDATE TO authenticated USING (created_by = (auth.uid())::text) WITH CHECK (created_by = (auth.uid())::text);

-- [089] mode=migrate
DROP POLICY IF EXISTS entries_delete ON public.entries;

-- [090] mode=migrate
CREATE POLICY entries_delete ON public.entries FOR DELETE TO authenticated USING (created_by = (auth.uid())::text);

-- [091] mode=migrate
DROP POLICY IF EXISTS blocks_insert ON public.blocks;

-- [092] mode=migrate
CREATE POLICY blocks_insert ON public.blocks FOR INSERT TO authenticated WITH CHECK (public.is_room_member(room_id) AND public.is_entry_author(entry_id));

-- [093] mode=migrate
DROP POLICY IF EXISTS blocks_update ON public.blocks;

-- [094] mode=migrate
CREATE POLICY blocks_update ON public.blocks FOR UPDATE TO authenticated USING (public.is_entry_author(entry_id)) WITH CHECK (public.is_entry_author(entry_id));

-- [095] mode=migrate
DROP POLICY IF EXISTS blocks_delete ON public.blocks;

-- [096] mode=migrate
CREATE POLICY blocks_delete ON public.blocks FOR DELETE TO authenticated USING (public.is_entry_author(entry_id));

-- =====================================================================
-- v3.1 增量：新建日记本需要许可码 —— 编号 097-100
-- 许可码只在数据库内比对，前端只透传用户输入，不保存也不缓存明文。
-- rooms 未授予客户端 INSERT（[023]），create_room 是唯一创建入口，
-- 因此旧签名必须删掉，否则两参版仍然可调，等于没上锁。
-- 改码：只改 [098] 里的 c_license，再重跑 097-100 即可。
-- =====================================================================

-- [097] mode=migrate
DROP FUNCTION IF EXISTS public.create_room(text, text);

-- [098] mode=migrate
CREATE OR REPLACE FUNCTION public.create_room(p_title text, p_nickname text, p_license text)
RETURNS TABLE(room_id bigint, invite_code text)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
#variable_conflict use_column
DECLARE
  v_uid     text;
  v_code    text;
  v_room_id bigint;
  -- 唯一许可码；改这一行即改码，随后重跑 097-100。
  c_license CONSTANT text := '0820';
BEGIN
  -- 先判码再落库：码错时不产生任何 rooms / members 残留。
  IF p_license IS NULL OR btrim(p_license) <> c_license THEN
    RAISE EXCEPTION 'LICENSE_INVALID';
  END IF;
  v_uid  := (auth.uid())::text;
  v_code := 'DIARY-' || upper(substr(md5(random()::text || clock_timestamp()::text || v_uid), 1, 6));
  INSERT INTO public.rooms (title, invite_code, creator_id)
  VALUES (trim(p_title), v_code, v_uid)
  RETURNING id INTO v_room_id;
  INSERT INTO public.members (room_id, owner_id, nickname, role)
  VALUES (v_room_id, v_uid, trim(p_nickname), 'creator');
  RETURN QUERY SELECT v_room_id, v_code;
END;
$$;

-- [099] mode=migrate
REVOKE EXECUTE ON FUNCTION public.create_room(text, text, text) FROM PUBLIC;

-- [100] mode=migrate
GRANT EXECUTE ON FUNCTION public.create_room(text, text, text) TO authenticated;

-- [101] mode=migrate
-- 平台为新函数自动授予 anon 执行权（见 proacl），REVOKE FROM PUBLIC 不会收走它。
-- 创建日记本必须是登录用户，这里显式收回 anon，与「仅 authenticated 可建」的意图一致。
REVOKE EXECUTE ON FUNCTION public.create_room(text, text, text) FROM anon;

-- =====================================================================
-- 过渡兼容：[102]/[103] 是「扩展-收缩」里的临时垫片，不是最终形态。
-- 线上旧前端只会调两参版，若此时只留三参版，线上「创建日记本」会直接报
-- PGRST202 找不到函数。因此新前端发布前保留旧签名；
-- **新前端上线后必须执行 [104] 把垫片删掉**，否则许可码可被旧签名绕过。
-- =====================================================================

-- [102] mode=migrate
CREATE OR REPLACE FUNCTION public.create_room(p_title text, p_nickname text)
RETURNS TABLE(room_id bigint, invite_code text)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
#variable_conflict use_column
DECLARE
  v_uid     text;
  v_code    text;
  v_room_id bigint;
BEGIN
  v_uid  := (auth.uid())::text;
  v_code := 'DIARY-' || upper(substr(md5(random()::text || clock_timestamp()::text || v_uid), 1, 6));
  INSERT INTO public.rooms (title, invite_code, creator_id)
  VALUES (trim(p_title), v_code, v_uid)
  RETURNING id INTO v_room_id;
  INSERT INTO public.members (room_id, owner_id, nickname, role)
  VALUES (v_room_id, v_uid, trim(p_nickname), 'creator');
  RETURN QUERY SELECT v_room_id, v_code;
END;
$$;

-- [103] mode=migrate
GRANT EXECUTE ON FUNCTION public.create_room(text, text) TO authenticated;

-- [104] mode=migrate
-- 新前端发布后执行：删掉垫片，许可码成为唯一入口。
DROP FUNCTION IF EXISTS public.create_room(text, text);

-- =====================================================================
-- v3.2 增量：富文本标记 + 今日字数统计 —— 编号 105-111
-- 正文仍是纯文本，格式存成「字符区间」数组，因此批注偏移、字数、
-- 版本锁、历史比对全部照旧可用，不会因为加粗而错位。
-- marks 元素形如 {"s":0,"e":8,"b":true,"u":true,"st":true,"c":"#B4453C"}，
-- 只写出现过的键；服务端只校验「是数组且不超过 400 段」。
-- =====================================================================

-- [105] mode=migrate
ALTER TABLE public.blocks ADD COLUMN IF NOT EXISTS marks jsonb NOT NULL DEFAULT '[]'::jsonb;

-- [106] mode=migrate
ALTER TABLE public.blocks DROP CONSTRAINT IF EXISTS blocks_marks_chk;

-- [107] mode=migrate
ALTER TABLE public.blocks ADD CONSTRAINT blocks_marks_chk
  CHECK (jsonb_typeof(marks) = 'array' AND jsonb_array_length(marks) <= 400);

-- [108] mode=migrate
COMMENT ON COLUMN public.blocks.marks IS '正文格式区间数组：s/e 为字符偏移，b 加粗 / u 下划线 / st 删除线 / c 颜色';

-- [109] mode=migrate
CREATE OR REPLACE FUNCTION public.room_word_stats(p_room bigint, p_date date)
RETURNS TABLE(owner_id text, chars bigint)
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = public
AS $$
  SELECT b.author_id, sum(char_length(regexp_replace(b.content, '\s', '', 'g')))::bigint
    FROM public.blocks b
    JOIN public.entries e ON e.id = b.entry_id
   WHERE b.room_id = p_room
     AND e.diary_date = p_date
     AND public.is_room_member(p_room)
   GROUP BY b.author_id;
$$;

-- [110] mode=migrate
REVOKE EXECUTE ON FUNCTION public.room_word_stats(bigint, date) FROM PUBLIC;

-- [111] mode=migrate
GRANT EXECUTE ON FUNCTION public.room_word_stats(bigint, date) TO authenticated;

-- =====================================================================
-- v4.0 增量：每日写作提醒 —— 编号 112-119
-- 一人一条，按账号维度存；微信 openid 由服务号后台回写，客户端只读不写。
-- =====================================================================

-- [112] mode=migrate
CREATE TABLE IF NOT EXISTS public.reminders (
  owner_id     text PRIMARY KEY DEFAULT (auth.uid())::text,
  remind_time  time NOT NULL DEFAULT '21:00',
  enabled      boolean NOT NULL DEFAULT false,
  wx_bind_code text,
  wx_openid    text,
  wx_bound_at  timestamptz,
  last_sent_on date,
  updated_at   timestamptz NOT NULL DEFAULT now()
);

-- [113] mode=migrate
ALTER TABLE public.reminders ENABLE ROW LEVEL SECURITY;

-- [114] mode=migrate
GRANT SELECT, INSERT, UPDATE ON TABLE public.reminders TO authenticated;

-- [115] mode=migrate
DROP POLICY IF EXISTS reminders_select_own ON public.reminders;

-- [116] mode=migrate
CREATE POLICY reminders_select_own ON public.reminders FOR SELECT TO authenticated USING (owner_id = (auth.uid())::text);

-- [117] mode=migrate
DROP POLICY IF EXISTS reminders_insert_own ON public.reminders;

-- [118] mode=migrate
CREATE POLICY reminders_insert_own ON public.reminders FOR INSERT TO authenticated WITH CHECK (owner_id = (auth.uid())::text);

-- [119] mode=migrate
DROP POLICY IF EXISTS reminders_update_own ON public.reminders;

-- [120] mode=migrate
CREATE POLICY reminders_update_own ON public.reminders FOR UPDATE TO authenticated USING (owner_id = (auth.uid())::text) WITH CHECK (owner_id = (auth.uid())::text);

-- [121] mode=migrate
CREATE UNIQUE INDEX IF NOT EXISTS reminders_bind_code_key ON public.reminders (wx_bind_code) WHERE wx_bind_code IS NOT NULL;

-- [122] mode=migrate
COMMENT ON TABLE public.reminders IS '每日写作提醒；wx_openid 由服务号后台以 service_role 回写，客户端不可写该列';

-- =====================================================================
-- v4.2 增量：删除整篇日记（仅限本人创建）—— 编号 123-126
-- annotations / history 没有外键指向 entries，不显式清理会留下孤儿行；
-- blocks 有 ON DELETE CASCADE，删 entries 时自动带走。
-- =====================================================================

-- [123] mode=migrate
-- FOR UPDATE 消掉「校验后被并发删掉仍报成功」的竞态；RETURNING 把假成功变显式异常。
CREATE OR REPLACE FUNCTION public.delete_entry(p_entry bigint)
RETURNS bigint
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_uid     text := (auth.uid())::text;
  v_owner   text;
  v_deleted bigint;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'NOT_AUTHED'; END IF;

  SELECT created_by INTO v_owner FROM public.entries WHERE id = p_entry FOR UPDATE;
  IF v_owner IS NULL THEN RAISE EXCEPTION 'ENTRY_NOT_FOUND'; END IF;
  -- 越权拦截：不是本人创建的篇，一律拒绝，且不删任何数据。
  IF v_owner IS DISTINCT FROM v_uid THEN RAISE EXCEPTION 'NOT_ENTRY_CREATOR'; END IF;

  DELETE FROM public.annotations WHERE entry_id = p_entry;
  DELETE FROM public.history     WHERE entry_id = p_entry;
  DELETE FROM public.entries     WHERE id = p_entry RETURNING id INTO v_deleted;
  IF v_deleted IS NULL THEN RAISE EXCEPTION 'ENTRY_NOT_FOUND'; END IF;
  RETURN v_deleted;
END;
$$;

-- [124] mode=migrate
REVOKE EXECUTE ON FUNCTION public.delete_entry(bigint) FROM PUBLIC;

-- [125] mode=migrate
GRANT EXECUTE ON FUNCTION public.delete_entry(bigint) TO authenticated;

-- [126] mode=migrate
REVOKE EXECUTE ON FUNCTION public.delete_entry(bigint) FROM anon;

-- =====================================================================
-- v4.2 增量：下线微信绑定模块 + 收紧 RPC 授权 —— 编号 127-132
-- 微信通道从未真正打通（缺服务号凭据与定时任务），留着只会误导用户。
-- 提醒本体（owner_id / remind_time / enabled / last_sent_on / updated_at）不变，
-- RLS 三策略只依赖 owner_id，不受影响。
--
-- 上线顺序（重要）：先发布去掉 wx_* 写入的新前端，再执行 127-131。
-- 否则旧前端 upsert 已删除的列会报 PostgREST 400 / PGRST204。
-- =====================================================================

-- [127] mode=migrate
DROP INDEX IF EXISTS public.reminders_bind_code_key;

-- [128] mode=migrate
ALTER TABLE public.reminders DROP COLUMN IF EXISTS wx_bind_code;

-- [129] mode=migrate
ALTER TABLE public.reminders DROP COLUMN IF EXISTS wx_openid;

-- [130] mode=migrate
ALTER TABLE public.reminders DROP COLUMN IF EXISTS wx_bound_at;

-- [131] mode=migrate
COMMENT ON TABLE public.reminders IS '每日写作提醒；一人一条按账号维度存，remind_time/enabled 由客户端维护，通知走系统级渠道';

-- [132] mode=migrate
-- 平台会为新函数自动授予 anon 执行权，CREATE OR REPLACE 后复核一次。
REVOKE EXECUTE ON FUNCTION public.delete_entry(bigint) FROM PUBLIC, anon;
