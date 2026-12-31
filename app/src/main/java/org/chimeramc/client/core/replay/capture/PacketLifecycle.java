package org.chimeramc.client.core.replay.capture;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * How a recorded packet relates to the replay timeline.
 *
 * <p>A replay is not a flat list of packets: some describe one-time world state (the registry of
 * blocks, items, dimensions), some arrive many times and only the newest matters, some must keep
 * their exact order, and some are noise that must never be recorded. Recording all of them in arrival
 * order makes a replay that replays the handshake and every chunk-radius tweak and still shows the
 * wrong registries; this table is the rule that sorts them.
 *
 * <p>The classification is keyed on the packet's stable name rather than a numeric id, because ids
 * shift between Bedrock builds while the names do not. An unknown name is treated as timeline data,
 * which is the safe default: it is kept and replayed in order.
 */
public final class PacketLifecycle {

    /** What to do with a packet when recording. */
    public enum Kind {
        /** Recorded in arrival order and replayed in that order. */
        TIMELINE,
        /** Never recorded: movement noise, chunk-publisher hints, container UI. */
        IGNORE,
        /** Part of the pre-world handshake; {@code ResourcePacksInfo} also starts a config epoch. */
        PRE_WORLD_HANDSHAKE,
        /** Registry/state packets where the newest occurrence wins. */
        SNAPSHOT_LATEST,
        /** State packets that must keep their order (crafting data, soft enums). */
        SNAPSHOT_SEQUENCE
    }

    private static final Map<String, Kind> TABLE = new HashMap<>();
    private static final Map<String, String> SUPERSEDED_BY = new HashMap<>();

    static {
        for (String name : new String[] {
                "MoveAbsoluteActor", "MovePlayer", "NetworkChunkPublisherUpdate",
                "ChunkRadiusUpdated",
                // Container UI: the client's own inventory screens, not the world.
                "ContainerOpen", "ContainerClose", "InventoryContent", "InventorySlot",
                "ContainerSetData", "GuiDataPickItem", "UpdateTrade", "UpdateEquip",
                "ItemStackResponse"
        }) {
            TABLE.put(name, Kind.IGNORE);
        }
        for (String name : new String[] {
                "ResourcePacksInfo", "ResourcePackStack", "StartGame"
        }) {
            TABLE.put(name, Kind.PRE_WORLD_HANDSHAKE);
        }
        for (String name : new String[] {
                "AvailableActorIDList", "BiomeDefinitionList", "CreativeContent",
                "AvailableCommands", "ItemRegistryPacket", "SyncActorProperty",
                "DimensionDataPacket", "FeatureRegistryPacket", "CameraPresets",
                "CompressedBiomeDefinitionListDeprecated", "TrimData", "VoxelShapesPacket",
                "CameraSpline", "CameraAimAssistActorPriority"
        }) {
            TABLE.put(name, Kind.SNAPSHOT_LATEST);
        }
        for (String name : new String[] {
                "CraftingData", "UpdateSoftEnum", "CameraAimAssistPresets"
        }) {
            TABLE.put(name, Kind.SNAPSHOT_SEQUENCE);
        }

        // AvailableCommands carries the full command tree, so a recorded UpdateSoftEnum before it is
        // redundant once it arrives.
        SUPERSEDED_BY.put("UpdateSoftEnum", "AvailableCommands");
    }

    private PacketLifecycle() {
    }

    public static Kind classify(String packetName) {
        if (packetName == null) {
            return Kind.TIMELINE;
        }
        Kind kind = TABLE.get(packetName);
        return kind == null ? Kind.TIMELINE : kind;
    }

    /** True for the handshake packets, which the player applies before the world exists. */
    public static boolean isConfiguration(Kind kind) {
        return kind == Kind.PRE_WORLD_HANDSHAKE;
    }

    /** The packet that makes {@code packetName} redundant once it has arrived, or null. */
    public static String supersededBy(String packetName) {
        return packetName == null ? null : SUPERSEDED_BY.get(packetName);
    }

    /** The full table, for diagnostics and tests. */
    public static Map<String, Kind> table() {
        return Collections.unmodifiableMap(TABLE);
    }
}
