-- KEYS[1]: tf:ratelimit:{scope}:{identifier}
-- ARGV[1]: currentTimeMillis
-- ARGV[2]: windowMillis
-- ARGV[3]: limitCount
-- ARGV[4]: uniqueMember (e.g. timestamp + random)
-- 返回: 1=放行, 0=限流拦截

local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local minScore = now - window

redis.call('ZREMRANGEBYSCORE', KEYS[1], 0, minScore)
local currentCount = redis.call('ZCARD', KEYS[1])

if currentCount >= limit then
    return 0
end

redis.call('ZADD', KEYS[1], now, ARGV[4])
redis.call('PEXPIRE', KEYS[1], window + 1000)
return 1
