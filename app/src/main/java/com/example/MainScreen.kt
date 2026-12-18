package com.example

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun MainScreen(
    status: VpnStatus,
    adsBlockedCount: Long,
    lastBlockPulseMs: Long,
    onToggleConnection: () -> Unit,
    onResetCounter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val accentColor by animateColorAsState(
        targetValue = when (status) {
            VpnStatus.Connected, VpnStatus.Connecting -> colorScheme.primary
            VpnStatus.Disconnected -> colorScheme.secondary
            is VpnStatus.Error -> colorScheme.error
        },
        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
        label = "accent_color",
    )

    val secondaryLiquidColor by animateColorAsState(
        targetValue = when (status) {
            VpnStatus.Connected, VpnStatus.Connecting -> colorScheme.tertiary
            VpnStatus.Disconnected -> colorScheme.secondaryContainer
            is VpnStatus.Error -> colorScheme.error
        },
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "secondary_liquid_color",
    )

    val ambientTransition = rememberInfiniteTransition(label = "prism_ambient")
    val ambientOrbit by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ambient_orbit",
    )
    val ambientGlowPulse by ambientTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ambient_glow_pulse",
    )

    // Synchronized razor-sharp diagonal prism sheen sweeping across header & hero glass lenses.
    val specularSheenPhase by ambientTransition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "specular_sheen_phase",
    )

    val isProtected = status == VpnStatus.Connected

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .drawBehind {
                val center = Offset(size.width * 0.5f, size.height * 0.44f)
                val driftRadius = size.minDimension * 0.14f
                val orb1Center = Offset(
                    x = center.x + cos(ambientOrbit) * driftRadius,
                    y = center.y + sin(ambientOrbit) * driftRadius * 0.7f - size.height * 0.08f,
                )
                val orb2Center = Offset(
                    x = center.x - cos(ambientOrbit) * driftRadius * 1.1f,
                    y = center.y - sin(ambientOrbit) * driftRadius * 0.8f + size.height * 0.10f,
                )

                val primaryAlpha = when (status) {
                    VpnStatus.Connected -> 0.24f
                    VpnStatus.Connecting -> 0.17f
                    VpnStatus.Disconnected -> 0.08f
                    is VpnStatus.Error -> 0.14f
                }

                // Oceanic Azure / Cyan prismatic caustic field #1
                val radius1 = (size.minDimension * 0.68f * ambientGlowPulse).coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            secondaryLiquidColor.copy(alpha = primaryAlpha),
                            colorScheme.secondaryContainer.copy(alpha = primaryAlpha * 0.45f),
                            Color.Transparent,
                        ),
                        center = orb1Center,
                        radius = radius1,
                    ),
                    radius = radius1,
                    center = orb1Center,
                )

                // Emerald Blue luminous prismatic caustic field #2
                val radius2 = (size.minDimension * 0.60f * if (isProtected) ambientGlowPulse else 0.9f)
                    .coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = primaryAlpha * 0.9f),
                            accentColor.copy(alpha = primaryAlpha * 0.25f),
                            Color.Transparent,
                        ),
                        center = orb2Center,
                        radius = radius2,
                    ),
                    radius = radius2,
                    center = orb2Center,
                )

                // Delicate harmonic blueprint wireframe arcs in the deep sapphire background
                val ringBase = size.minDimension * 0.35f
                for (i in 1..3) {
                    drawCircle(
                        color = colorScheme.onBackground.copy(alpha = 0.045f / i),
                        radius = ringBase + (i * size.minDimension * 0.13f),
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            }
            .safeDrawingPadding(),
    ) {
        val isWideLandscape = maxWidth >= 600.dp && maxWidth > maxHeight

        if (isWideLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 900.dp)
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    HeroToggleSection(
                        status = status,
                        accentColor = accentColor,
                        secondaryLiquidColor = secondaryLiquidColor,
                        specularSheenPhase = specularSheenPhase,
                        lastBlockPulseMs = lastBlockPulseMs,
                        onToggleConnection = onToggleConnection,
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    HeaderSection(
                        status = status,
                        accentColor = accentColor,
                        specularSheenPhase = specularSheenPhase,
                    )
                    Spacer(modifier = Modifier.height(28.dp))
                    StatusStatsCard(
                        status = status,
                        accentColor = accentColor,
                        adsBlockedCount = adsBlockedCount,
                        onResetCounter = onResetCounter,
                    )
                    ErrorBanner(status = status)
                    Spacer(modifier = Modifier.height(24.dp))
                    FooterNote()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                HeaderSection(
                    status = status,
                    accentColor = accentColor,
                    specularSheenPhase = specularSheenPhase,
                    modifier = Modifier.padding(top = 8.dp),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 440.dp)
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HeroToggleSection(
                        status = status,
                        accentColor = accentColor,
                        secondaryLiquidColor = secondaryLiquidColor,
                        specularSheenPhase = specularSheenPhase,
                        lastBlockPulseMs = lastBlockPulseMs,
                        onToggleConnection = onToggleConnection,
                    )

                    Spacer(modifier = Modifier.height(26.dp))

                    StatusStatsCard(
                        status = status,
                        accentColor = accentColor,
                        adsBlockedCount = adsBlockedCount,
                        onResetCounter = onResetCounter,
                    )

                    ErrorBanner(status = status)
                }

                FooterNote(modifier = Modifier.padding(bottom = 8.dp))
            }
        }
    }
}

