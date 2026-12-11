package com.pageforge.pdf.ui.forms

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.R
import com.pageforge.pdf.core.FieldType
import com.pageforge.pdf.core.FormEngine
import com.pageforge.pdf.core.FormFieldInfo
import com.pageforge.pdf.ui.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormsScreen(vm: ReaderViewModel, wide: Boolean, onDone: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val fields = remember { mutableStateListOf<FormFieldInfo>() }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        vm.saveTo(uri) { ok ->
            busy = false
            if (!ok) message = appContext.getString(R.string.error_save)
        }
    }

    androidx.compose.runtime.LaunchedEffect(vm.doc) {
        val doc = vm.doc
        fields.clear()
        loading = true
        if (doc != null) {
            val list = withContext(Dispatchers.IO) {
                runCatching { FormEngine.fields(doc) }.getOrDefault(emptyList())
            }
            fields.addAll(list)
        }
        loading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.form_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val doc = vm.doc ?: return@OutlinedButton
                            busy = true
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { FormEngine.flatten(doc) }
                                }
                                busy = false
                                fields.clear()
                                saveAs.launch(vm.state.title.ifBlank { "form.pdf" })
                            }
                        },
                        enabled = !busy && fields.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.form_flatten)) }
                    Button(
                        onClick = { saveAs.launch(vm.state.title.ifBlank { "form.pdf" }) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.action_save)) }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (loading) {
                item { Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall) }
            } else if (fields.isEmpty()) {
                item { Text(stringResource(R.string.form_empty), style = MaterialTheme.typography.bodyMedium) }
            }
            items(fields, key = { it.name + it.pageIndex }) { field ->
                FormFieldRow(
                    field = field,
                    onText = { value ->
                        val doc = vm.doc ?: return@FormFieldRow
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { FormEngine.setText(doc, field.name, value) }
                            }
                        }
                    },
                    onChecked = { checked ->
                        val doc = vm.doc ?: return@FormFieldRow
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { FormEngine.setChecked(doc, field.name, checked) }
                            }
                        }
                    },
                    onChoice = { value ->
                        val doc = vm.doc ?: return@FormFieldRow
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { FormEngine.setChoice(doc, field.name, value) }
                            }
                        }
                    },
                    onGoTo = {
                        if (field.pageIndex >= 0) vm.setPage(field.pageIndex)
                        onDone()
                    }
                )
                HorizontalDivider()
            }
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
private fun FormFieldRow(
    field: FormFieldInfo,
    onText: (String) -> Unit,
    onChecked: (Boolean) -> Unit,
    onChoice: (String) -> Unit,
    onGoTo: () -> Unit
) {
    var text by remember(field.name) { mutableStateOf(field.value) }
    var checked by remember(field.name) { mutableStateOf(field.checked) }
    var expanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = field.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).clickable { onGoTo() }
            )
            Text(
                text = if (field.pageIndex >= 0) "#${field.pageIndex + 1}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        when (field.type) {
            FieldType.TEXT -> OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    onText(it)
                },
                singleLine = !field.multiline,
                enabled = !field.readOnly,
                modifier = Modifier.fillMaxWidth()
            )
            FieldType.CHECKBOX -> Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = {
                        checked = it
                        onChecked(it)
                    },
                    enabled = !field.readOnly
                )
                Spacer(Modifier.height(0.dp))
            }
            FieldType.RADIO, FieldType.CHOICE -> {
                Text(
                    text = field.value.ifBlank { "-" },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable(enabled = !field.readOnly) { expanded = true }
                )
                if (expanded) {
                    AlertDialog(
                        onDismissRequest = { expanded = false },
                        title = { Text(field.name) },
                        text = {
                            Column {
                                field.options.forEach { opt ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            expanded = false
                                            text = opt
                                            onChoice(opt)
                                        }
                                    ) {
                                        RadioButton(
                                            selected = opt == field.value,
                                            onClick = {
                                                expanded = false
                                                text = opt
                                                onChoice(opt)
                                            }
                                        )
                                        Text(opt)
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { expanded = false }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    )
                }
            }
            FieldType.SIGNATURE ->
                Text(stringResource(R.string.sign_title), style = MaterialTheme.typography.bodySmall)
            FieldType.UNKNOWN ->
                Text(field.value, style = MaterialTheme.typography.bodySmall)
        }
    }
}
