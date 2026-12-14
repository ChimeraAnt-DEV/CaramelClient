package org.chimeramc.client.core.berry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a script may ask for, and whether the launcher will let it run.
 *
 * <p>The kinds here mirror {@code Capability::Canonical} in BerryAPI and {@code CAP_KINDS} in
 * {@code tools/berry-sign.py}: the signer refuses a manifest naming anything else, so this list and
 * that one cannot drift without the signature check failing first.
 *
 * <p><b>Where the decision bites.</b> BerryAPI's loader grants the declared capabilities as-is —
 * {@code Load(dir, script, &outcome, nullptr)} has no policy hook, and {@code BerryConfigC} carries
 * no mask. The launcher's only real lever is the directory the host is pointed at, so the gate is a
 * <em>staging refusal</em>: an unapproved script is moved out of the script directory before the
 * game starts and never loads at all. That is enforceable; an approval screen that only drew a
 * padlock over a script the VM would run anyway would not be.
 */
public final class BerryCapabilityPolicy {

    /** Every capability kind the signed manifest format accepts. */
    public static final Set<String> KINDS = Collections.unmodifiableSet(new LinkedHashSet<>(
            Arrays.asList("network", "render", "fileio", "world", "combat", "input", "hud", "perf",
                    "events", "audio", "cosmetic", "packets")));

    private BerryCapabilityPolicy() {
    }

    /** One sentence a player can act on, keyed by the bare kind. */
    public static String describe(String capability) {
        String kind = kindOf(capability);
        String scope = scopeOf(capability);
        switch (kind) {
            case "network":
                return scope.isEmpty()
                        ? "Open outbound network connections."
                        : "Connect to " + scope + ".";
            case "render":
                return "Draw over the game (2D and 3D primitives).";
            case "fileio":
                return "Read and write files in this script's data folder.";
            case "world":
                return "Read the world: blocks and raycasts, as far as the game seam answers.";
            case "combat":
                return "Read combat state: hits, reach, swing timing.";
            case "input":
                return "Observe your key presses and clicks.";
            case "hud":
                return "Create and update HUD panels on screen.";
            case "perf":
                return "Read frame timing and quality settings.";
            case "events":
                return "Publish and subscribe on the client event bus.";
            case "audio":
                return "Play sound cues.";
            case "cosmetic":
                return "Read the cosmetic catalogue and change your local loadout.";
            case "packets":
                return "Read packet metadata (id, direction, length, time) — never payloads.";
            default:
                return "Unknown capability.";
        }
    }

    public static String kindOf(String capability) {
        if (capability == null) return "";
        int colon = capability.indexOf(':');
        return (colon < 0 ? capability : capability.substring(0, colon))
                .trim().toLowerCase(Locale.US);
    }

    public static String scopeOf(String capability) {
        if (capability == null) return "";
        int colon = capability.indexOf(':');
        return colon < 0 ? "" : capability.substring(colon + 1).trim();
    }

    /**
     * The decision for one script.
     *
     * @param firstParty true when the staged payload is byte-identical to what this APK shipped.
     *     A first-party script is the client's own code, so it runs without a prompt; an edited or
     *     added script is not, because the signature that made it ours no longer covers it.
     * @param declared the manifest's capability list, in the order it was written.
     * @param approved the capabilities the player has approved for this exact script payload.
     */
    public static Result evaluate(boolean firstParty, Collection<String> declared,
            Set<String> approved) {
        List<String> unknown = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        Set<String> kinds = new LinkedHashSet<>();
        if (declared != null) {
            for (String capability : declared) {
                String kind = kindOf(capability);
                kinds.add(kind);
                if (!KINDS.contains(kind)) {
                    unknown.add(capability);
                } else if (!firstParty && (approved == null || !approved.contains(kind))) {
                    pending.add(kind);
                }
            }
        }
        boolean allowed = unknown.isEmpty() && pending.isEmpty();
        return new Result(allowed, firstParty, Collections.unmodifiableList(new ArrayList<>(unknown)),
                Collections.unmodifiableList(new ArrayList<>(pending)),
                Collections.unmodifiableList(new ArrayList<>(kinds)));
    }

    /** The outcome of {@link #evaluate}. */
    public static final class Result {
        public final boolean allowed;
        public final boolean firstParty;
        /** Declared kinds this build cannot describe; any of them refuses the script. */
        public final List<String> unknown;
        /** Known kinds the player has not approved; any of them refuses a third-party script. */
        public final List<String> pending;
        /** Every declared kind, deduplicated, in manifest order. */
        public final List<String> declared;

        Result(boolean allowed, boolean firstParty, List<String> unknown, List<String> pending,
                List<String> declared) {
            this.allowed = allowed;
            this.firstParty = firstParty;
            this.unknown = unknown;
            this.pending = pending;
            this.declared = declared;
        }

        /** One line for the Scripts screen and the refusal log. */
        public String reason() {
            if (!unknown.isEmpty()) {
                return "This build does not know the capability " + String.join(", ", unknown)
                        + ", so it cannot say what granting it means. The script was built for a "
                        + "newer API.";
            }
            if (!pending.isEmpty()) {
                return "Not approved yet: " + String.join(", ", pending) + ".";
            }
            return firstParty ? "First-party script: the payload matches what this build shipped."
                    : "Approved.";
        }
    }
}
