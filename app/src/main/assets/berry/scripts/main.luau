-- CaramelClient bootstrap script: proves the BerryAPI script host is live.
-- Hooks are returned as an exports table; the sandbox's globals are readonly.
return {
    on_load = function()
        fs.write("marker.txt", "caramel-bootstrap loaded\n")
    end,
}
