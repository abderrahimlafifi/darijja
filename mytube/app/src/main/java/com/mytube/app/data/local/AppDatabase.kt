package com.mytube.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        LibraryVideoEntity::class,
        SubscriptionEntity::class,
        PlaylistEntity::class,
        PlaylistVideoEntity::class,
        FeedVideoEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryVideos(): LibraryVideoDao
    abstract fun subscriptions(): SubscriptionDao
    abstract fun playlists(): PlaylistDao
    abstract fun feed(): FeedDao
    abstract fun account(): AccountDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "mytube.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides fun libraryVideoDao(db: AppDatabase) = db.libraryVideos()
    @Provides fun subscriptionDao(db: AppDatabase) = db.subscriptions()
    @Provides fun playlistDao(db: AppDatabase) = db.playlists()
    @Provides fun feedDao(db: AppDatabase) = db.feed()
    @Provides fun accountDao(db: AppDatabase) = db.account()
}
