package org.chimeramc.client.core.replay.capture;

import org.chimeramc.client.core.replay.format.Crpl2Format;
import org.chimeramc.client.core.replay.format.Crpl2Writer;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;

/**
 * Starts a {@code .crpl2} capture when the feature is enabled, and owns its lifetime.
 *
 * <p>The feature flag is passed in rather than read here, so this class stays free of Android
 * settings and the caller decides (a build setting, a launch note) whether capture runs. When
 * disabled, {@link #start} returns null and the caller wires nothing - capture is off, not a silent
 * no-op writer.
 */
public final class Crpl2Capture implements Closeable {

    private final Crpl2Writer writer;
    private final Crpl2PacketRecorder recorder;

    private Crpl2Capture(Crpl2Writer writer) {
        this.writer = writer;
        this.recorder = new Crpl2PacketRecorder(writer);
    }

    /** Starts a capture to {@code file}, or returns null when {@code enabled} is false. */
    public static Crpl2Capture start(boolean enabled, File file, Crpl2Format.Header header)
            throws IOException {
        if (!enabled) {
            return null;
        }
        return new Crpl2Capture(Crpl2Writer.open(file, header));
    }

    /** The sink the packet capture feeds. */
    public PacketSink sink() {
        return recorder;
    }

    public Crpl2PacketRecorder recorder() {
        return recorder;
    }

    @Override
    public void close() {
        recorder.finish();
        try {
            writer.close();
        } catch (IOException e) {
            throw new Crpl2PacketRecorder.CaptureException("could not close the replay file", e);
        }
    }
}
