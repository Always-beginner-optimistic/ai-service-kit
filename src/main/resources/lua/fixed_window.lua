-- Fixed-window counter, incremented and expired in one round trip.
--
-- Doing INCR and EXPIRE as two client calls leaves a window where the key has
-- no TTL: if the process dies in between, the counter lives forever and that
-- account or IP is locked out permanently. One script, one atomic operation.
--
-- KEYS[1]  counter key, e.g. rl:login:acct:13800000000
-- ARGV[1]  limit, max hits per window
-- ARGV[2]  window length in milliseconds
--
-- Returns {hits, ttlMs}; ttlMs is -1 when the key somehow lost its TTL.

local key    = KEYS[1]
local limit  = tonumber(ARGV[1])
local window = tonumber(ARGV[2])

local hits = redis.call('INCR', key)
if hits == 1 then
    redis.call('PEXPIRE', key, window)
elseif redis.call('PTTL', key) < 0 then
    -- Self-heal a key that lost its expiry, otherwise it never resets.
    redis.call('PEXPIRE', key, window)
end

return {hits, redis.call('PTTL', key)}
