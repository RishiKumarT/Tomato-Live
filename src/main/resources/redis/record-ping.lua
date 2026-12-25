local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local rider, lng, lat, recorded = ARGV[1], ARGV[2], ARGV[3], ARGV[4]

if recorded ~= '' then
  local last = redis.call('HGET', KEYS[3], rider)
  if last and tonumber(recorded) < tonumber(last) then
    return 0
  end
  redis.call('HSET', KEYS[3], rider, recorded)
end

redis.call('GEOADD', KEYS[1], lng, lat, rider)
redis.call('ZADD', KEYS[2], string.format('%.0f', now), rider)
redis.call('PUBLISH', ARGV[5], rider .. ' ' .. lng .. ' ' .. lat .. ' ' .. string.format('%.0f', now))
return 1
