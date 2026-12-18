package org.toneshelf.di

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.toneshelf.data.backup.format.BackupFormatDetector
import org.toneshelf.data.backup.model.BackupSection
import org.toneshelf.data.backup.module.ArtistImagesModuleHandler
import org.toneshelf.data.backup.module.AudioBookmarksModuleHandler
import org.toneshelf.data.backup.module.BackupModuleHandler
import org.toneshelf.data.backup.module.EngagementStatsModuleHandler
import org.toneshelf.data.backup.module.EqualizerModuleHandler
import org.toneshelf.data.backup.module.FavoritesModuleHandler
import org.toneshelf.data.backup.module.GlobalSettingsModuleHandler
import org.toneshelf.data.backup.module.LyricsModuleHandler
import org.toneshelf.data.backup.module.PlaybackHistoryModuleHandler
import org.toneshelf.data.backup.module.PlaylistsModuleHandler
import org.toneshelf.data.backup.module.QuickFillModuleHandler
import org.toneshelf.data.backup.module.SearchHistoryModuleHandler
import org.toneshelf.data.backup.module.TransitionsModuleHandler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BackupModule {

    @Provides
    @Singleton
    @BackupGson
    fun provideBackupGson(): Gson {
        return GsonBuilder()
            .setPrettyPrinting()
            .serializeNulls()
            .create()
    }

    @Provides
    @Singleton
    fun provideBackupFormatDetector(): BackupFormatDetector {
        return BackupFormatDetector()
    }

    @Provides
    @Singleton
    fun provideModuleHandlers(
        playlistsHandler: PlaylistsModuleHandler,
        globalSettingsHandler: GlobalSettingsModuleHandler,
        favoritesHandler: FavoritesModuleHandler,
        lyricsHandler: LyricsModuleHandler,
        searchHistoryHandler: SearchHistoryModuleHandler,
        transitionsHandler: TransitionsModuleHandler,
        engagementStatsHandler: EngagementStatsModuleHandler,
        playbackHistoryHandler: PlaybackHistoryModuleHandler,
        quickFillHandler: QuickFillModuleHandler,
        artistImagesHandler: ArtistImagesModuleHandler,
        equalizerHandler: EqualizerModuleHandler,
        audioBookmarksHandler: AudioBookmarksModuleHandler
    ): Map<BackupSection, BackupModuleHandler> {
        return mapOf(
            BackupSection.PLAYLISTS to playlistsHandler,
            BackupSection.GLOBAL_SETTINGS to globalSettingsHandler,
            BackupSection.FAVORITES to favoritesHandler,
            BackupSection.LYRICS to lyricsHandler,
            BackupSection.SEARCH_HISTORY to searchHistoryHandler,
            BackupSection.TRANSITIONS to transitionsHandler,
            BackupSection.ENGAGEMENT_STATS to engagementStatsHandler,
            BackupSection.PLAYBACK_HISTORY to playbackHistoryHandler,
            BackupSection.QUICK_FILL to quickFillHandler,
            BackupSection.ARTIST_IMAGES to artistImagesHandler,
            BackupSection.EQUALIZER to equalizerHandler,
            BackupSection.AUDIO_BOOKMARKS to audioBookmarksHandler
        )
    }
}
