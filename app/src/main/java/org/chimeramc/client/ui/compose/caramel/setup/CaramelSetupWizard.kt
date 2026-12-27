package org.chimeramc.client.ui.compose.caramel.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.delay
import org.chimeramc.client.R
import org.chimeramc.client.launcher.core.setup.SetupWizard
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.CaramelLoader
import org.chimeramc.client.ui.compose.caramel.LoaderGlyph
import org.chimeramc.client.ui.compose.caramel.CaramelType
import org.chimeramc.client.ui.compose.caramel.T
import org.chimeramc.client.ui.compose.caramel.launcher.CaramelSignInWebView

/**
 * The seven-step first-run wizard.
 *
 * <p>Landscape only: every page is a two-column spread, so the flow reads as one designed screen
 * rather than a portrait list squeezed sideways. The background is the Caramel navy with a slow
 * aurora, the cards are the launcher's glass, and the step transition slides in the direction the
 * user moved.
 */
@Composable
fun CaramelSetupWizard(state: SetupWizardState, actions: SetupWizardActions) {
    val step = state.stepIndex
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(C.Abyss, C.Navy, C.DeepBlue))),
    ) {
        Aurora()
        // A dark scrim behind the card reads the wizard as a modal over the aurora backdrop.
        Box(Modifier.fillMaxSize().background(Color(0x99050918)))
        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            GlassCard(
                Modifier
                    .fillMaxWidth(0.96f)
                    .widthIn(max = 920.dp)
                    .fillMaxHeight(0.94f)
                    .heightIn(max = 560.dp),
            ) {
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 40.dp, vertical = 22.dp)) {
                    WizardHeader(state)
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState > initialState
                    val direction = if (forward) 1 else -1
                    (slideInHorizontally { it / 5 * direction } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally { -it / 6 * direction } + fadeOut(tween(180)))
                },
                modifier = Modifier.weight(1f),
                label = "wizard-step",
            ) { index ->
                when (SetupWizard.STEPS[index.coerceIn(0, SetupWizard.STEPS.size - 1)]) {
                    SetupWizard.Step.LANGUAGE -> LanguagePage(state, actions)
                    SetupWizard.Step.LICENSE -> LicensePage(state, actions)
                    SetupWizard.Step.SIGN_IN -> SignInPage(state, actions)
                    SetupWizard.Step.GITHUB -> GithubPage(state, actions)
                    SetupWizard.Step.DISCORD -> DiscordPage(state, actions)
                    SetupWizard.Step.CUSTOMIZE -> CustomizePage(state, actions)
                    SetupWizard.Step.FINISH -> FinishPage(state, actions)
                    SetupWizard.Step.READY -> FinishPage(state, actions)
                }
            }
                    WizardFooter(state, actions)
                }
            }
        }
        if (state.preloaderPickerOpen) {
            PreloaderPicker(state, actions)
        }
    }
}

@Composable
private fun Aurora() {
    val transition = rememberInfiniteTransition(label = "wizard-aurora")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "drift",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(6000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(C.Blue.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(size.width * (0.12f + drift * 0.12f), size.height * 0.12f),
                radius = size.minDimension * 0.62f * pulse,
            ),
            radius = size.minDimension * 0.62f * pulse,
            center = Offset(size.width * (0.12f + drift * 0.12f), size.height * 0.12f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(C.Caramel.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * (0.88f - drift * 0.1f), size.height * 0.82f),
                radius = size.minDimension * 0.52f * pulse,
            ),
            radius = size.minDimension * 0.52f * pulse,
            center = Offset(size.width * (0.88f - drift * 0.1f), size.height * 0.82f),
        )
        drawLine(
            color = C.sheen(0.08f),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 1f,
        )
    }
}

@Composable
private fun WizardHeader(state: SetupWizardState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(
            painterResource(R.drawable.ic_caramel_logo),
            contentDescription = null,
            modifier = Modifier.size(38.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text("CARAMEL", style = T.Title, color = C.Text, letterSpacing = 2.sp)
            Text("CLIENT", style = T.Caption, color = C.Text3, letterSpacing = 4.sp)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(SetupWizard.STEPS.size) { i ->
                val active = i == state.stepIndex
                val done = i < state.stepIndex
                Box(
                    Modifier
                        .size(width = if (active) 26.dp else 8.dp, height = 8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> C.Caramel
                                done -> C.Caramel.copy(alpha = 0.55f)
                                else -> C.sheen(0.16f)
                            },
                        ),
                )
            }
        }
        Spacer(Modifier.width(18.dp))
        Text(
            stringResource(R.string.setup_progress_of, state.stepIndex + 1, SetupWizard.STEPS.size),
            style = T.Caption,
            color = C.Text3,
        )
    }
    Spacer(Modifier.height(14.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.sheen(0.1f)))
}

