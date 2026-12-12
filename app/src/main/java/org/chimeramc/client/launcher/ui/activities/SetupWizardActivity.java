package org.chimeramc.client.ui.activities;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.compose.ui.platform.ComposeView;
import androidx.compose.ui.platform.ViewCompositionStrategy;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;

import org.chimeramc.client.R;
import org.chimeramc.client.core.auth.Cancellation;
import org.chimeramc.client.core.minecraft.GameLanguageStore;
import org.chimeramc.client.core.auth.MsftAccountStore;
import org.chimeramc.client.core.auth.MsftAuthManager;
import org.chimeramc.client.launcher.core.setup.SetupWizard;
import org.chimeramc.client.core.versions.GameVersion;
import org.chimeramc.client.core.versions.VersionManager;
import org.chimeramc.client.util.LanguageManager;
import org.chimeramc.client.util.PersonalizationManager;
import org.chimeramc.client.util.ThemeManager;
import org.chimeramc.client.util.UrlOpener;
import org.chimeramc.client.ui.compose.caramel.setup.CaramelSetupWizardHost;
import org.chimeramc.client.ui.compose.caramel.setup.SetupWizardActions;
import org.chimeramc.client.ui.compose.caramel.setup.SetupWizardState;
import org.chimeramc.client.ui.compose.caramel.setup.WizardLanguage;
import org.chimeramc.client.ui.compose.caramel.setup.WizardLanguages;
import org.chimeramc.client.util.AppExecutors;
import org.chimeramc.client.util.AppLog;

import java.util.List;

/**
 * The first-run setup flow: language, licence, account, GitHub, Discord, appearance, welcome.
 *
 * <p>It is landscape-only because every page is a two-column spread. The step rules live in
 * {@link SetupWizard}; this activity only renders the current step, performs its action and keeps
 * the values across a `recreate()` (language and theme changes both recreate).
 */
public class SetupWizardActivity extends AppCompatActivity implements SetupWizardActions {

    private static final String TAG = "SetupWizard";
    private static final String PREFS = "settings";
    private static final String KEY_COMPLETED = "setup_wizard_completed";
    private static final String KEY_GITHUB_OPENED = "github_opened";
    /** The name this flag had while it claimed a star; read so the upgrade does not reset it. */
    private static final String KEY_STAR_LEGACY = "github_starred";
    private static final String GITHUB_URL = "https://github.com/ChimeraAnt-DEV/CaramelClient";
    private static final String DISCORD_URL = "https://discord.gg/r8d7ckEG53";

    private static final String STATE_STEP = "step";
    private static final String STATE_LICENSE = "license";
    private static final String STATE_LANGUAGE = "language";
    private static final String STATE_SIGNED_IN = "signed_in";
    private static final String STATE_GITHUB_OPENED = "github_opened";
    private static final String STATE_THEME = "theme";
    private static final String STATE_ANIMATIONS = "animations";
    private static final String STATE_REDUCE_MOTION = "reduce_motion";
    private static final String STATE_BLUR = "blur";
    private static final String STATE_DYNAMIC_COLOR = "dynamic_color";
    private static final String STATE_HIGH_CONTRAST = "high_contrast";
    private static final String STATE_GLOW = "glow";
    private static final String STATE_HAPTICS = "haptics";
    private static final String STATE_ANIMATION_SPEED = "animation_speed";
    private static final String STATE_ROUNDING = "rounding";
    private static final String STATE_FONT_SCALE = "font_scale";
    private static final String STATE_DENSITY = "density";
    private static final String STATE_PRELOADER = "preloader";
    private static final String STATE_PRELOADER_CONFIRMED = "preloader_confirmed";

    private SetupWizardState state;

