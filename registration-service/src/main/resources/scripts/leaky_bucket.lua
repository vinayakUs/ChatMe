-- Redis key
local bucketKey = KEYS[1]


-- Configuration
local capacity = tonumber(ARGV[1])
local regenerationPeriod = tonumber(ARGV[2])
local minDelay = tonumber(ARGV[3])
local now = tonumber(ARGV[4])
local consumePermit = ARGV[5] == "true"

-- Retrieve existing bucket state
local bucket = redis.call("HMGET", bucketKey, "full_at", "last_at")

local fullAt = tonumber(bucket[1])
local lastAt = tonumber(bucket[2])

-- Validate existing bucket state
if bucket[1] or bucket[2] then

    if not fullAt or not lastAt then
        return redis.error_reply("Invalid rate limit bucket state")
    end
    -- Calculate when the next permit becomes available
    local permitAvailableAt =
        fullAt - ((capacity - 1) * regenerationPeriod)

    -- Calculate when the minimum delay expires
    local cooldownEndsAt = lastAt + minDelay

    -- Both conditions must be satisfied
    local nextAllowedAt = math.max(
        permitAvailableAt,
        cooldownEndsAt
    )

    -- Return remaining waiting duration in milliseconds
    if now < nextAllowedAt then
        return nextAllowedAt - now
    end
else
    -- New bucket starts with full capacity
    fullAt = now
end
-- Read-only check for getTimeOfNextAction()
if not consumePermit then
    return 0
end

-- Consume one permit
local newFullAt = math.max(now, fullAt) + regenerationPeriod

-- Expire the bucket once fully replenished and cooldown completed
local ttl = math.max(newFullAt - now, minDelay)

-- Persist updated bucket state
redis.call(
    "HSET",
    bucketKey,
    "full_at", newFullAt,
    "last_at", now
)

redis.call("PEXPIRE", bucketKey, ttl)

-- Request allowed
return 0