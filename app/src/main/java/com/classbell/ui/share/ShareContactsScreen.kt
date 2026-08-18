package com.classbell.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.data.ServiceLocator
import com.classbell.data.ShareContact
import com.classbell.share.PhoneNumbers
import com.classbell.ui.components.EmptyState
import kotlinx.coroutines.launch

/**
 * The hand-typed share list.
 *
 * Manual entry is a feature, not a shortcut: reading the address book would mean
 * asking for READ_CONTACTS, and a timetable app has no business seeing every
 * contact on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareContactsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val repo = remember(context) { ServiceLocator.shareContacts(context) }
    val contactsFlow = remember(repo) { repo.observeAll() }
    val contacts by contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var editing by remember { mutableStateOf<ShareContact?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ShareContact?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Saved numbers") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add number") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Typed by hand on purpose. ClassBell never asks for contacts " +
                                "permission, so these numbers are the only ones it knows — and " +
                                "they stay on this phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            if (contacts.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Group,
                        title = "No saved numbers",
                        message = "Add your class group or a friend to get a one-tap chip in " +
                            "the share sheet. You can always pick the recipient inside " +
                            "WhatsApp or Messages instead."
                    )
                }
            } else {
                items(contacts, key = { it.id }) { contact ->
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(
                                start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    contact.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    contact.prettyPhone,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { editing = contact }) { Text("Edit") }
                            IconButton(onClick = { deleting = contact }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Delete ${contact.label}",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        ContactDialog(
            title = "Add number",
            initialLabel = "",
            initialPhone = "",
            onDismiss = { adding = false },
            onConfirm = { label, phone ->
                adding = false
                scope.launch {
                    val id = repo.add(label, phone)
                    snackbarHostState.showSnackbar(
                        if (id == null) "That number doesn't look right" else "Saved $label"
                    )
                }
            }
        )
    }

    editing?.let { contact ->
        ContactDialog(
            title = "Edit number",
            initialLabel = contact.label,
            initialPhone = contact.phone,
            onDismiss = { editing = null },
            onConfirm = { label, phone ->
                editing = null
                scope.launch {
                    val ok = repo.update(contact.copy(label = label), phone)
                    if (!ok) snackbarHostState.showSnackbar("That number doesn't look right")
                }
            }
        )
    }

    deleting?.let { contact ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove ${contact.label}?") },
            text = { Text("The number is only removed from ClassBell's share list.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { repo.delete(contact.id) }
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ContactDialog(
    title: String,
    initialLabel: String,
    initialPhone: String,
    onDismiss: () -> Unit,
    onConfirm: (label: String, phone: String) -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var phone by remember { mutableStateOf(initialPhone) }

    val normalized = PhoneNumbers.normalize(phone)
    val phoneValid = normalized != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    placeholder = { Text("e.g. CSE Batch 4 group") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone number") },
                    placeholder = { Text("98765 43210") },
                    singleLine = true,
                    isError = phone.isNotBlank() && !phoneValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (phoneValid) {
                        "Will send to ${PhoneNumbers.pretty(normalized!!)}"
                    } else {
                        "A 10-digit Indian number gets +91 added automatically. " +
                            "For other countries, start with +."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (phoneValid) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = phoneValid,
                onClick = { onConfirm(label.trim(), phone) }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