@Composable
private fun WizardFooter(state: SetupWizardState, actions: SetupWizardActions) {
    val step = state.step
    val canProceed = when (step) {
        SetupWizard.Step.LICENSE -> state.licenseAccepted && state.licenseGateOpen
        else -> true
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.stepIndex > 0) {
            GhostButton(stringResource(R.string.setup_back), enabled = true, showArrow = true) { actions.back() }
        }
        Spacer(Modifier.weight(1f))
        // The finish page owns its "Enter" button. Drawing a second one here gave the last screen
        // two buttons that did the same thing.
        if (step != SetupWizard.Step.FINISH) {
            PrimaryButton(
                stringResource(R.string.setup_next),
                enabled = canProceed,
            ) { actions.next() }
        }
    }
}

@Composable
private fun LanguagePage(state: SetupWizardState, actions: SetupWizardActions) {
    Row(
        Modifier.fillMaxSize().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(42.dp),
    ) {
        Column(Modifier.weight(0.9f).fillMaxHeight()) {
            Eyebrow(stringResource(R.string.setup_language_eyebrow))
            Text(stringResource(R.string.setup_language_title), style = T.Display, fontSize = 40.sp)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.setup_language_body), style = T.Body, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            val current = WizardLanguages.all.firstOrNull { it.tag == state.languageTag }
                ?: WizardLanguages.all.first()
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(C.Caramel.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(current.tag.take(2).uppercase(), color = C.Caramel, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(current.nativeName, style = T.Title)
                        Text(current.label, style = T.Caption, color = C.Text3)
                    }
                }
            }
        }
        Column(Modifier.weight(1.1f).fillMaxHeight()) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(WizardLanguages.all) { language ->
                    val selected = language.tag == state.languageTag
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) C.Caramel.copy(alpha = 0.14f) else C.sheen(0.05f))
                            .border(
                                1.dp,
                                if (selected) C.Caramel.copy(alpha = 0.7f) else C.sheen(0.1f),
                                RoundedCornerShape(14.dp),
                            )
                            .clickable { actions.setLanguage(language.tag) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            language.nativeName,
                            style = T.Title,
                            color = if (selected) C.Caramel else C.Text,
                            modifier = Modifier.weight(1f),
                        )
                        Text(language.label, style = T.Caption, color = C.Text3)
                        Spacer(Modifier.width(12.dp))
                        if (selected) {
                            Icon(Icons.Rounded.Check, null, tint = C.Caramel, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicensePage(state: SetupWizardState, actions: SetupWizardActions) {
    val termsHtml = stringResource(R.string.setup_license_terms)
    val terms = remember(termsHtml) {
        HtmlCompat.fromHtml(termsHtml, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
    }
    LaunchedEffect(Unit) {
        delay(5000)
        state.licenseGateOpen = true
    }
    val scroll = rememberScrollState()
    // How far through the terms the player has read, for the progress pill. maxValue is 0 when the
    // text fits without scrolling, in which case it reads as fully read.
    val readProgress = if (scroll.maxValue <= 0) 1f else (scroll.value.toFloat() / scroll.maxValue).coerceIn(0f, 1f)
    Row(
        Modifier.fillMaxSize().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(42.dp),
    ) {
        Column(Modifier.weight(0.82f).fillMaxHeight()) {
            Eyebrow(stringResource(R.string.setup_license_eyebrow))
            Text(stringResource(R.string.setup_license_title), style = T.Display, fontSize = 36.sp)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.setup_license_body), style = T.Body, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(C.sheen(0.12f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(readProgress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(C.Caramel),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (readProgress >= 0.999f) stringResource(R.string.setup_license_read_done)
                    else stringResource(R.string.setup_license_read_progress, (readProgress * 100).toInt()),
                    style = T.Label,
                    color = C.Text3,
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(C.sheen(0.05f))
                    .clickable { actions.setLicenseAccepted(!state.licenseAccepted) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = state.licenseAccepted,
                    onCheckedChange = { actions.setLicenseAccepted(it) },
                    colors = CheckboxDefaults.colors(
                        checkedColor = C.Caramel,
                        uncheckedColor = C.Text3,
                        checkmarkColor = C.Navy,
                    ),
                )
                Text(stringResource(R.string.setup_license_agree), style = T.Label, color = C.Text)
            }
        }
        GlassCard(Modifier.weight(1.18f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize()) {
                Text(
                    stringResource(R.string.setup_license_terms_heading),
                    style = T.Subtitle,
                    color = C.Text3,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    AnnotatedString(terms),
                    style = T.Body,
                    color = C.Text2,
                    modifier = Modifier.weight(1f).verticalScroll(scroll),
                )
            }
        }
    }
}

@Composable
private fun SignInPage(state: SetupWizardState, actions: SetupWizardActions) {
    Row(
        Modifier.fillMaxSize().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(42.dp),
    ) {
        Column(Modifier.weight(0.9f).fillMaxHeight()) {
            Eyebrow(stringResource(R.string.setup_account_eyebrow))
            Text(stringResource(R.string.setup_signin_title), style = T.Display, fontSize = 38.sp)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.setup_signin_body), style = T.Body, fontSize = 15.sp)
            Spacer(Modifier.height(22.dp))
            if (state.signedInName.isNotEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(C.Green.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = C.Green, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                stringResource(R.string.setup_signed_in_as, state.signedInName),
                                style = T.Title,
                            )
                            Text(
                                stringResource(R.string.setup_signed_in_hint),
                                style = T.Caption,
                                color = C.Text3,
                            )
                        }
                    }
                }
            } else {
                PrimaryButton(
                    stringResource(R.string.setup_signin_action),
                    enabled = !state.signInRunning,
                ) { actions.startSignIn() }
                if (state.signInRunning) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = C.Caramel,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            state.busyMessage.ifEmpty { stringResource(R.string.caramel_sign_in_starting) },
                            style = T.Caption,
                            color = C.Text2,
                        )
                    }
                }
                if (state.signInError.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(state.signInError, style = T.Caption, color = C.Red)
                }
                Spacer(Modifier.height(12.dp))
                GhostButton(stringResource(R.string.setup_skip_for_now), enabled = true) { actions.next() }
            }
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.setup_signin_privacy),
                style = T.Caption,
                color = C.Text3,
            )
        }
        GlassCard(Modifier.weight(1.1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize()) {
                if (state.deviceCode.isNotEmpty()) {
                    Text(stringResource(R.string.setup_device_code_title), style = T.Subtitle)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            state.deviceCode,
                            style = T.Display,
                            fontFamily = FontFamily.Monospace,
                            color = C.Caramel,
                            letterSpacing = 3.sp,
                        )
                        Spacer(Modifier.width(12.dp))
                        GhostButton(stringResource(R.string.setup_copy_code), enabled = true) {
                            actions.copyDeviceCode()
                        }
                    }
                    if (state.deviceCodeUrl.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.deviceCodeUrl,
                            style = T.Caption,
                            color = C.Text3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    GhostButton(stringResource(R.string.setup_open_sign_in), enabled = true) {
                        actions.openDeviceCodePage()
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (state.signInWebOpen && state.deviceCodeUrl.isNotEmpty()) {
                    CaramelSignInWebView(state.deviceCodeUrl, Modifier.fillMaxSize())
                } else {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Microsoft", style = T.Display, color = C.Text3)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.setup_signin_card_hint),
                            style = T.Body,
                            color = C.Text3,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GithubPage(state: SetupWizardState, actions: SetupWizardActions) {
    CommunityPage(
        iconRes = R.drawable.ic_github,
        eyebrow = stringResource(R.string.setup_github_eyebrow),
        title = stringResource(R.string.setup_github_title),
        body = stringResource(R.string.setup_github_body),
        primary = if (state.githubOpened) {
            stringResource(R.string.setup_github_open_again)
        } else {
            stringResource(R.string.setup_github_star)
        },
        secondary = stringResource(R.string.setup_github_view),
        onPrimary = { actions.starRepo() },
        onSecondary = { actions.viewRepo() },
        footnote = stringResource(R.string.setup_github_footnote),
        accent = C.Caramel,
    )
}

@Composable
private fun DiscordPage(state: SetupWizardState, actions: SetupWizardActions) {
    CommunityPage(
        iconRes = R.drawable.ic_discord,
        eyebrow = stringResource(R.string.setup_discord_eyebrow),
        title = stringResource(R.string.setup_discord_title),
        body = stringResource(R.string.setup_discord_body),
        primary = stringResource(R.string.setup_discord_join),
        secondary = null,
        onPrimary = { actions.joinDiscord() },
        onSecondary = null,
        footnote = stringResource(R.string.setup_discord_footnote),
        accent = C.Blue,
    )
}

@Composable
private fun CommunityPage(
    iconRes: Int,
    eyebrow: String,
    title: String,
    body: String,
    primary: String,
    secondary: String?,
    onPrimary: () -> Unit,
    onSecondary: (() -> Unit)?,
    footnote: String,
    accent: Color,
) {
    Row(
        Modifier.fillMaxSize().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(42.dp),
    ) {
        Column(Modifier.weight(0.9f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            Eyebrow(eyebrow)
            Text(title, style = T.Display, fontSize = 40.sp)
            Spacer(Modifier.height(14.dp))
            Text(body, style = T.Body, fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            Text(footnote, style = T.Caption, color = C.Text3)
        }
        GlassCard(Modifier.weight(1.1f).fillMaxHeight()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(104.dp).clip(RoundedCornerShape(28.dp))
                        .background(accent.copy(alpha = 0.12f))
                        .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(28.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(iconRes),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(58.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
                PrimaryButton(primary, enabled = true, onClick = onPrimary)
                if (secondary != null && onSecondary != null) {
                    Spacer(Modifier.height(10.dp))
                    GhostButton(secondary, enabled = true, onClick = onSecondary)
                }
            }
        }
    }
}

@Composable
private fun CustomizePage(state: SetupWizardState, actions: SetupWizardActions) {
    Row(
        Modifier.fillMaxSize().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        // The hero stays put while the controls scroll: a scrolling headline next to a scrolling
        // card list sliced both columns mid-row and left the first control half hidden.
        Column(Modifier.weight(0.85f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Eyebrow(stringResource(R.string.setup_customize_eyebrow))
            Text(stringResource(R.string.setup_customize_title), style = T.Display, fontSize = 38.sp)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.setup_customize_body), style = T.Body, fontSize = 14.sp)
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.setup_customize_hint), style = T.Caption, color = C.Text3)
        }
        Column(
            Modifier.weight(1.15f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_theme_title), style = T.Subtitle)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segment(stringResource(R.string.setup_theme_system), state.themeMode == 0) {
                        actions.setThemeMode(0)
                    }
                    Segment(stringResource(R.string.setup_theme_light), state.themeMode == 1) {
                        actions.setThemeMode(1)
                    }
                    Segment(stringResource(R.string.setup_theme_dark), state.themeMode == 2) {
                        actions.setThemeMode(2)
                    }
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    title = stringResource(R.string.setup_dynamic_color_title),
                    body = stringResource(R.string.setup_dynamic_color_body),
                    checked = state.dynamicColor,
                    onChange = actions::setDynamicColor,
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    title = stringResource(R.string.setup_high_contrast_title),
                    body = stringResource(R.string.setup_high_contrast_body),
                    checked = state.highContrast,
                    onChange = actions::setHighContrast,
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    title = stringResource(R.string.setup_glow_title),
                    body = stringResource(R.string.setup_glow_body),
                    checked = state.glowEffects,
                    onChange = actions::setGlowEffects,
                )
            }
            GlassCard(Modifier.fillMaxWidth()) {
                SwitchRow(
                    title = stringResource(R.string.setup_animations_title),
                    body = stringResource(R.string.setup_animations_body),
                    checked = state.animations,
                    onChange = actions::setAnimations,
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    title = stringResource(R.string.setup_reduce_motion_title),
                    body = stringResource(R.string.setup_reduce_motion_body),
                    checked = state.reduceMotion,
                    onChange = actions::setReduceMotion,
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    title = stringResource(R.string.setup_haptics_title),
                    body = stringResource(R.string.setup_haptics_body),
                    checked = state.haptics,
                    onChange = actions::setHaptics,
                )
                Spacer(Modifier.height(12.dp))
                LabeledSlider(
                    title = stringResource(R.string.setup_speed_title),
                    value = "${"%.1f".format(state.animationSpeed)}×",
                    position = (state.animationSpeed - 0.5f) / 2.5f,
                    onChange = { actions.setAnimationSpeed(0.5f + it * 2.5f) },
                )
            }
            GlassCard(Modifier.fillMaxWidth()) {
                LabeledSlider(
                    title = stringResource(R.string.setup_blur_title),
                    value = "${state.blurIntensity}%",
                    position = state.blurIntensity / 100f,
                    onChange = { actions.setBlurIntensity((it * 100).toInt()) },
                )
                Spacer(Modifier.height(10.dp))
                LabeledSlider(
                    title = stringResource(R.string.setup_rounding_title),
                    value = "${state.cardRounding}dp",
                    position = state.cardRounding / 32f,
                    onChange = { actions.setCardRounding((it * 32).toInt()) },
                )
                Spacer(Modifier.height(10.dp))
                LabeledSlider(
                    title = stringResource(R.string.setup_font_scale_title),
                    value = "${(state.fontScale * 100).toInt()}%",
                    position = (state.fontScale - 0.8f) / 0.7f,
                    onChange = { actions.setFontScale(0.8f + it * 0.7f) },
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.setup_density_title), style = T.Subtitle)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segment(stringResource(R.string.setup_density_comfortable), state.uiDensity == 0) {
                        actions.setUiDensity(false)
                    }
                    Segment(stringResource(R.string.setup_density_compact), state.uiDensity == 1) {
                        actions.setUiDensity(true)
                    }
                }
            }
        }
    }
}

