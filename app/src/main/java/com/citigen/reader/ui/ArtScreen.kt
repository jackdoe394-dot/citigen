package com.citigen.reader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.art.ArkivismImportBottomSheet
import com.citigen.reader.art.ArtImportViewModel
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.art.ArkivismExplorerSheet
import com.citigen.reader.viewmodel.ArtWallpaperViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtScreen(
    viewModel: ArtWallpaperViewModel,
    importViewModel: ArtImportViewModel,
    onBack: () -> Unit,
) {
    val importSheetState by importViewModel.sheetState.collectAsStateWithLifecycle()
    var showArkivism by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("Art & culture") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        importViewModel.dismissSheet()
                        showArkivism = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Explore Arkivism")
                }
                Spacer(Modifier.height(14.dp))
                ArtWallpaperSection(viewModel = viewModel)
            }

            if (!showArkivism) {
                ArkivismImportBottomSheet(
                    uiState = importSheetState,
                    onDismiss = { importViewModel.dismissSheet() },
                    onConfirmSave = { title, artist, imageUrl, sourceUrl ->
                        importViewModel.saveAndApplyArtwork(
                            title = title,
                            artistAndMuseum = artist,
                            imageUrl = imageUrl,
                            sourceUrl = sourceUrl,
                            onSavedToCache = { draft -> viewModel.importArtwork(draft) },
                        )
                    },
                )
            }

            if (showArkivism) {
                ArkivismExplorerSheet(
                    onDismiss = { showArkivism = false },
                    onImported = { imported ->
                        showArkivism = false
                        viewModel.importLocalArtwork(imported)
                    },
                )
            }
        }
    }
}