@Composable
private fun HeaderSection(
    status: VpnStatus,
    accentColor: Color,
    specularSheenPhase: Float,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isActive = status == VpnStatus.Connected || status == VpnStatus.Connecting

    val glassRimBrush = Brush.linearGradient(
        colors = listOf(
            colorScheme.onBackground.copy(alpha = if (isActive) 0.56f else 0.28f),
            if (isActive) colorScheme.tertiary.copy(alpha = 0.58f) else colorScheme.outline,
            colorScheme.onBackground.copy(alpha = 0.12f),
        ),
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Brand Lockup: Crystal Clear Prism Glass Squircle Emblem + Wordmark
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val badgeShape = RoundedCornerShape(13.dp)
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(badgeShape)
                    .background(colorScheme.background)
                    .border(
                        width = 1.25.dp,
                        brush = glassRimBrush,
                        shape = badgeShape,
                    )
                    .testTag("app_logo_emblem"),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_volnanet_prism_logo_1797392097121),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.26f),
                )

                // Synchronized sharp diagonal crystal glass sheen across the header badge
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val sheenCenter = w * specularSheenPhase
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                colorScheme.onBackground.copy(alpha = if (isActive) 0.34f else 0.16f),
                                Color.Transparent,
                            ),
                            start = Offset(sheenCenter - w * 0.32f, 0f),
                            end = Offset(sheenCenter + w * 0.18f, h),
                        ),
                    )
                }
            }

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = colorScheme.onBackground,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("app_title"),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Optical Glass DNS Host Pill
        val dnsBadgeDesc = stringResource(R.string.cd_dns_badge)
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            colorScheme.onBackground.copy(alpha = 0.12f),
                            colorScheme.surface.copy(alpha = 0.74f),
                        ),
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = glassRimBrush,
                    shape = RoundedCornerShape(percent = 50),
                )
                .testTag("dns_host_pill")
                .semantics { contentDescription = dnsBadgeDesc },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.dns_server_host),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurface.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HeroToggleSection(
    status: VpnStatus,
    accentColor: Color,
    secondaryLiquidColor: Color,
    specularSheenPhase: Float,
    lastBlockPulseMs: Long,
    onToggleConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "press_scale",
    )

    // Smooth prism crystal saturation & luminosity modulation based on VPN state.
    val logoSaturation by animateFloatAsState(
        targetValue = when (status) {
            VpnStatus.Connected -> 1.15f
            VpnStatus.Connecting -> 0.85f
            VpnStatus.Disconnected -> 0.25f
            is VpnStatus.Error -> 0.30f
        },
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "prism_logo_saturation",
    )
    val logoAlpha by animateFloatAsState(
        targetValue = when (status) {
            VpnStatus.Connected -> 1.0f
            VpnStatus.Connecting -> 0.88f
            VpnStatus.Disconnected -> 0.60f
            is VpnStatus.Error -> 0.65f
        },
        animationSpec = tween(durationMillis = 420),
        label = "prism_logo_alpha",
    )

    val logoColorFilter = remember(logoSaturation) {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(logoSaturation) })
    }

    val infiniteTransition = rememberInfiniteTransition(label = "hero_prism_animations")

    // Gentle protected pulse on the crystal prism emblem and outer halo.
    val breathingScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.052f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathing_scale",
    )

    // Smooth rotating iridescent prism arc for Connecting state.
    val connectingRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "connecting_rotation",
    )

    // Continuous Volna sonar wave phase for Protected state.
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "volna_wave_phase",
    )

    // Instant sharp prism burst ripple whenever an ad domain is blocked live.
    val blockBurst = remember { Animatable(1f) }
    LaunchedEffect(lastBlockPulseMs) {
        if (lastBlockPulseMs > 0L) {
            blockBurst.snapTo(0f)
            blockBurst.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            )
        }
    }

    val coreTintColor by animateColorAsState(
        targetValue = when (status) {
            VpnStatus.Connected -> colorScheme.primaryContainer
            VpnStatus.Connecting -> colorScheme.surfaceVariant
            VpnStatus.Disconnected -> colorScheme.surface
            is VpnStatus.Error -> colorScheme.errorContainer
        },
        animationSpec = tween(durationMillis = 400),
        label = "hero_core_fill",
    )

    val actionContentDescription = when (status) {
        VpnStatus.Connected, VpnStatus.Connecting ->
            stringResource(R.string.cd_toggle_protection_disconnect)
        VpnStatus.Disconnected, is VpnStatus.Error ->
            stringResource(R.string.cd_toggle_protection_connect)
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(268.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Animated outer Volna sonar pulses, caustic glass aura, and connecting ring.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val buttonRadius = 90.dp.toPx() // 180dp diameter
                val maxWaveRadius = size.minDimension / 2f - 4.dp.toPx()

                when (status) {
                    VpnStatus.Connected -> {
                        // Luminous prismatic radial aura behind the crystal glass lens
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    secondaryLiquidColor.copy(alpha = 0.30f),
                                    accentColor.copy(alpha = 0.18f),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = buttonRadius * 1.44f * breathingScale,
                            ),
                            radius = buttonRadius * 1.44f * breathingScale,
                            center = center,
                        )

                        // Three staggered Volna sonar wave ripples radiating outward
                        for (index in 0..2) {
                            val progress = (wavePhase + index / 3f) % 1f
                            val eased = 1f - (1f - progress) * (1f - progress)
                            val radius = buttonRadius + (maxWaveRadius - buttonRadius) * eased
                            val alpha = (1f - progress) * 0.42f
                            val waveColor = when (index) {
                                0 -> colorScheme.onBackground
                                1 -> secondaryLiquidColor
                                else -> accentColor
                            }
                            drawCircle(
                                color = waveColor.copy(alpha = alpha * if (index == 0) 0.72f else 1f),
                                radius = radius,
                                center = center,
                                style = Stroke(width = (2.3f - 1.3f * progress).dp.toPx()),
                            )
                        }

                        // Real-time ad-block prism burst ripple
                        val burst = blockBurst.value
                        if (burst < 1f) {
                            val burstRadius = buttonRadius + (maxWaveRadius - buttonRadius) * burst
                            drawCircle(
                                color = colorScheme.onBackground.copy(alpha = (1f - burst) * 0.78f),
                                radius = burstRadius,
                                center = center,
                                style = Stroke(width = 3.dp.toPx()),
                            )
                        }

                        // Crisp breathing outer specular ring
                        drawCircle(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    colorScheme.onBackground.copy(alpha = 0.55f),
                                    secondaryLiquidColor.copy(alpha = 0.65f),
                                    accentColor.copy(alpha = 0.60f),
                                ),
                            ),
                            radius = (buttonRadius + 8.dp.toPx()) * breathingScale,
                            center = center,
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }

                    VpnStatus.Connecting -> {
                        val ringRadius = buttonRadius + 9.dp.toPx()
                        drawCircle(
                            color = secondaryLiquidColor.copy(alpha = 0.18f),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = 3.dp.toPx()),
                        )
                        rotate(degrees = connectingRotation, pivot = center) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    0.0f to Color.Transparent,
                                    0.42f to colorScheme.secondaryContainer.copy(alpha = 0.50f),
                                    0.76f to secondaryLiquidColor,
                                    0.92f to accentColor,
                                    1.0f to colorScheme.onBackground,
                                    center = center,
                                ),
                                startAngle = 0f,
                                sweepAngle = 300f,
                                useCenter = false,
                                topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                                size = Size(ringRadius * 2f, ringRadius * 2f),
                                style = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }

                    VpnStatus.Disconnected -> {
                        drawCircle(
                            color = colorScheme.onBackground.copy(alpha = 0.13f),
                            radius = buttonRadius + 10.dp.toPx(),
                            center = center,
                            style = Stroke(width = 1.2.dp.toPx()),
                        )
                    }

                    is VpnStatus.Error -> {
                        drawCircle(
                            color = accentColor.copy(alpha = 0.30f),
                            radius = (buttonRadius + 10.dp.toPx()) * breathingScale,
                            center = center,
                            style = Stroke(width = 1.8.dp.toPx()),
                        )
                    }
                }
            }

            // 180dp Crystal Clear Prism Glass Optical Lens Hero Toggle Button
            val prismRimBrush = Brush.linearGradient(
                colors = when (status) {
                    VpnStatus.Connected -> listOf(
                        colorScheme.onBackground.copy(alpha = 0.92f),
                        secondaryLiquidColor.copy(alpha = 0.95f),
                        accentColor.copy(alpha = 0.95f),
                        colorScheme.onBackground.copy(alpha = 0.48f),
                    )
                    VpnStatus.Connecting -> listOf(
                        colorScheme.onBackground.copy(alpha = 0.68f),
                        secondaryLiquidColor.copy(alpha = 0.78f),
                        accentColor.copy(alpha = 0.60f),
                    )
                    VpnStatus.Disconnected -> listOf(
                        colorScheme.onBackground.copy(alpha = 0.40f),
                        accentColor.copy(alpha = 0.65f),
                        colorScheme.outline.copy(alpha = 0.55f),
                    )
                    is VpnStatus.Error -> listOf(
                        colorScheme.onBackground.copy(alpha = 0.50f),
                        accentColor.copy(alpha = 0.92f),
                        accentColor.copy(alpha = 0.45f),
                    )
                },
                start = Offset(0f, 0f),
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            )

            Box(
                modifier = Modifier.scale(pressScale),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = coreTintColor.copy(alpha = 0.86f),
                    border = BorderStroke(
                        width = if (status == VpnStatus.Connected) 2.8.dp else 2.2.dp,
                        brush = prismRimBrush,
                    ),
                    shadowElevation = if (status == VpnStatus.Connected) 22.dp else 10.dp,
                    modifier = Modifier
                        .size(180.dp)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true, color = accentColor),
                            role = Role.Button,
                            onClickLabel = actionContentDescription,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleConnection()
                            },
                        )
                        .semantics { contentDescription = actionContentDescription }
                        .testTag("hero_toggle_button"),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Deep crystal lens backing glow
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        secondaryLiquidColor.copy(
                                            alpha = if (status == VpnStatus.Connected) 0.28f else 0.08f,
                                        ),
                                        accentColor.copy(
                                            alpha = if (status == VpnStatus.Connected) 0.16f else 0.04f,
                                        ),
                                        Color.Transparent,
                                    ),
                                    center = Offset(size.width * 0.5f, size.height * 0.54f),
                                    radius = size.width * 0.60f,
                                ),
                            )
                        }

                        // Rebuilt Crystal Clear Prism Glass VolnaNet Emblem Centerpiece
                        val emblemPulseScale = when (status) {
                            VpnStatus.Connected -> 1f + (breathingScale - 1f) * 0.65f
                            VpnStatus.Connecting -> 1f + (breathingScale - 1f) * 0.45f
                            else -> 1f
                        }
                        val emblemShape = RoundedCornerShape(26.dp)

                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .scale(emblemPulseScale)
                                .clip(emblemShape)
                                .background(colorScheme.background)
                                .border(
                                    width = 1.dp,
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            colorScheme.onBackground.copy(
                                                alpha = if (status == VpnStatus.Connected) 0.55f else 0.22f,
                                            ),
                                            secondaryLiquidColor.copy(
                                                alpha = if (status == VpnStatus.Connected) 0.45f else 0.12f,
                                            ),
                                            Color.Transparent,
                                        ),
                                    ),
                                    shape = emblemShape,
                                )
                                .testTag("hero_prism_logo"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(
                                    id = R.drawable.img_volnanet_prism_logo_1797392097121,
                                ),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                colorFilter = logoColorFilter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .scale(1.28f)
                                    .alpha(logoAlpha),
                            )
                        }

                        // Foreground Optical Crystal Glass Dome: sharp meniscus highlight,
                        // animated diagonal specular sheen sweep, and chromatic bounce arc.
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height

                            // Crisp upper specular dome meniscus reflection
                            drawOval(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        colorScheme.onBackground.copy(
                                            alpha = if (status == VpnStatus.Connected) 0.34f else 0.20f,
                                        ),
                                        colorScheme.onBackground.copy(alpha = 0.04f),
                                        Color.Transparent,
                                    ),
                                    startY = h * 0.03f,
                                    endY = h * 0.40f,
                                ),
                                topLeft = Offset(w * 0.15f, h * 0.04f),
                                size = Size(w * 0.70f, h * 0.32f),
                            )

                            // Razor-sharp animated diagonal specular prism sheen gliding over the logo
                            val sheenAlpha = when (status) {
                                VpnStatus.Connected -> 0.30f
                                VpnStatus.Connecting -> 0.24f
                                VpnStatus.Disconnected -> 0.10f
                                is VpnStatus.Error -> 0.12f
                            }
                            val sheenCenterX = w * specularSheenPhase
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        secondaryLiquidColor.copy(alpha = sheenAlpha * 0.35f),
                                        colorScheme.onBackground.copy(alpha = sheenAlpha),
                                        accentColor.copy(alpha = sheenAlpha * 0.30f),
                                        Color.Transparent,
                                    ),
                                    start = Offset(sheenCenterX - w * 0.28f, 0f),
                                    end = Offset(sheenCenterX + w * 0.14f, h),
                                ),
                            )

                            // Subtle bottom inner rim chromatic reflection arc
                            drawArc(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        accentColor.copy(
                                            alpha = if (status == VpnStatus.Connected) 0.65f else 0.22f,
                                        ),
                                        secondaryLiquidColor.copy(
                                            alpha = if (status == VpnStatus.Connected) 0.60f else 0.16f,
                                        ),
                                        Color.Transparent,
                                    ),
                                ),
                                startAngle = 28f,
                                sweepAngle = 124f,
                                useCenter = false,
                                topLeft = Offset(w * 0.06f, h * 0.06f),
                                size = Size(w * 0.88f, h * 0.88f),
                                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }
                }

                // Compact Optical Glass State Indicator Badge at the lower edge of the 180dp lens
                Surface(
                    shape = CircleShape,
                    color = colorScheme.background.copy(alpha = 0.94f),
                    border = BorderStroke(
                        width = 1.4.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                colorScheme.onBackground.copy(alpha = 0.65f),
                                accentColor,
                            ),
                        ),
                    ),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .offset(y = 88.dp)
                        .size(36.dp)
                        .testTag("hero_state_badge"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = status,
                            transitionSpec = {
                                (fadeIn(tween(200)) + scaleIn(
                                    initialScale = 0.72f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                )) togetherWith (fadeOut(tween(140)) + scaleOut(targetScale = 0.75f))
                            },
                            label = "hero_badge_icon_transition",
                        ) { targetStatus ->
                            val iconVector = when (targetStatus) {
                                VpnStatus.Connected -> Icons.Rounded.VerifiedUser
                                VpnStatus.Connecting -> Icons.Rounded.Shield
                                VpnStatus.Disconnected -> Icons.Rounded.PowerSettingsNew
                                is VpnStatus.Error -> Icons.Rounded.GppBad
                            }
                            Icon(
                                imageVector = iconVector,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Animated state label directly below the 180dp button
        AnimatedContent(
            targetState = status,
            transitionSpec = {
                (fadeIn(tween(240)) + slideInVertically { it / 3 }) togetherWith
                    (fadeOut(tween(160)) + slideOutVertically { -it / 3 })
            },
            label = "hero_label_transition",
        ) { targetStatus ->
            val labelText = when (targetStatus) {
                VpnStatus.Connected -> stringResource(R.string.state_protected)
                VpnStatus.Connecting -> stringResource(R.string.state_connecting)
                VpnStatus.Disconnected -> stringResource(R.string.state_tap_to_connect)
                is VpnStatus.Error -> stringResource(R.string.state_tap_to_retry)
            }
            val labelColor = when (targetStatus) {
                VpnStatus.Connected -> colorScheme.primary
                VpnStatus.Connecting -> colorScheme.tertiary
                VpnStatus.Disconnected -> colorScheme.onSurfaceVariant
                is VpnStatus.Error -> colorScheme.error
            }

            Text(
                text = labelText,
                style = MaterialTheme.typography.headlineSmall,
                color = labelColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("hero_status_label"),
            )
        }
    }
}

