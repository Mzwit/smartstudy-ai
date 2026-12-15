package com.smartstudy.ai.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.features.AccountService
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.Me
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.theme.StudyTheme
import com.smartstudy.ai.work.Scheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountState(val me: Me? = null, val busy: Boolean = false, val message: String? = null, val server: String = "", val aiStatus: String = "")

@HiltViewModel
class AccountViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val account: AccountService,
    private val settings: AppSettings,
) : ViewModel() {
    val state = MutableStateFlow(AccountState())

    init { refresh() }

    private fun refresh() = viewModelScope.launch {
        val server = settings.device.first().serverUrl
        state.value = state.value.copy(server = server, aiStatus = account.aiStatus(),
            me = if (account.isSignedIn) account.me().getOrNull() else null)
    }

    fun setServer(url: String) = viewModelScope.launch {
        settings.update { it.copy(serverUrl = url.trim()) }
        state.value = state.value.copy(server = url.trim(), aiStatus = account.aiStatus())
    }

    fun signIn(email: String, password: String, create: Boolean, name: String) = viewModelScope.launch {
        state.value = state.value.copy(busy = true, message = null)
        account.signIn(email, password, create, name)
            .onSuccess { state.value = state.value.copy(busy = false, me = it, message = "Signed in."); Scheduler.syncNow(context) }
            .onFailure { state.value = state.value.copy(busy = false, message = it.message) }
    }

    fun signOut() = viewModelScope.launch { account.signOut(); state.value = state.value.copy(me = null, message = "Signed out.") }
    fun leaderboard(on: Boolean) = viewModelScope.launch { account.setLeaderboard(on).onSuccess { state.value = state.value.copy(me = it) } }
    fun addFriend(code: String) = viewModelScope.launch {
        state.value = state.value.copy(message = account.addFriend(code).fold({ "Added $it." }, { it.message }))
    }
    fun syncNow() { Scheduler.syncNow(context); state.value = state.value.copy(message = "Backup started.") }
}

@Composable
fun AccountScreen(onBack: () -> Unit, vm: AccountViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = StudyTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Account", style = MaterialTheme.typography.headlineSmall)
        }
        Text("An account is optional. It unlocks AI cards, AI marking, the tutor, code running, backup and the friends leaderboard. " +
            "Only the pages being analysed or asked about are sent. Nothing is used to train AI.", fontSize = 13.sp, color = c.muted)
        s.message?.let { Text(it, color = c.soft) }

        val me = s.me
        if (me == null) {
            var email by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var name by remember { mutableStateOf("") }
            var create by remember { mutableStateOf(false) }
            Panel {
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(password, { password = it }, label = { Text(if (create) "Password (10+ characters)" else "Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (create) OutlinedTextField(name, { name = it }, label = { Text("Display name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = { vm.signIn(email, password, create, name.ifBlank { email.substringBefore('@') }) }, enabled = !s.busy && email.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()) { Text(if (s.busy) "Please wait…" else if (create) "Create account" else "Sign in") }
                TextButton(onClick = { create = !create }) { Text(if (create) "I already have an account" else "Create an account") }
            }
        } else {
            Panel {
                Text(me.displayName, style = MaterialTheme.typography.titleMedium)
                Text(me.email, fontSize = 13.sp, color = c.muted)
                Text("Friend code: ${me.friendCode}", fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Show me on friends' leaderboard")
                        Text("Only your name and weekly XP are shared", fontSize = 12.sp, color = c.muted)
                    }
                    Switch(me.leaderboardOptIn, vm::leaderboard)
                }
                var code by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(code, { code = it.take(8) }, label = { Text("Friend's code") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { vm.addFriend(code); code = "" }, enabled = code.length == 8) { Text("Add") }
                }
                OutlinedButton(onClick = vm::syncNow, modifier = Modifier.fillMaxWidth()) { Text("Back up now") }
                OutlinedButton(onClick = vm::signOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
            }
        }

        Text("Server", style = MaterialTheme.typography.titleMedium)
        var server by remember(s.server) { mutableStateOf(s.server) }
        Panel {
            OutlinedTextField(server, { server = it }, label = { Text("API address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.aiStatus, Modifier.weight(1f), fontSize = 13.sp, color = c.muted)
                TextButton(onClick = { vm.setServer(server) }) { Text("Save") }
            }
        }
    }
}
