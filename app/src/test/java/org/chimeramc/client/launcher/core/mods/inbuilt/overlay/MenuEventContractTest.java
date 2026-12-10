package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * The wire contract between the native Mod Menu and the launcher.
 *
 * <p>The menu names an event kind as a string in C++ and the launcher switches on that same string
 * in Java. Nothing type-checks across that boundary, so a rename on one side turns the feature into
 * a silent no-op: the menu closes its dropdown and the choice is never applied. These tests pin the
 * strings that matter, and the per-instance controller profile is the one that just went missing.
 */
public class MenuEventContractTest {

    /** The module's working directory differs between the IDE and Gradle, so walk up to the repo. */
    private static String read(String relative) throws IOException {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++) {
            Path candidate = dir.resolve(relative);
            if (Files.exists(candidate)) {
                return new String(Files.readAllBytes(candidate), StandardCharsets.UTF_8);
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("could not find " + relative);
    }

    private static final String MENU_JNI =
            "app/src/main/cpp/sweetloader/src/pl/menu/MenuJni.cpp";
    private static final String CONTROLLER =
            "app/src/main/java/org/chimeramc/client/launcher/core/mods/inbuilt/overlay/"
                    + "InGameMenuController.java";

    @Test
    public void theControllerProfileEventIsNamedTheSameOnBothSides() throws Exception {
        final String jni = read(MENU_JNI);
        assertTrue("the native menu must name the controller-profile event",
                jni.contains("MenuEventKind::SetControllerProfile: kind = \"controller_profile\""));
        assertTrue("the launcher must handle the controller-profile event",
                read(CONTROLLER).contains("\"controller_profile\".equals(kind)"));
    }

    @Test
    public void theControllerStateCarriesTheProfileList() throws Exception {
        // The tab can only offer a choice when the launcher sends the list, and the pad's profiles
        // live in Java. The array parameter is what makes the dropdown real rather than a label.
        assertTrue("the native controller-state entry point must take the profile list",
                read(MENU_JNI).contains("jobjectArray profiles"));
        assertTrue("the launcher must send the profile list",
                read("app/src/main/java/org/chimeramc/client/launcher/preloader/PreloaderMenu.java")
                        .contains("String[] profileNames, int activeIndex"));
    }

    @Test
    public void aProfilePickedInTheMenuIsBoundToTheRunningInstance() throws Exception {
        // Without the binding the choice is global and every instance keeps the same profile,
        // which is the bug this contract exists to prevent.
        final String controller = read(CONTROLLER);
        assertTrue("the picked profile must be bound to the session's instance",
                controller.contains("bindInstance(instance, type, slot)"));
        assertTrue("the session's instance id must come from the launch intent",
                read("app/src/main/java/org/chimeramc/client/launcher/core/minecraft/"
                        + "MinecraftActivity.kt").contains("setSessionInstanceId(storageProfileId)"));
    }
}
