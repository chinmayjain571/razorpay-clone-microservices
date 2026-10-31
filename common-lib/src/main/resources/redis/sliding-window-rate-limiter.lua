local key = KEYS[1]
local now = tonumber(ARGV[1])
local floor = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local ttl = tonumber(ARGV[4])
local member = ARGV[5]

redis.call('ZREMRANGEBYSCORE', key, '-inf', floor)

local count = redis.call('ZCARD', key)

if count >= limit then
    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
    local oldestScore = 0

    if #oldest > 0 then
        oldestScore = tonumber(oldest[2])
    end

    return {0, 0, oldestScore}
end

redis.call('ZADD', key, now, member)
redis.call('EXPIRE', key, ttl)

local remaining = limit - count - 1
return {1, remaining, 0}
