-- CaramelClient bootstrap + HUD: proves the script host is live and draws a
-- small HUD that toggles every 40 ticks (the show/hide path).
local ticks = 0
local panel = 0
local label = 0
local last = ""

local function toggle()
    local visible = math.floor(ticks / 40) % 2 == 0
    if panel ~= 0 then hud.set_visible(panel, visible) end
    if label ~= 0 then hud.set_visible(label, visible) end
end

return {
    on_load = function()
        panel = hud.create_panel(8, 8)
        label = hud.create_label("Caramel")
        if panel ~= 0 then hud.attach(panel) end
        if label ~= 0 then hud.attach(label) end
        fs.write("marker.txt", "caramel-bootstrap loaded\n")
    end,
    on_tick = function()
        ticks = ticks + 1
        if ticks % 20 == 0 then
            fs.write("ticks.txt", tostring(ticks))
        end
        toggle()
    end,
    on_frame = function()
        local s = hud.stats()
        if s ~= nil then
            local line = "frames=" .. tostring(s.frames) .. " drawn=" .. tostring(s.widgets_drawn)
            if line ~= last then
                last = line
                fs.write("hud.txt", line)
            end
        end
    end,
}
