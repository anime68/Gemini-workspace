package com.donghua.cutstudio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.MediaAsset
import com.donghua.cutstudio.data.model.MediaRole
import com.donghua.cutstudio.data.model.ProjectDocument
import com.donghua.cutstudio.ui.theme.StudioColors

@Composable
fun RelinkScreen(
    project: ProjectDocument,
    onBack: () -> Unit,
    onPickAsset: (MediaAsset) -> Unit,
    onPickCardsFolder: () -> Unit,
    onPickCardsZip: () -> Unit,
    onContinueToEditor: () -> Unit
) {
    val coreAssets = project.assets.filter { it.role != MediaRole.OVERLAY_CARD }
    val cardAssets = project.assets.filter { it.role == MediaRole.OVERLAY_CARD }
    val linkedCards = cardAssets.count { it.isLinked }
    val linkedCore = coreAssets.count { it.isLinked }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.Bg)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = StudioColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Relink Media Sources", color = StudioColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(project.config.name, color = StudioColors.Gold, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Summary Badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioColors.SurfaceRaised)
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${project.videoClips.size} shots • ${project.overlayClips.size} cards",
                color = StudioColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                "Core $linkedCore/${coreAssets.size}  |  Cards $linkedCards/${cardAssets.size}",
                color = if (linkedCore == coreAssets.size && linkedCards == cardAssets.size) StudioColors.Emerald else StudioColors.Gold,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Core Files (Tap to select on phone)", color = StudioColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            items(coreAssets, key = { it.id }) { asset ->
                AssetRelinkRow(asset = asset, onClick = { onPickAsset(asset) })
            }

            if (cardAssets.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(StudioColors.SurfaceRaised)
                            .border(1.dp, StudioColors.Gold.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "Overlay Cards (${cardAssets.size} PNGs)",
                                    color = StudioColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Select one ZIP file to auto-link all cards at once",
                                    color = StudioColors.TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            Text(
                                "$linkedCards/${cardAssets.size}",
                                color = if (linkedCards == cardAssets.size) StudioColors.Emerald else StudioColors.Gold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onPickCardsZip,
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StudioColors.Gold,
                                    contentColor = StudioColors.Bg
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Cards ZIP", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            FilledTonalButton(
                                onClick = onPickCardsFolder,
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = StudioColors.Cyan.copy(alpha = 0.18f),
                                    contentColor = StudioColors.Cyan
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Folder", fontSize = 12.sp)
                            }
                        }
                    }
                }
                items(cardAssets, key = { it.id }) { asset ->
                    AssetRelinkRow(asset = asset, onClick = { onPickAsset(asset) })
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onContinueToEditor,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Primary)
        ) {
            Text("Open Timeline Editor", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
        }
    }
}

@Composable
private fun AssetRelinkRow(asset: MediaAsset, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioColors.Surface)
            .border(
                1.dp,
                if (asset.isLinked) StudioColors.Emerald.copy(alpha = 0.55f) else StudioColors.Border,
                RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (asset.isLinked) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (asset.isLinked) StudioColors.Emerald else StudioColors.Gold,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(asset.expectedName, color = StudioColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (asset.isLinked) "${asset.role.label} • Linked" else "${asset.role.label} • Tap to select",
                color = if (asset.isLinked) StudioColors.Emerald else StudioColors.TextSecondary,
                fontSize = 11.sp
            )
        }
        Icon(Icons.Rounded.Folder, contentDescription = null, tint = StudioColors.Cyan, modifier = Modifier.size(20.dp))
    }
}
