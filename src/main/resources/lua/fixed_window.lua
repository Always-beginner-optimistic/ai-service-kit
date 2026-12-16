-- 固定窗口计数器：自增和过期在同一个往返里完成。
--
-- 把 INCR 和 EXPIRE 拆成两次客户端调用，中间就有一个「key 还没带上 TTL」的窗口：
-- 进程恰好在中间挂掉，这个计数器就永远不过期，那个账号或 IP 会被永久锁死。
-- 一个脚本、一次原子操作。
--
-- KEYS[1]  计数器 key，例如 rl:login:acct:13800000000
-- ARGV[1]  上限，每个窗口允许的次数
-- ARGV[2]  窗口长度，单位毫秒
--
-- 返回 {hits, ttlMs}；ttlMs 为 -1 表示这个 key 不知怎么把 TTL 弄丢了。

local key    = KEYS[1]
local limit  = tonumber(ARGV[1])
local window = tonumber(ARGV[2])

local hits = redis.call('INCR', key)
if hits == 1 then
    redis.call('PEXPIRE', key, window)
elseif redis.call('PTTL', key) < 0 then
    -- 把丢了过期时间的 key 自愈回来，否则它永远不会重置。
    redis.call('PEXPIRE', key, window)
end

return {hits, redis.call('PTTL', key)}
