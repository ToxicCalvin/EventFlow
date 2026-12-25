local key = KEYS[1]
local window = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local now = tonumber(ARGV[3])
redis.call('zremrangebyscore', key, 0, now - window * 1000)
local current = redis.call('zcard', key)
if current < limit then
    redis.call('zadd', key, now, now .. '-' .. math.random(100000, 999999))
    redis.call('expire', key, window)
    return 1
end
return 0