@Composable
private fun StatusStatsCard(
    status: VpnStatus,
    accentColor: Color,
    adsBlockedCount: Long,
    onResetCounter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val numberFormatter = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }

    var resetSpinTarget by remember { mutableFloatStateOf(0f) }
    val resetSpinAngle by animateFloatAsState(
        targetValue = resetSpinTarget,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "reset_spin",
    )

    val isProtected = status == VpnStatus.Connected
    val glassBorderBrush = Brush.linearGradient(
        colors = when (status) {
            VpnStatus.Connected -> listOf(
                colorScheme.onBackground.copy(alpha = 0.42f),
                colorScheme.tertiary.copy(alpha = 0.48f),
                colorScheme.primary.copy(alpha = 0.30f),
                colorScheme.onBackground.copy(alpha = 0.12f),
            )
            is VpnStatus.Error -> listOf(
                colorScheme.onBackground.copy(alpha = 0.24f),
                colorScheme.error.copy(alpha = 0.48f),
                colorScheme.onBackground.copy(alpha = 0.08f),
            )
            else -> listOf(
                colorScheme.onBackground.copy(alpha = 0.28f),
                colorScheme.outline.copy(alpha = 0.72f),
                colorScheme.onBackground.copy(alpha = 0.08f),
            )
        },
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
    )

    val dotPulseTransition = rememberInfiniteTransition(label = "status_dot_pulse")
    val dotAlpha by dotPulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "status_dot_alpha",
    )

    val cardShape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        colorScheme.onBackground.copy(alpha = if (isProtected) 0.11f else 0.08f),
                        colorScheme.surface.copy(alpha = 0.80f),
                        colorScheme.surface.copy(alpha = 0.92f),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                brush = glassBorderBrush,
                shape = cardShape,
            )
            .testTag("status_card"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left stat: Status (Active / Off)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = stringResource(R.string.stat_label_status).uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isLive = status == VpnStatus.Connected || status == VpnStatus.Connecting
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                accentColor.copy(alpha = if (isLive) dotAlpha else 0.9f),
                            ),
                    )
                    AnimatedContent(
                        targetState = status,
                        transitionSpec = {
                            fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                        },
                        label = "status_text_transition",
                    ) { target ->
                        val statusText = when (target) {
                            VpnStatus.Connected -> stringResource(R.string.stat_value_active)
                            VpnStatus.Connecting -> stringResource(R.string.stat_value_connecting)
                            VpnStatus.Disconnected -> stringResource(R.string.stat_value_off)
                            is VpnStatus.Error -> stringResource(R.string.stat_value_error)
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = when (target) {
                                VpnStatus.Connected, VpnStatus.Connecting -> colorScheme.onSurface
                                VpnStatus.Disconnected -> colorScheme.onSurfaceVariant
                                is VpnStatus.Error -> colorScheme.error
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("status_value"),
                        )
                    }
                }
            }

            // Glass hairline divider
            Box(
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                colorScheme.onBackground.copy(alpha = 0.18f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )

            // Right stat: Ads Blocked live counter + reset icon
            Row(
                modifier = Modifier.weight(1.25f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        text = stringResource(R.string.stat_label_ads_blocked)
                            .uppercase(Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    AnimatedContent(
                        targetState = adsBlockedCount,
                        transitionSpec = {
                            val slideDir = if (targetState >= initialState) 1 else -1
                            (fadeIn(tween(180)) + slideInVertically { slideDir * it / 2 }) togetherWith
                                (fadeOut(tween(140)) + slideOutVertically { -slideDir * it / 2 })
                        },
                        label = "blocked_count_transition",
                    ) { count ->
                        Text(
                            text = numberFormatter.format(count),
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("ads_blocked_value"),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        resetSpinTarget += 360f
                        onResetCounter()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reset_counter_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_reset_counter),
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(resetSpinAngle),
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    status: VpnStatus,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val errorMessage = (status as? VpnStatus.Error)?.message

    AnimatedVisibility(
        visible = errorMessage != null,
        enter = fadeIn(tween(220)) + expandVertically(),
        exit = fadeOut(tween(180)) + shrinkVertically(),
        modifier = modifier,
    ) {
        if (errorMessage != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.errorContainer.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.40f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .testTag("error_banner"),
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun FooterNote(
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(R.string.footer_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .testTag("footer_note"),
    )
}
