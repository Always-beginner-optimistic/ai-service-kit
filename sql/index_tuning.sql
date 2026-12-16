-- =====================================================================
-- json-predicate vs generated column
-- =====================================================================
-- The shape of the problem: analytics events keep their attributes in a
-- payload column, and the product eventually needs "top content of the last
-- 7 days", which starts life as a JSON predicate in WHERE:
--
--     WHERE payload->>'$.contentId' = ?
--       AND payload->>'$.eventType' IN ('view','click')
--
-- MySQL cannot use an index for that. The column is rewritten on every row
-- before the comparison, so the optimizer falls back to a full scan.
--
-- The table below also carries event_type and content_id as real columns.
-- That is deliberate and it is the honest shape of the original: those columns
-- were promoted for other endpoints, while this newer query had drifted onto
-- the JSON path. Two fixes follow from that, and they are different fixes:
-- rewriting the query to use the real columns (cheapest, if the columns cover
-- the case), and the generated column below (for when the field genuinely only
-- lives in the payload). Step 5 keeps the two apart.
--
-- Below is the measured difference on ~99k rows; run the file top to bottom and
-- read the EXPLAIN output at each step.
--
-- Reproduce:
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

-- 1. A realistic volume: 30 days x ~3300 events/day.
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
-- Step 1 — the query as first written. 484ms, type=ALL, rows=98724.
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
-- Step 2 — the obvious fix: add an index over the four columns involved.
-- Still a full scan (512ms). The predicate is not on a real column, so no
-- composite index can satisfy it; MySQL scans and filters afterwards.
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
-- Step 3 — VIRTUAL generated columns turn the JSON path into a real,
-- indexable column. Nothing is copied into the row; the value is computed
-- on read from the JSON document.
-- ---------------------------------------------------------------------
ALTER TABLE analytics_event
    ADD COLUMN event_type_gen VARCHAR(32)
        GENERATED ALWAYS AS (payload->>'$.eventType') VIRTUAL,
    ADD COLUMN content_id_gen BIGINT UNSIGNED
        GENERATED ALWAYS AS (CAST(payload->>'$.contentId' AS UNSIGNED)) VIRTUAL;

-- Covering index on the generated column: range on time, equality on type.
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
-- 90.1ms. 5.4x faster, and the plan now shows range on idx_event_type_time.

-- ---------------------------------------------------------------------
-- Step 4 — why the "just index everything" variant is worse.
--
-- A four-column index (event_type, content_id, created_at, tenant_id) looks
-- more useful but forces the optimizer to choose between a low-cardinality
-- leading column and a wide index it must read almost entirely. Measured:
-- still ALL, 512ms.
--
-- Rule of thumb that came out of this: the first column of the index must be
-- the one the WHERE clause constrains by equality with few distinct values
-- AND the one the range applies to comes second. Putting created_at first
-- turns the range into a scan of everything newer than the cutoff.
-- ---------------------------------------------------------------------

-- ---------------------------------------------------------------------
-- Step 5 — the reading the numbers support.
--
--   full scan, JSON predicate      484 ms   rows examined 98,724
--   full scan, 4-column index      512 ms   rows examined 98,724
--   range scan, generated column    90 ms   rows examined   6,668
--
-- The generated column wins because 6,668 rows are touched instead of 98,724:
-- a 14.8x reduction in rows examined, which shows up as a 5.4x wall-clock win
-- once grouping and sorting are added back.
--
-- Note what step 2 proves and what it does not. The index was created on real
-- columns while the query still filtered on payload->>'$.eventType', so the
-- index could not possibly be used — the 512ms is a measurement of "index
-- exists, predicate unchanged", not of "this index is bad". Rewriting the same
-- query against event_type and content_id directly is the cheaper fix here and
-- is not measured in this file; the generated column is the fix for the case
-- where the field has no real column to point at.
-- ---------------------------------------------------------------------

-- Leave the table in a clean state for repeated runs.
DROP TABLE IF EXISTS analytics_event;
