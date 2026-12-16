-- =====================================================================
-- JSON 谓词 与 生成列 的对比
-- =====================================================================
-- 问题长什么样：埋点事件把属性都塞在 payload 这一个 JSON 列里，产品后来要
-- 「最近 7 天的热门内容」，于是查询一开始就长成了 JSON 谓词：
--
--     WHERE payload->>'$.contentId' = ?
--       AND payload->>'$.eventType' IN ('view','click')
--
-- MySQL 没法为它用上索引：每一行都要先把列改写出来才能比较，优化器只能全表扫。
--
-- 下面这张表本身还带着 event_type 和 content_id 两个真列。这是故意的，也是原始
-- 项目的真实形状：这两列是别的接口顺手提升出来的，而这个新查询跑偏到了 JSON 路径上。
-- 所以后面有两个不同的修法：把查询改回真列（最便宜，前提是真列能覆盖这个场景），
-- 以及下面用生成列（对付字段确实只存在于 payload 里的情况）。第 5 步会把两者分清楚。
--
-- 下面是约 9.9 万行上的实测差异；从头到尾跑一遍，逐步看 EXPLAIN 的输出。
--
-- 复现：
--   mysql -u root -p < sql/index_tuning.sql
-- =====================================================================

DROP TABLE IF EXISTS analytics_event;

CREATE TABLE analytics_event (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    tenant_id   BIGINT UNSIGNED NOT NULL,
    event_type  VARCHAR(32)     NOT NULL,
    content_id  BIGINT UNSIGNED NOT NULL,
    created_at  DATETIME        NOT NULL,
    payload     JSON            NOT NULL,
    PRIMARY KEY (id),
    KEY idx_tenant_created (tenant_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 1. 造一个真实点的量级：30 天 x 约 3300 条/天。
INSERT INTO analytics_event (tenant_id, event_type, content_id, created_at, payload)
WITH RECURSIVE seq (n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < 99000
)
SELECT
    1,
    ELT(1 + (n % 6), 'view', 'click', 'login', 'intent', 'article', 'ai_chat'),
    1 + (n % 500),
    NOW() - INTERVAL (n % 30) DAY,
    JSON_OBJECT(
        'contentId', 1 + (n % 500),
        'eventType', ELT(1 + (n % 6), 'view', 'click', 'login', 'intent', 'article', 'ai_chat'),
        'dwellMs', (n * 37) % 60000,
        'source', ELT(1 + (n % 3), 'miniapp', 'web', 'admin')
    )
FROM seq;

-- ---------------------------------------------------------------------
-- 第 1 步 —— 最初写出来的那条查询。484ms，type=ALL，rows=98724。
-- ---------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT payload->>'$.contentId' AS content_id, COUNT(*) AS hits
FROM analytics_event
WHERE payload->>'$.eventType' IN ('view', 'click')
  AND created_at >= NOW() - INTERVAL 7 DAY
GROUP BY content_id
ORDER BY hits DESC
LIMIT 20;

-- ---------------------------------------------------------------------
-- 第 2 步 —— 最直观的修法：给涉及的四列建一个索引。
-- 依然全表扫（512ms）。谓词不在真列上，任何联合索引都满足不了它，
-- MySQL 只能先扫再过滤。
-- ---------------------------------------------------------------------
ALTER TABLE analytics_event
    ADD INDEX idx_type_content_time (event_type, content_id, created_at, tenant_id);

EXPLAIN ANALYZE
SELECT payload->>'$.contentId' AS content_id, COUNT(*) AS hits
FROM analytics_event
WHERE payload->>'$.eventType' IN ('view', 'click')
  AND created_at >= NOW() - INTERVAL 7 DAY
GROUP BY content_id
ORDER BY hits DESC
LIMIT 20;

-- ---------------------------------------------------------------------
-- 第 3 步 —— VIRTUAL 生成列把 JSON 路径变成一个真实、可索引的列。
-- 行里不会多存一份数据，值是读的时候从 JSON 文档里算出来的。
-- ---------------------------------------------------------------------
ALTER TABLE analytics_event
    ADD COLUMN event_type_gen VARCHAR(32)
        GENERATED ALWAYS AS (payload->>'$.eventType') VIRTUAL,
    ADD COLUMN content_id_gen BIGINT UNSIGNED
        GENERATED ALWAYS AS (CAST(payload->>'$.contentId' AS UNSIGNED)) VIRTUAL;

-- 生成列上的覆盖索引：时间做范围，类型做等值。
ALTER TABLE analytics_event
    ADD INDEX idx_event_type_time (event_type_gen, created_at, content_id_gen);

EXPLAIN ANALYZE
SELECT content_id_gen AS content_id, COUNT(*) AS hits
FROM analytics_event
WHERE event_type_gen IN ('view', 'click')
  AND created_at >= NOW() - INTERVAL 7 DAY
GROUP BY content_id_gen
ORDER BY hits DESC
LIMIT 20;
-- 90.1ms，快了 5.4 倍，执行计划里能看到走了 idx_event_type_time 的 range。

-- ---------------------------------------------------------------------
-- 第 4 步 —— 为什么「干脆把列全塞进索引」那一版更差。
--
-- 四列索引 (event_type, content_id, created_at, tenant_id) 看着更有用，
-- 但它逼优化器在「低基数的首列」和「几乎要整块读完的宽索引」之间二选一。
-- 实测：仍然 ALL，512ms。
--
-- 这次得出来的经验法则：索引第一列应该是 WHERE 里做等值、且取值种类少的那个，
-- 做范围的那一列排第二。把 created_at 放第一，范围就变成了「把比它新的全扫一遍」。
-- ---------------------------------------------------------------------

-- ---------------------------------------------------------------------
-- 第 5 步 —— 这些数字支持的读法。
--
--   全表扫，JSON 谓词        484 ms   扫描行数 98,724
--   全表扫，四列索引         512 ms   扫描行数 98,724
--   范围扫，生成列           90 ms   扫描行数   6,668
--
-- 生成列之所以赢，是因为只碰了 6,668 行而不是 98,724 行：扫描行数少了 14.8 倍，
-- 等分组和排序加回来之后，落到墙钟时间上是 5.4 倍。
--
-- 同时注意第 2 步证明了什么、又没证明什么。那个索引建在真列上，而查询仍然按
-- payload->>'$.eventType' 过滤，所以索引根本不可能被用上——512ms 测到的是
-- 「索引存在，但谓词没改」，不是「这个索引不好」。把同一条查询改成直接读
-- event_type 和 content_id 是这个场景里更便宜的修法，本文件没有测它；
-- 生成列对付的是字段确实没有真列可指的那种情况。
-- ---------------------------------------------------------------------

-- 收尾，把表清干净，方便反复跑。
DROP TABLE IF EXISTS analytics_event;
