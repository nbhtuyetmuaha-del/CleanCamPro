package com.cleancam.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleancam.pro.model.ColorFilterPreset
import com.cleancam.pro.model.FilterGroup
import com.cleancam.pro.ui.theme.IosYellow

@Composable
fun FilterStripBar(
    selectedFilter: ColorFilterPreset,
    onSelectFilter: (ColorFilterPreset) -> Unit,
    onOpenFullColorSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Bộ lọc màu",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (selectedFilter != ColorFilterPreset.ORIGINAL) {
                    Text(
                        "Tắt nhanh",
                        color = IosYellow,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(IosYellow.copy(alpha = 0.14f))
                            .clickable { onSelectFilter(ColorFilterPreset.ORIGINAL) }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            IconButton(onClick = onOpenFullColorSheet, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.Tune, contentDescription = "Chỉnh chi tiết & LUT", tint = IosYellow, modifier = Modifier.size(16.dp))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColorFilterPreset.entries.forEach { preset ->
                val selected = selectedFilter == preset
                val previewBrush = filterPreviewBrush(preset)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectFilter(preset) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(previewBrush)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) IosYellow else Color.White.copy(alpha = 0.25f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (preset.group != FilterGroup.BASE) {
                            Text(
                                text = if (preset.group == FilterGroup.LEICA) "L" else "i",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = if (preset.group == FilterGroup.BASE) preset.label else "${preset.group.label} ${preset.label}",
                        color = if (selected) IosYellow else Color.White.copy(alpha = 0.78f),
                        fontSize = 9.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }
}

private fun filterPreviewBrush(preset: ColorFilterPreset): Brush {
    val colors = when (preset) {
        ColorFilterPreset.ORIGINAL -> listOf(Color(0xFF475569), Color(0xFF94A3B8))
        ColorFilterPreset.LEICA_AUTHENTIC -> listOf(Color(0xFF292524), Color(0xFF78350F))
        ColorFilterPreset.LEICA_VIBRANT -> listOf(Color(0xFFDC2626), Color(0xFFF59E0B))
        ColorFilterPreset.LEICA_BW -> listOf(Color(0xFF111111), Color(0xFFD4D4D8))
        ColorFilterPreset.IPHONE_VIVID -> listOf(Color(0xFF0EA5E9), Color(0xFF22C55E))
        ColorFilterPreset.IPHONE_RICH_CONTRAST -> listOf(Color(0xFF1E1B4B), Color(0xFFEA580C))
        ColorFilterPreset.IPHONE_WARM -> listOf(Color(0xFFD97706), Color(0xFFFDE047))
        ColorFilterPreset.IPHONE_COOL -> listOf(Color(0xFF0284C7), Color(0xFF93C5FD))
        ColorFilterPreset.IPHONE_DRAMATIC -> listOf(Color(0xFF27272A), Color(0xFF64748B))
    }
    return Brush.linearGradient(colors)
}
