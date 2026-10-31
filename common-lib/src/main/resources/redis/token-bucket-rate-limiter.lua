local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refillPerSecond = tonumber(ARGV[2])
local nowMs = tonumber(ARGV[3])
local ttlSeconds = tonumber(ARGV[4])

local data = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(data[1])
local lastRefillMs = tonumber(data[2])

if tokens == nil then
    tokens = capacity
    lastRefillMs = nowMs
end

local elapsedSeconds = math.max(0, (nowMs - lastRefillMs) / 1000)
tokens = math.min(capacity, tokens + (elapsedSeconds * refillPerSecond))

local allowed = 0

if tokens >= 1 then
    tokens = tokens - 1
    allowed = 1
end

redis.call('HSET', key, 'tokens', tokens, 'ts', nowMs)
redis.call('EXPIRE', key, ttlSeconds)

local retryAfterSeconds = 0

if allowed == 0 then
    retryAfterSeconds = math.ceil((1 - tokens) / refillPerSecond)
end

return {allowed, math.floor(tokens), retryAfterSeconds}
