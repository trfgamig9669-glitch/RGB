package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.controller.ConnectionStatus
import com.example.controller.G102UiState
import com.example.controller.RgbLightState
import com.example.ui.theme.BorderNavy
import com.example.ui.theme.ConnectedGreen
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.DisconnectedRed
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.SurfaceElevatedNavy
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VoidBlack
import com.example.ui.theme.WarningAmber

@Composable
fun RgbControlScreen(
    uiState: G102UiState,
    onToggleRgb: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
    onScanUsb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = VoidBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(VoidBlack, DeepNavy, VoidBlack),
                        )
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ElectricPurple.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.82f, size.height * 0.14f),
                            radius = size.maxDimension * 0.45f,
                        ),
                        radius = size.maxDimension * 0.45f,
                        center = Offset(size.width * 0.82f, size.height * 0.14f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                NeonBlue.copy(alpha = 0.10f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.18f, size.height * 0.78f),
                            radius = size.maxDimension * 0.42f,
                        ),
                        radius = size.maxDimension * 0.42f,
                        center = Offset(size.width * 0.18f, size.height * 0.78f),
                    )
                }
                .padding(innerPadding),
        ) {
            val isUnfoldedWide = maxWidth >= 600.dp

            if (isUnfoldedWide) {
                UnfoldedLayout(
                    uiState = uiState,
                    onToggleRgb = onToggleRgb,
                    onRequestPermission = onRequestPermission,
                    onScanUsb = onScanUsb,
                )
            } else {
                CompactCoverLayout(
                    uiState = uiState,
                    onToggleRgb = onToggleRgb,
                    onRequestPermission = onRequestPermission,
                    onScanUsb = onScanUsb,
                )
            }
        }
    }
}

@Composable
private fun CompactCoverLayout(
    uiState: G102UiState,
    onToggleRgb: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
    onScanUsb: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HeaderSection(uiState = uiState)

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            shape = MaterialTheme.shapes.large,
            color = SurfaceNavy.copy(alpha = 0.75f),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        NeonBlue.copy(alpha = 0.30f),
                        ElectricPurple.copy(alpha = 0.30f),
                    )
                ),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp, horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                G102MouseVisual(
                    rgbState = uiState.rgbState,
                    isConnected = uiState.isConnected,
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .widthIn(max = 220.dp),
                )
            }
        }

        ProminentRgbToggle(
            uiState = uiState,
            onToggleRgb = onToggleRgb,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
        )

        UsbActionRow(
            uiState = uiState,
            onRequestPermission = onRequestPermission,
            onScanUsb = onScanUsb,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
        )

        StatusAndHardwareCard(
            uiState = uiState,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
        )
    }
}

@Composable
private fun UnfoldedLayout(
    uiState: G102UiState,
    onToggleRgb: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
    onScanUsb: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left hardware stage for Z Fold4 unfolded main screen
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            shape = MaterialTheme.shapes.extraLarge,
            color = SurfaceNavy.copy(alpha = 0.68f),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        NeonBlue.copy(alpha = 0.35f),
                        ElectricPurple.copy(alpha = 0.35f),
                    )
                ),
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                G102MouseVisual(
                    rgbState = uiState.rgbState,
                    isConnected = uiState.isConnected,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 310.dp),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = when (uiState.rgbState) {
                        RgbLightState.ON -> "LIGHTSYNC ACTIVE"
                        RgbLightState.OFF -> "LIGHTSYNC OFF"
                        RgbLightState.UNKNOWN -> "LIGHTSYNC STANDBY"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when (uiState.rgbState) {
                        RgbLightState.ON -> NeonBlue
                        RgbLightState.OFF -> TextMuted
                        RgbLightState.UNKNOWN -> TextSecondary
                    },
                )
            }
        }

        // Right control deck
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 500.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeaderSection(uiState = uiState)

            ProminentRgbToggle(
                uiState = uiState,
                onToggleRgb = onToggleRgb,
                modifier = Modifier.fillMaxWidth(),
            )

            UsbActionRow(
                uiState = uiState,
                onRequestPermission = onRequestPermission,
                onScanUsb = onScanUsb,
                modifier = Modifier.fillMaxWidth(),
            )

            StatusAndHardwareCard(
                uiState = uiState,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun HeaderSection(
    uiState: G102UiState,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "G102 RGB Controller",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.app_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = NeonBlue.copy(alpha = 0.85f),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        ConnectionStatusBadge(status = uiState.connectionStatus)
    }
}

