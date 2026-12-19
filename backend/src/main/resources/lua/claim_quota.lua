-- KEYS[1]: tf:campaign:stock:{campaignId}
-- KEYS[2]: tf:campaign:users:{campaignId}
-- ARGV[1]: userId
-- 返回: 1=抢领成功, 0=库存不足, -1=用户已领取

if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return -1
end

local stockRaw = redis.call('GET', KEYS[1])
if not stockRaw then
    return 0
end

local stock = tonumber(stockRaw)
if not stock or stock <= 0 then
    return 0
end

redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
return 1
