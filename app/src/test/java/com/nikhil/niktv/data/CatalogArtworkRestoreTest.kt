package com.nikhil.niktv.data

import android.app.Application
import androidx.room.Room
import com.nikhil.niktv.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class CatalogArtworkRestoreTest {
    @Test fun seriesArtworkUsesPortalTypeAndIptvIdEvenWithoutAPlaybackCommand() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, CatalogDatabase::class.java).allowMainThreadQueries().build()
        try {
            val media = MediaItem("95329", "Sony Set Hindi : MasterChef India", "poster", null)
            db.catalog().putItems(listOf(
                CatalogItemRow("stalker", "SERIES", "hindi", media.id, 0, Json.encodeToString(media), 1),
                CatalogItemRow("xtream", "SERIES", "hindi", media.id, 0, Json.encodeToString(media.copy(logo = "other portal")), 1),
                CatalogItemRow("stalker", "MOVIES", "hindi", media.id, 0, Json.encodeToString(media.copy(logo = "movie")), 1)))
            val repository = CatalogRepository(context, db)
            assertNull(repository.media("stalker", CatalogType.SERIES, media.id))
            assertEquals("poster", repository.presentation("stalker", CatalogType.SERIES, media.id)?.logo)
            assertEquals("other portal", repository.presentation("xtream", CatalogType.SERIES, media.id)?.logo)
            assertNull(repository.presentation("unknown", CatalogType.SERIES, media.id))
        } finally { db.close() }
    }
}
