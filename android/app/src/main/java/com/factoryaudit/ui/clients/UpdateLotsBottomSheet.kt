package com.factoryaudit.ui.clients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.domain.model.ClientStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateLotsBottomSheet(
    client: ClientEntity,
    sheetState: UpdateLotsSheetState,
    onTargetChanged: (LotEditTarget) -> Unit,
    onInputChanged: (String) -> Unit,
    onStep: (Int) -> Unit,
    onNoteChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val modalSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val parsed = sheetState.inputText.trim().toIntOrNull()
    val canDecrement = when (sheetState.target) {
        LotEditTarget.PROCESSED -> (parsed ?: sheetState.baseLotsProcessed) > 0
        LotEditTarget.SENT -> (parsed ?: sheetState.baseLotsSent) > sheetState.baseLotsProcessed
    }
    val canIncrement = when (sheetState.target) {
        LotEditTarget.PROCESSED -> (parsed ?: sheetState.baseLotsProcessed) < sheetState.baseLotsSent
        LotEditTarget.SENT -> true
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalSheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (sheetState.qualityName != null) {
                            "Update ${sheetState.qualityName}"
                        } else {
                            "Update Lots"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = client.firmName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Segmented control: Lots processed / Lots sent
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = sheetState.target == LotEditTarget.PROCESSED,
                    onClick = { onTargetChanged(LotEditTarget.PROCESSED) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) {
                    Text("Lots processed")
                }
                SegmentedButton(
                    selected = sheetState.target == LotEditTarget.SENT,
                    onClick = { onTargetChanged(LotEditTarget.SENT) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) {
                    Text("Lots sent")
                }
            }

            // Stepper + Numeric Input
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { onStep(-5) },
                    enabled = canDecrement,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(54.dp),
                ) {
                    Text("-5")
                }

                FilledTonalIconButton(
                    onClick = { onStep(-1) },
                    enabled = canDecrement,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .width(48.dp)
                        .height(54.dp),
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease by 1")
                }

                OutlinedTextField(
                    value = sheetState.inputText,
                    onValueChange = onInputChanged,
                    singleLine = true,
                    isError = sheetState.validationError != null,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        textAlign = TextAlign.Center,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )

                FilledTonalIconButton(
                    onClick = { onStep(1) },
                    enabled = canIncrement,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .width(48.dp)
                        .height(54.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase by 1")
                }

                FilledTonalButton(
                    onClick = { onStep(5) },
                    enabled = canIncrement,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(54.dp),
                ) {
                    Text("+5")
                }
            }

            // Live Preview Banner
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Pending after change: ${sheetState.previewPending} · Status: ${statusLabel(sheetState.previewStatus)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }

            // Inline Rule Violation Error
            if (sheetState.validationError != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null)
                        Text(
                            text = sheetState.validationError,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            // Optional Note Input
            OutlinedTextField(
                value = sheetState.note,
                onValueChange = onNoteChanged,
                label = { Text("Note (optional)") },
                placeholder = { Text("e.g. Batch 4 checked and packed") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // Cancel / Confirm Pill Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onConfirm,
                    enabled = sheetState.canConfirm,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text("Confirm")
                }
            }
        }
    }
}

private fun statusLabel(status: ClientStatus): String = when (status) {
    ClientStatus.NOT_STARTED -> "Not started"
    ClientStatus.IN_PROGRESS -> "In progress"
    ClientStatus.COMPLETED -> "Completed"
}
