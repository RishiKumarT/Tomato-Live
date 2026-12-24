local time = redis.call('TIME')
local cutoff = time[1] * 1000 - tonumber(ARGV[1])
local silent = redis.call('ZRANGE', KEYS[2], '-inf', string.format('%.0f', cutoff), 'BYSCORE', 'LIMIT', 0, 1000)
if #silent > 0 then
  redis.call('ZREM', KEYS[1], unpack(silent))
  redis.call('ZREM', KEYS[2], unpack(silent))
  redis.call('HDEL', KEYS[3], unpack(silent))
end
return #silent
