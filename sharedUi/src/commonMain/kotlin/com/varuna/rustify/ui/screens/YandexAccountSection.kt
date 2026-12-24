package com.varuna.rustify.ui.screens
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.ui.formatTemplate
import com.varuna.rustify.ui.resources.Res
import com.varuna.rustify.ui.resources.yandex_account_title
import com.varuna.rustify.ui.resources.yandex_token_hint
import com.varuna.rustify.ui.resources.yandex_connect
import com.varuna.rustify.ui.resources.yandex_disconnect
import com.varuna.rustify.ui.resources.yandex_connect_error
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
@Composable fun YandexAccountSection() {
 val session=YandexAccountSession
 val scope=rememberCoroutineScope()
 var token by remember { mutableStateOf("") }
 val green=Color(0xFF1DB954)
 Text(stringResource(Res.string.yandex_account_title),color=green,fontSize=14.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(bottom=8.dp))
 Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF1E1E1E)),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {
  Column(Modifier.padding(16.dp)) {
   Text(stringResource(Res.string.yandex_token_hint),color=Color.Gray,fontSize=12.sp)
   session.problem?.let { Text(formatTemplate(stringResource(Res.string.yandex_connect_error),it),color=Color(0xFFFFB74D),fontSize=12.sp) }
   val account=session.account
   if(account==null) {
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(value=token,onValueChange={token=it},modifier=Modifier.fillMaxWidth(),singleLine=true,visualTransformation=PasswordVisualTransformation(),label={Text("OAuth token")})
    Spacer(Modifier.height(8.dp))
    Button(onClick={scope.launch{if(session.connect(token))token=""}},enabled=!session.busy&&token.isNotBlank(),colors=ButtonDefaults.buttonColors(containerColor=green,contentColor=Color.Black)){Text(stringResource(Res.string.yandex_connect))}
   } else {
    Text(listOf(account.displayName,account.login).filter{it.isNotBlank()}.joinToString(" · "),color=Color.White,fontWeight=FontWeight.SemiBold)
    TextButton(onClick={scope.launch{session.disconnect()}},enabled=!session.busy){Text(stringResource(Res.string.yandex_disconnect),color=green)}
   }
  }
 }
}
