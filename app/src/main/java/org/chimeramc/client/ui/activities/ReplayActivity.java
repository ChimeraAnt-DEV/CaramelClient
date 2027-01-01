package org.chimeramc.client.ui.activities;

import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.view.InputDevice;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;

import org.chimeramc.client.core.replay.ReplayManager;
import org.chimeramc.client.core.replay.ReplayPanel;
import org.chimeramc.client.launcher.controller.ControllerConnectionMonitor;

/**
 * The launcher's host for the replay panel: the clip library, the recorder and the embedded player.
 *
 * <p>The panel is the same object the in-game overlay shows, so the clip list, the sort and filter
 * rules, trimming, export and sharing have one implementation. This screen only supplies what the
 * panel cannot own itself: the activity the screen-capture consent intent needs, the forwarding of
 * that consent result to {@link ReplayManager}, and the visible/hidden transitions.
 */
public class ReplayActivity extends BaseActivity {

    private ReplayPanel panel;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        panel = new ReplayPanel(this, false);
        panel.setGamepadDetected(gamepadConnected());
        setContentView(panel.getView());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finish();
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (panel != null) panel.onShown();
    }

    @Override
    protected void onStop() {
        if (panel != null) panel.onHidden();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (panel != null) panel.dispose();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        // The panel requests the screen-capture consent on this activity's behalf; the result has to
        // come back to the manager or the capture service never starts.
        if (ReplayManager.onActivityResult(requestCode, resultCode, data)) return;
        super.onActivityResult(requestCode, resultCode, data);
    }

    /** True when a pad is connected, so the panel shows the controller hint only when it is true. */
    private boolean gamepadConnected() {
        InputManager input = (InputManager) getSystemService(INPUT_SERVICE);
        if (input == null) return false;
        for (int id : input.getInputDeviceIds()) {
            if (ControllerConnectionMonitor.isGamepad(InputDevice.getDevice(id))) return true;
        }
        return false;
    }
}
