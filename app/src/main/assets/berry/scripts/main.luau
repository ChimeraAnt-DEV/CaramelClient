-- CaramelClient HUD (S6.2): the combat panel, driven entirely by the script API.
--
-- Every row reads a value the client can actually observe through a binding.
-- Where the client cannot observe something, the row says so rather than showing
-- a plausible-looking number: an overlay that invents a value is worse than one
-- that admits it has none.

local row = {}
local shown = {}

local function fmt(n)
    if n == nil then return "--" end
    return string.format("%d", n)
end

local function pct(f)
    return string.format("%d", f * 100)
end

-- Text is retargeted only when it changed: a HUD that rewrites every label every
-- frame re-lays out the tree for nothing.
local function text(handle, s)
    if handle == nil or handle == 0 then return end
    if shown[handle] == s then return end
    shown[handle] = s
    hud.set_text(handle, s)
end

return {
    on_load = function()
        local panel = hud.create_panel(12, 12)
        if panel == 0 then return end
        hud.set_size(panel, 200, 136)
        hud.attach(panel)

        local col = hud.create_child(panel, "column", "")
        if col == 0 then return end

        row.title = hud.create_child(col, "label", "CaramelClient")
        row.net = hud.create_child(col, "label", "fps --  tps --  ping --")
        row.cps = hud.create_child(col, "label", "cps --  combo --")
        row.hpBar = hud.create_child(col, "bar", "")
        row.hp = hud.create_child(col, "label", "health --")
        row.armor = hud.create_child(col, "label", "armor --")
        row.target = hud.create_child(col, "label", "target --")
        row.note = hud.create_child(col, "label", "client-side reads")
    end,

    on_frame = function(dt)
        local net = pvp.net()
        if net ~= nil then
            text(row.net, "fps " .. fmt(net.fps) .. "  tps " .. fmt(net.tps)
                .. "  ping " .. fmt(net.ping_ms) .. "ms")
        end

        text(row.cps, "cps " .. fmt(pvp.cps("left")) .. "  combo " .. fmt(pvp.combo()))

        local hp = pvp.health()
        local maxHp = pvp.max_health()
        if hp ~= nil and maxHp ~= nil and maxHp > 0 then
            hud.set_value(row.hpBar, hp / maxHp)
            text(row.hp, "health " .. fmt(hp) .. "/" .. fmt(maxHp))
        end

        -- The worst piece is the one that matters; with nothing worn the row says
        -- "none" instead of reporting a healthy 100%.
        local worst = 1.0
        local worstName = nil
        local armor = pvp.armor()
        if armor ~= nil then
            for _, piece in ipairs(armor) do
                if piece.fraction < worst then
                    worst = piece.fraction
                    worstName = piece.name
                end
            end
        end
        if worstName == nil then
            text(row.armor, "armor none")
        else
            text(row.armor, "armor " .. pct(worst) .. "% (" .. worstName .. ")")
        end

        local t = pvp.target()
        if t ~= nil and t.valid then
            text(row.target, "target " .. t.name .. " " .. fmt(t.health) .. "/" .. fmt(t.max_health))
        else
            text(row.target, "target none")
        end
    end,
}
