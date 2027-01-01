package org.chimeramc.client.core.replay;

import android.app.Activity;
import android.os.Handler;
import android.os.SystemClock;

import org.chimeramc.client.R;
import org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus;
import org.chimeramc.client.util.AppLog;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * The panel's half of the MP4 export: read the replay file, hand it to BerryAPI, and run
 * {@link ReplayMp4Export} against the launcher's recorder.
 *
 * <p>The recorder is {@link ReplayManager}'s, so the consent dialog, the encoder and the library
 * entry are reused and the export lands as a normal clip. The screen is what is recorded, so the
 * replay has to be visible while it plays.
 */
final class ReplayMp4ExportController {

    private static final long TICK_MS = 250L;

    private final Activity activity;
    private final BerryReplaySource repley;
    private final Handler mainHandler;
    private final Executor io;
    private final Runnable onLibraryChanged;

    private ReplayMp4Export activeExport;

    ReplayMp4ExportController(Activity activity, BerryReplaySource repley, Handler mainHandler,
                              Executor io, Runnable onLibraryChanged) {
        this.activity = activity;
        this.repley = repley;
        this.mainHandler = mainHandler;
        this.io = io;
        this.onLibraryChanged = onLibraryChanged;
    }

    void export(ReplayClip clip) {
        if (activeExport != null
                && (activeExport.state() == ReplayMp4Export.State.WAITING
                || activeExport.state() == ReplayMp4Export.State.CAPTURING)) {
            CaramelNoticeBus.postWarning(activity, R.string.replay_export_busy);
            return;
        }
        if (!repley.available()) {
            CaramelNoticeBus.postWarning(activity, R.string.replay_export_failed);
            return;
        }
        final java.io.File file = clip.file();
        try {
            io.execute(() -> {
                byte[] bytes;
                try {
                    bytes = java.nio.file.Files.readAllBytes(file.toPath());
                } catch (Throwable t) {
                    AppLog.warnOnce("CaramelClient", "replay:export_read",
                            "Could not read the replay file to export it", t);
                    CaramelNoticeBus.post(activity, R.string.replay_berry_read_failed);
                    return;
                }
                final int status = repley.load(bytes);
                activity.runOnUiThread(() -> {
                    if (status != ReplayAbi.OK) {
                        CaramelNoticeBus.postWarning(activity, activity.getString(
                                R.string.replay_berry_load_failed, ReplayAbi.statusName(status)));
                        return;
                    }
                    start();
                });
            });
        } catch (RejectedExecutionException rejected) {
            AppLog.warnOnce("CaramelClient", "replay:export_dropped",
                    "The replay export was dropped: the panel is disposed", rejected);
        }
    }

    /** Cancels an export in flight, if any (the panel is closing). */
    void cancel() {
        if (activeExport != null) activeExport.cancel();
    }

    private void start() {
        final ReplayMp4Export export = new ReplayMp4Export(repley, new ManagerCapture(),
                (state, detail) -> activity.runOnUiThread(() -> {
                    if (state == ReplayMp4Export.State.DONE) {
                        CaramelNoticeBus.post(activity, R.string.replay_exported);
                        if (onLibraryChanged != null) onLibraryChanged.run();
                    } else if (state == ReplayMp4Export.State.FAILED) {
                        CaramelNoticeBus.postWarning(activity, R.string.replay_export_failed);
                    }
                }));
        activeExport = export;
        if (!export.start(SystemClock.elapsedRealtime())) {
            activeExport = null;
            return;
        }
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                export.tick(SystemClock.elapsedRealtime());
                if (export.state() == ReplayMp4Export.State.WAITING
                        || export.state() == ReplayMp4Export.State.CAPTURING) {
                    mainHandler.postDelayed(this, TICK_MS);
                } else if (activeExport == export) {
                    activeExport = null;
                }
            }
        };
        mainHandler.postDelayed(tick, TICK_MS);
    }

    /** Binds the export to the launcher's recorder: consent, encoder and library entry included. */
    private final class ManagerCapture implements ReplayMp4Export.Capture {
        @Override
        public void request() {
            ReplayManager manager = ReplayManager.get();
            if (manager != null) manager.requestStart(activity);
        }

        @Override
        public boolean isActive() {
            ReplayManager manager = ReplayManager.get();
            return manager != null && manager.isRecording();
        }

        @Override
        public void stop() {
            ReplayManager manager = ReplayManager.get();
            if (manager != null) manager.stop();
        }
    }
}