/** One slider row: a label, its current value and the track, with the same look as the launcher's. */
@Composable
private fun LabeledSlider(
    title: String,
    value: String,
    position: Float,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.Subtitle, modifier = Modifier.weight(1f))
            Text(value, style = T.Label, color = C.Caramel)
        }
        Slider(
            value = position.coerceIn(0f, 1f),
            onValueChange = onChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = C.Caramel,
                activeTrackColor = C.Caramel,
                inactiveTrackColor = C.sheen(0.16f),
            ),
        )
    }
}

/**
 * The post-wizard preloader picker.
 *
 * <p>It opens as a short landscape card holding just the two built loaders, then grows to the
 * right when one is picked so the description, the bullets and the icon sit beside the list
 * instead of pushing it around. Only loaders with a built library are offered.
 */
@Composable
private fun PreloaderPicker(state: SetupWizardState, actions: SetupWizardActions) {
    val loaders = remember { CaramelLoader.entries.filter { it.available } }
    var chosen by remember {
        mutableStateOf(
            loaders.firstOrNull { it.library == state.preloaderChoice } ?: loaders.first(),
        )
    }
    var expanded by remember { mutableStateOf(false) }

    val width by animateDpAsState(
        targetValue = if (expanded) 940.dp else 600.dp,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "preloader-width",
    )
    val height by animateDpAsState(
        targetValue = if (expanded) 430.dp else 372.dp,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "preloader-height",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .width(width)
                .height(height)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(C.Navy, C.DeepBlue)))
                .border(1.dp, C.sheen(0.16f), RoundedCornerShape(24.dp))
                .padding(22.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(Modifier.width(300.dp).fillMaxHeight()) {
                Text(stringResource(R.string.setup_preloader_title), style = T.Title)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.setup_preloader_body),
                    style = T.Caption,
                    color = C.Text3,
                )
                Spacer(Modifier.height(14.dp))
                loaders.forEach { loader ->
                    val isChosen = loader == chosen
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isChosen) C.Caramel.copy(alpha = 0.14f) else C.sheen(0.05f))
                            .border(
                                1.dp,
                                if (isChosen) C.Caramel.copy(alpha = 0.7f) else C.sheen(0.1f),
                                RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                chosen = loader
                                expanded = true
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LoaderGlyph(loader, Modifier.size(34.dp))
                        Column(Modifier.weight(1f)) {
                            Text(loader.title, style = T.Subtitle)
                            if (loader.library == CaramelLoader.Rust.library) {
                                Text(
                                    stringResource(R.string.setup_preloader_default),
                                    style = T.Caption,
                                    color = C.Caramel,
                                )
                            }
                        }
                        if (isChosen) {
                            Icon(Icons.Rounded.Check, null, tint = C.Caramel, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.setup_preloader_hint),
                    style = T.Caption,
                    color = C.Text3,
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    stringResource(R.string.setup_preloader_use, chosen.title),
                    enabled = true,
                ) {
                    actions.usePreloader(chosen.library)
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    Modifier.width(560.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        LoaderGlyph(chosen, Modifier.size(46.dp))
                        Text(chosen.title, style = T.Display, fontSize = 26.sp)
                    }
                    Text(
                        stringResource(
                            if (chosen == CaramelLoader.Rust) R.string.setup_preloader_rusty_what
                            else R.string.setup_preloader_sweet_what,
                        ),
                        style = T.Body,
                        fontSize = 13.sp,
                    )
                    val bullets = if (chosen == CaramelLoader.Rust) {
                        listOf(
                            R.string.setup_preloader_rusty_b1,
                            R.string.setup_preloader_rusty_b2,
                            R.string.setup_preloader_rusty_b3,
                        )
                    } else {
                        listOf(
                            R.string.setup_preloader_sweet_b1,
                            R.string.setup_preloader_sweet_b2,
                            R.string.setup_preloader_sweet_b3,
                        )
                    }
                    bullets.forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", style = T.Body, color = C.Caramel)
                            Text(stringResource(line), style = T.Body, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FinishPage(state: SetupWizardState, actions: SetupWizardActions) {
    val transition = rememberInfiniteTransition(label = "wizard-finish")
    val glow by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow",
    )
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The content area is only about 250 dp tall on a 1080p landscape phone at 420 dpi, and the
        // full-size column put "Enter Caramel Client" below the clip, so the wizard could not be
        // finished. Short screens get a compact page, and a scroll fallback covers anything else.
        val compact = maxHeight < 360.dp
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(if (compact) 60.dp else 96.dp).clip(CircleShape)
                    .background(C.Caramel.copy(alpha = 0.12f * glow))
                    .border(1.dp, C.Caramel.copy(alpha = glow), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = C.Caramel,
                    modifier = Modifier.size(if (compact) 30.dp else 48.dp))
            }
            Spacer(Modifier.height(if (compact) 12.dp else 26.dp))
            Text(
                stringResource(R.string.setup_finish_title),
                style = T.Display,
                fontSize = if (compact) 28.sp else 48.sp,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
            Text(
                stringResource(R.string.setup_finish_body),
                style = T.Body,
                fontSize = if (compact) 13.sp else 15.sp,
                color = C.Text2,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(if (compact) 14.dp else 28.dp))
            PrimaryButton(stringResource(R.string.setup_welcome_enter), enabled = true) {
                actions.finishSetup()
            }
        }
    }
}

