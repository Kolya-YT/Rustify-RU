package com.varuna.rustify.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.ui.LocalAppPlatform
import com.varuna.rustify.ui.formatTemplate
import com.varuna.rustify.ui.resources.Res
import com.varuna.rustify.ui.resources.yandex_account_title
import com.varuna.rustify.ui.resources.yandex_connect
import com.varuna.rustify.ui.resources.yandex_disconnect
import com.varuna.rustify.ui.resources.yandex_connect_error
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun YandexAccountSection() {
    val session = YandexAccountSession
    val platform = LocalAppPlatform.current
    val scope = rememberCoroutineScope()
    val green = Color(0xFF1DB954)

    Text(
        stringResource(Res.string.yandex_account_title),
        color = green,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 8.dp),
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            session.problem?.let {
                Text(
                    formatTemplate(stringResource(Res.string.yandex_connect_error), it),
                    color = Color(0xFFFFB74D),
                    fontSize = 12.sp,
                )
            }

            val account = session.account
            if (account == null) {
                Text(
                    "Войди через Яндекс. Пароль вводится только на официальной странице Яндекса — Rustify его не получает.",
                    color = Color.Gray,
                    fontSize = 12.sp,
                )

                val deviceCode = session.deviceCode
                if (deviceCode == null) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { scope.launch { session.startDeviceAuth() } },
                        enabled = !session.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = Color.Black),
                    ) {
                        Text(if (session.busy) "Подключаем…" else stringResource(Res.string.yandex_connect))
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                    Text("Код подтверждения", color = Color.Gray, fontSize = 12.sp)
                    Text(
                        deviceCode.userCode,
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Введи этот код на странице Яндекса. Rustify автоматически дождётся подтверждения и подключит аккаунт.",
                        color = Color.LightGray,
                        fontSize = 12.sp,
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        TextButton(onClick = { platform.copyToClipboard("Yandex authorization code", deviceCode.userCode); platform.toast("Код скопирован") }) {
                            Text("Скопировать код", color = green)
                        }
                        TextButton(onClick = { platform.openUrl(deviceCode.verificationUrl) }) {
                            Text("Открыть Яндекс", color = green)
                        }
                    }
                    if (session.busy) {
                        TextButton(onClick = { session.cancelDeviceAuth() }) {
                            Text("Отменить", color = green)
                        }
                    } else {
                        TextButton(
                            onClick = { scope.launch { session.startDeviceAuth() } },
                        ) {
                            Text("Получить новый код", color = green)
                        }
                    }
                    if (session.busy) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = green,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Ожидаем подтверждения…", color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                Text(
                    listOf(account.displayName, account.login).filter { it.isNotBlank() }.joinToString(" · "),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(
                    onClick = { scope.launch { session.disconnect() } },
                    enabled = !session.busy,
                ) {
                    Text(stringResource(Res.string.yandex_disconnect), color = green)
                }
            }
        }
    }
}
