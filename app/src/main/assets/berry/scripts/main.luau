-- CaramelClient HUD (S6.2): the combat panel, driven entirely by the script API.
--
-- Every row reads a value the client can actually observe through a binding.
-- Where the client cannot observe something, the row says so rather than showing
-- a plausible-looking number: an overlay that invents a value is worse than one
-- that admits it has none.

local row = {}
local shown = {}
local failed = false

-- The potion macro (S8.4). The schedule is the same one PotionMacroPlan produces on the Java
-- path, which stays the oracle: clamps, the rest after a burst, and the same use press. The
-- script cannot pick a hotbar slot (the API has no slot write), so the player selects the
-- potion slot and the macro presses use; that is the plain burst, not the slot-cycling rapid one.
-- These literals are PotionMacroPlan's constants and are asserted against it on the JVM
-- (PotionMacroScriptParityTest); changing one here without changing the oracle fails the build.
local MAX_THROWS = 8
local MIN_CADENCE_MS = 60
local MAX_CADENCE_MS = 1000
local DEFAULT_CADENCE_MS = 120
local REST_MS = 400

local macro = {
    handle = 0,
    armed = false,
    left = 0,
    total = 0,
    cadence = 0.12,
    wait = 0,
    rest = 0,
    held = false,
    status = "potion macro idle",
}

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

-- The worn piece's remaining life. The host derives `fraction`; when a build
-- reports only the two durability numbers, the ratio is computed here instead of
-- reading a field that is not there.
local function fraction(piece)
    if piece.fraction ~= nil then return piece.fraction end
    local max = piece.max_durability
    if piece.durability ~= nil and max ~= nil and max > 0 then
        return piece.durability / max
    end
    return nil
end

local function macro_setup()
    local handle = mod.create("Potion Macro", "Throws the held potion in a short burst.")
    if handle == nil or handle == 0 then return end
    macro.handle = handle
    mod.set_meta(handle, "1.0.0", "Lynxifyy")
    mod.add_toggle(handle, "enabled", "Enabled", true)
    mod.add_keybind(handle, "trigger", "Trigger", "V")
    mod.add_slider(handle, "throws", "Throws per burst", 1, MAX_THROWS, 3)
    mod.add_slider(handle, "cadence", "Cadence (ms)", MIN_CADENCE_MS, MAX_CADENCE_MS, DEFAULT_CADENCE_MS)
end

local function clamp(n, lo, hi, fallback)
    if n == nil then return fallback end
    if n < lo then return lo end
    if n > hi then return hi end
    return n
end

local function macro_start()
    local throws = clamp(mod.number(macro.handle, "throws"), 1, MAX_THROWS, 3)
    local cadence = clamp(mod.number(macro.handle, "cadence"), MIN_CADENCE_MS, MAX_CADENCE_MS, DEFAULT_CADENCE_MS)
    macro.left = throws
    macro.total = throws
    macro.cadence = cadence / 1000
    macro.armed = true
    macro.wait = 0
end

local function macro_frame(dt)
    if macro.handle == 0 then return end

    local enabled = mod.enabled(macro.handle)
    local key = mod.text(macro.handle, "trigger")
    local down = enabled and key ~= nil and key ~= "" and input.is_key_down(key)

    if macro.rest > 0 then macro.rest = macro.rest - dt end

    -- Rising edge only, and only once the rest after the previous burst has elapsed: a held key
    -- is one burst, not a stream, and two bursts back to back read as an auto-clicker.
    if down and not macro.held and not macro.armed and macro.rest <= 0 then
        macro_start()
    end
    macro.held = down

    if not macro.armed then return end
    if not enabled then
        macro.armed = false
        macro.status = "potion macro off"
        return
    end

    macro.wait = macro.wait - dt
    while macro.armed and macro.wait <= 0 do
        -- A refused press is reported, never retried: the library refuses for a reason (no
        -- injector, budget, server policy) and retrying would just spin.
        local sent = intent.request("use_input")
        macro.left = macro.left - 1
        if not sent then
            macro.armed = false
            macro.status = "potion macro refused"
            return
        end
        if macro.left == 0 then
            macro.status = "potion macro sent " .. fmt(macro.total)
            macro.armed = false
            -- PotionMacroPlan.restAfter: the span from the first press to the last, times 1.5,
            -- floored at REST_MS. A burst of one has no span, so the floor decides.
            macro.rest = math.max(REST_MS / 1000, ((macro.total - 1) * macro.cadence) * 1.5)
            return
        end
        macro.wait = macro.wait + macro.cadence
    end
end

local function update()
    local net = pvp.net()
    if net ~= nil then
        text(row.net, "fps " .. fmt(net.fps) .. "  tps " .. fmt(net.tps)
            .. "  ping " .. fmt(net.ping_ms or net.ms) .. "ms")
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
            local f = fraction(piece)
            if f ~= nil and f < worst then
                worst = f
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

        macro_setup()
        row.macro = hud.create_child(col, "label", macro.status)
    end,

    on_frame = function(dt)
        if failed then return end
        -- A binding that raises (an overlay that is not up yet, a host without
        -- the module) faults the frame once; the panel then says why instead of
        -- going blank or repeating the error every frame.
        local ok, err = pcall(update)
        if not ok then
            failed = true
            text(row.note, "hud fault: " .. tostring(err))
            return
        end
        -- The macro is guarded separately: a refused press is a normal answer, not a reason to
        -- take the panel down with it.
        local mok, merr = pcall(macro_frame, dt)
        if not mok then
            macro.handle = 0
            text(row.macro, "potion macro fault: " .. tostring(merr))
            return
        end
        text(row.macro, macro.status)
    end,
}