@Composable
private fun Eyebrow(text: String) {
    Text(
        text.uppercase(),
        style = T.Caption,
        color = C.Caramel,
        letterSpacing = 4.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // A Column, not a Box: callers pass several siblings (a title, a spacer, a row), and a Box
    // stacks siblings on top of each other, which is what made the step-6 labels overlap.
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(C.sheen(0.055f))
            .border(1.dp, C.sheen(0.12f), RoundedCornerShape(20.dp))
            .padding(20.dp),
    ) {
        content()
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val background = if (enabled) {
        Brush.horizontalGradient(listOf(C.Caramel, C.CaramelDark))
    } else {
        Brush.horizontalGradient(listOf(C.sheen(0.12f), C.sheen(0.08f)))
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 13.dp),
    ) {
        Text(
            text,
            style = T.Button,
            color = if (enabled) C.Navy else C.Text3,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun GhostButton(text: String, enabled: Boolean, showArrow: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, C.sheen(if (enabled) 0.2f else 0.08f), RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArrow) {
            Icon(Icons.Rounded.KeyboardArrowLeft, null, tint = C.Text3, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, style = T.Button, color = if (enabled) C.Text2 else C.Text3)
    }
}

@Composable
private fun Segment(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) C.Caramel.copy(alpha = 0.18f) else C.sheen(0.06f))
            .border(1.dp, if (selected) C.Caramel.copy(alpha = 0.65f) else C.sheen(0.1f),
                RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(
            text,
            style = T.Label,
            color = if (selected) C.Caramel else C.Text2,
        )
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.Subtitle)
            Text(body, style = T.Caption, color = C.Text3)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = C.Navy,
                checkedTrackColor = C.Caramel,
                uncheckedThumbColor = C.Text3,
                uncheckedTrackColor = C.sheen(0.16f),
            ),
        )
    }
}
