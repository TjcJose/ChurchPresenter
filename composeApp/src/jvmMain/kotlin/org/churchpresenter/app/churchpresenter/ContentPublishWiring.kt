package org.churchpresenter.app.churchpresenter

import org.churchpresenter.songs.selectSection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import org.churchpresenter.sharedui.composables.FontPreviewText
import org.churchpresenter.sharedui.models.Tabs
import java.io.File

/**
 * Publishes what the tabs have loaded - slides, scenes, pictures - to the server and the rest of
 * the app, and keeps the loaded content in step with remote changes.
 */
@Composable
internal fun MainDesktopScope.ContentPublishWiring() {
    LaunchedEffect(
        presentationViewModel.selectedSlideIndex,
        presentationViewModel.slideFiles.size,
        presentationViewModel.isPlaying,
    ) {
        val f = presentationViewModel.selectedPresentation ?: return@LaunchedEffect
        val id = stableFileId(f)
        publish.onSlideChanged?.invoke(
            id,
            presentationViewModel.selectedSlideIndex,
            presentationViewModel.slideFiles.size,
            presentationViewModel.isPlaying,
        )
    }
    LaunchedEffect(appSettings.presentationRemoteSettings.remoteControlEnabled) {
        val f = presentationViewModel.selectedPresentation
        if (!shouldPublishPresentation(
                appSettings.presentationRemoteSettings.remoteControlEnabled,
                f != null,
                presentationViewModel.slideFiles.size,
            ) || f == null
        ) return@LaunchedEffect
        val id = stableFileId(f)
        publish.onSlideChanged?.invoke(
            id,
            presentationViewModel.selectedSlideIndex,
            presentationViewModel.slideFiles.size,
            presentationViewModel.isPlaying
        )
        publish.onPresentationSlidesLoaded?.invoke(
            id,
            f.absolutePath,
            f.nameWithoutExtension,
            f.extension.lowercase(),
            presentationViewModel.slideFiles.toList(),
            presentationViewModel.slideNotes.toList()
        )
    }

    // Publish the scene list out for InstanceLink CANVAS mirroring - only when the Canvas module
    // is enabled and has actually been created.
    val currentOnScenesChanged by rememberUpdatedState(publish.onScenesChanged)
    val sceneVm = sceneViewModelIfCreated()
    if (isTabEnabled(Tabs.CANVAS) && sceneVm != null) {
        LaunchedEffect(sceneVm.scenes.toList()) {
            currentOnScenesChanged?.invoke(sceneVm.scenes.toList())
        }
    }

    // Sync remote section changes (e.g. from mobile) back to the songs UI, only when Songs is enabled.
    if (isTabEnabled(Tabs.SONGS)) {
        val songsVm = songsViewModelIfCreated()
        if (songsVm != null) {
            LaunchedEffect(Unit) {
                snapshotFlow { presenterManager.songDisplaySectionIndex.value }
                    .collect { index ->
                        if (shouldFollowRemoteSection(
                                presenterManager.slideContent.value,
                                songsVm.selectedSectionIndex.value,
                                index,
                            )
                        ) {
                            songsVm.selectSection(index)
                        }
                    }
            }
        }
    }

    // Genesis 1:1 out of whatever is loaded, for the font pickers to preview.
    val loadedTranslations = bibleViewModel.loadedTranslations.value
    LaunchedEffect(loadedTranslations) {
        FontPreviewText.update(loadedTranslations.map { it.bible })
    }

    val dictionaryVm = if (isTabEnabled(Tabs.DICTIONARY)) dictionaryViewModelIfCreated() else null
    if (dictionaryVm != null) {
        LaunchedEffect(
            dictionaryVm,
            appSettings.bibleSettings.storageDirectory,
            appSettings.bibleSettings.customNameKey(),
        ) {
            dictionaryVm.loadAvailableBibles(
                appSettings.bibleSettings.storageDirectory,
                appSettings.bibleSettings.customNames(),
            )
        }
    }

    PictureWiring()
}

@Composable
private fun MainDesktopScope.PictureWiring() {
    if (!isTabEnabled(Tabs.PICTURES)) return
    val picturesVm = picturesViewModelIfCreated() ?: return
    // Notify server whenever the picture folder, image list, or image order changes
    val currentOnPicturesLoaded by rememberUpdatedState(publish.onPicturesLoaded)
    val pictureImages = picturesVm.images
    val pictureFolder = picturesVm.selectedFolder
    val pictureOrderVersion = picturesVm.imageOrderVersion
    LaunchedEffect(pictureFolder, pictureImages.size, pictureOrderVersion) {
        val folder = pictureFolder ?: return@LaunchedEffect
        if (pictureImages.isEmpty()) return@LaunchedEffect
        val folderId = stableFileId(folder)
        currentOnPicturesLoaded?.invoke(
            folderId, folder.name, folder.absolutePath, picturesVm.imagesSnapshot(),
        )
    }

    // Load picture folder when a picture schedule item is selected.
    LaunchedEffect(state.selectedPictureItem) {
        state.selectedPictureItem?.let { pictureItem ->
            val folder = File(pictureItem.folderPath)
            if (isLoadablePictureFolder(folder)) {
                picturesVm.selectFolder(folder)
            }
        }
    }
}
