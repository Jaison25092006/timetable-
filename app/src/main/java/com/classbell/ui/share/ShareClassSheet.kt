package com.classbell.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.data.ServiceLocator
import com.classbell.data.ShareContact
import com.classbell.share.MessageLaunchers
import com.classbell.ui.theme.subjectPalette

/**
 * What the sheet was asked to share. Screens build this and hand it over, so the
 * sheet never needs to know about Occurrence, ClassBlock or the repository.
 */
data class ShareRequest(
    val title: String,
    val message: String,
    /** Course name, used only to tint the sheet with the subject's accent. */
    val accentCourse: String? = null
)

/**
 * Bottom sheet for sending a class to WhatsApp / SMS / anywhere.
 *
 * Every route just *opens* the other app with the text pre-filled — the sheet
 * says so in as many words, because "share" buttons that silently send are a
 * nasty surprise, and WhatsApp offers no automated send anyway.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShareClassSheet(
    request: ShareRequest,
    onDismiss: () -> Unit,
    onManageContacts: () -> Unit,
    onResult: (MessageLaunchers.Result) -> Unit = {}
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val contactsRepo = remember(context) { ServiceLocator.shareContacts(context) }
    val contactsFlow = remember(contactsRepo) { contactsRepo.observeAll() }
    val contacts by contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    // null = "let me pick the recipient inside WhatsApp / Messages".
    var selected by remember { mutableStateOf<ShareContact?>(null) }

    val accent = request.accentCourse?.let { subjectPalette(it).accent }
        ?: MaterialTheme.colorScheme.primary

    fun launch(result: MessageLaunchers.Result) {
        onResult(result)
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(accent, RoundedCornerShape(5.dp))
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = request.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.height(14.dp))

            // Exactly what will be pre-filled — no surprises.
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(14.dp)
                    )
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Text(
                    text = request.message,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = "Send to",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selected == null,
                    onClick = { selected = null },
                    label = { Text("Choose in app") },
                    leadingIcon = {
                        Icon(Icons.Filled.Person, null, Modifier.size(18.dp))
                    }
                )
                contacts.forEach { contact ->
                    FilterChip(
                        selected = selected?.id == contact.id,
                        onClick = {
                            selected = if (selected?.id == contact.id) null else contact
                        },
                        label = { Text(contact.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.18f)
                        )
                    )
                }
                if (contacts.isEmpty()) {
                    FilterChip(
                        selected = false,
                        onClick = onManageContacts,
                        label = { Text("Save a number") },
                        leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) }
                    )
                }
            }

            if (selected != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "To ${selected!!.prettyPhone}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = {
                    launch(
                        MessageLaunchers.whatsApp(context, request.message, selected?.phone)
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                // contentColorFor() has no answer for a brand colour, so be explicit
                // rather than inheriting whatever LocalContentColor happens to be.
                colors = ButtonDefaults.buttonColors(
                    containerColor = WhatsAppGreen,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("WhatsApp")
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    launch(MessageLaunchers.sms(context, request.message, selected?.phone))
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("SMS")
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    launch(
                        MessageLaunchers.generic(context, request.message, request.title)
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Share, null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Share via…")
            }

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "You'll tap send in WhatsApp/Messages — ClassBell only opens the " +
                        "app with the message ready.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (contacts.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onManageContacts) { Text("Manage saved numbers") }
            }
        }
    }
}

/** WhatsApp brand green, the one place the app deviates from the M3 scheme. */
private val WhatsAppGreen = Color(0xFF25D366)