@Composable
private fun ConnectionStatusBadge(
    status: ConnectionStatus,
) {
    val indicatorColor by animateColorAsState(
        targetValue = when (status) {
            ConnectionStatus.CONNECTED -> ConnectedGreen
            ConnectionStatus.PERMISSION_REQUIRED,
            ConnectionStatus.CONNECTING -> WarningAmber
            ConnectionStatus.DISCONNECTED,
            ConnectionStatus.PERMISSION_DENIED,
            ConnectionStatus.ERROR -> DisconnectedRed
        },
        label = "statusColor",
    )

    val labelText = when (status) {
        ConnectionStatus.CONNECTED -> stringResource(R.string.status_connected)
        ConnectionStatus.DISCONNECTED -> stringResource(R.string.status_disconnected)
        ConnectionStatus.PERMISSION_REQUIRED -> stringResource(R.string.status_permission_needed)
        ConnectionStatus.PERMISSION_DENIED -> "DENIED"
        ConnectionStatus.CONNECTING -> stringResource(R.string.status_connecting)
        ConnectionStatus.ERROR -> "ERROR"
    }

    Surface(
        modifier = Modifier.testTag("connection_status_badge"),
        shape = RoundedCornerShape(999.dp),
        color = indicatorColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, indicatorColor.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(indicatorColor),
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelSmall,
                color = indicatorColor,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ProminentRgbToggle(
    uiState: G102UiState,
    onToggleRgb: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCurrentlyOn = uiState.rgbState == RgbLightState.ON
    val targetChecked = !isCurrentlyOn
    val enabled = uiState.canToggleRgb

    val borderBrush = when {
        !uiState.isConnected -> Brush.linearGradient(listOf(BorderNavy, BorderNavy))
        isCurrentlyOn -> Brush.linearGradient(listOf(NeonBlue, ElectricPurple))
        else -> Brush.linearGradient(listOf(BorderNavy, ElectricPurple.copy(alpha = 0.55f)))
    }

    val containerColor by animateColorAsState(
        targetValue = when {
            !uiState.isConnected -> SurfaceNavy.copy(alpha = 0.55f)
            isCurrentlyOn -> SurfaceElevatedNavy
            else -> SurfaceNavy
        },
        label = "toggleBg",
    )

    val knobColor by animateColorAsState(
        targetValue = when {
            !uiState.isConnected -> TextMuted
            isCurrentlyOn -> NeonBlue
            else -> TextSecondary
        },
        label = "knobColor",
    )

    val knobOffset by animateDpAsState(
        targetValue = if (isCurrentlyOn) 30.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "knobOffset",
    )

    Surface(
        modifier = modifier
            .height(84.dp)
            .clip(MaterialTheme.shapes.large)
            .border(width = 1.5.dp, brush = borderBrush, shape = MaterialTheme.shapes.large)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = NeonBlue),
                onClick = { onToggleRgb(targetChecked) },
            )
            .testTag("rgb_toggle_button"),
        color = containerColor,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            if (isCurrentlyOn && uiState.isConnected) {
                                Brush.linearGradient(
                                    listOf(
                                        NeonBlue.copy(alpha = 0.25f),
                                        ElectricPurple.copy(alpha = 0.30f),
                                    )
                                )
                            } else {
                                Brush.linearGradient(listOf(DeepNavy, DeepNavy))
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (uiState.isCommandInFlight) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = NeonBlue,
                        )
                    } else {
                        Icon(
                            imageVector = if (isCurrentlyOn) {
                                Icons.Rounded.Lightbulb
                            } else {
                                Icons.Rounded.PowerSettingsNew
                            },
                            contentDescription = "RGB lighting power toggle",
                            tint = when {
                                !uiState.isConnected -> TextMuted
                                isCurrentlyOn -> NeonBlue
                                else -> TextSecondary
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Column {
                    Text(
                        text = when {
                            uiState.isCommandInFlight -> stringResource(R.string.rgb_busy)
                            isCurrentlyOn -> stringResource(R.string.rgb_on)
                            uiState.rgbState == RgbLightState.OFF -> stringResource(R.string.rgb_off)
                            else -> "TOGGLE RGB"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = if (uiState.isConnected) TextPrimary else TextMuted,
                    )
                    Text(
                        text = when {
                            !uiState.isConnected -> "Connect G102 over USB OTG"
                            uiState.isCommandInFlight -> "Verifying hardware reply…"
                            isCurrentlyOn -> "Tap to switch lighting OFF"
                            else -> "Tap to switch lighting ON"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.isConnected) TextSecondary else TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Custom spring-animated pill switch track
            Box(
                modifier = Modifier
                    .width(64.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (isCurrentlyOn && uiState.isConnected) {
                            Brush.horizontalGradient(
                                listOf(
                                    NeonBlue.copy(alpha = 0.32f),
                                    ElectricPurple.copy(alpha = 0.42f),
                                )
                            )
                        } else {
                            Brush.horizontalGradient(listOf(VoidBlack, DeepNavy))
                        }
                    )
                    .border(
                        width = 1.dp,
                        color = if (isCurrentlyOn && uiState.isConnected) NeonBlue else BorderNavy,
                        shape = RoundedCornerShape(999.dp),
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .offset(x = knobOffset)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(knobColor),
                )
            }
        }
    }
}

@Composable
private fun UsbActionRow(
    uiState: G102UiState,
    onRequestPermission: () -> Unit,
    onScanUsb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val needsPermission = uiState.connectionStatus == ConnectionStatus.PERMISSION_REQUIRED ||
        uiState.connectionStatus == ConnectionStatus.PERMISSION_DENIED

    AnimatedVisibility(
        visible = !uiState.isConnected,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (needsPermission) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("grant_usb_permission_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonBlue,
                        contentColor = VoidBlack,
                    ),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Usb,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_grant_permission),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            OutlinedButton(
                onClick = onScanUsb,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("scan_usb_button"),
                border = BorderStroke(1.dp, BorderNavy),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_scan_usb),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun StatusAndHardwareCard(
    uiState: G102UiState,
    modifier: Modifier = Modifier,
) {
    val usbInfo = uiState.detectedUsbInfo
    val session = uiState.sessionInfo

    Surface(
        modifier = modifier.testTag("status_card"),
        shape = MaterialTheme.shapes.large,
        color = SurfaceNavy,
        border = BorderStroke(1.dp, BorderNavy),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when {
                        uiState.firmwareOffUnsupportedReason != null -> Icons.Rounded.WarningAmber
                        uiState.isConnected -> Icons.Rounded.Usb
                        else -> Icons.Rounded.UsbOff
                    },
                    contentDescription = null,
                    tint = when {
                        uiState.firmwareOffUnsupportedReason != null -> WarningAmber
                        uiState.isConnected -> ConnectedGreen
                        else -> DisconnectedRed
                    },
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = uiState.statusTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = uiState.statusDetail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (uiState.firmwareOffUnsupportedReason != null) {
                    WarningAmber
                } else {
                    TextSecondary
                },
            )

            if (usbInfo != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = DeepNavy,
                    border = BorderStroke(1.dp, BorderNavy.copy(alpha = 0.7f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TelemetryRow(
                            label = "USB ID",
                            value = "${usbInfo.vendorIdHex}:${usbInfo.productIdHex}" +
                                if (usbInfo.isKnownLightsyncPid) " (LIGHTSYNC)" else "",
                        )
                        if (session != null) {
                            TelemetryRow(
                                label = "HID++ FEATURE",
                                value = "${session.rgbFeature.label} [0x%02X]"
                                    .format(session.rgbFeatureIndex),
                            )
                            session.endpointSummary?.let { ep ->
                                TelemetryRow(
                                    label = "INTERFACE / EP",
                                    value = "IF#${ep.interfaceId} • IN 0x%02X • %s".format(
                                        ep.inEndpointAddress,
                                        if (ep.hasInterruptOutEndpoint) {
                                            "OUT 0x%02X".format(ep.outEndpointAddress)
                                        } else {
                                            "CTRL SET_REPORT"
                                        },
                                    ),
                                )
                            }
                        }
                        uiState.lastCommandPacket?.let { tx ->
                            TelemetryRow(label = "TX", value = tx)
                        }
                        uiState.lastResponsePacket?.let { rx ->
                            TelemetryRow(label = "RX", value = rx)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = NeonViolet,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
