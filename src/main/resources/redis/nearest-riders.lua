local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local online_since = now - tonumber(ARGV[4])
local limit = tonumber(ARGV[5])

local nearby = redis.call('GEOSEARCH', KEYS[1], 'FROMLONLAT', ARGV[1], ARGV[2],
    'BYRADIUS', ARGV[3], 'km', 'ASC', 'WITHDIST')
local result = {}
for _, entry in ipairs(nearby) do
  if #result >= limit then
    break
  end
  local seen = redis.call('ZSCORE', KEYS[2], entry[1])
  if seen and tonumber(seen) >= online_since then
    result[#result + 1] = entry[1] .. ' ' .. entry[2]
  end
end
return result
