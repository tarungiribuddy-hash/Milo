package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.integrations.security.BiometricUnlockHelper
import com.example.ui.theme.LocalFinanceColors
import kotlinx.coroutines.delay

@Composable
fun LockScreen(
    lockoutUntilMillis: Long,
    failedAttempts: Int,
    biometricEnabled: Boolean = true,
    onBiometricAuthenticated: () -> Unit = {},
    onVerifyPin: (String) -> Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sem = LocalFinanceColors.current
    var entered by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var biometricMessage by remember { mutableStateOf<String?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val biometricReady = remember(context, biometricEnabled) {
        biometricEnabled && BiometricUnlockHelper.checkStatus(context).canAuthenticate
    }

    val remainingSeconds = ((lockoutUntilMillis - nowMillis) / 1000L).coerceAtLeast(0L)
    val isLockedOut = remainingSeconds > 0L

    fun launchBiometricPrompt() {
        if (!biometricReady) return
        biometricMessage = null
        BiometricUnlockHelper.showPrompt(
            context = context,
            onSuccess = onBiometricAuthenticated,
            onError = { msg -> biometricMessage = msg }
        )
    }

    LaunchedEffect(biometricReady) {
        if (biometricReady) {
            launchBiometricPrompt()
        }
    }

    LaunchedEffect(lockoutUntilMillis) {
        while (System.currentTimeMillis() < lockoutUntilMillis) {
            nowMillis = System.currentTimeMillis()
            delay(500L)
        }
        nowMillis = System.currentTimeMillis()
    }

    fun pushDigit(d: String) {
        if (isLockedOut || entered.length >= 4) return
        error = false
        biometricMessage = null
        val next = entered + d
        entered = next
        if (next.length == 4) {
            if (!onVerifyPin(next)) {
                error = true
                entered = ""
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(if (isLockedOut) sem.outflowContainer else sem.inflowContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = if (isLockedOut) sem.outflow else sem.inflow,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("Milo Locked", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    isLockedOut -> "Too many attempts. Try again in ${remainingSeconds}s."
                    error -> "Incorrect PIN (attempt $failedAttempts)."
                    biometricMessage != null -> biometricMessage!!
                    biometricReady -> "Use fingerprint or enter your 4-digit PIN"
                    else -> "Enter your 4-digit PIN"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (error || isLockedOut) sem.outflow else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(4) { idx ->
                    val filled = idx < entered.length
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    )
                }
            }
            Spacer(Modifier.height(36.dp))
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("BIO", "0", "DEL")
            )
            rows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier
                        .padding(vertical = 8.dp)
                        .alpha(if (isLockedOut) 0.4f else 1f)
                ) {
                    row.forEach { key ->
                        when (key) {
                            "BIO" -> if (biometricReady) {
                                Box(
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(sem.inflowContainer)
                                        .clickable { launchBiometricPrompt() }
                                        .testTag("lock_biometric_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Filled.Fingerprint,
                                        contentDescription = "Unlock with fingerprint",
                                        tint = sem.inflow,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            } else {
                                Spacer(Modifier.size(68.dp))
                            }
                            "DEL" -> Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isLockedOut) {
                                        if (entered.isNotEmpty()) entered = entered.dropLast(1)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
                            }
                            else -> Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(enabled = !isLockedOut) { pushDigit(key) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(key, style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
