package org.chimeramc.client.ui.compose.caramel.setup

import androidx.compose.ui.platform.ComposeView
import org.chimeramc.client.ui.compose.caramel.CaramelTheme

/** The Java-facing seam for the first-run wizard. */
object CaramelSetupWizardHost {
    @JvmStatic
    fun state(): SetupWizardState = SetupWizardState()

    @JvmStatic
    fun setContent(composeView: ComposeView, state: SetupWizardState, actions: SetupWizardActions) {
        composeView.setContent {
            CaramelTheme {
                CaramelSetupWizard(state, actions)
            }
        }
    }
}
