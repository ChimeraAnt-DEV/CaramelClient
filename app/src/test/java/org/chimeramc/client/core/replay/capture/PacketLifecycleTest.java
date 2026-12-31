package org.chimeramc.client.core.replay.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The packet lifecycle table: the rules that decide what a replay keeps, what it drops, and what it
 * treats as one-time state.
 */
public class PacketLifecycleTest {

    @Test
    public void movementAndChunkHintsAreIgnored() {
        assertEquals(PacketLifecycle.Kind.IGNORE, PacketLifecycle.classify("MovePlayer"));
        assertEquals(PacketLifecycle.Kind.IGNORE,
                PacketLifecycle.classify("NetworkChunkPublisherUpdate"));
        assertEquals(PacketLifecycle.Kind.IGNORE, PacketLifecycle.classify("ChunkRadiusUpdated"));
    }

    @Test
    public void containerUiIsIgnored() {
        assertEquals(PacketLifecycle.Kind.IGNORE, PacketLifecycle.classify("InventoryContent"));
        assertEquals(PacketLifecycle.Kind.IGNORE, PacketLifecycle.classify("ContainerOpen"));
    }

    @Test
    public void handshakeIsConfiguration() {
        PacketLifecycle.Kind kind = PacketLifecycle.classify("ResourcePacksInfo");
        assertEquals(PacketLifecycle.Kind.PRE_WORLD_HANDSHAKE, kind);
        assertTrue(PacketLifecycle.isConfiguration(kind));
        assertFalse(PacketLifecycle.isConfiguration(PacketLifecycle.Kind.TIMELINE));
    }

    @Test
    public void registriesAreLatestAndCraftingIsSequence() {
        assertEquals(PacketLifecycle.Kind.SNAPSHOT_LATEST,
                PacketLifecycle.classify("BiomeDefinitionList"));
        assertEquals(PacketLifecycle.Kind.SNAPSHOT_LATEST,
                PacketLifecycle.classify("AvailableCommands"));
        assertEquals(PacketLifecycle.Kind.SNAPSHOT_SEQUENCE,
                PacketLifecycle.classify("CraftingData"));
    }

    @Test
    public void availableCommandsSupersedesSoftEnum() {
        assertEquals("AvailableCommands", PacketLifecycle.supersededBy("UpdateSoftEnum"));
        assertNull(PacketLifecycle.supersededBy("MovePlayer"));
    }

    @Test
    public void unknownAndNullAreTimeline() {
        assertEquals(PacketLifecycle.Kind.TIMELINE, PacketLifecycle.classify("PlayerAuthInput"));
        assertEquals(PacketLifecycle.Kind.TIMELINE, PacketLifecycle.classify(null));
    }
}
