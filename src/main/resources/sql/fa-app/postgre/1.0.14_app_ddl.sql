-- ------------------------- info -------------------------
-- @@ver: 1_000_014
-- @@info: 修复历史APK版本显式写入主键导致的自增序列落后
-- ------------------------- info -------------------------

DO $$
DECLARE
    version_seq regclass := pg_get_serial_sequence('app_apk_version', 'id');
    max_id bigint;
    next_id bigint;
BEGIN
    -- 阻止并发写入，包含逻辑删除记录，避免重用已有主键。
    LOCK TABLE app_apk_version IN SHARE ROW EXCLUSIVE MODE;
    SELECT MAX(id) INTO max_id FROM app_apk_version;
    EXECUTE format('SELECT last_value + is_called::int FROM %s', version_seq) INTO next_id;
    IF next_id <= max_id THEN
        PERFORM setval(version_seq, max_id, true);
    END IF;
END $$;
