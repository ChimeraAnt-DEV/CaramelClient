-- CaramelClient bootstrap HUD: a small, always-visible panel with the client
-- name. The bundled script is re-staged from the APK on every launch.
return {
    on_load = function()
        local panel = hud.create_panel(16, 16)
        if panel ~= 0 then
            hud.set_size(panel, 260, 64)
            hud.attach(panel)
        end
        local label = hud.create_label("CaramelClient")
        if label ~= 0 then hud.attach(label) end
    end,
}
