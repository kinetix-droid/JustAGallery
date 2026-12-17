package com.justagallery.app

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.lifecycle.ViewModel

/**
 * Owns the scroll positions, so they outlive the screens that show them. Opening a photo, the editor, Settings or
 * the Vault and coming back (or the system recreating the activity) leaves each grid exactly where it was.
 */
class GalleryViewModel : ViewModel() {
    val photoState = LazyGridState()
    val albumState = LazyGridState()
    /** Search has its own position, so Photos and Search can be on screen together while they cross-fade. */
    val searchState = LazyGridState()
    val searchStaggered = LazyStaggeredGridState()
    val albumListState = androidx.compose.foundation.lazy.LazyListState()
    private val folderStates = HashMap<String, LazyGridState>()

    /** The masonry layout (thumbnails not cropped into squares) has its own scroll states. */
    val photoStaggered = LazyStaggeredGridState()
    private val folderStaggered = HashMap<String, LazyStaggeredGridState>()
    fun staggeredFolderState(id: String): LazyStaggeredGridState = folderStaggered.getOrPut(id) { LazyStaggeredGridState() }

    /** One state per folder, so each album remembers its own position. */
    fun folderState(id: String): LazyGridState = folderStates.getOrPut(id) { LazyGridState() }
}
