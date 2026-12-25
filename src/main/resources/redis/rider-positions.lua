local result = {}
for _, rider in ipairs(ARGV) do
  local position = redis.call('GEOPOS', KEYS[1], rider)[1]
  local seen = redis.call('ZSCORE', KEYS[2], rider)
  if position and seen then
    result[#result + 1] = rider .. ' ' .. position[1] .. ' ' .. position[2] .. ' ' .. string.format('%.0f', seen)
  end
end
return result
