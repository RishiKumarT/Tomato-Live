local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local cutoff = now - tonumber(ARGV[1])
local silent = {}
for i = 2, #ARGV do
  redis.call('ZADD', KEYS[2], 'NX', string.format('%.0f', now), ARGV[i])
  if tonumber(redis.call('ZSCORE', KEYS[2], ARGV[i])) < cutoff then
    silent[#silent + 1] = ARGV[i]
  end
end
return silent
