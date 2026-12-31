package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.TimeZoneHelper
import com.example.ui.theme.InkBlack
import com.example.ui.theme.MonoTextStyle
import com.example.ui.theme.MutedInk
import com.example.ui.theme.PureWhiteSurface
import com.example.ui.theme.SoftSurfaceVariant
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TechBlue
import com.example.ui.theme.TechBlueBorder
import com.example.ui.theme.TechBlueContainer

@Composable
fun TimeZoneFieldSection(
    timeZone: String,
    errorMessage: String?,
    enabled: Boolean = true,
    testTagPrefix: String,
    onTimeZoneChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showPicker by remember { mutableStateOf(false) }
    val offsetLabel = remember(timeZone) { TimeZoneHelper.formatOffsetLabel(timeZone) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedTextField(
            value = timeZone,
            onValueChange = onTimeZoneChange,
            enabled = enabled,
            label = { Text("设备时区 (IANA tz) *") },
            placeholder = { Text("例如 Asia/Shanghai") },
            singleLine = true,
            isError = errorMessage != null,
            supportingText = {
                if (errorMessage != null) {
                    Text(errorMessage)
                } else {
                    val hint = if (offsetLabel.isNotEmpty()) {
                        "当前偏移 $offsetLabel · 下发前按 IANA 时区表严格区分大小写校验"
                    } else {
                        "默认取手机系统时区，须为完整 IANA 时区 ID"
                    }
                    Text(hint, color = MutedInk)
                }
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Public,
                    contentDescription = null,
                    tint = TechBlue
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (timeZone.isNotEmpty() && enabled) {
                        IconButton(onClick = { onTimeZoneChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Clear,
                                contentDescription = "清除时区",
                                tint = MutedInk
                            )
                        }
                    }
                    TextButton(
                        onClick = { showPicker = true },
                        enabled = enabled,
                        modifier = Modifier.testTag("${testTagPrefix}_picker_button")
                    ) {
                        Text("选择", color = TechBlue)
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TechBlue,
                unfocusedBorderColor = SubtleBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${testTagPrefix}_input")
        )
    }

    if (showPicker) {
        TimeZonePickerDialog(
            currentTimeZone = timeZone,
            onSelect = { selected ->
                onTimeZoneChange(selected)
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeZonePickerDialog(
    currentTimeZone: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val systemZone = remember { TimeZoneHelper.defaultTimeZoneId() }
    val filteredZones = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            TimeZoneHelper.sortedIanaIds
        } else {
            TimeZoneHelper.sortedIanaIds.filter { id ->
                id.contains(q, ignoreCase = true)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = PureWhiteSurface,
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .heightIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "选择设备时区 (IANA)",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkBlack
                    )
                    TextButton(onClick = { onSelect(systemZone) }) {
                        Text("使用手机时区", color = TechBlue)
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索时区，如 Shanghai / Tokyo / UTC") },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MutedInk
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = "清除搜索",
                                    tint = MutedInk
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("timezone_search_input")
                )

                if (query.isBlank()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TimeZoneHelper.commonZones.take(6).forEach { zone ->
                            val selected = currentTimeZone == zone
                            Surface(
                                onClick = { onSelect(zone) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) TechBlueContainer else SoftSurfaceVariant,
                                border = BorderStroke(1.dp, if (selected) TechBlueBorder else SubtleBorder)
                            ) {
                                Text(
                                    text = zone,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) TechBlue else InkBlack,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = SubtleBorder)

                Text(
                    text = "匹配 ${filteredZones.size} 个 IANA 时区",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedInk
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    items(filteredZones, key = { it }) { zoneId ->
                        val isSelected = zoneId == currentTimeZone
                        val offset = remember(zoneId) { TimeZoneHelper.formatOffsetLabel(zoneId) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(zoneId) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = zoneId,
                                    style = MonoTextStyle.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) TechBlue else InkBlack
                                    )
                                )
                                if (offset.isNotEmpty()) {
                                    Text(
                                        text = offset,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedInk
                                    )
                                }
                            }
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "已选中",
                                    tint = TechBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = SubtleBorder)
                    }
                }

                Spacer(Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("取消", color = InkBlack)
                }
            }
        }
    }
}
