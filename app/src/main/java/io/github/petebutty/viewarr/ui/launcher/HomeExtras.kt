package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.media.MediaViewModel

/**
 * The home screen's pop-ups and helpers kept out of LauncherHome (2026-12-11): an open folder, putting a tile in a
 * folder, naming one, the safety lock's PIN, and the screensaver's idle timer and pictures.
 */
@Composable
internal fun HomeExtras(
    folders: List<TileFolders.Folder>, folderTiles: List<Tile>, vm: MediaViewModel,
    openFolder: String?, closeFolder: () -> Unit,
    folderFor: Tile?, doneFolderFor: () -> Unit,
    /** A folder being named: (the tile for a new one, or null) to (the folder renamed, or null). */
    naming: Pair<Tile?, String?>?, setNaming: (Pair<Tile?, String?>?) -> Unit,
    pictures: List<String>, nothingUp: Boolean,
    /** A tile went from under the highlight (into a folder, or the last out of one): the highlight to the first tile. */
    toFirstTile: () -> Unit = {},
) {
    val c = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { SafetyLock.read(c) }
    // The open folder.
    openFolder?.let { id ->
        val f = folders.firstOrNull { it.id == id }
        val t = folderTiles.firstOrNull { it.icon == "folder:$id" }
        if (f == null || t == null) closeFolder() else FolderPopup(f, t.members, vm, closeFolder, toFirstTile)
    }
    // Hold OK on a tile → Add to folder: one of the folders, or a new one.
    folderFor?.let { t ->
        OptionsPopup(
            title = "Add ${t.label} to a folder",
            options = folders.map { f -> PopupOption(f.name) { TileFolders.add(c, f.id, t.icon); toFirstTile() } } +
                PopupOption("New folder…") { setNaming(t to null) },
            onClose = doneFolderFor,
        )
    }
    naming?.let { (tile, renaming) ->
        val now = folders.firstOrNull { it.id == renaming }?.name
        io.github.petebutty.viewarr.ui.report.TextEntryDialog(if (renaming != null) "Rename folder" else "New folder", "A short name for the folder's tile.", "e.g. Streaming",
            now ?: if (tile?.icon?.startsWith("svc:") == true) "Streaming" else "", optional = false,
            onDone = { name ->
                if (renaming != null) TileFolders.rename(c, renaming, name.trim()) else if (tile != null) { TileFolders.create(c, name.trim(), tile.icon); toFirstTile() }
                setNaming(null)
            }, onClose = { setNaming(null) })
    }
    SafetyLock.Prompt()
    // The screensaver: the wallpaper's pictures, after the idle time with nothing playing or open.
    LaunchedEffect(pictures) { Screensaver.offer(c, pictures) }
    Screensaver.Timer(nothingUp && openFolder == null && !QuickSettings.open && Launcher.home && !Launcher.settingsOpen)
    Screensaver.Layer()
}
