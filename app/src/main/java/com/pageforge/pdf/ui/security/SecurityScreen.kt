package com.pageforge.pdf.ui.security

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.R
import com.pageforge.pdf.core.SecurityEngine
import com.pageforge.pdf.core.SecurityOptions
import com.pageforge.pdf.ui.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityScreen(vm: ReaderViewModel, onDone: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    var userPassword by remember { mutableStateOf("") }
    var ownerPassword by remember { mutableStateOf("") }
    var allowPrint by remember { mutableStateOf(true) }
    var allowCopy by remember { mutableStateOf(true) }
    var allowModify by remember { mutableStateOf(true) }
    var allowAnnotate by remember { mutableStateOf(true) }
    var allowForms by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        vm.saveTo(uri) { ok ->
            busy = false
            if (!ok) message = appContext.getString(R.string.error_save)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.security_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.security_encrypt),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            OutlinedTextField(
                value = userPassword,
                onValueChange = { userPassword = it },
                label = { Text(stringResource(R.string.security_password)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = ownerPassword,
                onValueChange = { ownerPassword = it },
                label = { Text(stringResource(R.string.security_owner_password)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                stringResource(R.string.security_permissions),
                style = MaterialTheme.typography.labelLarge
            )
            PermissionRow(stringResource(R.string.security_allow_print), allowPrint) { allowPrint = it }
            PermissionRow(stringResource(R.string.security_allow_copy), allowCopy) { allowCopy = it }
            PermissionRow(stringResource(R.string.security_allow_modify), allowModify) { allowModify = it }
            PermissionRow(stringResource(R.string.anno_highlight), allowAnnotate) { allowAnnotate = it }
            PermissionRow(stringResource(R.string.form_title), allowForms) { allowForms = it }

            Button(
                onClick = {
                    val doc = vm.doc ?: return@Button
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                SecurityEngine.encrypt(
                                    doc,
                                    SecurityOptions(
                                        userPassword = userPassword,
                                        ownerPassword = ownerPassword,
                                        allowPrint = allowPrint,
                                        allowCopy = allowCopy,
                                        allowModify = allowModify,
                                        allowAnnotate = allowAnnotate,
                                        allowForms = allowForms
                                    )
                                )
                                true
                            }.getOrDefault(false)
                        }
                        busy = false
                        if (ok) saveAs.launch(vm.state.title.ifBlank { "protected.pdf" })
                        else message = appContext.getString(R.string.error_save)
                    }
                },
                enabled = !busy && userPassword.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.security_encrypt)) }

            HorizontalDivider()

            OutlinedButton(
                onClick = {
                    val doc = vm.doc ?: return@OutlinedButton
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                SecurityEngine.removeEncryption(doc)
                                true
                            }.getOrDefault(false)
                        }
                        busy = false
                        if (ok) saveAs.launch(vm.state.title.ifBlank { "unlocked.pdf" })
                        else message = appContext.getString(R.string.error_save)
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.security_decrypt)) }

            Spacer(Modifier.height(24.dp))
        }
    }

    message?.let {
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(stringResource(R.string.error_save)) },
            text = { Text(it) },
            confirmButton = {
                TextButton(onClick = { message = null }) { Text(stringResource(R.string.action_ok)) }
            }
        )
    }
}

@Composable
private fun PermissionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
