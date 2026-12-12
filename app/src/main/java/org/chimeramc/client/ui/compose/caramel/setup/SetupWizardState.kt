package org.chimeramc.client.ui.compose.caramel.setup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.chimeramc.client.launcher.core.setup.SetupWizard

/** One language the first-run wizard can apply to the launcher and the game. */
data class WizardLanguage(
    val tag: String,
    val label: String,
    val nativeName: String,
)

/**
 * The languages the launcher ships. The tag is a BCP-47 tag (the same value
 * [org.chimeramc.client.util.LanguageManager] stores) and [nativeName] is what the user sees, so a
 * language is recognisable even when the current UI is in another one.
 */
object WizardLanguages {
    val all = listOf(
        WizardLanguage("en", "English", "English"),
        WizardLanguage("zh-CN", "Chinese", "简体中文"),
        WizardLanguage("fr", "French", "Français"),
        WizardLanguage("hi", "Hindi", "हिन्दी"),
        WizardLanguage("id", "Indonesian", "Bahasa Indonesia"),
        WizardLanguage("ja", "Japanese", "日本語"),
        WizardLanguage("pt", "Portuguese", "Português"),
        WizardLanguage("ru", "Russian", "Русский"),
        WizardLanguage("es", "Spanish", "Español"),
        WizardLanguage("tr", "Turkish", "Türkçe"),
        WizardLanguage("vi", "Vietnamese", "Tiếng Việt"),
    )
}

/**
 * The wizard's mutable state, owned by the activity and read by Compose.
 *
 * <p>The step order and the licence rule live in [SetupWizard], not here. This class only carries
 * the values the current page edits and the async sign-in progress, so the activity can survive a
 * configuration change or a `recreate()` from a language/theme change.
 */
class SetupWizardState {
    var stepIndex by mutableStateOf(0)
    var licenseAccepted by mutableStateOf(false)
    /** False for the first few seconds, so the terms cannot be accepted without being shown. */
    var licenseGateOpen by mutableStateOf(false)
    var languageTag by mutableStateOf("en")

    var signInRunning by mutableStateOf(false)
    var signedInName by mutableStateOf("")
    var signInError by mutableStateOf("")
    var deviceCode by mutableStateOf("")
    var deviceCodeUrl by mutableStateOf("")
    var signInWebOpen by mutableStateOf(false)
    var busyMessage by mutableStateOf("")

    /** True once the repository has been opened from here; a star itself cannot be observed. */
    var githubOpened by mutableStateOf(false)

    var themeMode by mutableStateOf(2)
    var animations by mutableStateOf(true)
    var reduceMotion by mutableStateOf(false)
    var blurIntensity by mutableStateOf(50)
    var dynamicColor by mutableStateOf(false)
    var highContrast by mutableStateOf(false)
    var glowEffects by mutableStateOf(true)
    var haptics by mutableStateOf(true)
    var animationSpeed by mutableStateOf(1f)
    var cardRounding by mutableStateOf(16)
    var fontScale by mutableStateOf(1f)
    var uiDensity by mutableStateOf(0)

    /** The preloader this install will start with; empty until the post-wizard picker is done. */
    var preloaderChoice by mutableStateOf("")
    var preloaderPickerOpen by mutableStateOf(false)

    /** True once the picker has been answered in this wizard run, so it only opens once. */
    var preloaderConfirmed by mutableStateOf(false)

    val step: SetupWizard.Step
        get() = SetupWizard.STEPS[stepIndex.coerceIn(0, SetupWizard.STEPS.size - 1)]
}

/** Everything the wizard can ask the activity to do. */
interface SetupWizardActions {
    fun next()
    fun back()
    fun setLanguage(tag: String)
    fun setLicenseAccepted(accepted: Boolean)
    fun startSignIn()
    fun openDeviceCodePage()
    fun copyDeviceCode()
    fun starRepo()
    fun viewRepo()
    fun joinDiscord()
    fun setThemeMode(mode: Int)
    fun setAnimations(enabled: Boolean)
    fun setReduceMotion(enabled: Boolean)
    fun setBlurIntensity(percent: Int)
    fun setDynamicColor(enabled: Boolean)
    fun setHighContrast(enabled: Boolean)
    fun setGlowEffects(enabled: Boolean)
    fun setHaptics(enabled: Boolean)
    fun setAnimationSpeed(speed: Float)
    fun setCardRounding(radiusDp: Int)
    fun setFontScale(scale: Float)
    fun setUiDensity(compact: Boolean)

    /** Finishes the wizard, opening the preloader picker first when it has not been answered. */
    fun finishSetup()

    /** Saves [library] as the preloader and completes the wizard. */
    fun usePreloader(library: String)
}