    /** Whether the wizard has been completed on this device. */
    public static boolean isCompleted(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_COMPLETED, false);
    }

    public static void markCompleted(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_COMPLETED, true).apply();
    }

    /**
     * Existing installations predate the wizard and already have an instance. Marking them complete
     * avoids showing a first-run flow to a user who has been using the launcher for months.
     */
    public static void migrateExistingInstall(Context context) {
        if (isCompleted(context)) return;
        VersionManager manager = VersionManager.getIfInitialized();
        if (manager == null) {
            if (hasRecordedInstance(context)) markCompleted(context);
            return;
        }
        List<GameVersion> installed = manager.getInstalledVersions();
        List<GameVersion> custom = manager.getCustomVersions();
        if ((installed != null && !installed.isEmpty()) || (custom != null && !custom.isEmpty())) {
            markCompleted(context);
        }
    }

    public static boolean shouldShow(Context context) {
        return !isCompleted(context);
    }

    /**
     * Whether a previous launch recorded a selected instance.
     *
     * <p>Read without initialising the version manager: the splash may ask before its warm-up
     * finishes, and an existing install must not be shown the first-run wizard just because the
     * scan is still running.
     */
    private static boolean hasRecordedInstance(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("version_manager", MODE_PRIVATE);
        return prefs.contains("selected_package") || prefs.contains("selected_dir");
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);

        state = new SetupWizardState();
        restore(savedInstanceState);

        ComposeView view = new ComposeView(this);
        view.setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool.INSTANCE);
        CaramelSetupWizardHost.setContent(view, state, this);
        setContentView(view);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (state.getStepIndex() > 0) back();
            }
        });
    }

    private void restore(Bundle saved) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (saved != null) {
            state.setStepIndex(saved.getInt(STATE_STEP, 0));
            state.setLicenseAccepted(saved.getBoolean(STATE_LICENSE, false));
            state.setLanguageTag(saved.getString(STATE_LANGUAGE, currentLanguageTag()));
            state.setSignedInName(saved.getString(STATE_SIGNED_IN, activeAccountName()));
            state.setGithubOpened(saved.getBoolean(STATE_GITHUB_OPENED, githubOpened(prefs)));
            state.setThemeMode(saved.getInt(STATE_THEME, new ThemeManager(this).getThemeMode()));
            state.setAnimations(saved.getBoolean(STATE_ANIMATIONS, true));
            state.setReduceMotion(saved.getBoolean(STATE_REDUCE_MOTION, false));
            state.setBlurIntensity(saved.getInt(STATE_BLUR, 50));
            PersonalizationManager pm = new PersonalizationManager(this);
            state.setDynamicColor(saved.getBoolean(STATE_DYNAMIC_COLOR, pm.isDynamicColorEnabled()));
            state.setHighContrast(saved.getBoolean(STATE_HIGH_CONTRAST, pm.isHighContrast()));
            state.setGlowEffects(saved.getBoolean(STATE_GLOW, pm.isEnableGlowEffects()));
            state.setHaptics(saved.getBoolean(STATE_HAPTICS, pm.isHapticFeedbackEnabled()));
            state.setAnimationSpeed(saved.getFloat(STATE_ANIMATION_SPEED, pm.getAnimationSpeed()));
            state.setCardRounding(saved.getInt(STATE_ROUNDING, pm.getCardRounding()));
            state.setFontScale(saved.getFloat(STATE_FONT_SCALE, pm.getFontScale()));
            state.setUiDensity(saved.getInt(STATE_DENSITY, pm.getUiDensity()));
            state.setPreloaderChoice(saved.getString(STATE_PRELOADER, ""));
            state.setPreloaderConfirmed(saved.getBoolean(STATE_PRELOADER_CONFIRMED, false));
        } else {
            state.setLanguageTag(currentLanguageTag());
            state.setSignedInName(activeAccountName());
            state.setGithubOpened(githubOpened(prefs));
            state.setThemeMode(new ThemeManager(this).getThemeMode());
            PersonalizationManager pm = new PersonalizationManager(this);
            state.setAnimations(pm.isShowAnimations());
            state.setReduceMotion(pm.isReduceMotion());
            state.setBlurIntensity(pm.getBlurIntensity());
            state.setDynamicColor(pm.isDynamicColorEnabled());
            state.setHighContrast(pm.isHighContrast());
            state.setGlowEffects(pm.isEnableGlowEffects());
            state.setHaptics(pm.isHapticFeedbackEnabled());
            state.setAnimationSpeed(pm.getAnimationSpeed());
            state.setCardRounding(pm.getCardRounding());
            state.setFontScale(pm.getFontScale());
            state.setUiDensity(pm.getUiDensity());
            state.setPreloaderChoice(org.chimeramc.client.preloader.PreloaderLibrary.selected());
        }
    }

    private String currentLanguageTag() {
        String tag = new LanguageManager(this).getCurrentLanguage();
        if (tag == null) return "en";
        for (WizardLanguage language : WizardLanguages.INSTANCE.getAll()) {
            if (language.getTag().equalsIgnoreCase(tag)) return language.getTag();
        }
        int cut = tag.indexOf('-');
        return cut > 0 ? tag.substring(0, cut) : tag;
    }

    private String activeAccountName() {
        for (MsftAccountStore.MsftAccount account : MsftAccountStore.list(this)) {
            if (account.active) return displayName(account);
        }
        return "";
    }

    private static String displayName(MsftAccountStore.MsftAccount account) {
        if (account.minecraftUsername != null && !account.minecraftUsername.isEmpty()) {
            return account.minecraftUsername;
        }
        if (account.xboxGamertag != null && !account.xboxGamertag.isEmpty()) {
            return account.xboxGamertag;
        }
        return "";
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_STEP, state.getStepIndex());
        outState.putBoolean(STATE_LICENSE, state.getLicenseAccepted());
        outState.putString(STATE_LANGUAGE, state.getLanguageTag());
        outState.putString(STATE_SIGNED_IN, state.getSignedInName());
        outState.putBoolean(STATE_GITHUB_OPENED, state.getGithubOpened());
        outState.putInt(STATE_THEME, state.getThemeMode());
        outState.putBoolean(STATE_ANIMATIONS, state.getAnimations());
        outState.putBoolean(STATE_REDUCE_MOTION, state.getReduceMotion());
        outState.putInt(STATE_BLUR, state.getBlurIntensity());
        outState.putBoolean(STATE_DYNAMIC_COLOR, state.getDynamicColor());
        outState.putBoolean(STATE_HIGH_CONTRAST, state.getHighContrast());
        outState.putBoolean(STATE_GLOW, state.getGlowEffects());
        outState.putBoolean(STATE_HAPTICS, state.getHaptics());
        outState.putFloat(STATE_ANIMATION_SPEED, state.getAnimationSpeed());
        outState.putInt(STATE_ROUNDING, state.getCardRounding());
        outState.putFloat(STATE_FONT_SCALE, state.getFontScale());
        outState.putInt(STATE_DENSITY, state.getUiDensity());
        outState.putString(STATE_PRELOADER, state.getPreloaderChoice());
        outState.putBoolean(STATE_PRELOADER_CONFIRMED, state.getPreloaderConfirmed());
    }

    @Override
    public void next() {
        SetupWizard.Step step = state.getStep();
        if (!SetupWizard.canProceed(step, facts())) return;
        if (step == SetupWizard.Step.FINISH) {
            finishSetup();
            return;
        }
        int index = SetupWizard.index(SetupWizard.next(step));
        if (index >= 0) state.setStepIndex(index);
    }

    @Override
    public void back() {
        int index = SetupWizard.index(SetupWizard.previous(state.getStep()));
        if (index >= 0) state.setStepIndex(index);
    }

    private SetupWizard.Facts facts() {
        return new SetupWizard.Facts().licenseAccepted(state.getLicenseAccepted());
    }

    @Override
    public void setLanguage(String tag) {
        if (tag == null || tag.isEmpty()) return;
        state.setLanguageTag(tag);
        GameLanguageStore.save(this, tag);
        new LanguageManager(this).setAppLanguage(tag);
    }

    @Override
    public void setLicenseAccepted(boolean accepted) {
        state.setLicenseAccepted(accepted);
    }

    @Override
    public void startSignIn() {
        if (state.getSignInRunning()) return;
        state.setSignInRunning(true);
        state.setSignInError("");
        state.setDeviceCode("");
        state.setDeviceCodeUrl("");
        state.setSignInWebOpen(false);
        state.setBusyMessage(getString(R.string.caramel_sign_in_starting));
        AppExecutors.run(AppExecutors.Kind.NETWORK, "setup-sign-in", () -> {
            String failure = null;
            try {
                BedrockAuthManager manager = MsftAuthManager.loginWithDeviceCode(
                        code -> runOnUiThread(() -> {
                            state.setDeviceCode(code.getUserCode());
                            state.setDeviceCodeUrl(code.getDirectVerificationUri());
                            state.setSignInWebOpen(true);
                            state.setBusyMessage(getString(R.string.caramel_waiting_sign_in));
                        }),
                        Cancellation.none(),
                        ignored -> { });
                MsftAccountStore.MsftAccount account =
                        MsftAuthManager.saveAccountAndActivate(this, manager);
                runOnUiThread(() -> {
                    state.setSignedInName(displayName(account));
                    state.setBusyMessage("");
                    state.setSignInRunning(false);
                    state.setSignInError("");
                    state.setDeviceCode("");
                    state.setDeviceCodeUrl("");
                    state.setSignInWebOpen(false);
                });
            } catch (Throwable error) {
                failure = MsftAuthManager.describeError(error);
                AppLog.warnOnce(TAG, "sign-in", "Microsoft sign-in did not complete", error);
            }
            if (failure != null) {
                final String message = failure;
                runOnUiThread(() -> {
                    state.setSignInRunning(false);
                    state.setBusyMessage("");
                    state.setSignInError(message);
                });
            }
        });
    }

    @Override
    public void openDeviceCodePage() {
        if (state.getDeviceCodeUrl().isEmpty()) return;
        state.setSignInWebOpen(true);
    }

    @Override
    public void copyDeviceCode() {
        String code = state.getDeviceCode();
        if (code.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("Microsoft device code", code));
    }

    @Override
    public void starRepo() {
        // Opening GitHub is all this can observe. A star cannot be read back without the player's
        // own GitHub session, so the wizard records the visit and never claims the star: the old
        // flag said "starred" the moment the link opened, and every later visit showed "Starred —
        // thank you" to someone who had not starred anything.
        if (UrlOpener.open(this, GITHUB_URL)) {
            state.setGithubOpened(true);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_GITHUB_OPENED, true).apply();
        }
    }

    private static boolean githubOpened(android.content.SharedPreferences prefs) {
        return prefs.getBoolean(KEY_GITHUB_OPENED, false)
                || prefs.getBoolean(KEY_STAR_LEGACY, false);
    }

    @Override
    public void viewRepo() {
        UrlOpener.open(this, GITHUB_URL);
    }

    @Override
    public void joinDiscord() {
        UrlOpener.open(this, DISCORD_URL);
    }

    @Override
    public void setThemeMode(int mode) {
        state.setThemeMode(mode);
        new ThemeManager(this).setThemeMode(mode);
    }

    @Override
    public void setAnimations(boolean enabled) {
        state.setAnimations(enabled);
        new PersonalizationManager(this).setShowAnimations(enabled);
    }

    @Override
    public void setReduceMotion(boolean enabled) {
        state.setReduceMotion(enabled);
        new PersonalizationManager(this).setReduceMotion(enabled);
    }

    @Override
    public void setBlurIntensity(int percent) {
        state.setBlurIntensity(percent);
        new PersonalizationManager(this).setBlurIntensity(percent);
    }

    @Override
    public void setDynamicColor(boolean enabled) {
        state.setDynamicColor(enabled);
        new PersonalizationManager(this).setDynamicColorEnabled(enabled);
    }

    @Override
    public void setHighContrast(boolean enabled) {
        state.setHighContrast(enabled);
        new PersonalizationManager(this).setHighContrast(enabled);
    }

    @Override
    public void setGlowEffects(boolean enabled) {
        state.setGlowEffects(enabled);
        new PersonalizationManager(this).setEnableGlowEffects(enabled);
    }

    @Override
    public void setHaptics(boolean enabled) {
        state.setHaptics(enabled);
        new PersonalizationManager(this).setHapticFeedbackEnabled(enabled);
    }

    @Override
    public void setAnimationSpeed(float speed) {
        state.setAnimationSpeed(speed);
        new PersonalizationManager(this).setAnimationSpeed(speed);
    }

    @Override
    public void setCardRounding(int radiusDp) {
        state.setCardRounding(radiusDp);
        new PersonalizationManager(this).setCardRounding(radiusDp);
    }

    @Override
    public void setFontScale(float scale) {
        state.setFontScale(scale);
        new PersonalizationManager(this).setFontScale(scale);
    }

    @Override
    public void setUiDensity(boolean compact) {
        state.setUiDensity(compact ? 1 : 0);
        new PersonalizationManager(this).setUiDensity(compact ? 1 : 0);
    }

    @Override
    public void finishSetup() {
        // The preloader picker comes before the hand-over: it is the last decision the wizard
        // asks for, and it needs the whole landscape width to explain the two built loaders.
        if (!state.getPreloaderConfirmed()) {
            state.setPreloaderPickerOpen(true);
            return;
        }
        complete();
    }

    @Override
    public void usePreloader(String library) {
        org.chimeramc.client.preloader.PreloaderLibrary.select(this, library);
        state.setPreloaderChoice(library);
        state.setPreloaderConfirmed(true);
        state.setPreloaderPickerOpen(false);
        complete();
    }

    private void complete() {
        markCompleted(this);
        GameLanguageStore.save(this, state.getLanguageTag());
        GameLanguageStore.applyToAll(this);
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(SplashActivity.EXTRA_FROM_SPLASH, true);
        startActivity(intent);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }
}
