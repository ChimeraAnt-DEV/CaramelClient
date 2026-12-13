-- CaramelClient bootstrap script: proves the BerryAPI script host is live.
-- Hooks are returned as an exports table; the sandbox's globals are readonly.
local ticks = 0

return {
    on_load = function()
        fs.write("marker.txt", "caramel-bootstrap loaded\n")
    end,
    on_tick = function()
        ticks = ticks + 1
        if ticks % 20 == 0 then
            fs.write("ticks.txt", tostring(ticks))
        end
    end,
}
